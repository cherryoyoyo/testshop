package tw.earth;

import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import static tw.earth.Access.*;

@RestController
@RequestMapping("/api/stores/{store}/orders")
class Orders {
    private final Access access;
    private final Catalog catalog;
    private final MailQueue mail;
    private final JdbcTemplate db;

    Orders(Access access, Catalog catalog, MailQueue mail) {
        this.access = access;
        this.catalog = catalog;
        this.mail = mail;
        this.db = access.db;
    }

    record Item(Long variantId, Integer quantity, Integer unitPrice) {}
    record Order(String requestKey, String recipient, String phone, String email, String pickupCode,
                 String pickupName, String pickupAddress, List<Item> items, Long total, Integer revision) {}
    record Status(String status, Integer revision) {}

    @GetMapping
    List<Map<String,Object>> list(@PathVariable long store, @RequestParam(defaultValue="false") boolean manage, HttpServletRequest request) {
        long account = access.require(request);
        if (manage) access.requireManager(request, store);
        String mailState = manage ? """
            , (SELECT n.state FROM notices n WHERE n.order_id=o.id ORDER BY n.id DESC LIMIT 1) AS mail_state
            """ : "";
        var orders = db.queryForList("SELECT o.*, CASE WHEN u.revision>COALESCE(r.revision,-1) THEN u.revision END AS unread_revision"
            + mailState + orderActivityQuery(manage) + " ORDER BY o.id DESC", activityParameters(store, account, manage));
        String bank = manage ? "" : (String) access.row("SELECT bank FROM stores WHERE id=?", store).get("bank");
        for (var order : orders) {
            if (manage && Set.of("pending", "retry").contains(Objects.toString(order.get("mail_state"), ""))
                && !mail.configured()) order.put("mail_state", "unconfigured");
            order.put("items", items(access.id(order, "id")));
            if (order.get("status").equals("WAITING")) order.put("bank", bank);
            order.remove("request_key");
            order.remove("account_id");
        }
        return orders;
    }

    private String orderActivityQuery(boolean manage) {
        return """
             FROM orders o
             LEFT JOIN order_updates u ON u.order_id=o.id AND u.audience=?
             LEFT JOIN order_update_reads r ON r.order_id=u.order_id AND r.audience=u.audience AND r.account_id=?
             WHERE o.store_id=?
            """ + (manage ? "" : " AND o.account_id=?");
    }

    private Object[] activityParameters(long store, long account, boolean manage) {
        return manage ? new Object[]{"merchant", account, store} : new Object[]{"customer", account, store, account};
    }

    @GetMapping("/summary")
    Object summary(@PathVariable long store, @RequestParam(defaultValue="false") boolean manage, HttpServletRequest request) {
        long account = access.require(request);
        if (manage) access.requireManager(request, store);
        return db.queryForMap("""
            SELECT COUNT(CASE WHEN o.status NOT IN ('COMPLETED','CANCELLED') THEN 1 END) AS active,
                   COUNT(CASE WHEN u.revision>COALESCE(r.revision,-1) THEN 1 END) AS unread
            """ + orderActivityQuery(manage), activityParameters(store, account, manage));
    }

    record Seen(long id, int revision) {}

    @PostMapping("/read")
    @Transactional
    void read(@PathVariable long store, @RequestParam(defaultValue="false") boolean manage,
              @RequestBody List<Seen> updates, HttpServletRequest request) {
        long account = access.require(request);
        if (manage) access.requireManager(request, store);
        String sql = """
            INSERT INTO order_update_reads(order_id,audience,account_id,revision)
            SELECT u.order_id,u.audience,?,?
            FROM order_updates u JOIN orders o ON o.id=u.order_id
            WHERE u.audience=? AND o.store_id=? AND o.id=? AND u.revision>=?
            """ + (manage ? "" : " AND o.account_id=?") + """
             ON DUPLICATE KEY UPDATE revision=GREATEST(order_update_reads.revision,?)
            """;
        for (var update : updates) {
            if (update == null || update.revision() < 0) continue;
            Object[] args = manage
                ? new Object[]{account, update.revision(), "merchant", store, update.id(), update.revision(), update.revision()}
                : new Object[]{account, update.revision(), "customer", store, update.id(), update.revision(), account, update.revision()};
            db.update(sql, args);
        }
    }

    private void notifyOrder(long order, String audience, int revision) {
        db.update("""
            INSERT INTO order_updates(order_id,audience,revision) VALUES (?,?,?)
            ON DUPLICATE KEY UPDATE revision=?
            """, order, audience, revision, revision);
    }

    @PostMapping
    @Transactional
    Object submit(@PathVariable long store, @RequestBody Order input, HttpServletRequest request) {
        long account = access.require(request);
        catalog.lockStore(store);
        access.row("SELECT id FROM accounts WHERE id=? FOR UPDATE", account);
        String key = required(input.requestKey(), 36, "訂單識別碼");
        try {
            UUID.fromString(key);
        } catch (IllegalArgumentException e) {
            throw bad("訂單識別碼格式錯誤");
        }
        var prior = db.queryForList("SELECT id,store_id FROM orders WHERE account_id=? AND request_key=?", account, key);
        if (!prior.isEmpty()) {
            if (access.id(prior.getFirst(), "store_id") != store) throw conflict("訂單識別碼已使用");
            return Map.of("id", prior.getFirst().get("id"));
        }
        var contact = contact(input);
        db.update("""
            INSERT INTO orders(store_id,account_id,request_key,recipient,phone,email,pickup_code,pickup_name,pickup_address,status,total)
            VALUES (?,?,?,?,?,?,?,?,?,'PLACED',0)
            """, store, account, key, contact.get(0), contact.get(1), contact.get(2), contact.get(3), contact.get(4), contact.get(5));
        long order = db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        long total = replaceItems(store, order, input.items(), false);
        db.update("UPDATE orders SET total=? WHERE id=?", total, order);
        notifyOrder(order, "merchant", 0);
        return Map.of("id", order);
    }

    @PutMapping("/{order}")
    @Transactional
    void edit(@PathVariable long store, @PathVariable long order, @RequestBody Order input, HttpServletRequest request) {
        access.requireManager(request, store);
        catalog.lockStore(store);
        var existing = lockedOrder(store, order, input.revision());
        String status = (String) existing.get("status");
        if (!Set.of("PLACED", "WAITING", "PREPARING").contains(status)) throw conflict("此訂單已進入出貨、完成或取消狀態");
        var contact = contact(input);
        long sum = replaceItems(store, order, input.items(), true);
        long total = input.total() == null ? sum : input.total();
        if (total < 1 || total > 4950000000L) throw bad("訂單金額超出允許範圍");
        long received = access.id(existing, "received");
        if (status.equals("PREPARING") && total > received) status = "WAITING";
        db.update("""
            UPDATE orders SET recipient=?,phone=?,email=?,pickup_code=?,pickup_name=?,pickup_address=?,
            total=?,status=?,revision=revision+1 WHERE id=?
            """, contact.get(0), contact.get(1), contact.get(2), contact.get(3), contact.get(4), contact.get(5), total, status, order);
        if (!status.equals(existing.get("status"))) {
            notifyOrder(order, "customer", input.revision() + 1);
            notifyOrder(order, "merchant", input.revision() + 1);
        }
        if (status.equals("WAITING")) queueMail(store, order, contact.get(2), total, received);
    }

    @PutMapping("/{order}/status")
    @Transactional
    void next(@PathVariable long store, @PathVariable long order, @RequestBody Status input, HttpServletRequest request) {
        access.requireManager(request, store);
        catalog.lockStore(store);
        var existing = lockedOrder(store, order, input.revision());
        String current = (String) existing.get("status");
        String next = input.status();
        var selectable = Set.of("PLACED", "WAITING", "PREPARING", "SHIPPED", "COMPLETED");
        if (next == null || !(selectable.contains(current) && (selectable.contains(next)
            || (next.equals("CANCELLED") && Set.of("PLACED", "WAITING").contains(current))))) {
            throw conflict("此訂單無法切換為選取的狀態");
        }
        if (current.equals(next)) return;
        if (next.equals("CANCELLED") && access.id(existing, "received") != 0) throw conflict("已有收款，需先處理退款");
        long received = access.id(existing, "received");
        long total = access.id(existing, "total");
        if (next.equals("PREPARING")) received = Math.max(total, received);
        if (!next.equals("WAITING")) {
            db.update("UPDATE notices SET state='obsolete' WHERE order_id=? AND state IN ('pending','retry')", order);
        }
        if (next.equals("CANCELLED")) release(order);
        db.update("UPDATE orders SET status=?,received=?,revision=revision+1 WHERE id=?", next, received, order);
        notifyOrder(order, "customer", input.revision() + 1);
        notifyOrder(order, "merchant", input.revision() + 1);
        if (next.equals("WAITING") && total > received) queueMail(store, order, (String) existing.get("email"), total, received);
    }

    @PostMapping("/{order}/cancel")
    @Transactional
    void cancel(@PathVariable long store, @PathVariable long order, @RequestBody Status input, HttpServletRequest request) {
        long account = access.require(request);
        catalog.lockStore(store);
        var existing = lockedOrder(store, order, input.revision());
        if (access.id(existing, "account_id") != account) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "找不到訂單");
        }
        if (!Set.of("PLACED", "WAITING").contains(existing.get("status")) || access.id(existing, "received") != 0) {
            throw conflict("已有收款或訂單已結案");
        }
        release(order);
        db.update("UPDATE orders SET status='CANCELLED',revision=revision+1 WHERE id=?", order);
        notifyOrder(order, "merchant", input.revision() + 1);
    }

    private Map<String,Object> lockedOrder(long store, long order, Integer revision) {
        var existing = access.row("SELECT * FROM orders WHERE store_id=? AND id=? FOR UPDATE", store, order);
        if (revision == null || access.id(existing, "revision") != revision) throw conflict("訂單已更新，請重新整理");
        return existing;
    }

    private List<Map<String,Object>> items(long order) {
        return db.queryForList("""
            SELECT i.variant_id,i.product_name,i.variant_name,i.quantity,i.unit_price,p.id AS product_id,
                   COALESCE(m.photo,p.photo) AS product_photo,
                   COALESCE(m.description,p.description) AS product_description
            FROM order_items i JOIN variants v ON v.id=i.variant_id JOIN products p ON p.id=v.product_id
            LEFT JOIN order_item_media m ON m.order_id=i.order_id AND m.variant_id=i.variant_id
            WHERE i.order_id=? ORDER BY i.variant_id
            """, order);
    }

    private List<String> contact(Order order) {
        String email = required(order.email(), 254, "Email");
        String phone = required(order.phone(), 32, "電話");
        if (!email.matches("[^\\s@,;<>]+@[^\\s@,;<>]+\\.[^\\s@,;<>]+")) throw bad("Email 格式錯誤");
        if (!phone.matches("[0-9+() -]{8,32}")) throw bad("電話格式錯誤");
        return List.of(required(order.recipient(), 100, "收件人"), phone, email,
            required(order.pickupCode(), 32, "7-ELEVEN 門市代碼"), required(order.pickupName(), 100, "門市名稱"),
            required(order.pickupAddress(), 250, "門市地址"));
    }

    private long replaceItems(long store, long order, List<Item> inputs, boolean manage) {
        if (inputs == null || inputs.isEmpty() || inputs.size() > 50) throw bad("請提供 1 至 50 筆商品");
        var old = new HashMap<Long, Map<String,Object>>();
        for (var item : items(order)) old.put(access.id(item, "variant_id"), item);
        db.update("DELETE FROM order_items WHERE order_id=?", order);
        var seen = new HashSet<Long>();
        long total = 0;
        for (Item item : inputs) {
            if (item.variantId() == null || !seen.add(item.variantId())) throw bad("商品款式重複或無效");
            var previous = old.remove(item.variantId());
            var variant = access.row("""
                SELECT v.*,p.name AS product_name,p.active AS product_active,p.photo,p.description FROM variants v
                JOIN products p ON p.id=v.product_id WHERE v.id=? AND p.store_id=? FOR UPDATE
                """, item.variantId(), store);
            int quantity = within(item.quantity(), 1, 99, "數量");
            int was = previous == null ? 0 : ((Number) previous.get("quantity")).intValue();
            if (quantity > was && !(access.flag(variant, "active") && access.flag(variant, "product_active"))) {
                throw conflict("商品款式已下架");
            }
            int price = manage ? within(item.unitPrice(), 1, 1000000, "單價") : ((Number) variant.get("price")).intValue();
            if (quantity != was) changeStock(item.variantId(), was - quantity);
            db.update("INSERT INTO order_items VALUES (?,?,?,?,?,?)", order, item.variantId(),
                previous == null ? variant.get("product_name") : previous.get("product_name"),
                previous == null ? variant.get("name") : previous.get("variant_name"), quantity, price);
            db.update("INSERT INTO order_item_media(order_id,variant_id,photo,description) VALUES (?,?,?,?)",
                order, item.variantId(),
                previous == null ? variant.get("photo") : previous.get("product_photo"),
                previous == null ? variant.get("description") : previous.get("product_description"));
            total += (long) quantity * price;
        }
        for (var item : old.values()) changeStock(access.id(item, "variant_id"), ((Number) item.get("quantity")).intValue());
        return total;
    }

    private void release(long order) {
        for (var item : items(order)) changeStock(access.id(item, "variant_id"), ((Number) item.get("quantity")).intValue());
        db.update("UPDATE notices SET state='obsolete' WHERE order_id=? AND state IN ('pending','retry')", order);
    }

    private void changeStock(long variant, int delta) {
        if (db.update("UPDATE variants SET stock=stock+? WHERE id=? AND stock+?>=0", delta, variant, delta) != 1) {
            throw conflict("庫存不足，請調整購買數量");
        }
        db.update("UPDATE products p JOIN variants v ON v.product_id=p.id SET p.revision=p.revision+1 WHERE v.id=?", variant);
    }

    private void queueMail(long store, long order, String email, long total, long received) {
        var details = access.row("SELECT name,bank FROM stores WHERE id=?", store);
        String body = "%s 已接單，請確認訂單 #%d 的轉帳資訊\n訂單總額 NT$%d\n已收 NT$%d\n待轉帳 NT$%d\n\n%s\n\n請回到商店的「我的訂單」查看最新狀態。"
            .formatted(details.get("name"), order, total, received, Math.max(0, total - received), details.get("bank"));
        db.update("UPDATE notices SET state='obsolete' WHERE order_id=? AND state IN ('pending','retry')", order);
        db.update("INSERT INTO notices(order_id,email,body) VALUES (?,?,?)", order, email, body);
    }
}
