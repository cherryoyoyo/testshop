package tw.earth;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.filter.OncePerRequestFilter;

@SpringBootApplication
@EnableScheduling
public class Market {
    public static void main(String[] args) {
        SpringApplication.run(Market.class, args);
    }

    @Bean
    OncePerRequestFilter protectApi(Access access) {
        var publicRoutes = java.util.Set.of("/api/config", "/api/auth/me",
            "/api/auth/login", "/api/auth/line", "/api/auth/line-consent", "/api/auth/line-consent/callback", "/api/store-map/callback");
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request,
                jakarta.servlet.http.HttpServletResponse response, jakarta.servlet.FilterChain chain)
                throws jakarta.servlet.ServletException, java.io.IOException {
                response.setHeader("X-Content-Type-Options", "nosniff");
                if (request.getRequestURI().startsWith("/api/")
                    && !request.getRequestURI().equals("/api/store-map/callback")
                    && !java.util.Set.of("GET", "HEAD", "OPTIONS").contains(request.getMethod())
                    && !"1".equals(request.getHeader("X-Earth-Request"))) {
                    response.sendError(403);
                    return;
                }
                String path = request.getRequestURI();
                if (path.startsWith("/api/") && !publicRoutes.contains(path)) {
                    response.setHeader("Cache-Control", "private, no-store");
                    if (access.account(request) == null) {
                        response.setStatus(401);
                        response.setContentType("application/json;charset=UTF-8");
                        response.getWriter().write("{\"message\":\"請先登入\"}");
                        return;
                    }
                }
                if (path.equals("/api/auth/me")) response.setHeader("Cache-Control", "no-store");
                chain.doFilter(request, response);
            }
        };
    }
}
