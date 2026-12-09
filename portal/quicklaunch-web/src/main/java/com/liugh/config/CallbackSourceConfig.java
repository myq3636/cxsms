package com.liugh.config;

import java.io.IOException;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

import javax.servlet.Filter;
import javax.servlet.FilterChain;
import javax.servlet.FilterConfig;
import javax.servlet.ServletException;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/**
 * The callbacks other systems call without a token (DR pushes, COD messages, the CM template score, the simulator's
 * keepalive) taken only from the sources of callback.allowed-sources, docs/Portal安全与性能改造说明.md S11.
 * callback.allowed-sources: IPv4/IPv6 addresses or IPv4 CIDRs, comma separated; empty: every source, as before (a WARN at
 * start). callback.source-header: the header with the caller's address when Portal is behind a proxy (X-Real-IP, or
 * X-Forwarded-For whose first address is taken); empty: the address of the connection.
 */
@Configuration
public class CallbackSourceConfig {
    private static final Logger logger = LoggerFactory.getLogger(CallbackSourceConfig.class);
    /** under server.context-path (/api/v1) */
    static final String[] CALLBACKS = { "/admin/user/report", "/admin/message/delivery", "/admin/codapp/receive",
            "/admin/monitor/cmtemplate/status", "/admin/monitor/keepalive" };

    @Value("${callback.allowed-sources:}")
    private String allowedSources;

    @Value("${callback.source-header:}")
    private String sourceHeader;

    @Bean
    public FilterRegistrationBean callbackSourceFilter() {
        SourceFilter filter = new SourceFilter(parse(allowedSources), sourceHeader == null ? "" : sourceHeader.trim());
        if (filter.rules.isEmpty()) {
            logger.warn("callback.allowed-sources is empty: the callbacks {} are open to every source", String.join(", ", CALLBACKS));
        } else {
            logger.info("callbacks taken from {} (address from {})", allowedSources.trim(),
                    filter.header.isEmpty() ? "the connection" : filter.header);
        }
        FilterRegistrationBean bean = new FilterRegistrationBean(filter);
        bean.addUrlPatterns(CALLBACKS);
        bean.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return bean;
    }

    static List<long[]> parse(String text) {
        List<long[]> rules = new ArrayList<>();
        if (text == null) {
            return rules;
        }
        for (String part : text.split(",")) {
            String p = part.trim();
            if (p.isEmpty()) {
                continue;
            }
            long[] rule = rule(p);
            if (rule == null) {
                throw new IllegalArgumentException("callback.allowed-sources: not an address or IPv4 CIDR: " + p);
            }
            rules.add(rule);
        }
        return rules;
    }

    /** {high, low, prefix bits}: an address is 128 bits (IPv4 as ::ffff:a.b.c.d) */
    private static long[] rule(String text) {
        int slash = text.indexOf('/');
        long[] a = address(slash < 0 ? text : text.substring(0, slash));
        if (a == null) {
            return null;
        }
        int bits = 128;
        if (slash >= 0) {
            try {
                bits = Integer.parseInt(text.substring(slash + 1).trim());
            } catch (NumberFormatException e) {
                return null;
            }
            boolean v4 = text.indexOf(':') < 0;
            if (bits < 0 || bits > (v4 ? 32 : 128)) {
                return null;
            }
            if (v4) {
                bits += 96;
            }
        }
        return new long[] { a[0], a[1], bits };
    }

    /** only literal addresses: never a name lookup */
    static long[] address(String text) {
        String t = text.trim();
        if (t.isEmpty() || !t.matches("[0-9a-fA-F.:]+")) {
            return null;
        }
        try {
            byte[] b = InetAddress.getByName(t).getAddress();
            byte[] full = new byte[16];
            if (b.length == 4) {
                full[10] = (byte) 0xff;
                full[11] = (byte) 0xff;
                System.arraycopy(b, 0, full, 12, 4);
            } else {
                full = b;
            }
            long hi = 0, lo = 0;
            for (int i = 0; i < 8; i++) {
                hi = (hi << 8) | (full[i] & 0xff);
                lo = (lo << 8) | (full[i + 8] & 0xff);
            }
            return new long[] { hi, lo };
        } catch (Exception e) {
            return null;
        }
    }

    static boolean allowed(List<long[]> rules, String source) {
        if (rules.isEmpty()) {
            return true;
        }
        long[] a = source == null ? null : address(source);
        if (a == null) {
            return false;
        }
        for (long[] r : rules) {
            int bits = (int) r[2];
            long hiMask = bits >= 64 ? -1L : bits == 0 ? 0 : -1L << (64 - bits);
            long loMask = bits <= 64 ? 0 : bits == 128 ? -1L : -1L << (128 - bits);
            if ((a[0] & hiMask) == (r[0] & hiMask) && (a[1] & loMask) == (r[1] & loMask)) {
                return true;
            }
        }
        return false;
    }

    static class SourceFilter implements Filter {
        final List<long[]> rules;
        final String header;

        SourceFilter(List<long[]> rules, String header) {
            this.rules = rules;
            this.header = header;
        }

        @Override
        public void init(FilterConfig filterConfig) {
        }

        @Override
        public void doFilter(ServletRequest req, ServletResponse res, FilterChain chain) throws IOException, ServletException {
            HttpServletRequest request = (HttpServletRequest) req;
            String source = request.getRemoteAddr();
            if (!header.isEmpty()) {
                String h = request.getHeader(header);
                source = h == null ? null : h.split(",")[0].trim();
            }
            if (allowed(rules, source)) {
                chain.doFilter(req, res);
                return;
            }
            logger.warn("callback {} refused: source {} (connection {}) not in callback.allowed-sources",
                    request.getRequestURI(), source, request.getRemoteAddr());
            HttpServletResponse response = (HttpServletResponse) res;
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"code\":403,\"msg\":\"source not allowed\"}");
        }

        @Override
        public void destroy() {
        }
    }
}
