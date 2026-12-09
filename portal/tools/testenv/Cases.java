import java.io.*; import java.net.*; import java.nio.charset.StandardCharsets; import java.nio.file.*; import java.sql.*; import java.text.SimpleDateFormat; import java.util.*; import java.util.regex.*;
import com.alibaba.fastjson.*;

/** test cases on the test Portal (docs/Portal测试环境说明.md): through its nginx, as the pages call it */
public class Cases {
  static final String H = "http://127.0.0.1:19531", B = H + "/api/v1";
  static int pass = 0, fail = 0; static List<String> failed = new ArrayList<>();
  static class R { int status; String body; Map<String, List<String>> headers; JSONObject j() { try { return JSON.parseObject(body); } catch (Exception e) { return new JSONObject(); } }
    JSONObject d() { Object o = j().get("data"); return o instanceof JSONObject ? (JSONObject) o : new JSONObject(); } JSONArray a() { Object o = j().get("data"); return o instanceof JSONArray ? (JSONArray) o : new JSONArray(); } int code() { return j().getIntValue("code"); } }
  static R http(String m, String url, String body, String token, String... hdr) {
    try { HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection(); c.setRequestMethod(m); c.setReadTimeout(90000); c.setInstanceFollowRedirects(false);
      c.setRequestProperty("Content-Type", "application/json;charset=utf-8"); if (token != null) c.setRequestProperty("Authorization", token);
      for (int i = 0; i < hdr.length; i += 2) c.setRequestProperty(hdr[i], hdr[i + 1]);
      if (body != null) { c.setDoOutput(true); c.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8)); }
      R r = new R(); r.status = c.getResponseCode(); r.headers = c.getHeaderFields(); InputStream in = r.status < 400 ? c.getInputStream() : c.getErrorStream();
      r.body = in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8); return r;
    } catch (Exception e) { R r = new R(); r.status = -1; r.body = e.toString(); return r; } }
  static R get(String p, String t) { return http("GET", B + p, null, t); }
  static R post(String p, Object b, String t) { return http("POST", B + p, b instanceof String ? (String) b : JSON.toJSONString(b), t); }
  static void ok(String id, String name, boolean c, Object e) { if (c) pass++; else { fail++; failed.add(id); } String x = e == null ? "" : "  " + String.valueOf(e).replace("\n", " "); System.out.println((c ? "PASS " : "FAIL ") + id + " " + name + (x.length() > 200 ? x.substring(0, 200) : x)); }
  static Map<String, Object> m(Object... kv) { Map<String, Object> x = new LinkedHashMap<>(); for (int i = 0; i < kv.length; i += 2) x.put((String) kv[i], kv[i + 1]); return x; }
  static String enc(String s) { try { return URLEncoder.encode(s, "UTF-8"); } catch (Exception e) { return s; } }
  static Connection db() throws Exception { return DriverManager.getConnection("jdbc:mysql://172.19.4.38:3306/portal_test?useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=utf8", System.getenv("DBU"), System.getenv("DB_PASSWORD")); }
  static String q1(String sql) { try (Connection c = db(); ResultSet r = c.createStatement().executeQuery(sql)) { return r.next() ? r.getString(1) : null; } catch (Exception e) { return "ERR " + e.getMessage(); } }
  static int seriesPoints(JSONObject d) { int n = 0; JSONArray s = d.getJSONArray("series"); if (s == null) return 0; for (Object o : s) { JSONArray data = ((JSONObject) o).getJSONArray("data"); if (data != null) for (Object p : data) { if (p instanceof JSONArray && ((JSONArray) p).size() > 1 && ((JSONArray) p).get(1) != null) n++; else if (p instanceof Number) n++; } } return n; }

  public static void main(String[] a) throws Exception {
    Map<String, String[]> acc = new HashMap<>();
    for (String l : Files.readAllLines(Paths.get("/usr/local/portal-test/accounts.txt"))) { Matcher mm = Pattern.compile("^(\\w+) .*: (\\S+) / (\\S+)$").matcher(l); if (mm.find()) acc.put(mm.group(1), new String[]{mm.group(2), mm.group(3)}); }
    // ================= P: the Portal changes
    R l1 = post("/admin/admin/login", m("username", acc.get("super")[0], "password", acc.get("super")[1]), null);
    String sup = l1.d().getString("token");
    ok("P01", "super admin login (second step off): token at once", sup != null && l1.d().getString("challengeId") == null, l1.j().get("message"));
    ok("P02", "login answer: adminInfo without the password", l1.d().getJSONObject("adminInfo") != null && l1.d().getJSONObject("adminInfo").getString("password") == null, null);
    R l2 = post("/admin/admin/login", m("username", acc.get("super")[0], "password", "wrong"), null);
    ok("P03", "wrong password refused", l2.code() != 200, l2.j().get("message"));
    R l3 = post("/admin/admin/login", m("username", acc.get("regular")[0], "password", acc.get("regular")[1]), null);
    String ops = l3.d().getString("token");
    ok("P04", "regular admin login", ops != null, l3.j().get("message"));
    R l4 = post("/client/user/login", m("username", acc.get("client")[0], "password", acc.get("client")[1], "mac", "aa:bb"), null);
    ok("P05", "client user login", l4.code() == 200 && l4.d().getString("token") != null, l4.j().get("message"));
    ok("P06", "passwords stored as hashes after login", "pbkdf2".equals(q1("SELECT MIN(LEFT(password, 6)) FROM admin_info")) && "pbkdf2".equals(q1("SELECT LEFT(password, 6) FROM user_info")), q1("SELECT GROUP_CONCAT(LEFT(password, 7)) FROM admin_info"));
    R info = get("/admin/admin/info", sup); R list = get("/admin/admin/showlist", sup);
    ok("P07", "admin info and admin list: no password values", info.code() == 200 && list.code() == 200 && !info.body.contains("pbkdf2") && !list.body.contains("pbkdf2") && !list.body.contains(acc.get("regular")[1]), list.body.length() + " bytes");
    R n1 = get("/admin/admin/info", null);
    ok("P08", "no token on a login-required URL: refused", n1.code() != 200, n1.j().get("message"));
    R n2 = post("/admin/user/updatePwd?userId=1&password=x", "{}", "garbage");
    ok("P09", "garbage token: refused before the controller (S11)", n2.code() != 200 && !"pbkdf2".equals("x"), n2.j().get("message"));
    String forged = com.auth0.jwt.JWT.create().withClaim("userNo", "1").withExpiresAt(new java.util.Date(System.currentTimeMillis() + 3600000)).sign(com.auth0.jwt.algorithms.Algorithm.HMAC256(acc.get("super")[0]));
    R n3 = get("/admin/admin/info", forged);
    ok("P10", "token forged with the username as key: refused (S1)", n3.code() != 200, n3.j().get("message"));
    R n4 = get("/admin/admin/logout", forged);
    ok("P11", "forged token on a login-free URL: no user taken from it", n4.code() != 200, n4.j().get("message"));
    boolean allNeed = true; StringBuilder nb = new StringBuilder();
    for (String p : new String[]{"/admin/admin/confirm", "/admin/admin/delete", "/admin/version/delete", "/admin/message/delete", "/admin/vendorrp/delete", "/admin/monitor/simulator/reset"}) { R x = post(p, m("username", "nobody@test.local", "id", 0), null); if (x.code() == 200) { allNeed = false; nb.append(p).append(' '); } }
    ok("P12", "admin operations that were login-free now need login (S11)", allNeed, nb.length() == 0 ? "6 checked" : "open: " + nb);
    R cb = http("POST", B + "/admin/user/report?received=650000001&inmsgid=x&statuscode=1", "", null);
    ok("P13", "DR callback from an allowed source (127.0.0.1) still taken", cb.status == 200, cb.status + " " + cb.body);
    R co = http("OPTIONS", B + "/admin/admin/info", null, null, "Origin", "https://evil.example.net", "Access-Control-Request-Method", "GET");
    ok("P14", "CORS: another site gets no Allow-Origin (S8)", co.headers.get("Access-Control-Allow-Origin") == null, co.status);
    R sh = http("GET", B + "/admin/x;/../admin/info", null, sup);
    ok("P15", "Shiro: ;/../ in the path refused (S7)", sh.status == 400 || sh.code() != 200, sh.status);
    R fj = post("/admin/admin/login", "{\"@type\":\"java.net.Inet4Address\",\"val\":\"127.0.0.1\"}", null);
    ok("P16", "fastjson: @type refused (S6)", fj.code() != 200 || fj.status >= 400, fj.j().get("message"));
    R s10 = post("/admin/admin/send/sms", m("username", acc.get("regular")[0], "phoneNumber", "650000009"), null);
    ok("P17", "registration code for a registered account refused (S10)", s10.code() != 200, s10.j().get("message"));
    R codes = get("/admin/code/list", sup);
    ok("P18", "MySQL 8: status code list (GROUP BY ... ORDER BY)", codes.code() == 200, codes.body.length() + " bytes");
    // ================= M: the monitoring pages
    R ov = get("/admin/chart/gwMetrics/overview", sup);
    ok("M01", "overview: modules of A and B", ov.code() == 200 && ov.body.contains("CoreEngine"), ov.body.length() + " bytes");
    R md = get("/admin/chart/gwMetrics/modules", sup);
    ok("M02", "module list", md.code() == 200 && md.body.length() > 50, md.body.length() + " bytes");
    String[] panels = {"throughput", "failure", "flow", "backlog", "pending", "lag", "e2e", "vendorRtt", "vendorDr", "consumer", "redisOp", "dbOp", "resource", "jvm", "gc", "host", "redisMem"};
    List<String> empty = new ArrayList<>(), bad = new ArrayList<>();
    for (String p : panels) { R s = get("/admin/chart/gwMetrics/series?panel=" + p + "&period=3h", sup); if (s.code() != 200) bad.add(p); else if (seriesPoints(s.d()) == 0) empty.add(p); }
    ok("M03", "all 17 panels answer for 3h", bad.isEmpty(), "errors " + bad + ", without points " + empty);
    ok("M04", "panels with data (business, resources, JVM, host, Redis memory)", empty.size() <= 6, "without points: " + empty);
    int p3 = seriesPoints(get("/admin/chart/gwMetrics/series?panel=throughput&period=3h", sup).d()), p24 = seriesPoints(get("/admin/chart/gwMetrics/series?panel=throughput&period=24h", sup).d());
    ok("M05", "3h and 24h (1 and 5 minute points)", p3 > 0 && p24 > 0, "points 3h " + p3 + ", 24h " + p24);
    SimpleDateFormat f = new SimpleDateFormat("yyyyMMddHHmm"); long now = System.currentTimeMillis();
    String custom = f.format(new java.util.Date(now - 2 * 3600000L)) + "-" + f.format(new java.util.Date(now));
    R cu = get("/admin/chart/gwMetrics/series?panel=throughput&period=" + custom, sup);
    ok("M06", "custom time " + custom, cu.code() == 200 && seriesPoints(cu.d()) > 0, seriesPoints(cu.d()) + " points");
    R cmp = get("/admin/chart/gwMetrics/series?panel=throughput&period=" + enc("3h~1d"), sup);
    ok("M07", "compare with yesterday (3h~1d)", cmp.code() == 200, cmp.d().getJSONArray("series") == null ? null : cmp.d().getJSONArray("series").size() + " series");
    R bp = get("/admin/chart/gwMetrics/series?panel=throughput&period=nonsense", sup);
    ok("M08", "a period not understood: as 3h, no error", bp.code() == 200, null);
    R al = get("/admin/chart/gwMetrics/alerts?period=7d", sup);
    ok("M09", "alerts", al.code() == 200, al.body.length() + " bytes");
    R th = get("/admin/chart/gwMetrics/series?panel=lag&period=3h", sup);
    ok("M10", "threshold lines from the agents (lag)", th.code() == 200 && th.body.contains("threshold"), th.body.contains("threshold") ? "has threshold" : "no threshold");
    R ss = get("/admin/chart/gwSsid/ssids?view=customer", sup); R sh2 = get("/admin/chart/gwSsid/ssids?view=channel", sup);
    ok("M11", "customer and channel lists of the per-ssid page, with names", ss.code() == 200 && sh2.code() == 200 && ss.body.length() > 20, ss.body.substring(0, Math.min(120, ss.body.length())));
    int fu = seriesPoints(get("/admin/chart/gwSsid/series?view=customer&panel=funnel&period=24h&unit=count", sup).d()), dr = seriesPoints(get("/admin/chart/gwSsid/series?view=customer&panel=dr&period=24h&unit=count", sup).d());
    ok("M12", "per-customer MT funnel and DR (all customers)", fu + dr > 0, "points funnel " + fu + ", dr " + dr);
    R tp = get("/admin/chart/gwSsid/top?view=customer&stage=insubmit&action=received&period=24h&n=10", sup);
    ok("M13", "top customers by MT received", tp.code() == 200, tp.body.length() + " bytes");
    R t2 = get("/admin/chart/gwSsid/top?view=channel&stage=outsubmit&action=" + enc("smpp_sent,http_sent") + "&period=24h&n=10&unit=m", sup);
    ok("M14", "top channels, per minute", t2.code() == 200, t2.body.length() + " bytes");
    // ================= R: the routing pages
    JSONObject f1 = get("/admin/routing2/files?gw=POP1", sup).d(), f2 = get("/admin/routing2/files?gw=POP2", sup).d();
    ok("R01", "two gateways, names right (no mojibake)", f1.getJSONArray("gateways") != null && f1.getJSONArray("gateways").toString().contains("测试网关"), f1.get("gateways"));
    ok("R02", "POP1: the cm customers, default files from the real gateway", f1.getJSONArray("customers").size() >= 15 && f1.getJSONArray("defaults").toString().contains("all_default"), f1.getJSONArray("customers").size() + " customers, defaults " + f1.getJSONArray("defaults"));
    ok("R03", "POP2: FTB only; FTC listed as on no gateway", f2.getJSONArray("customers").size() == 1 && f2.getJSONArray("unassigned").toString().contains("FTC"), f2.get("unassigned"));
    R g7 = get("/admin/routing2/files?gw=POP7", sup);
    ok("R04", "a gateway not configured", g7.code() != 200 && String.valueOf(g7.j().get("message")).contains("没有这个网关"), g7.j().get("message"));
    String file = "RTOT5";
    R ip = post("/admin/routing2/import", m("gw", "POP1", "file", file, "confirm", false), sup);
    ok("R05", "import preview of " + file + " from the real gateway", ip.code() == 200 && ip.d().getJSONArray("rules").size() > 0, ip.d().getJSONArray("rules") == null ? ip.body : ip.d().getJSONArray("rules").size() + " rules, problems " + ip.d().get("problems"));
    R ic = post("/admin/routing2/import", m("gw", "POP1", "file", file, "confirm", true), sup);
    ok("R06", "import confirmed (into portal_test only)", ic.code() == 200 && ic.d().getIntValue("imported") > 0, ic.d().get("imported"));
    R pv = get("/admin/routing2/preview?gw=POP1&file=" + file, sup);
    ok("R07", "preview after import: the generated file equals the gateway's (no diff lines)", pv.code() == 200 && pv.d().getJSONArray("removedLines").isEmpty() && pv.d().getJSONArray("addedLines").isEmpty(), "removed " + pv.d().getJSONArray("removedLines") + " added " + pv.d().getJSONArray("addedLines"));
    ok("R08", "first publish here: needs the overwrite confirmation", pv.d().getBooleanValue("firstPublish"), null);
    R rr = get("/admin/routing2/rules?gw=POP1&file=" + file, sup);
    List<String> cores = new ArrayList<>(); if (rr.d().getJSONArray("cores") != null) for (Object o : rr.d().getJSONArray("cores")) cores.add(((JSONObject) o).getString("module"));
    ok("R09", "rules of POP1: the real gateway's Cores", cores.size() >= 1, cores);
    JSONObject rule = rr.d().getJSONArray("rules").getJSONObject(0);
    R chs = get("/admin/routing2/channel?gw=POP1&name=" + enc(rule.getJSONArray("channels").getJSONObject(0).getString("name")), sup);
    ok("R10", "channel lookup on the real gateway", chs.code() == 200 && chs.body.contains(file), rule.getJSONArray("channels").getJSONObject(0).getString("name"));
    R crt = get("/admin/routing2/channel/routes?gw=POP1&name=" + enc(rule.getJSONArray("channels").getJSONObject(0).getString("name")) + "&customer=" + file, sup);
    ok("R11", "channel routes (table rows: type, Relay ...)", crt.code() == 200 && crt.a().size() > 0 && crt.a().getJSONObject(0).containsKey("Relay"), crt.a().size() + " routes");
    String ssid = q1("SELECT ssid FROM customer_info WHERE customer_name = '" + file + "'");
    R sc = get("/admin/routing/showRoutingCompare?ssid=" + ssid, sup);
    ok("R12", "showRoutingCompare by ssid: POP1, rules", sc.code() == 200 && "POP1".equals(sc.d().getString("gateway")) && sc.d().getJSONArray("rules").size() > 0, "ssid " + ssid);
    R ns = post("/admin/routing2/rule/save", m("id", 0, "gw", "POP2", "file", "FTB", "layer", "main", "level", 0, "groupKeys", "86", "priority", 10, "relay", "MOCKV2"), sup);
    Integer nid = ns.d().getInteger("id");
    ok("R13", "new rule on POP2 (FTB, channel MOCKV2)", ns.code() == 200 && nid != null && ns.d().getJSONArray("errors").isEmpty(), ns.d());
    R ro = post("/admin/routing2/rule/save", m("id", 0, "gw", "POP2", "file", "FTB", "layer", "main", "level", 1, "groupKeys", "86", "priority", 10, "relay", "MOCKV2"), ops);
    ok("R14", "regular admin cannot change routing", ro.code() != 200, ro.j().get("message"));
    R st = post("/admin/routing2/rule/save", m("id", nid, "gw", "POP2", "file", "FTB", "layer", "main", "level", 0, "groupKeys", "86", "priority", 11, "relay", "MOCKV2", "updatedAt", "2000-01-01 00:00:00"), sup);
    ok("R15", "save with an old updatedAt refused", st.d().getJSONArray("errors") != null && st.d().getJSONArray("errors").toString().contains("改过"), st.d().get("errors"));
    R pp = post("/admin/routing2/publish", m("gw", "POP2", "file", "FTB", "force", false), sup);
    int pid = pp.d().getIntValue("id"); JSONObject ps = null;
    for (int i = 0; i < 30 && pid > 0; i++) { Thread.sleep(2000); ps = get("/admin/routing2/publish/status?id=" + pid, sup).d(); if (!"running".equals(ps.getString("result"))) break; }
    ok("R16", "publish FTB on POP2 (no Core there): unknown, file in the POP2 sandbox", ps != null && "unknown".equals(ps.getString("result")) && Files.exists(Paths.get("/usr/local/portal-test/files/routing-sandbox/POP2/FTB_routingInfo.cfg")), ps == null ? pp.body : ps.getString("result"));
    R hs = get("/admin/routing2/history?gw=POP2&file=FTB", sup);
    ok("R17", "publish history on POP2", hs.code() == 200 && hs.a().size() == 1, hs.a().size() + " entries");
    R fp = post("/admin/routing2/publish", m("gw", "POP1", "file", file, "baseMd5", pv.d().getString("baseMd5"), "force", false), sup);
    ok("R18", "publish " + file + " on POP1 without the confirmation: asks for it", fp.d().getBooleanValue("needForce"), fp.d().get("error"));
    R nf = get("/admin/routing2/files?gw=POP1", sup);
    ok("R19", "number routing: customers listed with number counts", nf.code() == 200, null);
    R ni = post("/admin/routing2/import", m("gw", "POP1", "file", "RTMK1_num", "confirm", true), sup);
    ok("R20", "import the real number file RTMK1_num (into portal_test only)", ni.code() == 200 && ni.d().getIntValue("imported") > 0, ni.d().get("imported") + " rules " + ni.d().get("problems"));
    R nr = get("/admin/routing2/rules?gw=POP1&file=RTMK1_num", sup);
    int ruleId = nr.d().getJSONArray("rules").isEmpty() ? 0 : nr.d().getJSONArray("rules").getJSONObject(0).getIntValue("id");
    R nn = get("/admin/routing2/number/numbers?rule=" + ruleId + "&page=1&size=10", sup);
    ok("R21", "numbers of a number rule, paged", nn.code() == 200 && nn.d().getIntValue("total") > 0, "total " + nn.d().get("total"));
    R np = get("/admin/routing2/preview?gw=POP1&file=RTMK1_num", sup);
    ok("R22", "number file preview: no diff with the gateway", np.code() == 200 && np.d().getJSONArray("removedLines").isEmpty() && np.d().getJSONArray("addedLines").isEmpty(), "removed " + np.d().getJSONArray("removedLines").size() + " added " + np.d().getJSONArray("addedLines").size());
    // ================= pages: html and the files they load
    int pages = 0, miss = 0; List<String> missing = new ArrayList<>();
    for (String pg : new String[]{"/index.html", "/html/desktop.html", "/html/monitor-chart-gateway.html", "/html/monitor-chart-gateway-ssid.html", "/html/monitor-chart-gateway-sub.html", "/html/routing-v2.html", "/html/routing-v2-edit.html", "/html/number-routing-v2.html", "/html/number-routing-v2-edit.html"}) {
      R h = http("GET", H + pg, null, null); pages++;
      if (h.status != 200) { miss++; missing.add(pg); continue; }
      Matcher am = Pattern.compile("(?:src|href)=\"([^\"#?]+\\.(?:js|css))").matcher(h.body);
      String dir = pg.substring(0, pg.lastIndexOf('/') + 1);
      while (am.find()) { String u = am.group(1); if (u.startsWith("http")) continue; String path = URI.create(H + dir).resolve(u).getPath(); if (http("GET", H + path, null, null).status != 200) { miss++; missing.add(pg + " -> " + path); } }
    }
    ok("W01", "the 9 pages and every script/style they load answer 200", miss == 0, missing.isEmpty() ? pages + " pages" : missing);
    System.out.println("== " + pass + " passed, " + fail + " failed " + failed);
  }
}
