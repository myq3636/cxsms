package com.liugh.routing2;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.Test;

import com.liugh.entity.RoutingRule;
import com.liugh.service.routing2.RoutingText;
import com.liugh.service.routing2.RuleChecker;

/** docs/Portal新版路由页面设计.md 第 6.1、7、8 节和 P-01～P-12、P-08b、P-19、P-20 的文本部分 */
public class RoutingTextTest {

    static RoutingRule rule(String layer, int level, String groups, int priority, String relay) {
        RoutingRule r = new RoutingRule();
        r.setLayer(layer);
        r.setLevel(level);
        r.setGroupKeys(groups);
        r.setPriority(priority);
        r.setRelay(relay);
        r.setTemplateBySender(0);
        return r;
    }

    static final Set<String> CH = new HashSet<String>(Arrays.asList("V1", "V2", "V3", "V4", "V9", "C"));

    static List<String> errors(RoutingRule r, boolean numbers, RoutingRule... others) {
        List<String> e = new ArrayList<String>(), w = new ArrayList<String>();
        RuleChecker.check(r, numbers, Arrays.asList(others), CH, e, w);
        return e;
    }

    @Test
    public void configNames() {
        assertEquals("A2PMainRouting", RoutingText.configName("main", 0));
        assertEquals("A2PBackupRouting", RoutingText.configName("main", 1));
        assertEquals("A2PBackup2Routing", RoutingText.configName("main", 2));
        assertEquals("A2PBackup10Routing", RoutingText.configName("main", 10));
        assertEquals("A2POPRouting", RoutingText.configName("op", 0));
        assertEquals("A2POPBackup3Routing", RoutingText.configName("op", 3));
        assertEquals("A2PSecRouting", RoutingText.configName("sec", 0));
        assertEquals("A2PSecBackupRouting", RoutingText.configName("sec", 1));
        assertEquals("A2PNumberRouting", RoutingText.configName("number", 0));
        for (String layer : new String[] { "main", "op", "sec" }) {
            for (int level = 0; level <= 10; level++) {
                Object[] ll = RoutingText.layerLevel(RoutingText.configName(layer, level));
                assertEquals(layer, ll[0]);
                assertEquals(level, ll[1]);
            }
        }
        assertNull(RoutingText.layerLevel("A2PBackup1Routing"));
        assertNull(RoutingText.layerLevel("A2PBackup11Routing"));
        assertNull(RoutingText.layerLevel("A2PRoutingRelay"));
    }

    @Test
    public void fileText() {
        RoutingRule a = rule("main", 0, "86", 50, "V1:70,V2:30");
        RoutingRule b = rule("main", 0, "86138", 10, "C");
        b.setExcludeSender("BANK;PAY");
        b.setRemark("cheap");
        RoutingRule c = rule("main", 1, "all", 10, "V9");
        RoutingRule d = rule("op", 0, "860001", 10, "V3");
        d.setSender("BANK");
        RoutingRule t = rule("main", 0, "852", 20, "V4");
        t.setTemplateId("tplA");
        t.setSender("BANK");
        t.setTemplateBySender(1);
        String text = RoutingText.fileText("generated", 8801, Arrays.asList(c, a, b, d, t));
        assertEquals("# generated\nCCBSSID: 8801\n"
                + "A2POPRouting: (Priority=10,Opid=860001,Sender=BANK,Relay=V3)\n"
                + "# cheap\nA2PMainRouting: (Priority=10,PhonePrefix=86138,ExcludeSender=BANK;PAY,Relay=C)\n"
                + "A2PMainRouting: (Priority=20,PhonePrefix=852,Sender=BANK,ReplaceContentByTemplate=tplA,IsReplaceTemplateBySender=true,Relay=V4)\n"
                + "A2PMainRouting: (Priority=50,PhonePrefix=86,Relay=V1:70,V2:30)\n"
                + "A2PBackupRouting: (Priority=10,PhonePrefix=all,Relay=V9)\n", text);
        assertFalse(RoutingText.fileText(null, 0, Arrays.asList(a)).contains("CCBSSID"));

        // 解析回来，规则相同（P-19）
        List<String> notes = new ArrayList<String>();
        List<RoutingRule> back = RoutingText.parse(RoutingText.lines(text), false, notes);
        assertEquals(5, back.size());
        assertTrue(notes.isEmpty());
        assertEquals(RoutingText.normalize(RoutingText.lines(text)),
                RoutingText.normalize(RoutingText.lines(RoutingText.fileText("x", 8801, back))));
    }

    @Test
    public void numbersOneLinePer200() {
        RoutingRule n = rule("number", 0, null, 1, "V7");
        List<String> nums = new ArrayList<String>();
        for (int i = 0; i < 12380; i++) nums.add(String.valueOf(8613800000000L + i));
        n.setNumbers(nums);
        String text = RoutingText.fileText(null, 8801, Arrays.asList(n));
        String[] lines = text.split("\n");
        assertEquals(1 + 62, lines.length);
        assertTrue(lines[1].startsWith("A2PNumberRouting: (Priority=1,Number=8613800000000;8613800000001;"));
        assertTrue(lines[1].endsWith(";8613800000199,Relay=V7)"));
        List<RoutingRule> back = RoutingText.parse(RoutingText.lines(text), true, new ArrayList<String>());
        int total = 0;
        for (RoutingRule r : back) total += r.getNumbers().size();
        assertEquals(12380, total);
        // 号码文件只取号码层，客户文件不取号码层
        assertTrue(RoutingText.parse(RoutingText.lines(text), false, new ArrayList<String>()).isEmpty());
    }

    @Test
    public void parseTextKeepsRemarksAndMergesNumberLines() {
        RoutingRule m = rule("main", 2, "86", 10, "V3");
        m.setRemark("backup 2 for OTP");
        RoutingRule n = rule("number", 0, null, 1, "V7");
        n.setRemark("test numbers");
        List<String> nums = new ArrayList<String>();
        for (int i = 0; i < 450; i++) nums.add(String.valueOf(8613800000000L + i));
        n.setNumbers(nums);
        String text = RoutingText.fileText("generated by portal 2026-12-01 10:00:00 rt. Do not edit by hand", 8801, Arrays.asList(m));
        List<RoutingRule> back = RoutingText.parseText(text, false, new ArrayList<String>());
        assertEquals(1, back.size());
        assertEquals("backup 2 for OTP", back.get(0).getRemark());
        assertEquals(text, RoutingText.fileText("generated by portal 2026-12-01 10:00:00 rt. Do not edit by hand", 8801, back));
        String numText = RoutingText.fileText(null, 8801, Arrays.asList(n));
        assertEquals(1 + 1 + 3, numText.split("\n").length);   // CCBSSID, the remark, 3 lines of numbers
        List<RoutingRule> nb = RoutingText.parseText(numText, true, new ArrayList<String>());
        assertEquals(1, nb.size());
        assertEquals(450, nb.get(0).getNumbers().size());
        assertEquals("test numbers", nb.get(0).getRemark());
        // the same through the merged lines (Redis config:file) too
        assertEquals(1, RoutingText.parse(RoutingText.lines(numText), true, new ArrayList<String>()).size());
    }

    @Test
    public void oldNamesConverted() {
        String text = "CCBSSID:783\n#A2PRoutingRelay:(PhonePrefix=98,Relay=X)\n"
                + "A2PRoutingRelay:(PhonePrefix=20,Relay=SyniverseV:55,BlackholeV:45)\n"
                + "A2PSenderRoutingRelay:(PhonePrefix=86,Sender=1234;abc,Relay=SMS11_SMS)\n"
                + "A2PContentKeywordRoutingRelay:(PhonePrefix=89,KeywordId=id1, Relay=SMS7_SMS)\n"
                + "A2PBackupRoutingRelay:(PhonePrefix=20,Relay=V2)\n"
                + "A2PBackupRoutingRelay1:(PhonePrefix=20,Relay=V3)\n"
                + "A2POPRoutingRelay:(Opid=910246,Priority=10,Relay=5:80,30:20)\n"
                + "A2PNumberRoutingRelay:(Number=919276061567;919276061565,Priority=10,Relay=89)\n"
                + "A2PContentRoutingRelay:(PhonePrefix=1,Relay=V1)\n";
        List<String> notes = new ArrayList<String>();
        List<RoutingRule> r = RoutingText.parse(RoutingText.lines(text), false, notes);
        assertEquals(6, r.size());
        assertEquals("main", r.get(0).getLayer());
        assertEquals(Integer.valueOf(30), r.get(0).getPriority());
        assertEquals("SyniverseV:55,BlackholeV:45", r.get(0).getRelay());
        assertEquals(Integer.valueOf(10), r.get(1).getPriority());
        assertEquals("1234;abc", r.get(1).getSender());
        assertEquals(Integer.valueOf(20), r.get(2).getPriority());
        assertEquals("id1", r.get(2).getKeywordId());
        assertEquals(Integer.valueOf(1), r.get(3).getLevel());
        assertEquals(Integer.valueOf(2), r.get(4).getLevel());
        assertEquals("op", r.get(5).getLayer());
        assertEquals("5:80,30:20", r.get(5).getRelay());
        assertEquals(7, notes.size());   // 6 converted, A2PContentRoutingRelay not a route
        List<RoutingRule> num = RoutingText.parse(RoutingText.lines(text), true, new ArrayList<String>());
        assertEquals(1, num.size());
        assertEquals(Arrays.asList("919276061567", "919276061565"), num.get(0).getNumbers());
        assertEquals(Integer.valueOf(10), num.get(0).getPriority());
    }

    @Test
    public void normalizeIgnoresLayout() {
        Map<String, String> a = RoutingText.lines("CCBSSID: 1\nA2PMainRouting: (Priority=10,PhonePrefix=86;852,Sender=BANK,Relay=V1)\n# x\n"
                + "A2PMainRouting: (Priority=20,PhonePrefix=all,Relay=V2)\n");
        Map<String, String> b = RoutingText.lines("CCBSSID:1\nA2PMainRouting:(relay=V2,PhonePrefix=all,Priority=20);(Priority=10,PhonePrefix=852;86,Sender=bank,Relay=V1)\n");
        assertEquals(RoutingText.normalize(a), RoutingText.normalize(b));
        Map<String, String> c = RoutingText.lines("CCBSSID:1\nA2PMainRouting:(Priority=20,PhonePrefix=all,Relay=V3);(Priority=10,PhonePrefix=852;86,Sender=bank,Relay=V1)\n");
        assertFalse(RoutingText.normalize(a).equals(RoutingText.normalize(c)));
    }

    @Test
    public void checks() {
        assertTrue(errors(rule("main", 0, "86", 10, "V1"), false).isEmpty());
        assertFalse(errors(rule("main", 0, "86", 0, "V1"), false).isEmpty());
        assertFalse(errors(rule("main", 0, "86", 101, "V1"), false).isEmpty());
        // P-02 / P-03 同组同优先级
        assertFalse(errors(rule("main", 0, "86", 10, "V1"), false, rule("main", 0, "86", 10, "V2")).isEmpty());
        assertFalse(errors(rule("main", 0, "86;852", 10, "V1"), false, rule("main", 0, "852", 10, "V2")).isEmpty());
        assertTrue(errors(rule("main", 0, "86", 10, "V1"), false, rule("main", 1, "86", 10, "V2"), rule("main", 0, "7", 10, "V2")).isEmpty());
        // 通道
        assertFalse(errors(rule("main", 0, "86", 10, "VX"), false).isEmpty());
        assertFalse(errors(rule("main", 0, "86", 10, "V1:70,V2"), false).isEmpty());
        assertFalse(errors(rule("main", 0, "86", 10, "V1;V2"), false).isEmpty());
        assertTrue(errors(rule("main", 0, "86", 10, "V1:70,V2:30"), false).isEmpty());
        assertTrue(errors(rule("main", 0, "86", 10, "V1,V2"), false).isEmpty());
        // P-10 发送方和排除发送方
        RoutingRule s = rule("main", 0, "86", 10, "V1");
        s.setSender("BANK");
        s.setExcludeSender("bank");
        assertFalse(errors(s, false).isEmpty());
        // P-11 排除号段
        RoutingRule x = rule("main", 0, "86", 10, "V1");
        x.setExcludePhonePrefix("852");
        assertFalse(errors(x, false).isEmpty());
        x.setExcludePhonePrefix("86170");
        assertTrue(errors(x, false).isEmpty());
        // 层和文件
        assertFalse(errors(rule("number", 0, null, 1, "V1"), false).isEmpty());
        assertFalse(errors(rule("main", 0, "86", 1, "V1"), true).isEmpty());
        assertFalse(errors(rule("number", 1, null, 1, "V1"), true).isEmpty());
        assertFalse(errors(rule("op", 0, "86000a", 1, "V1"), false).isEmpty());
        assertTrue(errors(rule("op", 0, "860001;-2", 1, "V1"), false).isEmpty());
        assertFalse(errors(rule("main", 0, "86,852", 1, "V1"), false).isEmpty());
        // 只有备份没有主路由：提示不拦
        List<String> e = new ArrayList<String>(), w = new ArrayList<String>();
        RuleChecker.check(rule("main", 1, "86", 10, "V1"), false, new ArrayList<RoutingRule>(), CH, e, w);
        assertTrue(e.isEmpty());
        assertEquals(1, w.size());
    }

    @Test
    public void numbersCleaned() {
        List<String> bad = new ArrayList<String>();
        List<String> ok = RuleChecker.numbers(Arrays.asList("+8613800000001", "8613800000001", " 8613800000002 ", "86138abc", "", "12"), bad);
        assertEquals(Arrays.asList("8613800000001", "8613800000002"), ok);
        assertEquals(Arrays.asList("86138abc", "12"), bad);
    }
}
