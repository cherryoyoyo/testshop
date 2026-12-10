package tw.earth;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.util.UriComponentsBuilder;
import static tw.earth.Access.*;

@RestController
@RequestMapping("/api")
class Integrations {
    static final Set<String> DEMO_PHOTOS = Set.of("bouquet.jpg", "field.jpg", "vase.jpg", "jewelry.jpg", "banner.jpg",
        "ceramic-cups.jpg", "ceramic-plate.jpg", "ceramic-vase.jpg");
    private final Access access;
    private final ObjectMapper json;
    private final Path photos;
    private final String channel, liff, publicUrl, channelSecret, mapMerchant, mapSubtype;
    private final boolean mapTest;
    private final String pcscParent, pcscShop, pcscPassword;
    private static final String PCSC_MAP = "https://emap.pcsc.com.tw/ecmap/default.aspx";

    Integrations(Access access, ObjectMapper json, @Value("${PHOTO_DIR:./uploads}") String photoDir,
        @Value("${LINE_CHANNEL_ID:}") String channel, @Value("${LINE_LIFF_ID:}") String liff,
        @Value("${PUBLIC_URL:}") String publicUrl, @Value("${LINE_CHANNEL_SECRET:}") String channelSecret,
        @Value("${ECPAY_MERCHANT_ID:}") String mapMerchant, @Value("${ECPAY_SUBTYPE:UNIMARTC2C}") String mapSubtype,
        @Value("${ECPAY_STAGE:true}") boolean mapTest,
        @Value("${PCSC_ESHOP_PARENT:}") String pcscParent, @Value("${PCSC_ESHOP_ID:}") String pcscShop,
        @Value("${PCSC_ESHOP_PASSWORD:}") String pcscPassword) {
        this.access = access;
        this.json = json;
        this.photos = Path.of(photoDir).toAbsolutePath().normalize();
        this.channel = channel;
        this.channelSecret = channelSecret.strip();
        this.liff = liff;
        this.publicUrl = publicUrl.replaceAll("/+$", "");
        this.mapMerchant = mapMerchant;
        this.mapSubtype = mapSubtype;
        this.mapTest = mapTest;
        this.pcscParent = pcscParent;
        this.pcscShop = pcscShop;
        this.pcscPassword = pcscPassword;
    }

    record Login(String username, String password, String idToken) {}

    @GetMapping("/config")
    Map<String,Object> config() {
        return Map.of("demo", access.demo, "liffId", channel.isBlank() ? "" : liff,
            "storeMap", pcscConfigured(), "lineConsent", lineConsentEnabled(), "inviteBaseUrl", publicUrl.startsWith("https://") ? publicUrl : "",
            "ecpayMap", !mapMerchant.isBlank() && publicUrl.startsWith("https://"));
    }

    @GetMapping("/auth/me")
    Object me(HttpServletRequest request) {
        return access.me(request);
    }

    @PostMapping("/auth/login")
    Object login(@RequestBody Login input, HttpServletRequest request) {
        String user = required(input.username(), 100, "帳號");
        String password = required(input.password(), 100, "密碼");
        var matches = access.db.queryForList("SELECT id,password_hash FROM accounts WHERE username=?", user);
        if (matches.isEmpty() || matches.getFirst().get("password_hash") == null
            || !access.passwords.matches(password, (String) matches.getFirst().get("password_hash"))) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.UNAUTHORIZED, "帳號或密碼錯誤");
        }
        return access.signIn(request, access.id(matches.getFirst(), "id"));
    }

    @PostMapping("/auth/line")
    Object line(@RequestBody Login input, HttpServletRequest request) {
        if (channel.isBlank() || liff.isBlank()) throw bad("尚未設定 LINE LIFF");
        return verifyLineSignIn(input.idToken(), null, request);
    }

    private boolean lineConsentEnabled() {
        if (channel.isBlank() || channelSecret.isBlank() || !publicUrl.startsWith("https://")) return false;
        try {
            URI url = URI.create(publicUrl);
            return url.getHost() != null && url.getUserInfo() == null && url.getQuery() == null
                && url.getFragment() == null && url.getPath().isEmpty();
        } catch (IllegalArgumentException error) {
            return false;
        }
    }

    private String lineCallbackUrl() {
        return publicUrl + "/api/auth/line-consent/callback";
    }

    private record LineConsentAttempt(String state, String nonce, Instant expires) {}

    @PostMapping("/auth/line-consent")
    Map<String,String> startLineConsent(HttpServletRequest request) {
        if (!lineConsentEnabled()) throw bad("請設定 LINE_CHANNEL_SECRET 與 HTTPS PUBLIC_URL");
        var attempt = new LineConsentAttempt(UUID.randomUUID().toString(), UUID.randomUUID().toString(),
            Instant.now().plusSeconds(600));
        request.getSession().setAttribute("lineConsentAttempt", attempt);
        String url = UriComponentsBuilder.fromUriString("https://access.line.me/oauth2/v2.1/authorize")
            .queryParam("response_type", "code")
            .queryParam("client_id", channel)
            .queryParam("redirect_uri", "{callback}")
            .queryParam("scope", "{scope}")
            .queryParam("state", attempt.state())
            .queryParam("nonce", attempt.nonce())
            .queryParam("prompt", "consent")
            .encode().buildAndExpand(lineCallbackUrl(), "openid profile").toUriString();
        return Map.of("url", url);
    }

    @GetMapping("/auth/line-consent/callback")
    ResponseEntity<Void> finishLineConsent(@RequestParam(required=false) String code,
        @RequestParam(required=false) String state, @RequestParam(required=false) String error,
        HttpServletRequest request) {
        if (!lineConsentEnabled()) throw bad("尚未設定 LINE 授權登入");
        var session = request.getSession(false);
        LineConsentAttempt attempt;
        if (session == null) return lineConsentResult("expired");
        synchronized (session) {
            if (!(session.getAttribute("lineConsentAttempt") instanceof LineConsentAttempt saved)
                || !saved.state().equals(state) || !saved.expires().isAfter(Instant.now())) {
                return lineConsentResult("expired");
            }
            attempt = saved;
            session.removeAttribute("lineConsentAttempt");
        }
        if (error != null || code == null || code.isBlank()) return lineConsentResult("cancelled");

        var form = new LinkedMultiValueMap<String,String>();
        form.add("grant_type", "authorization_code");
        form.add("code", code);
        form.add("redirect_uri", lineCallbackUrl());
        form.add("client_id", channel);
        form.add("client_secret", channelSecret);
        try {
            var tokens = RestClient.create().post().uri("https://api.line.me/oauth2/v2.1/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form).retrieve().body(Map.class);
            if (tokens == null || !(tokens.get("id_token") instanceof String idToken)) return lineConsentResult("failed");
            verifyLineSignIn(idToken, attempt.nonce(), request);
            return lineConsentResult("ok");
        } catch (RestClientException | org.springframework.web.server.ResponseStatusException failure) {
            return lineConsentResult("failed");
        }
    }

    private ResponseEntity<Void> lineConsentResult(String status) {
        return ResponseEntity.status(HttpStatus.SEE_OTHER).location(URI.create(publicUrl + "/?lineConsent=" + status))
            .cacheControl(CacheControl.noStore()).header("Referrer-Policy", "no-referrer").build();
    }

    private Object verifyLineSignIn(String idToken, String nonce, HttpServletRequest request) {
        var form = new LinkedMultiValueMap<String,String>();
        form.add("client_id", channel);
        form.add("id_token", required(idToken, 10000, "LINE ID token"));
        if (nonce != null) form.add("nonce", nonce);
        Map<?,?> claims;
        try {
            claims = RestClient.create().post().uri("https://api.line.me/oauth2/v2.1/verify")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form).retrieve().body(Map.class);
        } catch (RestClientResponseException error) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.UNAUTHORIZED, "LINE 登入驗證失敗");
        } catch (RestClientException error) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_GATEWAY, "目前無法連線至 LINE");
        }
        if (claims == null || !channel.equals(claims.get("aud")) || !"https://access.line.me".equals(claims.get("iss"))
            || (nonce != null && !nonce.equals(claims.get("nonce")))
            || !(claims.get("sub") instanceof String sub) || !sub.matches("U[0-9a-fA-F]{32}")) {
            throw bad("LINE 帳號識別資料無效");
        }
        String name = claims.get("name") instanceof String value && !value.isBlank() && value.length() <= 100 ? value : "LINE 會員";
        access.db.update("INSERT INTO accounts(line_sub,name) VALUES (?,?) ON DUPLICATE KEY UPDATE name=?",
            sub, name, name);
        var account = access.row("SELECT id FROM accounts WHERE line_sub=?", sub);
        return access.signIn(request, access.id(account, "id"));
    }

    @GetMapping("/auth/line-id")
    Map<String,String> lineId(HttpServletRequest request) {
        var row = access.row("SELECT line_sub FROM accounts WHERE id=?", access.require(request));
        return Map.of("lineId", Objects.toString(row.get("line_sub"), ""));
    }

    @PostMapping("/auth/logout")
    void logout(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session != null) session.invalidate();
    }

    @PostMapping("/stores/{store}/photos")
    Object upload(@PathVariable long store, @RequestParam MultipartFile file, HttpServletRequest request) throws java.io.IOException {
        access.requireManager(request, store);
        byte[] bytes = file.getBytes();
        String extension = imageExtension(bytes);
        Files.createDirectories(photos);
        String filename = UUID.randomUUID() + "." + extension;
        Files.write(photos.resolve(filename), bytes, StandardOpenOption.CREATE_NEW);
        return Map.of("photo", "/api/photos/" + filename);
    }

    private String imageExtension(byte[] b) {
        if (b.length >= 8 && (b[0] & 255) == 255 && (b[1] & 255) == 216 && (b[2] & 255) == 255) return "jpg";
        if (b.length >= 8 && (b[0] & 255) == 137 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "png";
        if (b.length >= 16 && new String(b, 0, 4, java.nio.charset.StandardCharsets.US_ASCII).equals("RIFF")
            && new String(b, 8, 4, java.nio.charset.StandardCharsets.US_ASCII).equals("WEBP")) return "webp";
        throw bad("照片須為 JPG、PNG 或 WebP");
    }

    @GetMapping("/photos/{filename}")
    ResponseEntity<org.springframework.core.io.Resource> photo(@PathVariable String filename) {
        if (DEMO_PHOTOS.contains(filename)) {
            return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG)
                .cacheControl(CacheControl.noStore().cachePrivate())
                .body(new org.springframework.core.io.ClassPathResource("demo-photos/" + filename));
        }
        if (!filename.matches("[a-f0-9-]{36}\\.(jpg|png|webp)")) return ResponseEntity.notFound().build();
        var file = photos.resolve(filename);
        if (!Files.isRegularFile(file)) return ResponseEntity.notFound().build();
        String format = filename.substring(filename.lastIndexOf('.') + 1);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("image/" + (format.equals("jpg") ? "jpeg" : format)))
            .cacheControl(CacheControl.noStore().cachePrivate())
            .body(new org.springframework.core.io.FileSystemResource(file));
    }

    record MapDevice(boolean mobile, String provider, String origin) {}

    @PostMapping("/store-map")
    Object startMap(@RequestBody(required=false) MapDevice device, HttpServletRequest request) {
        access.require(request);
        String state = UUID.randomUUID().toString().replace("-", "").substring(0, 20);
        if (device == null || !"ecpay".equals(device.provider())) {
            boolean configured = pcscConfigured();
            String origin = device == null ? null : device.origin();
            if (!configured && !(access.demo && localOrigin(origin))) throw bad("尚未設定統一超商商家選店回傳");
            return Map.of("url", PCSC_MAP, "state", state,
                "fields", Map.of("eshopparid", configured ? pcscParent : "899",
                    "eshopid", configured ? pcscShop : "899", "eshoppwd", configured ? pcscPassword : "a00013",
                    "tempvar", state, "sid", "1", "storecategory", "3", "showtype", "1",
                    "url", (configured ? publicUrl : origin) + "/api/store-map/callback"));
        }
        if (mapMerchant.isBlank() || !publicUrl.startsWith("https://")) throw bad("尚未設定 7-ELEVEN 電子地圖");
        return Map.of("url", mapTest ? "https://logistics-stage.ecpay.com.tw/Express/map" : "https://logistics.ecpay.com.tw/Express/map", "state", state,
            "fields", Map.of("MerchantID", mapMerchant, "MerchantTradeNo", "M" + UUID.randomUUID().toString().replace("-", "").substring(0, 19),
                "LogisticsType", "CVS", "LogisticsSubType", mapSubtype, "IsCollection", "N",
                "ServerReplyURL", publicUrl + "/api/store-map/callback",
                "Device", device != null && device.mobile() ? "1" : "0", "ExtraData", state));
    }

    private boolean pcscConfigured() {
        return publicUrl.startsWith("https://") && !pcscParent.isBlank() && !pcscShop.isBlank() && !pcscPassword.isBlank();
    }

    private boolean localOrigin(String origin) {
        return origin != null && origin.matches("http://(?:localhost|127[.]0[.]0[.]1)(?::[0-9]{1,5})?");
    }

    @PostMapping(value="/store-map/callback", produces="text/html;charset=UTF-8")
    ResponseEntity<String> mapCallback(@RequestParam Map<String,String> body, HttpServletRequest request)
        throws java.io.IOException {
        boolean local = access.demo && localOrigin("http://" + request.getHeader("Host"));
        if (!local && !publicUrl.startsWith("https://")) throw bad("未設定公開網址");
        var result = Map.of("type", "earth-pickup",
            "state", body.getOrDefault("TempVar", body.getOrDefault("tempvar", body.getOrDefault("ExtraData", ""))),
            "code", required(body.getOrDefault("storeid", body.get("CVSStoreID")), 32, "門市代碼"),
            "name", required(body.getOrDefault("storename", body.get("CVSStoreName")), 100, "門市名稱"),
            "address", required(body.getOrDefault("storeaddress", body.get("CVSAddress")), 250, "門市地址"));
        String payload = json.writeValueAsString(result).replace("<", "\\u003c");
        String html = """
            <!doctype html><html lang="zh-Hant"><meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <title>門市選擇</title><p id="result">正在回到購物車…</p>
            <script>
            const pickup = %s;
            const key = 'simpleshop-store-map';
            const raw = sessionStorage.getItem(key);
            const draft = raw && JSON.parse(raw);
            if (draft && draft.state === pickup.state && /^(?:(?:\\/app|\\/)#\\/s|\\/shops)\\/[a-z0-9-]+\\/cart$/.test(draft.returnTo)) {
                draft.selected = pickup;
                sessionStorage.setItem(key, JSON.stringify(draft));
                location.replace(draft.returnTo);
            } else {
                document.getElementById('result').textContent = '無法確認選店工作階段，請回到商城重新選擇門市。';
            }
            </script></html>
            """.formatted(payload);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(html);
    }
}
