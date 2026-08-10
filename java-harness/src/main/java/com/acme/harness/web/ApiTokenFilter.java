package com.acme.harness.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 访问令牌校验 + 多用户身份（P4）。
 * <ul>
 *   <li>未设令牌 → 全放行，user="public"（单租户开放，行为不变）。</li>
 *   <li>设 API_TOKEN=xxx（单令牌）→ 需 X-Api-Token 匹配，user="default"（团队共享一个身份）。</li>
 *   <li>设 API_TOKENS="alice:tok1,bob:tok2"（多令牌）→ 令牌映射到用户，各看各的（多租户）。</li>
 * </ul>
 * /api/health 放行；其余 /api/* 在启用时校验。识别到的用户写入请求属性 "user"，供 Controller 归属过滤。
 */
@Component
public class ApiTokenFilter extends OncePerRequestFilter {

    private final Map<String, String> tokenToUser = new HashMap<>();   // token -> user
    private final boolean enabled;

    public ApiTokenFilter() {
        String single = System.getenv("API_TOKEN");
        if (single != null && !single.isBlank()) tokenToUser.put(single.trim(), "default");
        String multi = System.getenv("API_TOKENS");
        if (multi != null && !multi.isBlank()) {
            for (String pair : multi.split(",")) {
                String[] kv = pair.split(":", 2);
                if (kv.length == 2 && !kv[0].isBlank() && !kv[1].isBlank()) {
                    tokenToUser.put(kv[1].trim(), kv[0].trim());
                }
            }
        }
        enabled = !tokenToUser.isEmpty();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String path = req.getRequestURI();
        boolean guarded = path.startsWith("/api/") && !path.equals("/api/health");
        String user = "public";
        if (enabled) {
            String tok = req.getHeader("X-Api-Token");
            String resolved = tok == null ? null : tokenToUser.get(tok);
            if (guarded && resolved == null) {
                res.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                res.setContentType("application/json;charset=UTF-8");
                res.getWriter().write("{\"error\":\"unauthorized\",\"hint\":\"缺少或错误的 X-Api-Token\"}");
                return;
            }
            if (resolved != null) user = resolved;
        }
        req.setAttribute("user", user);
        chain.doFilter(req, res);
    }
}
