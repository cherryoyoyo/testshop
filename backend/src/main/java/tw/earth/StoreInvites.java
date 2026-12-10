package tw.earth;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.FORBIDDEN;

@RestController
@RequestMapping("/api")
class StoreInvites {
    private final Access access;

    StoreInvites(Access access) {
        this.access = access;
    }

    record Recipient(String lineSub) {}
    record Invite(String token) {}

    @PostMapping("/stores/{store}/manager-invites")
    @Transactional
    Map<String, String> create(@PathVariable long store, @RequestBody Recipient recipient,
                               HttpServletRequest request) {
        access.requirePlatform(request);
        // An empty recipient is a shared link that requires platform approval.
        String sub = recipient.lineSub() == null ? "" : recipient.lineSub().strip();
        if (!sub.isEmpty() && !sub.matches("U[0-9a-fA-F]{32}")) throw Access.bad("請填 U 開頭的 LINE 使用者 ID");
        access.row("SELECT id FROM stores WHERE id=?", store);
        String token = UUID.randomUUID().toString();
        access.db.update("""
            INSERT INTO store_manager_invites(token, store_id, line_sub, inviter_id, expires_at)
            VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP + INTERVAL 7 DAY)
            """, token, store, sub, access.require(request));
        return Map.of("token", token);
    }

    @PostMapping("/store-manager-invites/accept")
    @Transactional
    Map<String, Object> accept(@RequestBody Invite input, HttpServletRequest request) {
        long account = access.require(request);
        String token = Access.required(input.token(), 36, "邀請連結");
        var invite = access.db.queryForList("""
            SELECT store_id, inviter_id, line_sub FROM store_manager_invites
            WHERE token=? AND expires_at > CURRENT_TIMESTAMP AND accepted_at IS NULL FOR UPDATE
            """, token).stream().findFirst().orElseThrow(() -> Access.bad("邀請已失效或已使用，請聯絡平台方"));
        var user = access.row("SELECT line_sub FROM accounts WHERE id=?", account);
        String recipient = (String) invite.get("line_sub");
        if (user.get("line_sub") == null || (!recipient.isEmpty() && !recipient.equals(user.get("line_sub")))) {
            throw new ResponseStatusException(FORBIDDEN, "請使用受邀的 LINE 帳號登入");
        }
        if (!access.platform(access.id(invite, "inviter_id"))) {
            throw new ResponseStatusException(FORBIDDEN, "邀請人已無平台權限，請聯絡平台方");
        }
        long store = access.id(invite, "store_id");
        var shop = access.row("SELECT slug FROM stores WHERE id=? FOR UPDATE", store);
        boolean pending = recipient.isEmpty() && !access.manager(account, store);
        if (pending) {
            access.db.update("""
                INSERT IGNORE INTO store_manager_invite_requests(token, account_id) VALUES (?,?)
                """, token, account);
        } else if (!recipient.isEmpty()) {
            grant(token, store, account);
        }
        return Map.of("slug", shop.get("slug"), "user", access.me(request), "pending", pending);
    }

    @GetMapping("/stores/{store}/manager-invites/requests")
    Object pending(@PathVariable long store, HttpServletRequest request) {
        access.requirePlatform(request);
        return access.db.queryForList("""
            SELECT r.id, a.name FROM store_manager_invite_requests r
            JOIN store_manager_invites i ON i.token=r.token
            JOIN accounts a ON a.id=r.account_id
            WHERE i.store_id=? AND i.accepted_at IS NULL AND i.expires_at > CURRENT_TIMESTAMP
              AND NOT EXISTS (SELECT 1 FROM memberships m WHERE m.store_id=i.store_id AND m.account_id=a.id)
            ORDER BY r.id
            """, store);
    }

    @PostMapping("/stores/{store}/manager-invites/requests/{application}/approve")
    @Transactional
    void approve(@PathVariable long store, @PathVariable long application, HttpServletRequest request) {
        access.requirePlatform(request);
        var claim = access.db.queryForList("""
            SELECT i.token, r.account_id FROM store_manager_invite_requests r
            JOIN store_manager_invites i ON r.token=i.token
            WHERE r.id=? AND i.store_id=? AND i.expires_at>CURRENT_TIMESTAMP AND i.accepted_at IS NULL
            FOR UPDATE
            """, application, store).stream().findFirst()
            .orElseThrow(() -> Access.bad("此邀請已到期或已核准，請重新整理"));
        access.row("SELECT id FROM stores WHERE id=? FOR UPDATE", store);
        grant((String) claim.get("token"), store, access.id(claim, "account_id"));
    }

    private void grant(String token, long store, long account) {
        if (!access.platform(account)) {
            access.db.update("INSERT IGNORE INTO memberships(store_id,account_id) VALUES (?,?)", store, account);
        }
        access.db.update("UPDATE store_manager_invites SET accepted_at=CURRENT_TIMESTAMP WHERE token=?", token);
    }
}
