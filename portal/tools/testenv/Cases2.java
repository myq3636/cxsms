import java.io.*; import java.net.*; import java.nio.charset.StandardCharsets; import java.nio.file.*; import java.sql.*; import java.text.SimpleDateFormat; import java.util.*; import java.util.regex.*;
import com.alibaba.fastjson.*;

/** test cases on the test Portal (docs/Portal测试环境说明.md): through its nginx, as the pages call it */
public class Cases2 {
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
    String sup = post("/admin/admin/login", m("username", acc.get("super")[0], "password", acc.get("super")[1]), null).d().getString("token");
    // a customer file on POP1 whose channels are all known
    String file = null;
    for (String f : new String[]{"RoutTexter1C", "RoutTexter5C", "RTOT6", "RTMK1", "JXTEST"}) {
      R ip = post("/admin/routing2/import", m("gw", "POP1", "file", f, "confirm", false), sup);
      if (ip.code() == 200 && ip.d().getJSONArray("rules") != null && ip.d().getJSONArray("rules").size() > 0 && ip.d().getJSONArray("problems").isEmpty()) { file = f; break; }
      System.out.println("  " + f + ": " + (ip.d().getJSONArray("problems") == null ? ip.body : ip.d().getJSONArray("problems")));
    }
    ok("R18a", "a POP1 customer file with every channel known", file != null, file);
    if (file == null) { System.out.println("== " + pass + " passed, " + fail + " failed " + failed); return; }
    Path real = Paths.get("/usr/local/a2p/conf/routing/" + file + "_routingInfo.cfg");
    String before = Files.exists(real) ? new String(Files.readAllBytes(real)) : null;
    post("/admin/routing2/import", m("gw", "POP1", "file", file, "confirm", true), sup);
    JSONObject pv = get("/admin/routing2/preview?gw=POP1&file=" + file, sup).d();
    ok("R18b", "preview: no problems, no diff with the gateway, first publish", pv.getJSONArray("problems").isEmpty() && pv.getJSONArray("removedLines").isEmpty() && pv.getJSONArray("addedLines").isEmpty() && pv.getBooleanValue("firstPublish"), "problems " + pv.get("problems"));
    R nf = post("/admin/routing2/publish", m("gw", "POP1", "file", file, "baseMd5", pv.getString("baseMd5"), "force", false), sup);
    ok("R18c", "publish without the confirmation: asks for it", nf.d().getBooleanValue("needForce"), nf.d().get("error"));
    R pf = post("/admin/routing2/publish", m("gw", "POP1", "file", file, "baseMd5", pv.getString("baseMd5"), "force", true), sup);
    int pid = pf.d().getIntValue("id"); JSONObject ps = null;
    for (int i = 0; i < 40 && pid > 0; i++) { Thread.sleep(2000); ps = get("/admin/routing2/publish/status?id=" + pid, sup).d(); if (!"running".equals(ps.getString("result"))) break; }
    Path sb = Paths.get("/usr/local/portal-test/files/routing-sandbox/POP1/" + file + "_routingInfo.cfg");
    ok("R18d", "publish with it: written to the POP1 sandbox, no reload, ends in timeout", ps != null && "timeout".equals(ps.getString("result")) && Files.exists(sb), ps == null ? pf.body : ps.getString("result") + " | " + ps.getString("detail"));
    String after = Files.exists(real) ? new String(Files.readAllBytes(real)) : null;
    ok("R18e", "the test gateway's real " + file + " file not changed", java.util.Objects.equals(before, after), before == null ? "no real file" : before.length() + " bytes");
    String sbText = Files.exists(sb) ? new String(Files.readAllBytes(sb)) : "";
    ok("R18f", "the sandbox file: generated by portal, with CCBSSID", sbText.startsWith("# generated by portal") && sbText.contains("CCBSSID"), sbText.split("\n")[0]);
    System.out.println("== " + pass + " passed, " + fail + " failed " + failed);
  }
}
