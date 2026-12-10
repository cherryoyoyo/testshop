package tw.earth;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
class Seed implements ApplicationRunner {
    private final JdbcTemplate db;
    private final Access access;
    private final String admin;
    private final String password;

    Seed(JdbcTemplate db, Access access, @Value("${ADMIN_USERNAME:}") String admin,
        @Value("${ADMIN_PASSWORD:}") String password) {
        this.db = db;
        this.access = access;
        this.admin = admin;
        this.password = password;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!admin.isBlank() && password.length() >= 12) account(admin, "平台管理員", password, true);
        for (String filename : Integrations.DEMO_PHOTOS) {
            db.update("UPDATE products SET photo=? WHERE photo=?",
                "/api/photos/" + filename, "/images/" + filename);
        }
        if (!access.demo) return;
        account("customer", "林小禾", "Customer123!", false);
        long merchant = account("merchant", "花室店長", "Merchant123!", false);
        account("platform", "平台管理員", "Platform123!", true);
        long flower = store("flower", "hanna花藝", "把季節裡的花草，帶進日常。");
        long ceramics = store("jewelry", "黑皮陶藝", "手作器物，收藏每天使用的心意。");
        db.update("UPDATE stores SET name=? WHERE id=? AND name=?", "hanna花藝", flower, "山間花室");
        db.update("""
            UPDATE stores SET name=?,description=CASE WHEN description=? THEN ? ELSE description END
            WHERE id=? AND name=?
            """, "黑皮陶藝", "用黃銅和珍珠記錄平凡的日子。", "手作器物，收藏每天使用的心意。",
            ceramics, "日常金工");
        if (db.queryForObject("SELECT COUNT(*) FROM accounts WHERE username='ceramics'", Integer.class) == 0) {
            long ceramicMerchant = account("ceramics", "黑皮陶藝店長", "Ceramics123!", false);
            db.update("INSERT INTO memberships(store_id,account_id) VALUES (?,?)", ceramics, ceramicMerchant);
            product(ceramics, "霧砂陶杯", "霧砂釉搭配裸陶杯底，每件手作紋理略有不同。", "ceramic-cups", 680, "霧白", "陶褐");
            product(ceramics, "海霧淺陶盤", "低盤沿與流動釉色，盛放日常餐點或小物。", "ceramic-plate", 880, "海霧藍", "墨灰");
            product(ceramics, "留白細口花器", "細口陶器適合少量枝葉，也可單件擺設。", "ceramic-vase", 1080, "霧白", "深灰");
        }
        seedCeramicQuotaDemo(ceramics);
        if (db.queryForObject("SELECT COUNT(*) FROM products WHERE store_id=?", Integer.class, flower) == 0) {
            db.update("INSERT IGNORE INTO memberships VALUES (?,?)", flower, merchant);
            product(flower, "霧白乾燥花束", "以米白花材和自然枝葉搭配，適合送禮或擺放在玄關。", "bouquet", 680, "米白", "杏粉");
            product(flower, "原野花草束", "保留野花自然舒展的線條，每束皆手工綁製。", "field", 420, "原野", "深綠");
            product(flower, "日光小花器", "霧面陶土花器，為桌上留一點季節的顏色。", "vase", 520, "砂白", "暖棕");
        }
        if (db.queryForObject("SELECT COUNT(*) FROM accounts WHERE username='newshop'", Integer.class) == 0) {
            long owner = account("newshop", "新店家", "Newshop123!", false);
            long blank = store("new-shop", "新店家模板", "設定店名和 Logo，開始上架你的商品。");
            db.update("INSERT IGNORE INTO memberships(store_id,account_id) VALUES (?,?)", blank, owner);
        }
    }

    private void seedCeramicQuotaDemo(long store) {
        db.queryForObject("SELECT id FROM stores WHERE id=? FOR UPDATE", Long.class, store);
        if (db.update("INSERT IGNORE INTO demo_seed_runs(seed_key) VALUES ('ceramics-quota-demo-19')") == 0) return;
        int active = db.queryForObject("SELECT COUNT(*) FROM products WHERE store_id=? AND active=TRUE", Integer.class, store);
        var existingNames = new java.util.HashSet<>(db.queryForList("SELECT name FROM products WHERE store_id=?", String.class, store));
        String[] types = {"陶杯", "陶盤", "花器"};
        String[] images = {"ceramic-cups", "ceramic-plate", "ceramic-vase"};
        for (int number = 1; active < 19; number++) {
            int type = (number - 1) % types.length;
            String name = "陶藝測試品 %02d｜%s".formatted(number, types[type]);
            if (!existingNames.add(name)) continue;
            product(store, name, "上架數量測試用的範例陶藝商品。", images[type],
                450 + 50 * type, "霧白", "陶褐");
            active++;
        }
    }

    private long account(String username, String name, String password, boolean platform) {
        if (db.queryForObject("SELECT COUNT(*) FROM accounts WHERE username=?", Integer.class, username) == 0) {
            db.update("INSERT INTO accounts(username,name,password_hash,platform) VALUES (?,?,?,?)",
                username, name, access.passwords.encode(password), platform);
        }
        return access.id(access.row("SELECT id FROM accounts WHERE username=?", username), "id");
    }

    private long store(String slug, String name, String description) {
        db.update("INSERT IGNORE INTO stores(slug,name,description,bank) VALUES (?,?,?,?)", slug, name,
            description, "示範用轉帳資訊｜銀行代碼 000｜帳號 000-000-000000（請勿匯款）");
        return access.id(access.row("SELECT id FROM stores WHERE slug=?", slug), "id");
    }

    private void product(long store, String name, String description, String image, int price, String first, String second) {
        db.update("INSERT INTO products(store_id,name,description,photo) VALUES (?,?,?,?)",
            store, name, description, "/api/photos/" + image + ".jpg");
        long product = access.id(access.row("SELECT id FROM products WHERE store_id=? AND name=?", store, name), "id");
        db.update("INSERT INTO variants(product_id,name,price,stock) VALUES (?,?,?,?),(?,?,?,?)",
            product, first, price, 16, product, second, price + 100, 12);
    }
}
