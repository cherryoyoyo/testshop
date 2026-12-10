package tw.earth;

import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import static tw.earth.Access.*;

@RestController
@RequestMapping("/api")
class Catalog {
    private final Access access;
    private final JdbcTemplate db;

    Catalog(Access access) {
        this.access = access;
        this.db = access.db;
    }

    @GetMapping("/stores")
    List<Map<String,Object>> stores(HttpServletRequest request) {
        long account = access.require(request);
        boolean platform = access.platform(account);
        var stores = platform ? db.queryForList("SELECT s.id,s.slug,s.name,s.description,b.logo,p.palette FROM stores s LEFT JOIN store_branding b ON b.store_id=s.id LEFT JOIN store_palettes p ON p.store_id=s.id ORDER BY s.id")
            : db.queryForList("""
                SELECT s.id,s.slug,s.name,s.description,b.logo,p.palette FROM stores s LEFT JOIN store_branding b ON b.store_id=s.id LEFT JOIN store_palettes p ON p.store_id=s.id
                WHERE NOT EXISTS (SELECT 1 FROM memberships WHERE account_id=?)
                    OR EXISTS (SELECT 1 FROM memberships WHERE account_id=? AND store_id=s.id)
                ORDER BY s.id
                """, account, account);
        if (platform) {
            var managers = new HashMap<Long, List<String>>();
            for (var member : db.queryForList("""
                SELECT m.store_id,a.name FROM memberships m
                JOIN accounts a ON a.id=m.account_id ORDER BY a.name,a.id
                """)) {
                managers.computeIfAbsent(access.id(member, "store_id"), ignored -> new ArrayList<>())
                    .add((String) member.get("name"));
            }
            for (var store : stores) {
                store.put("managers", managers.getOrDefault(access.id(store, "id"), List.of()));
            }
        }
        return stores;
    }

    @GetMapping("/stores/{store}/products")
    List<Map<String,Object>> products(@PathVariable long store, HttpServletRequest request) {
        long account = access.require(request);
        boolean manager = access.manager(account, store);
        if (!manager && Boolean.TRUE.equals(db.queryForObject(
            "SELECT EXISTS(SELECT 1 FROM memberships WHERE account_id=?)", Boolean.class, account))) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.FORBIDDEN, "此店家帳號只能進入獲授權的商店");
        }
        var products = db.queryForList(
            "SELECT id,name,description,photo,revision FROM products WHERE store_id=? AND active=TRUE ORDER BY id", store);
        for (var product : products) {
            product.put("variants", db.queryForList(
                "SELECT id,name,price,stock>0 AS available" + (manager ? ",stock" : "") +
                " FROM variants WHERE product_id=? AND active=TRUE ORDER BY id", product.get("id")));
        }
        return products;
    }

    record Variant(Long id, String name, Integer price, Integer stock) {}
    record Product(String name, String description, String photo, List<Variant> variants, Integer revision) {}
    record Store(String slug, String name, String description, String bank) {}
    record Branding(String name, String description, String bank, String logo, String palette) {}
    record Member(String username, String name, String password, String lineSub) {}

    @PostMapping("/stores/{store}/products")
    @Transactional
    Object create(@PathVariable long store, @RequestBody Product input, HttpServletRequest request) {
        access.requireManager(request, store);
        lockStore(store);
        int active = db.queryForObject("SELECT COUNT(*) FROM products WHERE store_id=? AND active=TRUE", Integer.class, store);
        if (active >= 20) throw conflict("已超過上架數量限制");
        return save(store, null, input);
    }

    @PutMapping("/stores/{store}/products/{product}")
    @Transactional
    Object edit(@PathVariable long store, @PathVariable long product, @RequestBody Product input, HttpServletRequest request) {
        access.requireManager(request, store);
        lockStore(store);
        return save(store, product, input);
    }

    private Object save(long store, Long product, Product input) {
        String name = required(input.name(), 120, "商品名稱");
        String description = required(input.description(), 5000, "商品介紹");
        String photo = required(input.photo(), 1500, "照片");
        if (!photo.matches("/api/photos/[A-Za-z0-9._-]+") || photo.endsWith("/..") || photo.endsWith("/.")) {
            throw bad("請上傳 JPG、PNG 或 WebP 商品照片");
        }
        if (input.variants() == null || input.variants().isEmpty() || input.variants().size() > 30) {
            throw bad("每項商品須有 1 至 30 個款式");
        }
        if (product == null) {
            db.update("INSERT INTO products(store_id,name,description,photo) VALUES (?,?,?,?)", store, name, description, photo);
            product = db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        } else if (db.update("""
            UPDATE products SET name=?,description=?,photo=?,revision=revision+1
            WHERE id=? AND store_id=? AND active=TRUE AND revision=?
            """, name, description, photo, product, store, input.revision()) != 1) {
            throw conflict("商品已更新，請重新載入後再編輯");
        }
        db.update("UPDATE variants SET active=FALSE WHERE product_id=?", product);
        var names = new HashSet<String>();
        var ids = new HashSet<Long>();
        for (var variant : input.variants()) {
            String style = required(variant.name(), 100, "款式");
            int price = within(variant.price(), 1, 1000000, "價格");
            int stock = within(variant.stock(), 0, 1000000, "庫存");
            if (!names.add(style)) throw bad("款式名稱不能重複");
            if (variant.id() == null) {
                db.update("INSERT INTO variants(product_id,name,price,stock) VALUES (?,?,?,?)", product, style, price, stock);
            } else {
                if (input.revision() == null || !ids.add(variant.id()) || db.update(
                    "UPDATE variants SET name=?,price=?,stock=?,active=TRUE WHERE id=? AND product_id=?",
                    style, price, stock, variant.id(), product) != 1) throw bad("款式不屬於此商品");
            }
        }
        return Map.of("id", product);
    }

    void lockStore(long store) {
        access.row("SELECT id FROM stores WHERE id=? FOR UPDATE", store);
    }

    @DeleteMapping("/stores/{store}/products/{product}")
    @Transactional
    void remove(@PathVariable long store, @PathVariable long product, HttpServletRequest request) {
        access.requireManager(request, store);
        lockStore(store);
        db.update("UPDATE products SET active=FALSE,revision=revision+1 WHERE store_id=? AND id=?", store, product);
    }

    @PostMapping("/stores")
    @Transactional
    void addStore(@RequestBody Store input, HttpServletRequest request) {
        access.requirePlatform(request);
        String slug = required(input.slug(), 60, "商店代碼");
        if (!slug.matches("[a-z0-9]+(?:-[a-z0-9]+)*")) throw bad("商店代碼請使用小寫英文、數字與連字號");
        db.update("INSERT INTO stores(slug,name,description,bank) VALUES (?,?,?,?)",
            slug, required(input.name(), 100, "商店名稱"), required(input.description(), 400, "商店介紹"),
            required(input.bank(), 500, "轉帳資訊"));
    }

    @GetMapping("/stores/{store}/settings")
    Object settings(@PathVariable long store, HttpServletRequest request) {
        access.requireManager(request, store);
        return access.row("""
            SELECT s.bank,s.name,s.description,b.logo FROM stores s LEFT JOIN store_branding b ON s.id=b.store_id WHERE s.id=?
            """, store);
    }

    @PutMapping("/stores/{store}/settings")
    @Transactional
    void settings(@PathVariable long store, @RequestBody Branding input, HttpServletRequest request) {
        access.requireManager(request, store);
        lockStore(store);
        db.update("UPDATE stores SET name=?,description=?,bank=? WHERE id=?",
            required(input.name(), 100, "商店名稱"), required(input.description(), 400, "商店介紹"),
            required(input.bank(), 500, "轉帳資訊"), store);
        if (input.palette() != null) {
            if (!Set.of("earth", "ocean", "citrus").contains(input.palette())) throw bad("請選擇有效的店面配色");
            db.update("INSERT INTO store_palettes(store_id,palette) VALUES (?,?) ON DUPLICATE KEY UPDATE palette=?",
                store, input.palette(), input.palette());
        }
        if (input.logo() == null || input.logo().isBlank()) {
            db.update("DELETE FROM store_branding WHERE store_id=?", store);
        } else {
            String logo = input.logo();
            if (!logo.matches("/api/photos/[a-f0-9-]{36}\\.(jpg|png|webp)")) throw bad("請上傳店家 Logo");
            db.update("INSERT INTO store_branding(store_id,logo) VALUES (?,?) ON DUPLICATE KEY UPDATE logo=?", store, logo, logo);
        }
    }

    @GetMapping("/stores/{store}/members")
    Object members(@PathVariable long store, HttpServletRequest request) {
        access.requireManager(request, store);
        return db.queryForList("""
            SELECT a.id,a.username,a.name,a.line_sub FROM accounts a
            JOIN memberships m ON m.account_id=a.id WHERE m.store_id=? ORDER BY a.id
            """, store);
    }

    @PostMapping("/stores/{store}/members")
    @Transactional
    void addMember(@PathVariable long store, @RequestBody Member input, HttpServletRequest request) {
        access.requireManager(request, store);
        lockStore(store);
        Map<String,Object> account;
        if (input.lineSub() != null && !input.lineSub().isBlank()) {
            String sub = required(input.lineSub(), 33, "LINE 使用者 ID");
            if (!sub.matches("U[0-9a-fA-F]{32}")) throw bad("請填 U 開頭的 LINE 使用者 ID");
            db.update("INSERT IGNORE INTO accounts(line_sub,name) VALUES (?,?)", sub, "待登入的 LINE 管理人");
            account = access.row("SELECT id,platform FROM accounts WHERE line_sub=?", sub);
        } else {
            access.requirePlatform(request);
            String username = required(input.username(), 100, "帳號");
            if (!username.matches("[A-Za-z0-9_.-]+")) throw bad("帳號請使用英文、數字、底線、點或連字號");
            var matches = db.queryForList("SELECT id,platform FROM accounts WHERE username=?", username);
            if (matches.isEmpty()) {
                String password = required(input.password(), 72, "密碼");
                if (password.length() < 12 || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
                    throw bad("密碼至少 12 個字元，且最多 72 位元組");
                }
                db.update("INSERT INTO accounts(username,name,password_hash) VALUES (?,?,?)", username,
                    required(input.name(), 100, "顯示名稱"), access.passwords.encode(password));
                account = access.row("SELECT id,platform FROM accounts WHERE username=?", username);
            } else {
                account = matches.getFirst();
            }
        }
        if (access.platform(access.id(account, "id"))) throw bad("平台管理員已擁有全部商店權限");
        db.update("INSERT IGNORE INTO memberships(store_id,account_id) VALUES (?,?)", store, account.get("id"));
    }

    @DeleteMapping("/stores/{store}/members/{member}")
    void removeMember(@PathVariable long store, @PathVariable long member, HttpServletRequest request) {
        access.requirePlatform(request);
        db.update("DELETE FROM memberships WHERE store_id=? AND account_id=?", store, member);
    }
}
