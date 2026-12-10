package tw.earth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@Controller
class ShopPages {
    private static final Set<String> STORE_PAGES = Set.of("manage", "orders", "cart", "settings", "members", "products");
    private final Access access;
    private final Catalog catalog;
    private final Orders orders;
    private final Integrations integrations;
    private final PlatformAdmins platformAdmins;
    private final StoreInvites invites;

    ShopPages(Access access, Catalog catalog, Orders orders, Integrations integrations,
              PlatformAdmins platformAdmins, StoreInvites invites) {
        this.access = access;
        this.catalog = catalog;
        this.orders = orders;
        this.integrations = integrations;
        this.platformAdmins = platformAdmins;
        this.invites = invites;
    }

    @GetMapping({"/", "/login", "/app"})
    String landing(@RequestParam(name="shop", required=false) String requestedShop,
                   HttpServletRequest request, HttpServletResponse response, Model model) {
        var user = prepare(request, response, model);
        model.addAttribute("requestedShop", requestedShop);
        if ("guest".equals(user.get("role")) || request.getParameter("lineConsent") != null
            || request.getParameter("managerInvite") != null || request.getParameter("liff.state") != null
            || request.getParameter("code") != null) return "login";
        var stores = catalog.stores(request);
        model.addAttribute("stores", stores);
        if ("platform".equals(user.get("role"))) return "stores";
        if ("merchant".equals(user.get("role"))) {
            if (stores.isEmpty()) return "stores";
            return "redirect:/shops/" + stores.getFirst().get("slug") + "/manage";
        }
        if (requestedShop == null) {
            if (stores.isEmpty()) return "stores";
            return customerShopRedirect((String) stores.getFirst().get("slug"));
        }
        var store = findStore(stores, requestedShop);
        model.addAttribute("store", store);
        model.addAttribute("canManage", false);
        model.addAttribute("products", catalog.products(access.id(store, "id"), request));
        return "shop";
    }

    private static Map<String,Object> findStore(List<Map<String,Object>> stores, String slug) {
        return stores.stream().filter(item -> slug.equals(item.get("slug"))).findFirst()
            .orElseThrow(ShopPages::missing);
    }

    private static String customerShopRedirect(String slug) {
        return "redirect:/?shop=" + slug;
    }

    @GetMapping({"/shops/{slug}", "/shops/{slug}/{page}"})
    String shop(@PathVariable String slug, @PathVariable(required=false) String page,
                HttpServletRequest request, HttpServletResponse response, Model model) {
        var user = prepare(request, response, model);
        if ("guest".equals(user.get("role"))) {
            model.addAttribute("requestedShop", slug);
            return "login";
        }
        if (page != null && !STORE_PAGES.contains(page)) throw missing();
        var stores = catalog.stores(request);
        var store = findStore(stores, slug);
        if (page == null && "customer".equals(user.get("role"))) return customerShopRedirect(slug);
        long id = access.id(store, "id");
        boolean canManage = access.manager(access.require(request), id);
        model.addAttribute("stores", stores);
        model.addAttribute("store", store);
        model.addAttribute("canManage", canManage);
        if (page == null || "cart".equals(page)) {
            model.addAttribute("products", catalog.products(id, request));
            return page == null ? "shop" : "cart";
        }
        if ("orders".equals(page) || "manage".equals(page)) {
            boolean manage = "manage".equals(page);
            if (manage && !canManage) return customerShopRedirect(slug);
            model.addAttribute("manage", manage);
            model.addAttribute("orders", orders.list(id, manage, request));
            model.addAttribute("products", manage ? catalog.products(id, request) : List.of());
            return "manage";
        }
        access.requireManager(request, id);
        if ("settings".equals(page)) model.addAttribute("settings", catalog.settings(id, request));
        if ("members".equals(page)) {
            model.addAttribute("members", catalog.members(id, request));
            model.addAttribute("pending", "platform".equals(user.get("role")) ? invites.pending(id, request) : List.of());
        }
        if ("products".equals(page)) {
            model.addAttribute("product", Map.of("name", "", "description", "", "photo", "",
                "variants", List.of(Map.of("name", "", "price", 100, "stock", 0))));
            return "product-editor";
        }
        return page;
    }

    @GetMapping("/shops/{slug}/product/{productId}")
    String product(@PathVariable String slug, @PathVariable long productId, HttpServletRequest request,
                   HttpServletResponse response, Model model) {
        var user = prepare(request, response, model);
        if ("guest".equals(user.get("role"))) {
            model.addAttribute("requestedShop", slug);
            return "login";
        }
        var store = findStore(catalog.stores(request), slug);
        long id = access.id(store, "id");
        var product = catalog.products(id, request).stream().filter(item -> access.id(item, "id") == productId)
            .findFirst().orElseThrow(ShopPages::missing);
        model.addAttribute("store", store);
        model.addAttribute("product", product);
        model.addAttribute("canManage", access.manager(access.require(request), id));
        return "product";
    }

    @GetMapping("/platform/admins")
    String admins(HttpServletRequest request, HttpServletResponse response, Model model) {
        var user = prepare(request, response, model);
        if ("guest".equals(user.get("role"))) return "login";
        model.addAttribute("admins", platformAdmins.list(request));
        return "admins";
    }

    @GetMapping("/account")
    String account(HttpServletRequest request, HttpServletResponse response, Model model) {
        var user = prepare(request, response, model);
        if ("guest".equals(user.get("role"))) return "login";
        model.addAttribute("lineId", integrations.lineId(request).get("lineId"));
        return "account";
    }

    private Map<String,Object> prepare(HttpServletRequest request, HttpServletResponse response, Model model) {
        response.setHeader("Cache-Control", "private, no-store");
        response.setHeader("Referrer-Policy", "same-origin");
        var user = access.me(request);
        model.addAttribute("user", user);
        model.addAttribute("config", integrations.config());
        model.addAttribute("consentResult", request.getParameter("lineConsent"));
        return user;
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(NOT_FOUND, "找不到可存取的頁面");
    }
}
