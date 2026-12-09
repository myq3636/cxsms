package com.liugh.service.impl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import com.liugh.entity.CountryInfo;
import com.liugh.service.routing2.RoutingText;

/** RoutingV2ServiceImpl 不连数据库、Redis 的部分：Rules 的解析（9.1）、加载结果、差异 */
public class RoutingV2ServiceStaticTest {

    @Test
    public void compareRulesFromRedis() {
        Map<String, String> main = new HashMap<String, String>();
        main.put("_file", "CCBSSID=8801");
        main.put("main:0:86:10", "{\"Relay\":\"81\",\"Sender\":\"bank\",\"Source\":\"CUST8801 A2PMainRouting #1\"}");
        main.put("main:0:852:10", "{\"Relay\":\"81\",\"Sender\":\"bank\",\"Source\":\"CUST8801 A2PMainRouting #1\"}");
        main.put("main:0:86:50", "{\"Relay\":\"81:70,82:30\",\"Source\":\"CUST8801 A2PMainRouting #2\"}");
        main.put("second:1:all:10", "{\"Relay\":\"81,82\",\"Source\":\"CUST8801 A2PSecBackupRouting #1\"}");
        main.put("number:0:8613800000000:1", "{\"Relay\":\"87\",\"Source\":\"CUST8801 A2PNumberRouting #1\"}");
        Map<Integer, String> names = new HashMap<Integer, String>();
        names.put(81, "V1");
        names.put(82, "V2");
        List<Map<String, Object>> r = RoutingV2ServiceImpl.compareRules(main, true, false, names, false);
        assertEquals(3, r.size());   // the number rule of the customer file skipped (a number file exists)
        Map<String, Object> first = null, weighted = null, sec = null;
        for (Map<String, Object> m : r) {
            if ("CUST8801 A2PMainRouting #1".equals(m.get("source"))) first = m;
            if ("CUST8801 A2PMainRouting #2".equals(m.get("source"))) weighted = m;
            if ("sec".equals(m.get("layer"))) sec = m;
        }
        assertEquals(Arrays.asList("852", "86"), first.get("groups"));
        assertEquals("bank", first.get("sender"));
        assertEquals("{mode=weight, vendors=[{ssid=81, name=V1, ratio=70}, {ssid=82, name=V2, ratio=30}]}", weighted.get("relay").toString());
        assertEquals(1, sec.get("level"));
        assertTrue(sec.get("relay").toString().contains("mode=rr"));
        assertTrue(sec.get("relay").toString().contains("ratio=null"));

        Map<String, String> num = new HashMap<String, String>();
        num.put("number:0:8613800000001:1", "{\"Relay\":\"87\",\"Source\":\"CUST8801_num A2PNumberRouting #1\"}");
        num.put("number:0:8613800000002:1", "{\"Relay\":\"87\",\"Source\":\"CUST8801_num A2PNumberRouting #1\"}");
        List<Map<String, Object>> n = RoutingV2ServiceImpl.compareRules(num, false, true, names, false);
        assertEquals(2, n.get(0).get("numberCount"));
        assertFalse(n.get(0).containsKey("numbers"));
        assertEquals(Arrays.asList("8613800000001", "8613800000002"), RoutingV2ServiceImpl.compareRules(num, false, true, names, true).get(0).get("numbers"));
        assertTrue(n.get(0).get("relay").toString().contains("ratio=100"));
    }

    @Test
    public void loadResult() {
        assertEquals("no CCBSSID", RoutingV2ServiceImpl.failedOf("CUST1:empty routing file;CUST8888_num:no CCBSSID", "CUST8888_num"));
        assertNull(RoutingV2ServiceImpl.failedOf("CUST8888_num:no CCBSSID", "CUST8888"));
        assertNull(RoutingV2ServiceImpl.failedOf("", "CUST8888"));
        Map<String, String> before = new HashMap<String, String>(), now = new HashMap<String, String>();
        before.put("routing.loadedAt", "2026-12-01 10:00:00.000+0800");
        now.put("routing.loadedAt", "2026-12-01 10:00:00.000+0800");
        assertFalse(RoutingV2ServiceImpl.changed(now, before, "routing.loadedAt"));
        now.put("routing.loadedAt", "2026-12-01 10:00:05.000+0800");
        assertTrue(RoutingV2ServiceImpl.changed(now, before, "routing.loadedAt"));
        assertFalse(RoutingV2ServiceImpl.changed(now, before, "routing.failedAt"));
    }

    @Test
    public void helpers() {
        assertEquals(Arrays.asList(81, -1), RoutingV2ServiceImpl.ssids("81:70,-1:30"));
        assertEquals("number/CUST1_num_routingInfo.cfg", RoutingV2ServiceImpl.relPath("CUST1_num"));
        assertEquals("CUST1_routingInfo.cfg", RoutingV2ServiceImpl.relPath("CUST1"));
        assertEquals("CUST1", RoutingV2ServiceImpl.customerOf("CUST1_num"));
        assertEquals("routingNumber", RoutingV2ServiceImpl.kind("CUST1_num"));
        assertEquals("routingInfoCoreEngine2.Rules:CUST1", RoutingV2ServiceImpl.rulesKey("CoreEngine2:0", "CUST1"));
        Map<String, CountryInfo> c = new HashMap<String, CountryInfo>();
        c.put("86", new CountryInfo());
        c.put("852", new CountryInfo());
        c.put("1", new CountryInfo());
        assertEquals("86", RoutingV2ServiceImpl.countryCode("8613800000000", c));
        assertEquals("852", RoutingV2ServiceImpl.countryCode("85212345678", c));
        assertEquals("1", RoutingV2ServiceImpl.countryCode("14155550000", c));
        assertNull(RoutingV2ServiceImpl.countryCode("44", c));
        // 差异：同一条规则写法不同算相同
        assertEquals(RoutingV2ServiceImpl.lineKey("A2PMainRouting: (Priority=10,PhonePrefix=86;852,Relay=V1)"),
                RoutingV2ServiceImpl.lineKey("A2PMainRouting:(relay=V1,PhonePrefix=852;86,Priority=10)"));
        Map<String, String> lines = RoutingText.lines("CCBSSID: 1\nA2PMainRouting: (Priority=10,PhonePrefix=86,Relay=V1);(Priority=20,PhonePrefix=all,Relay=V2)\n");
        assertEquals(Arrays.asList("CCBSSID: 1", "A2PMainRouting: (Priority=10,PhonePrefix=86,Relay=V1)", "A2PMainRouting: (Priority=20,PhonePrefix=all,Relay=V2)"),
                RoutingV2ServiceImpl.rawLines(lines));
    }
}
