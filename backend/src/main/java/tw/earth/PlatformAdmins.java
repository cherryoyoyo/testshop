package tw.earth;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/platform/admins")
class PlatformAdmins {
    private final Access access;

    PlatformAdmins(Access access) {
        this.access = access;
    }

    record Grant(String lineSub) {}

    @GetMapping
    Object list(HttpServletRequest request) {
        requireOwner(request);
        return access.db.queryForList("""
            SELECT g.line_sub, a.name FROM platform_line_grants g
            LEFT JOIN accounts a ON BINARY a.line_sub=BINARY g.line_sub ORDER BY g.line_sub
            """);
    }

    @PostMapping
    void grant(@RequestBody Grant input, HttpServletRequest request) {
        requireOwner(request);
        String lineSub = lineId(input.lineSub());
        if (access.platformLineMatches(lineSub)) throw Access.bad("這個 LINE 帳號已是平台主帳號");
        access.db.update("INSERT IGNORE INTO platform_line_grants(line_sub) VALUES (?)", lineSub);
    }

    @DeleteMapping("/{lineSub}")
    void revoke(@PathVariable String lineSub, HttpServletRequest request) {
        requireOwner(request);
        access.db.update("DELETE FROM platform_line_grants WHERE line_sub=?", lineId(lineSub));
    }

    private void requireOwner(HttpServletRequest request) {
        if (!access.platformOwner(access.require(request))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "只有平台主帳號能調整平台管理員");
        }
    }

    private String lineId(String value) {
        String lineSub = Access.required(value, 33, "LINE 使用者 ID");
        if (!lineSub.matches("U[0-9a-fA-F]{32}")) throw Access.bad("請填 U 開頭的 33 字元 LINE 使用者 ID");
        return lineSub;
    }
}
