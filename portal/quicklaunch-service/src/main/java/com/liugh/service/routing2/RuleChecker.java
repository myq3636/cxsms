package com.liugh.service.routing2;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.liugh.entity.RoutingRule;

/**
 * 保存规则时的检查，和网关加载时的检查一致（docs/Portal新版路由页面设计.md 第 7 节，网关《路由配置说明》第 7 节），
 * 在 Portal 先拦下，避免发布后整个文件加载失败。号码之间的冲突（同号码同优先级）由号码的上传另查。
 */
public final class RuleChecker {

    /** 一个文件的号码总数上限（5.4） */
    public static final int MAX_NUMBERS_PER_FILE = 50000;
    /** 一条规则的前缀超过这个数时提示拆分 */
    public static final int MANY_PREFIXES = 200;

    private RuleChecker() {
    }

    /**
     * errors 不为空时不能保存；warnings 只提示。others：同一文件里的其他规则（不含已标记删除的、不含这一条），
     * channels：可用的通道名（cm.cfg 的块名，/customer/list 的 dc），null 时不查通道。
     */
    public static void check(RoutingRule r, boolean numbersFile, List<RoutingRule> others, Set<String> channels, List<String> errors,
            List<String> warnings) {
        String layer = r.getLayer();
        if (!RoutingText.LAYERS.contains(layer)) {
            errors.add("层不对：" + layer);
            return;
        }
        if ("number".equals(layer) != numbersFile) {
            errors.add(numbersFile ? "号码文件只有号码规则" : "号码规则在号码路由页面配置");
            return;
        }
        int level = r.getLevel() == null ? -1 : r.getLevel();
        if (level < 0 || level > RoutingText.MAX_LEVEL || "number".equals(layer) && level != 0) {
            errors.add("number".equals(layer) ? "号码规则只有主路由" : "级别要在 0～10");
        }
        if (r.getPriority() == null || r.getPriority() < 1 || r.getPriority() > 100) {
            errors.add("Priority 要在 1～100");
        }
        for (String[] v : new String[][] { { "分组", r.getGroupKeys() }, { "发送方", r.getSender() }, { "关键字", r.getKeywordId() },
                { "排除发送方", r.getExcludeSender() }, { "排除关键字", r.getExcludeKeywordId() }, { "排除号段", r.getExcludePhonePrefix() },
                { "内容模板", r.getTemplateId() }, { "备注", r.getRemark() } }) {
            if (v[1] != null && (v[1].contains(",") || v[1].contains("(") || v[1].contains(")") || v[1].contains("=")
                    || !"备注".equals(v[0]) && v[1].contains(":"))) {
                errors.add(v[0] + "里不能有 , ( ) = :，多个值用 ; 分隔");
            }
        }
        if (r.getRemark() != null && (r.getRemark().contains("\n") || r.getRemark().contains("\r"))) {
            errors.add("备注只能一行");
        }
        checkRelay(r.getRelay(), channels, errors);

        List<String> groups = RoutingText.list(r.getGroupKeys());
        if ("op".equals(layer)) {
            if (groups.isEmpty()) {
                errors.add("运营商规则要有 Opid");
            }
            for (String g : groups) {
                if (!g.matches("-?\\d+")) errors.add("Opid=" + g + " 不是整数");
            }
        } else if (!"number".equals(layer)) {
            for (String g : groups) {
                if (!RoutingText.ALL.equals(g) && !g.matches("\\d+")) errors.add("前缀 " + g + " 只能是数字或 all");
            }
            if (groups.size() > MANY_PREFIXES) {
                warnings.add("这条规则有 " + groups.size() + " 个前缀，考虑拆成几条");
            }
        }

        Set<String> senders = lower(r.getSender());
        for (String s : lower(r.getExcludeSender())) {
            if (senders.contains(s)) errors.add(s + " 同时在发送方和排除发送方里");
        }
        List<String> excluded = RoutingText.list(r.getExcludePhonePrefix());
        if (!excluded.isEmpty()) {
            if ("number".equals(layer)) {
                errors.add("号码规则不能写排除号段");
            } else if (("main".equals(layer) || "sec".equals(layer)) && !groups.contains(RoutingText.ALL) && !groups.isEmpty()) {
                for (String x : excluded) {
                    boolean under = false;
                    for (String g : groups) under |= x.startsWith(g) && x.length() > g.length();
                    if (!under) errors.add("排除号段 " + x + " 不在前缀 " + groups + " 之下");
                }
            }
            for (String x : excluded) {
                if (!x.matches("\\d+")) errors.add("排除号段 " + x + " 只能是数字");
            }
        }
        if (r.getTemplateBySender() != null && r.getTemplateBySender() == 1 && (r.getTemplateId() == null || senders.isEmpty())) {
            errors.add("“只对发送方替换”要同时写内容模板和发送方");
        }

        // 同一层、同一级、同一分组的优先级不能重复（号码层由号码的上传查）
        if (!"number".equals(layer) && r.getPriority() != null) {
            Set<String> mine = new HashSet<String>(groups.isEmpty() ? java.util.Collections.singletonList(RoutingText.ALL) : groups);
            boolean hasMain = level == 0;
            for (RoutingRule o : others) {
                if (!layer.equals(o.getLayer())) {
                    continue;
                }
                List<String> og = RoutingText.list(o.getGroupKeys());
                if (og.isEmpty()) og = java.util.Collections.singletonList(RoutingText.ALL);
                if (o.getLevel() != null && o.getLevel() == level && r.getPriority().equals(o.getPriority())) {
                    for (String g : og) {
                        if (mine.contains(g)) {
                            errors.add("分组 " + g + " 里 Priority=" + r.getPriority() + " 已被另一条规则使用（" + describe(o) + "）");
                        }
                    }
                }
                if (o.getLevel() != null && o.getLevel() == 0) {
                    for (String g : og) hasMain |= mine.contains(g) || RoutingText.ALL.equals(g);
                }
            }
            if (!hasMain && !"op".equals(layer)) {
                warnings.add("这一层没有对应分组的主路由：新 MT 会直接从备份 1 级选（能用，但最好补上主路由）");
            }
        }
    }

    /** Relay：至少一个通道；权重写法每个都带正整数权重；不能有 ;；通道在 channels 里 */
    static void checkRelay(String relay, Set<String> channels, List<String> errors) {
        if (relay == null || relay.trim().isEmpty()) {
            errors.add("至少要有一个通道");
            return;
        }
        if (relay.contains(";") || relay.contains("(") || relay.contains(")") || relay.contains("=")) {
            errors.add("通道之间用 , 分隔，权重写 通道:权重");
            return;
        }
        boolean weighted = relay.contains(":");
        Set<String> seen = new HashSet<String>();
        for (String p : relay.split(",")) {
            String[] nw = p.trim().split(":");
            String name = nw[0].trim();
            if (name.isEmpty()) {
                errors.add("通道名为空");
                continue;
            }
            if (!seen.add(name)) {
                errors.add("通道 " + name + " 写了两次");
            }
            if (weighted) {
                if (nw.length != 2 || !nw[1].trim().matches("\\d+") || Integer.parseInt(nw[1].trim()) <= 0) {
                    errors.add("按权重时每个通道都要写正整数权重：" + p.trim());
                }
            }
            if (channels != null && !channels.contains(name)) {
                errors.add("通道 " + name + " 不在通道列表里");
            }
        }
    }

    static Set<String> lower(String v) {
        Set<String> out = new HashSet<String>();
        for (String s : RoutingText.list(v)) out.add(s.toLowerCase(Locale.ROOT));
        return out;
    }

    static String describe(RoutingRule o) {
        return RoutingText.configName(o.getLayer(), o.getLevel()) + " " + o.getGroupKeys() + " → " + o.getRelay();
    }

    /** 号码：去 +、只能是数字；返回有效的（去重保序），错误行放进 bad */
    public static List<String> numbers(List<String> lines, List<String> bad) {
        Set<String> out = new java.util.LinkedHashSet<String>();
        for (String l : lines) {
            String s = l.trim();
            if (s.isEmpty()) continue;
            if (s.startsWith("+")) s = s.substring(1);
            if (s.matches("\\d{5,20}")) {
                out.add(s);
            } else {
                bad.add(l);
            }
        }
        return new ArrayList<String>(out);
    }
}
