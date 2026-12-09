import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

import org.apache.ibatis.datasource.pooled.PooledDataSource;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.data.redis.connection.jedis.JedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.alibaba.fastjson.serializer.SerializerFeature;
import com.baomidou.mybatisplus.entity.GlobalConfiguration;
import com.baomidou.mybatisplus.spring.MybatisSqlSessionFactoryBean;
import com.liugh.controller.RoutingV2Controller;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.CountryInfo;
import com.liugh.entity.CustomerInfo;
import com.liugh.entity.JXOperatorInfo;
import com.liugh.mapper.CountryInfoMapper;
import com.liugh.mapper.CustomerInfoMapper;
import com.liugh.mapper.RoutingPublishMapper;
import com.liugh.mapper.RoutingRuleMapper;
import com.liugh.service.IUnitPriceRoutingService;
import com.liugh.service.entity.UnitPriceResponse;
import com.liugh.service.impl.RoutingV2ServiceImpl;
import com.liugh.service.routing2.GatewayFiles;
import com.liugh.service.routing2.GatewayRedis;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * A preview of Portal's new routing pages (test server only, not part of Portal): the new Portal code
 * (RoutingV2Controller, RoutingV2ServiceImpl, GatewayRedis, GatewayFiles in local mode) on a database of its own,
 * the static pages of Portal's app/, without Portal's login: HTTP Basic once (then a cookie). User "rt" acts as an
 * admin with role 1, "rtview" as role 0 (view only). Customers and channels come from the gateway's cm.cfg in use
 * (config:file:cm in the state Redis); countries, operators and unit prices from small files of test data.
 *
 * -Dport -Dapp=dir -Dmapper=RoutingRuleMapper.xml -Ddb.url -Ddb.user (DB_PASSWORD, REDIS_PASSWORD in the environment)
 * -Dredis.host -Dredis.port -Drouting.dir -Dcountries -Doperators -Dprices -Dbasic.passwordFile
 */
public class RoutingPreviewServer {
    static Path app;
    static final Map<String, AdminInfo> users = new HashMap<String, AdminInfo>();
    static final Map<String, AdminInfo> cookies = new ConcurrentHashMap<String, AdminInfo>();
    static final SecureRandom rnd = new SecureRandom();
    static RoutingV2Controller controller;
    static RoutingV2ServiceImpl service;
    static GatewayRedis redis;
    static volatile List<CustomerInfo> customers = new ArrayList<CustomerInfo>();
    static List<CountryInfo> countries = new ArrayList<CountryInfo>();
    static List<UnitPriceResponse> prices = new ArrayList<UnitPriceResponse>();

    public static void main(String[] a) throws Exception {
        app = Paths.get(System.getProperty("app"));
        String pw = new String(Files.readAllBytes(Paths.get(System.getProperty("basic.passwordFile"))), StandardCharsets.UTF_8).trim();
        users.put(basic("rt", pw), admin("rt", 1));
        users.put(basic("rtview", pw), admin("rtview", 0));

        JedisConnectionFactory f = new JedisConnectionFactory();
        f.setHostName(System.getProperty("redis.host"));
        f.setPort(Integer.parseInt(System.getProperty("redis.port")));
        f.setPassword(System.getenv("REDIS_PASSWORD"));
        f.afterPropertiesSet();
        RedisTemplate<String, Object> t = new RedisTemplate<String, Object>();
        t.setConnectionFactory(f);
        StringRedisSerializer s = new StringRedisSerializer();
        t.setKeySerializer(s);
        t.setValueSerializer(s);
        t.setHashKeySerializer(s);
        t.setHashValueSerializer(s);
        t.afterPropertiesSet();
        redis = new GatewayRedis();
        set(redis, "primary", t);
        set(redis, "secondary", t);
        set(redis, "which", "primary");
        GatewayFiles files = new GatewayFiles();
        set(files, "hosts", "local");
        set(files, "passwords", "");
        set(files, "dir", System.getProperty("routing.dir"));

        PooledDataSource ds = new PooledDataSource("com.mysql.cj.jdbc.Driver", System.getProperty("db.url"), System.getProperty("db.user"),
                System.getenv("DB_PASSWORD"));
        ds.setPoolMaximumActiveConnections(10);
        ds.setPoolPingEnabled(true);
        ds.setPoolPingQuery("SELECT 1");
        MybatisSqlSessionFactoryBean b = new MybatisSqlSessionFactoryBean();
        b.setDataSource(ds);
        b.setMapperLocations(new Resource[] { new FileSystemResource(System.getProperty("mapper")) });
        GlobalConfiguration gc = new GlobalConfiguration();
        gc.setDbType("mysql");
        b.setGlobalConfig(gc);
        SqlSessionFactory sf = b.getObject();
        sf.getConfiguration().addMapper(RoutingPublishMapper.class);
        SqlSessionTemplate tpl = new SqlSessionTemplate(sf);

        loadTestData();
        service = new RoutingV2ServiceImpl();
        set(service, "ruleMapper", tpl.getMapper(RoutingRuleMapper.class));
        set(service, "publishMapper", tpl.getMapper(RoutingPublishMapper.class));
        set(service, "customerMapper", proxy(CustomerInfoMapper.class, "selectCustomerList"));
        set(service, "countryMapper", proxy(CountryInfoMapper.class, "selectCountryList"));
        set(service, "unitPriceService", proxy(IUnitPriceRoutingService.class, "queryUnitPrices"));
        set(service, "redis", redis);
        set(service, "files", files);
        set(service, "reloadMode", "redis");
        set(service, "reloadHosts", "");
        set(service, "dingdingUrl", "");
        // what Portal runs at start (@PostConstruct): the column check (one gateway here) and publishes cut by a restart
        service.initGateways();
        service.markInterrupted();
        controller = new RoutingV2Controller();
        set(controller, "service", service);
        loadCustomers();

        HttpServer server = HttpServer.create(new InetSocketAddress(Integer.parseInt(System.getProperty("port"))), 64);
        server.setExecutor(Executors.newFixedThreadPool(8));
        server.createContext("/", RoutingPreviewServer::handle);
        server.start();
        System.out.println("routing preview on :" + System.getProperty("port") + ", " + customers.size() + " customers and channels");
    }

    static AdminInfo admin(String name, int role) {
        AdminInfo x = new AdminInfo();
        x.setId(role == 1 ? 1L : 2L);
        x.setUsername(name);
        x.setRole(role);
        return x;
    }

    static String basic(String user, String pw) {
        return "Basic " + Base64.getEncoder().encodeToString((user + ":" + pw).getBytes(StandardCharsets.UTF_8));
    }

    @SuppressWarnings("unchecked")
    static <T> T proxy(Class<T> type, final String method) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, (p, m, args) -> {
            if (m.getName().equals(method)) {
                return method.equals("selectCustomerList") ? customers : method.equals("selectCountryList") ? countries : prices;
            }
            if (m.getName().equals("toString")) return type.getSimpleName() + " of the preview";
            throw new UnsupportedOperationException(type.getSimpleName() + "." + m.getName() + " is not in the preview");
        });
    }

    /** customers and channels: the gateway's cm.cfg in use (Role Vendor -> vendor, as Portal's customer_info) */
    static void loadCustomers() {
        String v = null;
        for (String m : redis.smembers("config:effective:modules")) {
            if (m.startsWith("CoreEngine")) v = redis.hget("config:files:" + m, "cm.version");
            if (v != null) break;
        }
        List<CustomerInfo> out = new ArrayList<CustomerInfo>();
        if (v != null) {
            for (Map.Entry<String, String> e : redis.hgetAll("config:file:cm:" + v).entrySet()) {
                JSONObject o = JSON.parseObject(e.getValue());
                String ssid = null, role = "";
                for (String k : o.keySet()) {
                    if ("CCBSSID".equalsIgnoreCase(k)) ssid = o.getString(k);
                    if ("Role".equalsIgnoreCase(k)) role = o.getString(k);
                }
                if (ssid == null) continue;
                CustomerInfo c = new CustomerInfo();
                c.setSsid(ssid.trim());
                c.setCustomerName(e.getKey());
                c.setRole(CustomerInfo.isChannelRole(role) ? role.toLowerCase() : "customer");   // vendor, blackhole or customer
                c.setValid(1);
                out.add(c);
            }
        }
        out.sort((x, y) -> x.getCustomerName().compareToIgnoreCase(y.getCustomerName()));
        customers = out;
    }

    /** countries: code|name|sn; operators: sn|opid|short name; prices: ssid|country code|sn|price */
    static void loadTestData() throws IOException {
        Map<String, List<JXOperatorInfo>> ops = new HashMap<String, List<JXOperatorInfo>>();
        for (String[] p : rows("operators")) {
            JXOperatorInfo o = new JXOperatorInfo();
            o.setId(Integer.valueOf(p[1]));
            o.setSn(p[0]);
            o.setOperatorShortName(p[2]);
            ops.computeIfAbsent(p[0], k -> new ArrayList<JXOperatorInfo>()).add(o);
        }
        for (String[] p : rows("countries")) {
            CountryInfo c = new CountryInfo();
            c.setCountryCode(p[0]);
            c.setName(p[1]);
            c.setSn(p[2]);
            c.setOpList(ops.getOrDefault(p[2], new ArrayList<JXOperatorInfo>()));
            countries.add(c);
        }
        for (String[] p : rows("prices")) {
            UnitPriceResponse r = new UnitPriceResponse();
            r.setSsid(Integer.parseInt(p[0]));
            r.setCountryCode(p[1]);
            r.setSn(p[2]);
            r.setUnitPrice(p[3]);
            prices.add(r);
        }
    }

    static List<String[]> rows(String prop) throws IOException {
        List<String[]> out = new ArrayList<String[]>();
        for (String l : Files.readAllLines(Paths.get(System.getProperty(prop)), StandardCharsets.UTF_8)) {
            if (!l.trim().isEmpty() && !l.startsWith("#")) out.add(l.trim().split("\\|"));
        }
        return out;
    }

    static void handle(HttpExchange ex) throws IOException {
        try {
            String path = ex.getRequestURI().getPath();
            AdminInfo user = authorized(ex);
            if (user == null) {
                ex.getResponseHeaders().add("WWW-Authenticate", "Basic realm=\"routing preview\"");
                send(ex, 401, "text/plain", "login".getBytes(StandardCharsets.UTF_8));
                return;
            }
            if (path.equals("/") || path.equals("/index.html")) {
                ex.getResponseHeaders().add("Location", "/html/routing-v2.html");
                send(ex, 302, "text/plain", new byte[0]);
            } else if (path.startsWith("/api/v1/admin/")) {
                // Portal's ResponseHelper reads the current request, as under Spring MVC
                RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest(), new MockHttpServletResponse()));
                try {
                    api(ex, user, path.substring("/api/v1/admin/".length()), query(ex.getRequestURI().getRawQuery()));
                } finally {
                    RequestContextHolder.resetRequestAttributes();
                }
            } else {
                file(ex, path);
            }
        } catch (Throwable e) {
            e.printStackTrace();
            send(ex, 500, "text/plain", String.valueOf(e).getBytes(StandardCharsets.UTF_8));
        }
    }

    static AdminInfo authorized(HttpExchange ex) {
        String c = ex.getRequestHeaders().getFirst("Cookie");
        if (c != null) {
            for (String part : c.split(";")) {
                String p = part.trim();
                if (p.startsWith("rtp=") && cookies.containsKey(p.substring(4))) return cookies.get(p.substring(4));
            }
        }
        String h = ex.getRequestHeaders().getFirst("Authorization");
        if (h != null) {
            for (Map.Entry<String, AdminInfo> u : users.entrySet()) {
                if (MessageDigest.isEqual(h.getBytes(StandardCharsets.UTF_8), u.getKey().getBytes(StandardCharsets.UTF_8))) {
                    byte[] t = new byte[24];
                    rnd.nextBytes(t);
                    String v = Base64.getUrlEncoder().withoutPadding().encodeToString(t);
                    cookies.put(v, u.getValue());
                    ex.getResponseHeaders().add("Set-Cookie", "rtp=" + v + "; Path=/; HttpOnly");
                    return u.getValue();
                }
            }
        }
        return null;
    }

    static void api(HttpExchange ex, AdminInfo user, String api, Map<String, String> q) throws Exception {
        JSONObject body = "POST".equals(ex.getRequestMethod()) ? JSON.parseObject(new String(readAll(ex.getRequestBody()), StandardCharsets.UTF_8)) : null;
        if (body == null) body = new JSONObject();
        Object r;
        switch (api) {
            case "customer/list": {
                loadCustomers();
                List<Map<String, Object>> cust = new ArrayList<Map<String, Object>>(), dc = new ArrayList<Map<String, Object>>();
                for (CustomerInfo c : customers) {
                    Map<String, Object> m = new LinkedHashMap<String, Object>();
                    m.put("ssid", c.getSsid());
                    m.put("customerName", c.getCustomerName());
                    (CustomerInfo.isChannelRole(c.getRole()) ? dc : cust).add(m);
                }
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                m.put("customer", cust);
                m.put("dc", dc);
                json(ex, m);
                return;
            }
            case "country/list": {
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                m.put("country", countries);
                json(ex, m);
                return;
            }
            case "unit/showprice": json(ex, prices); return;
            case "routing/syncUnitPrice": json(ex, null); return;
            case "routing/showRoutingCompare":
                json(ex, service.compare(Integer.parseInt(q.getOrDefault("ssid", "0")), q.get("file"), "true".equals(q.get("numbers")), q.get("gateway")));
                return;
            case "routing2/files": r = controller.files(user, q.getOrDefault("gw", "")); break;
            case "routing2/rules": r = controller.rules(user, q.get("file"), q.get("country"), q.get("layer"), q.get("level"), q.get("channel"), q.get("sender"), q.get("number"), q.getOrDefault("gw", "")); break;
            case "routing2/rule/save": r = controller.save(user, body); break;
            case "routing2/rule/delete": r = controller.delete(user, body); break;
            case "routing2/rule/revert": r = controller.revert(user, body); break;
            case "routing2/preview": r = controller.preview(user, q.get("file"), q.getOrDefault("gw", "")); break;
            case "routing2/publish": r = controller.publish(user, body); break;
            case "routing2/publish/status": r = controller.publishStatus(Integer.parseInt(q.get("id"))); break;
            case "routing2/import": r = controller.importFromGateway(user, body); break;
            case "routing2/channel": r = controller.channel(q.get("name"), q.getOrDefault("gw", "")); break;
            case "routing2/channel/routes": r = controller.channelRoutes(q.get("name"), q.get("customer"), q.getOrDefault("gw", "")); break;
            case "routing2/history": r = controller.history(q.get("file"), q.getOrDefault("gw", "")); break;
            case "routing2/history/text": r = controller.historyText(Integer.parseInt(q.get("id"))); break;
            case "routing2/rollback": r = controller.rollback(user, body); break;
            case "routing2/number/numbers":
                r = controller.numbers(Integer.parseInt(q.get("rule")), q.get("q"), Integer.parseInt(q.getOrDefault("page", "1")),
                        Integer.parseInt(q.getOrDefault("size", "50")), "true".equals(q.get("onlyInactive")));
                break;
            case "routing2/number/export": r = controller.exportNumbers(Integer.parseInt(q.get("rule"))); break;
            case "routing2/number/upload": r = controller.uploadNumbers(user, body); break;
            default: send(ex, 404, "text/plain", ("no " + api).getBytes(StandardCharsets.UTF_8)); return;
        }
        send(ex, 200, "application/json;charset=UTF-8", JSON.toJSONString(r, SerializerFeature.WriteMapNullValue).getBytes(StandardCharsets.UTF_8));
    }

    static void json(HttpExchange ex, Object data) throws IOException {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("code", 200);
        m.put("message", "ok");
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
            // the preview answers the APIs itself
            b = new String(b, StandardCharsets.UTF_8).replaceFirst("(?m)^var globalHost = .*$", "var globalHost = '';").getBytes(StandardCharsets.UTF_8);
        }
        String n = f.getFileName().toString();
        String type = n.endsWith(".html") ? "text/html;charset=UTF-8" : n.endsWith(".js") ? "application/javascript;charset=UTF-8"
                : n.endsWith(".css") ? "text/css;charset=UTF-8" : n.endsWith(".png") ? "image/png" : n.endsWith(".svg") ? "image/svg+xml"
                : n.endsWith(".woff") ? "font/woff" : n.endsWith(".ttf") ? "font/ttf" : "application/octet-stream";
        send(ex, 200, type, b);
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
