import java.nio.file.*; import java.sql.*; import java.util.*;
import com.alibaba.fastjson.*; import redis.clients.jedis.Jedis;

/** test data for /usr/local/portal-test (docs/Portal测试环境说明.md): customers from the test gateway's cm (read only),
 *  countries and prices from the routing preview's test files, the gateway metrics copied from gwm_preview */
public class Seed {
  public static void main(String[] a) throws Exception {
    String url = "jdbc:mysql://172.19.4.38:3306/portal_test?useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=utf8";
    try (Connection c = DriverManager.getConnection(url, System.getenv("DBU"), System.getenv("DB_PASSWORD")); Jedis j = new Jedis("172.19.4.38", 8386)) {
      j.auth(System.getenv("REDIS_PASSWORD"));
      String core = null; for (String m : j.smembers("config:effective:modules")) if (m.startsWith("CoreEngine")) { core = m; break; }
      String v = j.hget("config:files:" + core, "cm.version");
      Map<String, String> cm = j.hgetAll("config:file:cm:" + v);
      int cust = 0, vend = 0;
      try (PreparedStatement p = c.prepareStatement("INSERT INTO customer_info (ssid, customer_name, role, ename, cname, valid, mo, site) VALUES (?, ?, ?, ?, ?, 1, 0, ?)")) {
        for (Map.Entry<String, String> e : new TreeMap<>(cm).entrySet()) {
          JSONObject o = JSON.parseObject(e.getValue()); String ssid = null, role = "";
          for (String k : o.keySet()) { if ("CCBSSID".equalsIgnoreCase(k)) ssid = o.getString(k); if ("Role".equalsIgnoreCase(k)) role = o.getString(k); }
          if (ssid == null) continue;
          boolean vendor = com.liugh.entity.CustomerInfo.isChannelRole(role);   // vendor or blackhole
          p.setString(1, ssid.trim()); p.setString(2, e.getKey()); p.setString(3, vendor ? role.toLowerCase() : "customer"); p.setString(4, e.getKey()); p.setString(5, e.getKey()); p.setString(6, "POP1");
          p.executeUpdate(); if (vendor) vend++; else cust++;
        }
        for (String[] x : new String[][]{{"9802", "FTB", "customer", "POP2"}, {"9803", "FTC", "customer", ""}, {"9902", "MOCKV2", "vendor", ""}}) {
          p.setString(1, x[0]); p.setString(2, x[1]); p.setString(3, x[2]); p.setString(4, x[1]); p.setString(5, x[1]); p.setString(6, x[3]); p.executeUpdate();
        }
      }
      System.out.println("customer_info: " + cust + " customers, " + vend + " channels from cm " + v.substring(0, 8) + " (site POP1), + FTB (POP2), FTC (none), MOCKV2 (channel, no site)");
      int n = 0;
      try (PreparedStatement p = c.prepareStatement("INSERT INTO country_info (country_code, name, sn, csn, cname) VALUES (?, ?, ?, ?, ?)")) {
        for (String l : Files.readAllLines(Paths.get("/usr/local/routing-preview/countries.txt"))) {
          if (l.startsWith("#") || l.trim().isEmpty()) continue; String[] f = l.split("\\|");
          p.setString(1, f[0]); p.setString(2, f[1]); p.setString(3, f[2]); p.setString(4, f[1]); p.setString(5, f[1]); p.executeUpdate(); n++;
        }
      }
      int m = 0;
      try (PreparedStatement p = c.prepareStatement("INSERT INTO unit_price_routing (ssid, country_code, sn, unit, way) VALUES (?, ?, ?, ?, 1)")) {
        for (String l : Files.readAllLines(Paths.get("/usr/local/routing-preview/prices.txt"))) {
          if (l.startsWith("#") || l.trim().isEmpty()) continue; String[] f = l.split("\\|");
          p.setInt(1, Integer.parseInt(f[0])); p.setString(2, f[1]); p.setString(3, f[2]); p.setString(4, f[3]); p.executeUpdate(); m++;
        }
      }
      System.out.println("country_info " + n + ", unit_price_routing " + m + " (the routing preview's test files)");
      // the gateway metrics: a copy of gwm_preview (read only), the columns both have
      try (Statement s = c.createStatement()) {
        ResultSet t = s.executeQuery("SELECT table_name FROM information_schema.tables WHERE table_schema = 'gwm_preview' AND table_name LIKE 'gw\\_%'");
        List<String> tables = new ArrayList<>(); while (t.next()) tables.add(t.getString(1));
        for (String tb : tables) {
          ResultSet cols = c.createStatement().executeQuery("SELECT a.column_name FROM information_schema.columns a JOIN information_schema.columns b ON b.table_schema = 'portal_test' AND b.table_name = a.table_name AND b.column_name = a.column_name WHERE a.table_schema = 'gwm_preview' AND a.table_name = '" + tb + "' ORDER BY a.ordinal_position");
          List<String> cl = new ArrayList<>(); while (cols.next()) cl.add("`" + cols.getString(1) + "`");
          if (cl.isEmpty()) { System.out.println("  " + tb + ": not in portal_test"); continue; }
          int rows = s.executeUpdate("INSERT INTO portal_test." + tb + " (" + String.join(",", cl) + ") SELECT " + String.join(",", cl) + " FROM gwm_preview." + tb);
          System.out.println("  " + tb + ": " + rows + " rows");
        }
      }
      String upw = new String(Files.readAllBytes(Paths.get("/usr/local/portal-test/client.pw"))).trim();
      try (PreparedStatement p = c.prepareStatement("INSERT INTO user_info (username, password, mac_info) VALUES ('client@test.local', ?, 'aa:bb')")) { p.setString(1, upw); p.executeUpdate(); }
      System.out.println("user_info: client@test.local");
    }
  }
}
