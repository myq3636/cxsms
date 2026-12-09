package com.liugh.service.routing2;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.liugh.entity.RoutingRule;

/**
 * 新版路由文件的文本（网关《路由配置说明》第 1、10 节）：生成文件、解析文件（含旧配置名的转换）、规范化比较。
 * 不依赖 Spring 和数据库。
 */
public final class RoutingText {

    /** 层，按匹配顺序 */
    public static final List<String> LAYERS = Collections.unmodifiableList(Arrays.asList("sec", "number", "op", "main"));
    public static final int MAX_LEVEL = 10;
    /** 号码规则每行的号码数（docs/Portal新版路由页面设计.md 5.4） */
    public static final int NUMBERS_PER_LINE = 200;
    public static final String ALL = "all";
    public static final String NUMBER_FILE_SUFFIX = "_num";
    public static final String DEFAULT_FILE_SUFFIX = "_default";

    private static final Pattern NAME = Pattern.compile("(?i)A2P(Sec|OP)?(Main|Number|Backup(\\d*))?Routing");
    private static final Pattern OLD_NAME = Pattern.compile("(?i)A2P(\\w*?)RoutingRelay(\\d*)");
    /** 属性的标准写法（文件里不区分大小写） */
    private static final String[] ATTRS = { "Priority", "PhonePrefix", "Number", "Opid", "Sender", "KeywordId", "ExcludeSender",
            "ExcludeKeywordId", "ExcludePhonePrefix", "ReplaceContentByTemplate", "IsReplaceTemplateBySender", "Relay" };

    private RoutingText() {
    }

    // ---- 配置名 ----

    /** 层 + 级 → 配置名：备份 1 级是 ...BackupRouting，2 级起 ...Backup2Routing */
    public static String configName(String layer, int level) {
        if ("number".equals(layer)) {
            return "A2PNumberRouting";
        }
        String p = "sec".equals(layer) ? "Sec" : "op".equals(layer) ? "OP" : "";
        if (level == 0) {
            return "A2P" + p + ("".equals(p) ? "Main" : "") + "Routing";
        }
        return "A2P" + p + "Backup" + (level == 1 ? "" : String.valueOf(level)) + "Routing";
    }

    /** 新配置名 → {层, 级}；不是新配置名或级别不支持时 null */
    public static Object[] layerLevel(String name) {
        Matcher m = NAME.matcher(name.trim());
        if (!m.matches()) {
            return null;
        }
        String prefix = m.group(1), kind = m.group(2);
        String layer = prefix == null ? "main" : "OP".equalsIgnoreCase(prefix) ? "op" : "sec";
        if (kind == null) {
            return prefix == null ? null : new Object[] { layer, 0 };
        }
        if ("Main".equalsIgnoreCase(kind)) {
            return prefix == null ? new Object[] { "main", 0 } : null;
        }
        if ("Number".equalsIgnoreCase(kind)) {
            return prefix == null ? new Object[] { "number", 0 } : null;
        }
        String n = m.group(3);
        if ("1".equals(n)) {
            return null;
        }
        int level = n == null || n.isEmpty() ? 1 : Integer.parseInt(n);
        return level < 1 || level > MAX_LEVEL ? null : new Object[] { layer, level };
    }

    // ---- 生成 ----

    /** 一条规则；号码层用 numbers（这一行的号码） */
    public static String ruleText(RoutingRule r, List<String> numbers) {
        StringBuilder b = new StringBuilder("(Priority=").append(r.getPriority());
        if ("number".equals(r.getLayer())) {
            b.append(",Number=").append(String.join(";", numbers));
        } else if ("op".equals(r.getLayer())) {
            b.append(",Opid=").append(r.getGroupKeys());
        } else {
            b.append(",PhonePrefix=").append(r.getGroupKeys() == null || r.getGroupKeys().isEmpty() ? ALL : r.getGroupKeys());
        }
        attr(b, "Sender", r.getSender());
        attr(b, "KeywordId", r.getKeywordId());
        attr(b, "ExcludeSender", r.getExcludeSender());
        attr(b, "ExcludeKeywordId", r.getExcludeKeywordId());
        attr(b, "ExcludePhonePrefix", r.getExcludePhonePrefix());
        attr(b, "ReplaceContentByTemplate", r.getTemplateId());
        if (r.getTemplateId() != null && !r.getTemplateId().isEmpty() && r.getTemplateBySender() != null && r.getTemplateBySender() == 1) {
            b.append(",IsReplaceTemplateBySender=true");
        }
        return b.append(",Relay=").append(r.getRelay()).append(')').toString();
    }

    private static void attr(StringBuilder b, String name, String v) {
        if (v != null && !v.trim().isEmpty()) {
            b.append(',').append(name).append('=').append(v.trim());
        }
    }

    /**
     * 整个文件：头部注释、CCBSSID（默认路由文件不写）、一条规则一行（号码规则每 200 个号码一行），
     * 行的顺序 = 匹配顺序（层 → 级 → 分组 → 优先级）。rules 不含已标记删除的。
     */
    public static String fileText(String header, int ossid, List<RoutingRule> rules) {
        StringBuilder b = new StringBuilder();
        if (header != null) {
            b.append("# ").append(header).append('\n');
        }
        if (ossid > 0) {
            b.append("CCBSSID: ").append(ossid).append('\n');
        }
        List<RoutingRule> sorted = new ArrayList<RoutingRule>(rules);
        Collections.sort(sorted, ORDER);
        for (RoutingRule r : sorted) {
            if (r.getRemark() != null && !r.getRemark().trim().isEmpty()) {
                b.append("# ").append(r.getRemark().trim().replace('\n', ' ')).append('\n');
            }
            String name = configName(r.getLayer(), r.getLevel());
            if ("number".equals(r.getLayer())) {
                List<String> nums = new ArrayList<String>(new TreeSet<String>(r.getNumbers() == null ? Collections.<String>emptyList() : r.getNumbers()));
                for (int i = 0; i < nums.size(); i += NUMBERS_PER_LINE) {
                    b.append(name).append(": ").append(ruleText(r, nums.subList(i, Math.min(nums.size(), i + NUMBERS_PER_LINE)))).append('\n');
                }
            } else {
                b.append(name).append(": ").append(ruleText(r, null)).append('\n');
            }
        }
        return b.toString();
    }

    /** 匹配顺序：层 → 级 → 分组（前缀长的先、all 最后；运营商具体 → 国家级 → -2）→ 优先级 */
    public static final Comparator<RoutingRule> ORDER = new Comparator<RoutingRule>() {
        public int compare(RoutingRule a, RoutingRule b) {
            int c = Integer.compare(LAYERS.indexOf(a.getLayer()), LAYERS.indexOf(b.getLayer()));
            if (c == 0) c = Integer.compare(a.getLevel(), b.getLevel());
            if (c == 0) c = Integer.compare(groupRank(b), groupRank(a));
            if (c == 0) c = String.valueOf(firstGroup(a)).compareTo(String.valueOf(firstGroup(b)));
            if (c == 0) c = Integer.compare(a.getPriority(), b.getPriority());
            if (c == 0 && a.getId() != null && b.getId() != null) c = Integer.compare(a.getId(), b.getId());
            return c;
        }
    };

    static String firstGroup(RoutingRule r) {
        List<String> g = list(r.getGroupKeys());
        return g.isEmpty() ? ALL : g.get(0);
    }

    /** 越具体越大 */
    static int groupRank(RoutingRule r) {
        String g = firstGroup(r);
        if ("op".equals(r.getLayer())) {
            try {
                int op = Integer.parseInt(g);
                return op < 0 ? 0 : op % 10000 == 0 ? 1 : 2;
            } catch (NumberFormatException e) {
                return 0;
            }
        }
        return ALL.equalsIgnoreCase(g) ? 0 : g.length();
    }

    // ---- 解析 ----

    /** 文件文本 → 配置名 → 值（同名多行用 ; 接起来，和网关一样）；注释、空行、CCBSSID 以外的非路由行保留在结果里 */
    public static Map<String, String> lines(String text) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (String line : text.split("\r?\n")) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            int i = line.indexOf(':');
            if (i <= 0) {
                continue;
            }
            String k = line.substring(0, i).trim(), v = line.substring(i + 1).trim();
            String old = out.get(k);
            out.put(k, old == null ? v : old + ";" + v);
        }
        return out;
    }

    /** 一个值里的各条规则（每条在一对括号里），每条：属性名（标准写法）→ 值；Relay 里的逗号并回前一个属性 */
    public static List<Map<String, String>> groups(String value) {
        List<Map<String, String>> out = new ArrayList<Map<String, String>>();
        int depth = 0, start = -1;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '(') {
                if (depth++ == 0) start = i + 1;
            } else if (c == ')' && depth > 0) {
                if (--depth == 0) out.add(attrs(value.substring(start, i)));
            }
        }
        return out;
    }

    static Map<String, String> attrs(String body) {
        Map<String, String> a = new LinkedHashMap<String, String>();
        String last = null;
        for (String token : body.split(",")) {
            int eq = token.indexOf('=');
            if (eq < 0) {
                if (last != null && !token.trim().isEmpty()) {
                    a.put(last, a.get(last) + "," + token.trim());
                }
                continue;
            }
            last = canonical(token.substring(0, eq).trim());
            a.put(last, token.substring(eq + 1).trim());
        }
        return a;
    }

    static String canonical(String name) {
        for (String s : ATTRS) {
            if (s.equalsIgnoreCase(name)) return s;
        }
        return name;
    }

    /**
     * 配置名 → 值 的规则（新配置名直接转，旧的 A2P*RoutingRelay* 按《路由配置说明》第 10 节转换）。
     * numbersFile：号码文件只取号码层；否则不取号码层（号码路由在号码文件，《号码路由单独文件设计》）。
     * notes：被转换、忽略的配置的说明。
     */
    public static List<RoutingRule> parse(Map<String, String> lines, boolean numbersFile, List<String> notes) {
        return mergeNumbers(parseRules(lines, numbersFile, notes));
    }

    /**
     * 文件文本 → 规则，和 parse 一样，另外把规则上一行的 # 注释还原成备注（这里生成的文件，6.1）；Portal 生成的头部注释不算。
     * 回滚到某次发布时用它。
     */
    public static List<RoutingRule> parseText(String text, boolean numbersFile, List<String> notes) {
        List<RoutingRule> out = new ArrayList<RoutingRule>();
        String remark = null;
        for (String line : text.split("\r?\n")) {
            String t = line.trim();
            if (t.isEmpty()) {
                continue;
            }
            if (t.startsWith("#")) {
                String c = t.substring(1).trim();
                remark = c.startsWith("generated by portal") ? null : c;
                continue;
            }
            int i = t.indexOf(':');
            if (i <= 0) {
                continue;
            }
            Map<String, String> one = new LinkedHashMap<String, String>();
            one.put(t.substring(0, i).trim(), t.substring(i + 1).trim());
            List<RoutingRule> rules = parseRules(one, numbersFile, notes);
            if (!rules.isEmpty() && remark != null) {
                rules.get(0).setRemark(remark);
            }
            out.addAll(rules);
            remark = null;
        }
        return mergeNumbers(out);
    }

    /** 号码规则除号码外都相同的（生成文件时每 200 个号码一行拆开的）合成一条 */
    static List<RoutingRule> mergeNumbers(List<RoutingRule> rules) {
        List<RoutingRule> out = new ArrayList<RoutingRule>();
        Map<String, RoutingRule> byAttrs = new LinkedHashMap<String, RoutingRule>();
        for (RoutingRule r : rules) {
            if (!"number".equals(r.getLayer())) {
                out.add(r);
                continue;
            }
            String key = r.getPriority() + "|" + r.getRelay() + "|" + r.getSender() + "|" + r.getKeywordId() + "|" + r.getExcludeSender() + "|"
                    + r.getExcludeKeywordId() + "|" + r.getTemplateId() + "|" + r.getTemplateBySender();
            RoutingRule first = byAttrs.get(key);
            if (first == null) {
                byAttrs.put(key, r);
                out.add(r);
            } else {
                Set<String> all = new LinkedHashSet<String>(first.getNumbers());
                all.addAll(r.getNumbers());
                first.setNumbers(new ArrayList<String>(all));
                if (first.getRemark() == null) first.setRemark(r.getRemark());
            }
        }
        return out;
    }

    private static List<RoutingRule> parseRules(Map<String, String> lines, boolean numbersFile, List<String> notes) {
        List<RoutingRule> out = new ArrayList<RoutingRule>();
        for (Map.Entry<String, String> e : lines.entrySet()) {
            String name = e.getKey().trim();
            if ("CCBSSID".equalsIgnoreCase(name)) {
                continue;
            }
            Object[] ll = layerLevel(name);
            String kind = null;
            boolean old = false;
            if (ll == null) {
                Object[] o = oldName(name);
                if (o == null) {
                    if (name.toLowerCase(Locale.ROOT).startsWith("a2p") && name.toLowerCase(Locale.ROOT).contains("routing")) {
                        notes.add(name + "：不是路由配置名，不导入");
                    }
                    continue;
                }
                ll = new Object[] { o[0], o[1] };
                kind = (String) o[2];
                old = true;
            }
            String layer = (String) ll[0];
            int level = (Integer) ll[1];
            if ("number".equals(layer) != numbersFile) {
                continue;
            }
            int n = 0;
            for (Map<String, String> g : groups(e.getValue())) {
                n++;
                RoutingRule r = rule(layer, level, g);
                if (old) {
                    if (r.getPriority() == null) {
                        r.setPriority("sender".equals(kind) ? 10 : "keyword".equals(kind) ? 20 : 30);
                    }
                    notes.add(name + " #" + n + " → " + configName(layer, level) + "，Priority=" + r.getPriority());
                }
                out.add(r);
            }
        }
        return out;
    }

    /** 旧配置名 → {层, 级, 类型 sender/keyword/prefix}；不是旧的路由配置名时 null */
    static Object[] oldName(String name) {
        Matcher m = OLD_NAME.matcher(name);
        if (!m.matches()) {
            return null;
        }
        String mid = m.group(1).toLowerCase(Locale.ROOT), digit = m.group(2);
        String layer = mid.contains("number") ? "number" : mid.startsWith("sec") ? "sec" : mid.startsWith("op") ? "op" : "main";
        String kind = mid.contains("sender") ? "sender" : mid.contains("contentkeyword") ? "keyword" : "prefix";
        String rest = mid.replace("sec", "").replace("op", "").replace("backup", "").replace("sender", "").replace("contentkeyword", "")
                .replace("number", "");
        if (!rest.isEmpty()) {
            return null;   // A2PContentRoutingRelay, A2PServiceTypeIDRoutingRelay ...: not routes
        }
        int level = 0;
        if (mid.contains("backup")) {
            level = digit.isEmpty() ? 1 : Integer.parseInt(digit) + 1;
        }
        if (level > MAX_LEVEL || "number".equals(layer) && level > 0) {
            return null;
        }
        return new Object[] { layer, level, kind };
    }

    private static RoutingRule rule(String layer, int level, Map<String, String> g) {
        RoutingRule r = new RoutingRule();
        r.setLayer(layer);
        r.setLevel(level);
        String p = g.get("Priority");
        if (p != null) {
            try {
                r.setPriority(Integer.parseInt(p.trim()));
            } catch (NumberFormatException e) {
                r.setPriority(-1);   // 检查时报错
            }
        }
        if ("number".equals(layer)) {
            r.setNumbers(list(g.get("Number")));
        } else if ("op".equals(layer)) {
            r.setGroupKeys(join(list(g.get("Opid"))));
        } else {
            List<String> pre = list(g.get("PhonePrefix"));
            r.setGroupKeys(pre.isEmpty() || pre.contains(ALL) ? ALL : join(pre));
        }
        r.setSender(g.get("Sender"));
        r.setKeywordId(g.get("KeywordId"));
        r.setExcludeSender(g.get("ExcludeSender"));
        r.setExcludeKeywordId(g.get("ExcludeKeywordId"));
        r.setExcludePhonePrefix(g.get("ExcludePhonePrefix"));
        r.setTemplateId(g.get("ReplaceContentByTemplate"));
        r.setTemplateBySender("true".equalsIgnoreCase(g.get("IsReplaceTemplateBySender")) ? 1 : 0);
        r.setRelay(g.get("Relay") == null ? "" : g.get("Relay").replace(" ", ""));
        return r;
    }

    /** ; 分隔的值：去空白、去 +、去重 */
    public static List<String> list(String v) {
        Set<String> out = new LinkedHashSet<String>();
        if (v != null) {
            for (String s : v.split(";")) {
                s = s.trim();
                if (s.startsWith("+")) s = s.substring(1);
                if (!s.isEmpty()) out.add(ALL.equalsIgnoreCase(s) ? ALL : s);
            }
        }
        return new ArrayList<String>(out);
    }

    public static String join(List<String> v) {
        return String.join(";", v);
    }

    // ---- 规范化比较（docs/Portal新版路由页面设计.md 6.4）----

    /**
     * 配置名 → 值 的规范形式：每条规则一行“配置名(属性=值,...)”，属性按名排序、多值排序、发送方小写，行排序。
     * 注释、空白、同名多行的拆法、规则的先后都不影响结果。
     */
    public static String normalize(Map<String, String> lines) {
        List<String> out = new ArrayList<String>();
        for (Map.Entry<String, String> e : lines.entrySet()) {
            String name = e.getKey().trim();
            if ("CCBSSID".equalsIgnoreCase(name)) {
                out.add("CCBSSID=" + e.getValue().trim());
                continue;
            }
            for (Map<String, String> g : groups(e.getValue())) {
                List<String> kv = new ArrayList<String>();
                for (Map.Entry<String, String> a : g.entrySet()) {
                    String v = a.getValue();
                    if (!"Relay".equals(a.getKey())) {
                        List<String> l = list(v);
                        if (a.getKey().endsWith("Sender")) {
                            List<String> low = new ArrayList<String>();
                            for (String s : l) low.add(s.toLowerCase(Locale.ROOT));
                            l = low;
                        }
                        Collections.sort(l);
                        v = join(l);
                    }
                    kv.add(a.getKey() + "=" + v);
                }
                Collections.sort(kv);
                out.add(name.toLowerCase(Locale.ROOT) + "(" + String.join(",", kv) + ")");
            }
        }
        Collections.sort(out);
        return String.join("\n", out);
    }

    // ---- 通道 ----

    /** Relay 里的通道名（去掉权重） */
    public static List<String> relayChannels(String relay) {
        List<String> out = new ArrayList<String>();
        if (relay != null) {
            for (String p : relay.split(",")) {
                String n = p.split(":")[0].trim();
                if (!n.isEmpty()) out.add(n);
            }
        }
        return out;
    }

    /** single / weight / rr */
    public static String relayMode(String relay) {
        List<String> ch = relayChannels(relay);
        if (ch.size() <= 1) return "single";
        return relay.contains(":") ? "weight" : "rr";
    }
}
