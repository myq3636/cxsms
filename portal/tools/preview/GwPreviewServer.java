import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.function.Function;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.datasource.pooled.PooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.serializer.SerializerFeature;
import com.liugh.controller.GatewayMetricsIngestController;
import com.liugh.job.GatewayMetricsRollupTask;
import com.liugh.mapper.GwMetricMapper;
import com.liugh.mapper.GwMetricQueryMapper;
import com.liugh.service.IGatewayMetricsIngestService;
import com.liugh.service.IGatewayMetricsRollupService;
import com.liugh.service.gwmetrics.GatewayMetricsSettings;
import com.liugh.service.gwmetrics.GatewayMetricsTables;
import com.liugh.service.impl.GatewayMetricsIngestServiceImpl;
import com.liugh.service.impl.GatewayMetricsQueryServiceImpl;
import com.liugh.service.impl.GatewayMetricsRollupServiceImpl;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * A preview of Portal's gateway monitor pages (test server only, not part of Portal; docs/网关监控部署说明.md): the
 * Portal code of the monitor (the ingest controller and service, the query service, the rollup task) on a database of
 * its own, the static pages of Portal's app/, without Portal's login: HTTP Basic once (then a cookie). The agents post
 * to /api/v1/gw/metrics/ingest as to Portal (signed with their secret). Customer and channel names come from a file.
 *
 * -Dport -Dapp=dir -Dmappers=GwMetricMapper.xml,GwMetricQueryMapper.xml -Ddb.url -Ddb.user (DB_PASSWORD in the
 * environment) -Dagent.host -Dagent.secretFile -Dnames -Dbasic.user -Dbasic.passwordFile
 *
 * Only one agent host and its secret can be given; a second one is appended to the secret file as
 * "secret1,host2:secret2" (gw.metrics.agents is "host:secret,..."), docs/网关监控页面优化.md 6.1.
 *
 * Rebuilt on 2026-12-09 from the class files on the test server (the source of 2026-11-25 was lost): the same
 * behavior, method by method.
 */
public class GwPreviewServer {
    static SqlSessionFactory sf;
    static GatewayMetricsSettings settings;
    static Path app;
    static String basic;
    static final Set<String> cookies = ConcurrentHashMap.newKeySet();
    static final SecureRandom rnd = new SecureRandom();
    static Map<String, Object> names;

    public static void main(String[] a) throws Exception {
        app = Paths.get(System.getProperty("app"));
        String pw = new String(Files.readAllBytes(Paths.get(System.getProperty("basic.passwordFile"))), StandardCharsets.UTF_8).trim();
        String secret = new String(Files.readAllBytes(Paths.get(System.getProperty("agent.secretFile"))), StandardCharsets.UTF_8).trim();
        settings = new GatewayMetricsSettings(true, System.getProperty("agent.host") + ":" + secret, "default", 64);
        basic = "Basic " + Base64.getEncoder().encodeToString((System.getProperty("basic.user") + ":" + pw).getBytes(StandardCharsets.UTF_8));
        names = loadNames(Paths.get(System.getProperty("names")));

        PooledDataSource ds = new PooledDataSource("com.mysql.cj.jdbc.Driver", System.getProperty("db.url"), System.getProperty("db.user"),
                System.getenv("DB_PASSWORD"));
        ds.setPoolMaximumActiveConnections(10);
        ds.setPoolPingEnabled(true);
        ds.setPoolPingQuery("SELECT 1");
        Configuration c = new Configuration(new Environment("preview", new JdbcTransactionFactory(), ds));
        for (String m : System.getProperty("mappers").split(",")) {
            try (InputStream in = Files.newInputStream(Paths.get(m))) {
                new XMLMapperBuilder(in, c, m, c.getSqlFragments()).parse();
            }
        }
        sf = new SqlSessionFactoryBuilder().build(c);

        GatewayMetricsRollupTask task = new GatewayMetricsRollupTask();
        set(task, "rollup", new TxRollup());
        set(task, "settings", settings);
        task.start();

        HttpServer server = HttpServer.create(new InetSocketAddress(Integer.parseInt(System.getProperty("port"))), 64);
        server.setExecutor(Executors.newFixedThreadPool(8));
        server.createContext("/", GwPreviewServer::handle);
        server.start();
        System.out.println("gw preview on :" + System.getProperty("port"));
    }

    /** the rollup of the task, each call in a transaction of its own */
    static final class TxRollup implements IGatewayMetricsRollupService {
        <T> T tx(Function<IGatewayMetricsRollupService, T> f) {
            try (SqlSession s = sf.openSession(false)) {
                GatewayMetricsRollupServiceImpl r = new GatewayMetricsRollupServiceImpl();
                set(r, "query", s.getMapper(GwMetricQueryMapper.class));
                set(r, "mapper", s.getMapper(GwMetricMapper.class));
                set(r, "settings", settings);
                T out = f.apply(r);
                s.commit();
                return out;
            }
        }

        @Override
        public int processStep(GatewayMetricsTables.Step step, int max) {
            return tx(r -> r.processStep(step, max));
        }

        @Override
        public int deleteOlder(String table, Date cutoff, int limit) {
            return tx(r -> r.deleteOlder(table, cutoff, limit));
        }

        @Override
        public Set<Date> targetsOf(GatewayMetricsTables.Step step, Iterable<Date> buckets) {
            return new GatewayMetricsRollupServiceImpl().targetsOf(step, buckets);
        }
    }

    static void handle(HttpExchange ex) throws IOException {
        try {
            String path = ex.getRequestURI().getPath();
            if (path.equals("/api/v1/gw/metrics/ingest")) {
                ingest(ex);   // the agents sign their batches: no login
                return;
            }
            if (!authorized(ex)) {
                ex.getResponseHeaders().add("WWW-Authenticate", "Basic realm=\"gw preview\"");
                send(ex, 401, "text/plain", "login".getBytes(StandardCharsets.UTF_8));
                return;
            }
            if (path.equals("/") || path.equals("/index.html")) {
                ex.getResponseHeaders().add("Location", "/html/monitor-chart-gateway.html");
                send(ex, 302, "text/plain", new byte[0]);
            } else if (path.startsWith("/api/v1/admin/")) {
                api(ex, path.substring("/api/v1/admin/".length()), query(ex.getRequestURI().getRawQuery()));
            } else {
                file(ex, path);
            }
        } catch (Throwable e) {
            e.printStackTrace();
            send(ex, 500, "text/plain", String.valueOf(e).getBytes(StandardCharsets.UTF_8));
        }
    }

    static boolean authorized(HttpExchange ex) {
        String c = ex.getRequestHeaders().getFirst("Cookie");
        if (c != null) {
            for (String part : c.split(";")) {
                String p = part.trim();
                if (p.startsWith("gwp=") && cookies.contains(p.substring(4))) return true;
            }
        }
        String h = ex.getRequestHeaders().getFirst("Authorization");
        if (h != null && MessageDigest.isEqual(h.getBytes(StandardCharsets.UTF_8), basic.getBytes(StandardCharsets.UTF_8))) {
            byte[] t = new byte[24];
            rnd.nextBytes(t);
            String v = Base64.getUrlEncoder().withoutPadding().encodeToString(t);
            cookies.add(v);
            ex.getResponseHeaders().add("Set-Cookie", "gwp=" + v + "; Path=/; HttpOnly");
            return true;
        }
        return false;
    }

    /** Portal's ingest controller on a request made of the exchange; each batch in a transaction of its own */
    static void ingest(HttpExchange ex) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest(ex.getRequestMethod(), ex.getRequestURI().getPath());
        for (Map.Entry<String, List<String>> e : ex.getRequestHeaders().entrySet()) {
            for (String v : e.getValue()) req.addHeader(e.getKey(), v);
        }
        req.setRemoteAddr(ex.getRemoteAddress().getAddress().getHostAddress());
        req.setContent(readAll(ex.getRequestBody()));
        MockHttpServletResponse resp = new MockHttpServletResponse();
        GatewayMetricsIngestController ctl = new GatewayMetricsIngestController();
        set(ctl, "settings", settings);
        set(ctl, "ingestService", (IGatewayMetricsIngestService) (host, batch) -> {
            try (SqlSession s = sf.openSession(false)) {
                GatewayMetricsIngestServiceImpl svc = new GatewayMetricsIngestServiceImpl();
                set(svc, "mapper", s.getMapper(GwMetricMapper.class));
                set(svc, "settings", settings);
                IGatewayMetricsIngestService.IngestResult r = svc.recordBatch(host, batch);
                s.commit();
                return r;
            }
        });
        ctl.ingest(req, resp);
        send(ex, resp.getStatus(), "application/json;charset=UTF-8", resp.getContentAsByteArray());
    }

    static void api(HttpExchange ex, String api, Map<String, String> q) throws Exception {
        if (api.equals("customer/list")) {
            json(ex, 200, "ok", names);
            return;
        }
        Object r;
        try (SqlSession s = sf.openSession(true)) {
            GatewayMetricsQueryServiceImpl svc = new GatewayMetricsQueryServiceImpl();
            set(svc, "query", s.getMapper(GwMetricQueryMapper.class));
            set(svc, "settings", settings);
            switch (api) {
                case "chart/gwMetrics/series":
                    r = svc.series(q.get("panel"), q.get("period"), q.get("moduleType"), q.get("module"), q.get("rssid"), q.get("stat"));
                    break;
                case "chart/gwMetrics/detail": r = svc.detail(q.get("panel"), q.get("time"), q.get("period"), q.get("stat")); break;
                case "chart/gwMetrics/overview": r = svc.overview(); break;
                case "chart/gwMetrics/alerts": r = svc.alerts(q.get("period"), q.get("moduleType"), q.get("module")); break;
                case "chart/gwMetrics/modules": r = svc.modules(); break;
                case "chart/gwSsid/series":
                    r = svc.ssidSeries(q.get("view"), q.get("panel"), blank(q.get("ssid")) ? null : Integer.valueOf(q.get("ssid")), q.get("period"),
                            q.get("unit"));
                    break;
                case "chart/gwSsid/top":
                    r = svc.ssidTop(q.get("view"), q.get("stage"), q.get("action"), q.get("period"), blank(q.get("n")) ? 10 : Integer.parseInt(q.get("n")),
                            q.get("unit"));
                    break;
                case "chart/gwSsid/ssids": r = svc.ssids(q.get("view")); break;
                case "chart/gwSsid/drTable": r = svc.drTable(q.get("view"), q.get("period")); break;
                default: send(ex, 404, "text/plain", ("no " + api).getBytes(StandardCharsets.UTF_8)); return;
            }
        } catch (IllegalArgumentException e) {
            json(ex, 400, e.getMessage(), null);
            return;
        }
        json(ex, 200, "ok", r);
    }

    /** Portal's response: HTTP 200, the code in the body */
    static void json(HttpExchange ex, int code, String message, Object data) throws IOException {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("code", code);
        m.put("message", message);
        m.put("data", data);
        send(ex, 200, "application/json;charset=UTF-8", JSON.toJSONString(m, SerializerFeature.WriteMapNullValue).getBytes(StandardCharsets.UTF_8));
    }

    static void file(HttpExchange ex, String path) throws IOException {
        Path f = app.resolve(path.substring(1)).normalize();
        if (!f.startsWith(app) || !Files.isRegularFile(f)) {
            send(ex, 404, "text/plain", "not found".getBytes(StandardCharsets.UTF_8));
            return;
        }
        byte[] b = Files.readAllBytes(f);
        if (path.equals("/scripts/xadmin.js")) {
            // the preview answers the APIs itself (since 2026-12-09 xadmin.js has '' already)
            b = new String(b, StandardCharsets.UTF_8).replaceFirst("(?m)^var globalHost = .*$", "var globalHost = '';").getBytes(StandardCharsets.UTF_8);
        }
        String n = f.getFileName().toString();
        String type = n.endsWith(".html") ? "text/html;charset=UTF-8" : n.endsWith(".js") ? "application/javascript;charset=UTF-8"
                : n.endsWith(".css") ? "text/css;charset=UTF-8" : n.endsWith(".png") ? "image/png" : n.endsWith(".svg") ? "image/svg+xml"
                : n.endsWith(".woff") ? "font/woff" : n.endsWith(".ttf") ? "font/ttf" : "application/octet-stream";
        send(ex, 200, type, b);
    }

    /** lines "customer|dc ssid name": the answer of customer/list ({customer: [...], dc: [...]}) */
    static Map<String, Object> loadNames(Path file) throws IOException {
        List<Map<String, Object>> customer = new ArrayList<Map<String, Object>>(), dc = new ArrayList<Map<String, Object>>();
        for (String l : Files.readAllLines(file)) {
            String[] p = l.trim().split("\\s+");
            if (p.length < 3) continue;
            Map<String, Object> m = new HashMap<String, Object>();
            m.put("ssid", Integer.valueOf(p[1]));
            m.put("customerName", p[2]);
            ("customer".equals(p[0]) ? customer : dc).add(m);
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("customer", customer);
        out.put("dc", dc);
        return out;
    }

    static Map<String, String> query(String raw) throws IOException {
        Map<String, String> m = new HashMap<String, String>();
        if (raw != null) {
            for (String kv : raw.split("&")) {
                int i = kv.indexOf('=');
                if (i > 0) m.put(URLDecoder.decode(kv.substring(0, i), "UTF-8"), URLDecoder.decode(kv.substring(i + 1), "UTF-8"));
            }
        }
        return m;
    }

    static boolean blank(String s) {
        return s == null || s.trim().isEmpty();
    }

    static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[65536];
        for (int n; (n = in.read(b)) > 0;) out.write(b, 0, n);
        return out.toByteArray();
    }

    static void send(HttpExchange ex, int code, String type, byte[] body) throws IOException {
        ex.getResponseHeaders().set("Content-Type", type);
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(code, body.length == 0 ? -1 : body.length);
        try (OutputStream os = ex.getResponseBody()) {
            if (body.length > 0) os.write(body);
        }
    }

    static void set(Object o, String name, Object v) {
        try {
            Field f = o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            f.set(o, v);
        } catch (Exception e) {
            throw new IllegalStateException(o.getClass().getSimpleName() + "." + name, e);
        }
    }
}
