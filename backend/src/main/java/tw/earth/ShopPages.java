package tw.earth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@Controller
class ShopPages {
    private final Access access;
    private final Catalog catalog;
    private final Orders orders;
    private final Integrations integrations;

    ShopPages(Access access, Catalog catalog, Orders orders, Integrations integrations) {
        this.access = access;
        this.catalog = catalog;
        this.orders = orders;
        this.integrations = integrations;
    }

    @GetMapping({"/", "/login"})
    String landing(HttpServletRequest request, HttpServletResponse response, Model model) {
        var user = access.me(request);
        if ("guest".equals(user.get("role")) || request.getParameter("lineConsent") != null
            || request.getParameter("managerInvite") != null || request.getParameter("liff.state") != null
            || request.getParameter("code") != null) {
            return login(request, response, model);
        }
        prepare(request, response, model, user);
        var stores = catalog.stores(request);
        model.addAttribute("stores", stores);
        if ("platform".equals(user.get("role")) || stores.isEmpty()) return "stores";
        String slug = (String) stores.getFirst().get("slug");
        return "redirect:/shops/" + slug + ("merchant".equals(user.get("role")) ? "/manage" : "");
    }

    @GetMapping({"/shops/{slug}", "/shops/{slug}/manage"})
    String shop(@PathVariable String slug, HttpServletRequest request, HttpServletResponse response, Model model) {
        var user = access.me(request);
        if ("guest".equals(user.get("role"))) return login(request, response, model);
        boolean manage = request.getRequestURI().endsWith("/manage");
        var stores = catalog.stores(request);
        var store = stores.stream().filter(item -> slug.equals(item.get("slug"))).findFirst()
            .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "找不到可存取的商店"));
        long id = access.id(store, "id");
        boolean canManage = access.manager(access.require(request), id);
        if (manage && !canManage) return "redirect:/shops/" + slug;
        prepare(request, response, model, user);
        model.addAttribute("stores", stores);
        model.addAttribute("store", store);
        model.addAttribute("canManage", canManage);
        if (manage) {
            model.addAttribute("orders", orders.list(id, true, request));
            return "manage";
        }
        model.addAttribute("products", catalog.products(id, request));
        return "shop";
    }

    @GetMapping("/account")
    String account(HttpServletRequest request, HttpServletResponse response, Model model) {
        var user = access.me(request);
        if ("guest".equals(user.get("role"))) return login(request, response, model);
        prepare(request, response, model, user);
        model.addAttribute("lineId", integrations.lineId(request).get("lineId"));
        return "account";
    }

    @GetMapping("/app")
    String workspace(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return "forward:/workspace/index.html";
    }

    private String login(HttpServletRequest request, HttpServletResponse response, Model model) {
        prepare(request, response, model, access.me(request));
        return "login";
    }

    private void prepare(HttpServletRequest request, HttpServletResponse response, Model model, Map<String,Object> user) {
        response.setHeader("Cache-Control", "private, no-store");
        response.setHeader("Referrer-Policy", "same-origin");
        model.addAttribute("user", user);
        model.addAttribute("config", integrations.config());
        model.addAttribute("consentResult", request.getParameter("lineConsent"));
    }
}
