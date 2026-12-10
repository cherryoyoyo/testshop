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
        String sub = Access.required(recipient.lineSub(), 33, "LINE 使用者 ID");
        if (!sub.matches("U[0-9a-fA-F]{32}")) throw Access.bad("請填 U 開頭的 LINE 使用者 ID");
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
        if (!invite.get("line_sub").equals(user.get("line_sub"))) {
            throw new ResponseStatusException(FORBIDDEN, "請使用受邀的 LINE 帳號登入");
        }
        if (!access.platform(access.id(invite, "inviter_id"))) {
            throw new ResponseStatusException(FORBIDDEN, "邀請人已無平台權限，請聯絡平台方");
        }
        long store = access.id(invite, "store_id");
        var shop = access.row("SELECT slug FROM stores WHERE id=? FOR UPDATE", store);
        if (!access.platform(account)) {
            access.db.update("INSERT IGNORE INTO memberships(store_id,account_id) VALUES (?,?)", store, account);
        }
        access.db.update("UPDATE store_manager_invites SET accepted_at=CURRENT_TIMESTAMP WHERE token=?", token);
        return Map.of("slug", shop.get("slug"), "user", access.me(request));
    }
}
