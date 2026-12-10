package tw.earth;

import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Component
class Access {
    final JdbcTemplate db;
    final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder();
    final boolean demo;
    private final String platformLine;

    Access(JdbcTemplate db, @Value("${DEMO_MODE:false}") boolean demo,
        @Value("${PLATFORM_LINE_SUB:}") String platformLine) {
        this.db = db;
        this.demo = demo;
        this.platformLine = platformLine.strip();
    }

    Map<String,Object> row(String sql, Object... args) {
        return db.queryForList(sql, args).stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "找不到資料"));
    }

    long id(Map<String,Object> row, String key) {
        return ((Number) row.get(key)).longValue();
    }

    boolean flag(Map<String,Object> row, String key) {
        Object value = row.get(key);
        return value instanceof Boolean b ? b : ((Number) value).intValue() != 0;
    }

    Long account(HttpServletRequest request) {
        var session = request.getSession(false);
        return session == null ? null : (Long) session.getAttribute("account");
    }

    long require(HttpServletRequest request) {
        Long account = account(request);
        if (account == null) throw new ResponseStatusException(UNAUTHORIZED, "請先登入");
        return account;
    }

    boolean platform(Long account) {
        return account != null && platformUser(row("SELECT line_sub,platform FROM accounts WHERE id=?", account));
    }

    private boolean platformUser(Map<String,Object> account) {
        Object lineSub = account.get("line_sub");
        if (lineSub == null) return flag(account, "platform");
        return platformLineMatches(lineSub.toString()) || Boolean.TRUE.equals(db.queryForObject(
            "SELECT EXISTS(SELECT 1 FROM platform_line_grants WHERE BINARY line_sub=BINARY ?)", Boolean.class, lineSub));
    }

    boolean platformOwner(long account) {
        return platformLineMatches(Objects.toString(row("SELECT line_sub FROM accounts WHERE id=?", account).get("line_sub"), ""));
    }

    boolean platformLineMatches(String lineSub) {
        return !platformLine.isBlank() && platformLine.equals(lineSub);
    }

    boolean manager(Long account, long store) {
        return account != null && (platform(account) || Boolean.TRUE.equals(db.queryForObject(
            "SELECT EXISTS(SELECT 1 FROM memberships WHERE account_id=? AND store_id=?)",
            Boolean.class, account, store)));
    }

    void requireManager(HttpServletRequest request, long store) {
        if (!manager(require(request), store)) throw new ResponseStatusException(FORBIDDEN, "沒有這間店的管理權限");
    }

    void requirePlatform(HttpServletRequest request) {
        if (!platform(require(request))) throw new ResponseStatusException(FORBIDDEN, "需要平台管理權限");
    }

    Map<String,Object> me(HttpServletRequest request) {
        Long account = account(request);
        if (account == null) return Map.of("role", "guest");
        var user = row("SELECT id, name, platform, line_sub FROM accounts WHERE id=?", account);
        var stores = db.queryForList("SELECT store_id FROM memberships WHERE account_id=? ORDER BY store_id", account);
        return Map.of("id", account, "name", user.get("name"), "role",
            platformUser(user) ? "platform" : stores.isEmpty() ? "customer" : "merchant",
            "platformOwner", platformLineMatches(Objects.toString(user.get("line_sub"), "")),
            "stores", stores.stream().map(s -> id(s, "store_id")).toList());
    }

    Object signIn(HttpServletRequest request, long account) {
        var session = request.getSession(true);
        request.changeSessionId();
        session.setAttribute("account", account);
        return me(request);
    }

    static ResponseStatusException bad(String message) {
        return new ResponseStatusException(BAD_REQUEST, message);
    }

    static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(CONFLICT, message);
    }

    static String required(String input, int max, String label) {
        if (input == null || input.isBlank() || input.strip().length() > max) {
            throw bad(label + "須填寫，最多 " + max + " 字");
        }
        return input.strip();
    }

    static int within(Integer value, int min, int max, String label) {
        if (value == null || value < min || value > max) throw bad(label + "超出允許範圍");
        return value;
    }
}
