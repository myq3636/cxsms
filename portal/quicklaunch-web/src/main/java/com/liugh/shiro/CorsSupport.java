package com.liugh.shiro;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

/**
 * The CORS headers of Portal, in one place (JWTFilter for every request, IOtools after a response.reset()),
 * docs/Portal安全与性能改造说明.md S8. Only the sites of cors.allowed-origins (CorsConfig) get them; none by default:
 * the pages are served from the same address as the API (xadmin.js globalHost = ''), which needs no CORS.
 * "*" lets every site in, as before (any Origin was written back).
 */
public final class CorsSupport {
    private static volatile Set<String> origins = Collections.emptySet();
    private static volatile boolean any = false;

    private CorsSupport() {
    }

    /** comma separated, e.g. "http://localhost:8081, https://portal.example.com"; "*" every site; empty none */
    public static void setAllowedOrigins(String text) {
        Set<String> set = new LinkedHashSet<>();
        boolean all = false;
        if (text != null) {
            for (String part : text.split(",")) {
                String o = normalize(part);
                if (o.equals("*")) {
                    all = true;
                } else if (!o.isEmpty()) {
                    set.add(o);
                }
            }
        }
        origins = Collections.unmodifiableSet(set);
        any = all;
    }

    public static Set<String> allowedOrigins() {
        return origins;
    }

    public static boolean allowsAny() {
        return any;
    }

    public static boolean isAllowed(String origin) {
        if (origin == null || origin.trim().isEmpty()) {
            return false;
        }
        return any || origins.contains(normalize(origin));
    }

    /** the CORS headers when the request's Origin is allowed; nothing otherwise (the browser then refuses the answer) */
    public static boolean apply(HttpServletRequest request, HttpServletResponse response) {
        String origin = request.getHeader("Origin");
        if (!isAllowed(origin)) {
            return false;
        }
        response.setHeader("Access-Control-Allow-Origin", origin);
        response.addHeader("Vary", "Origin");
        response.setHeader("Access-Control-Allow-Methods", "GET,POST,PUT,DELETE,OPTIONS");
        String asked = request.getHeader("Access-Control-Request-Headers");
        if (asked != null) {
            response.setHeader("Access-Control-Allow-Headers", asked);
        }
        return true;
    }

    private static String normalize(String origin) {
        String o = origin.trim().toLowerCase(Locale.ROOT);
        while (o.endsWith("/")) {
            o = o.substring(0, o.length() - 1);
        }
        return o;
    }
}
