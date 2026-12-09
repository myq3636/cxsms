package com.liugh.service.impl;

import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.annotation.PostConstruct;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.CountryInfo;
import com.liugh.entity.CustomerInfo;
import com.liugh.entity.RoutingPublish;
import com.liugh.entity.RoutingRule;
import com.liugh.mapper.CountryInfoMapper;
import com.liugh.mapper.CustomerInfoMapper;
import com.liugh.mapper.RoutingPublishMapper;
import com.liugh.mapper.RoutingRuleMapper;
import com.liugh.service.IRoutingV2Service;
import com.liugh.service.IUnitPriceRoutingService;
import com.liugh.service.entity.UnitPriceResponse;
import com.liugh.service.routing2.GatewayFiles;
import com.liugh.service.routing2.GatewayRedis;
import com.liugh.service.routing2.RoutingText;
import com.liugh.service.routing2.RuleChecker;
import com.liugh.service.util.ThirdPartyLoginHelper;
import com.liugh.util.HttpUtil;

/**
 * 新版路由页面（docs/Portal新版路由页面设计.md）。规则存 routing_rule（号码 routing_rule_number），发布时生成整个文件、
 * 写到网关、发 RELOAD_ROUTING，再按各 Core 的加载结果（config:files:*）确认；在用的规则读 routingInfo{Core}.Rules:{文件}。
 */
@Service
public class RoutingV2ServiceImpl implements IRoutingV2Service {
    private static final Logger log = LoggerFactory.getLogger(RoutingV2ServiceImpl.class);

    static final String MODULES = "config:effective:modules";
    static final String CONTROL = "channel:gmms:control";
    /** 发布后等各 Core 加载的时间 */
    static final long WAIT_MS = 40000;

    @Autowired
    private RoutingRuleMapper ruleMapper;
    @Autowired
    private RoutingPublishMapper publishMapper;
    @Autowired
    private CustomerInfoMapper customerMapper;
    @Autowired
    private CountryInfoMapper countryMapper;
    @Autowired
    private IUnitPriceRoutingService unitPriceService;
    @Autowired
    private GatewayRedis redis;
    @Autowired
    private GatewayFiles files;

    /** redis（默认）：PUBLISH channel:gmms:control RELOAD_ROUTING:-a；telnet：旧方式，reload.routing.hosts 的 7000 端口 */
    @Value("${routing.v2.reload:redis}")
    private String reloadMode;
    @Value("${reload.routing.hosts:}")
    private String reloadHosts;
    @Value("${dingding.notice.url:}")
    private String dingdingUrl;

    /** 正在发布的文件（发布到确认加载结束） */
    private static final Set<String> publishing = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private final ExecutorService poller = Executors.newCachedThreadPool();

    // ---- several gateways (docs/Portal路由页面多网关设计.md) ----
    /** this instance's gateway: its customer_info.site; "" with one gateway (routing.v2.gateways not set) */
    private String gateway = "";
    /** customer_info.site of this gateway's customers; null: every customer (one gateway) */
    private String site;
    private String gatewayName = "";
    /** the instances of the gateways, in the order of routing.v2.gateways; empty: one gateway, this instance does the work */
    private final Map<String, RoutingV2ServiceImpl> gateways = new LinkedHashMap<String, RoutingV2ServiceImpl>();
    @Autowired(required = false)
    private Environment env;
    @Value("${upload.routing.dst.dir:}")
    private String uploadDir;

    // ---- 文件、客户、通道、国家 ----

    static boolean numbersFile(String file) {
        return file.endsWith(RoutingText.NUMBER_FILE_SUFFIX);
    }

    static boolean defaultFile(String file) {
        return file.endsWith(RoutingText.DEFAULT_FILE_SUFFIX);
    }

    /** 号码文件对应的客户名 */
    static String customerOf(String file) {
        return numbersFile(file) ? file.substring(0, file.length() - RoutingText.NUMBER_FILE_SUFFIX.length()) : file;
    }

    /** config:file 的名字：号码文件 routingNumber，其他 routing */
    static String kind(String file) {
        return numbersFile(file) ? "routingNumber" : "routing";
    }

    static String relPath(String file) {
        return (numbersFile(file) ? "number/" : "") + file + "_routingInfo.cfg";
    }

    private List<CustomerInfo> everyCustomer() {
        List<CustomerInfo> l = customerMapper.selectCustomerList();
        return l == null ? new ArrayList<CustomerInfo>() : l;
    }

    /** this gateway's customers (site), and the channels of this gateway or of none; one gateway: all (docs/Portal路由页面多网关设计.md 2.2) */
    private List<CustomerInfo> allCustomers() {
        List<CustomerInfo> all = everyCustomer();
        if (site == null) return all;
        List<CustomerInfo> out = new ArrayList<CustomerInfo>();
        for (CustomerInfo c : all) {
            String s = c.getSite() == null ? "" : c.getSite().trim();
            if (site.equalsIgnoreCase(s) || CustomerInfo.isChannelRole(c.getRole()) && s.isEmpty()) out.add(c);
        }
        return out;
    }

    /** 文件的客户 ssid；默认路由文件 0；找不到客户 -1 */
    private int ossidOf(String file) {
        if (defaultFile(file)) return 0;
        String name = customerOf(file);
        for (CustomerInfo c : allCustomers()) {
            if (name.equals(c.getCustomerName()) && !CustomerInfo.isChannelRole(c.getRole())) {
                try {
                    return Integer.parseInt(c.getSsid().trim());
                } catch (Exception e) {
                    return -1;
                }
            }
        }
        return -1;
    }

    /** 通道名 → ssid（customer_info 里 role 是 vendor 或 blackhole 的） */
    private Map<String, Integer> channels() {
        Map<String, Integer> out = new HashMap<String, Integer>();
        for (CustomerInfo c : allCustomers()) {
            if (CustomerInfo.isChannelRole(c.getRole())) {
                try {
                    out.put(c.getCustomerName(), Integer.parseInt(c.getSsid().trim()));
                } catch (Exception e) {
                    // no ssid
                }
            }
        }
        return out;
    }

    private Map<Integer, String> namesBySsid() {
        Map<Integer, String> out = new HashMap<Integer, String>();
        for (CustomerInfo c : everyCustomer()) {   // ssids are not per gateway
            try {
                out.put(Integer.parseInt(c.getSsid().trim()), c.getCustomerName());
            } catch (Exception e) {
                // no ssid
            }
        }
        return out;
    }

    /** 国家码 → 国家（sn、名称） */
    private Map<String, CountryInfo> countries() {
        Map<String, CountryInfo> out = new HashMap<String, CountryInfo>();
        List<CountryInfo> l = countryMapper.selectCountryList();
        if (l != null) {
            for (CountryInfo c : l) {
                if (c.getCountryCode() != null && !out.containsKey(c.getCountryCode().trim())) out.put(c.getCountryCode().trim(), c);
            }
        }
        return out;
    }

    /** 号码 / 前缀所属的国家码（最长匹配）；比任何国家码都短的前缀返回 null */
    static String countryCode(String number, Map<String, CountryInfo> countries) {
        for (int len = Math.min(number.length(), 7); len > 0; len--) {
            if (countries.containsKey(number.substring(0, len))) return number.substring(0, len);
        }
        return null;
    }

    /** 一条规则涉及的国家码 */
    private Set<String> countryCodes(RoutingRule r, Map<String, CountryInfo> countries) {
        Set<String> out = new TreeSet<String>();
        if ("op".equals(r.getLayer())) {
            for (String g : RoutingText.list(r.getGroupKeys())) {
                try {
                    int op = Integer.parseInt(g);
                    if (op > 0) out.add(String.valueOf(op / 10000));
                } catch (NumberFormatException e) {
                    // checked on save
                }
            }
        } else {
            List<String> keys = "number".equals(r.getLayer()) ? r.getNumbers() : RoutingText.list(r.getGroupKeys());
            if (keys != null) {
                for (String g : keys) {
                    String cc = RoutingText.ALL.equals(g) ? null : countryCode(g, countries);
                    if (cc != null) out.add(cc);
                }
            }
        }
        return out;
    }

    // ---- 网关在用的内容 ----

    /** Core 模块：CoreEngine1:0 ... */
    private List<String> cores() {
        List<String> out = new ArrayList<String>();
        for (String m : redis.smembers(MODULES)) {
            if (m.startsWith("CoreEngine")) out.add(m);
        }
        Collections.sort(out);
        return out;
    }

    private Map<String, String> loadState(String module) {
        return redis.hgetAll("config:files:" + module);
    }

    private String version(String kind) {
        for (String m : cores()) {
            String v = redis.hget("config:files:" + m, kind + ".version");
            if (v != null && !v.isEmpty()) return v;
        }
        return null;
    }

    /** 网关在用的这个文件：配置名 → 值；没有这个文件时 null */
    private Map<String, String> gatewayLines(String kind, String file) {
        String v = version(kind);
        String json = v == null ? null : redis.hget("config:file:" + kind + ":" + v, file);
        if (json == null) return null;
        Map<String, String> out = new LinkedHashMap<String, String>();
        JSONObject o = JSON.parseObject(json, com.alibaba.fastjson.parser.Feature.OrderedField);
        for (String k : o.keySet()) out.put(k, o.getString(k));
        return out;
    }

    /** 网关上这个页面管的内容（号码文件：只有号码规则） */
    private Map<String, String> gatewayLines(String file) {
        return gatewayLines(kind(file), file);
    }

    static String md5(String s) {
        try {
            MessageDigest d = MessageDigest.getInstance("MD5");
            StringBuilder b = new StringBuilder();
            for (byte x : d.digest(s.getBytes("UTF-8"))) b.append(String.format("%02x", x));
            return b.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static String gatewayLayer(String layer) {
        return "sec".equals(layer) ? "second" : layer;
    }

    /** Rules 里的 Relay（ssid 写法）→ ssid 列表 */
    static List<Integer> ssids(String relay) {
        List<Integer> out = new ArrayList<Integer>();
        if (relay != null) {
            for (String p : relay.split(",")) {
                try {
                    out.add(Integer.parseInt(p.split(":")[0].trim()));
                } catch (NumberFormatException e) {
                    // not a channel
                }
            }
        }
        return out;
    }

    // ---- 列表 ----

    @Override
    public Map<String, Object> files(String gw) {
        RoutingV2ServiceImpl w = on(gw);
        Map<String, Object> out = w.listFiles();
        out.put("gateway", w.gateway);
        out.put("gateways", gatewayList());
        out.put("unassigned", unassigned());
        return out;
    }

    private Map<String, Object> listFiles() {
        Map<String, Map<String, Object>> pending = new HashMap<String, Map<String, Object>>();
        List<Map<String, Object>> rows = ruleMapper.files(gateway);
        if (rows != null) {
            for (Map<String, Object> r : rows) pending.put(String.valueOf(r.get("fileName")), r);
        }
        List<Map<String, Object>> customers = new ArrayList<Map<String, Object>>();
        for (CustomerInfo c : allCustomers()) {
            if (CustomerInfo.isChannelRole(c.getRole())) continue;
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("file", c.getCustomerName());
            m.put("ssid", c.getSsid());
            m.put("pending", pending.containsKey(c.getCustomerName()) ? pending.get(c.getCustomerName()).get("pending") : 0);
            String num = c.getCustomerName() + RoutingText.NUMBER_FILE_SUFFIX;
            m.put("numberPending", pending.containsKey(num) ? pending.get(num).get("pending") : 0);
            customers.add(m);
        }
        Set<String> defaults = new TreeSet<String>();
        for (String k : redis.smembers("routingkey")) {
            int i = k.indexOf(".Rules:");
            if (i > 0 && defaultFile(k.substring(i + 7))) defaults.add(k.substring(i + 7));
        }
        for (String f : pending.keySet()) {
            if (defaultFile(f)) defaults.add(f);
        }
        List<Map<String, Object>> d = new ArrayList<Map<String, Object>>();
        for (String f : defaults) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("file", f);
            m.put("pending", pending.containsKey(f) ? pending.get(f).get("pending") : 0);
            d.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("customers", customers);
        out.put("defaults", d);
        return out;
    }

    private List<RoutingRule> rowsOf(String file) {
        List<RoutingRule> l = ruleMapper.selectList(new EntityWrapper<RoutingRule>().eq("gateway", gateway).eq("file_name", file));
        return l == null ? new ArrayList<RoutingRule>() : l;
    }

    private void loadNumbers(List<RoutingRule> rules) {
        for (RoutingRule r : rules) {
            if ("number".equals(r.getLayer()) && r.getNumbers() == null) {
                r.setNumbers(ruleMapper.selectNumbers(r.getId()));
                r.setNumberCount(r.getNumbers().size());
            }
        }
    }

    @Override
    public Map<String, Object> rules(String gw, String file, Map<String, String> filters) throws Exception {
        RoutingV2ServiceImpl w = on(gw);
        if (w != this) return w.rules(gw, file, filters);
        List<RoutingRule> rules = rowsOf(file);
        Map<String, CountryInfo> countries = countries();
        Map<String, Integer> channels = channels();
        if (numbersFile(file)) loadNumbers(rules);
        Collections.sort(rules, RoutingText.ORDER);

        // 过滤
        String country = filters.get("country"), layer = filters.get("layer"), level = filters.get("level"),
                channel = filters.get("channel"), sender = filters.get("sender"), number = filters.get("number");
        Set<String> codesOfCountry = new HashSet<String>();
        if (country != null && !country.isEmpty()) {
            for (CountryInfo c : countries.values()) {
                if (country.equals(c.getSn())) codesOfCountry.add(c.getCountryCode().trim());
            }
        }
        Set<Integer> ofNumber = null;
        if (number != null && !number.trim().isEmpty()) {
            String n = number.trim().startsWith("+") ? number.trim().substring(1) : number.trim();
            ofNumber = new HashSet<Integer>(ruleMapper.rulesOfNumber(file, n));
        }
        List<String> cores = cores();
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (RoutingRule r : rules) {
            Set<String> codes = countryCodes(r, countries);
            if (!codesOfCountry.isEmpty() && Collections.disjoint(codes, codesOfCountry)) continue;
            if (layer != null && !layer.isEmpty() && !layer.equals(r.getLayer())) continue;
            if (level != null && !level.isEmpty() && !level.equals(String.valueOf(r.getLevel()))) continue;
            if (channel != null && !channel.isEmpty() && !RoutingText.relayChannels(r.getRelay()).contains(channel)) continue;
            if (sender != null && !sender.isEmpty() && !containsIgnoreCase(r.getSender(), sender)) continue;
            if (ofNumber != null && !ofNumber.contains(r.getId())) continue;
            Map<String, Object> m = view(r, channels);
            m.put("countryCodes", codes);
            status(file, r, cores, channels, m);
            out.add(m);
        }
        Map<String, Object> res = new LinkedHashMap<String, Object>();
        res.put("file", file);
        res.put("ossid", ossidOf(file));
        res.put("rules", out);
        res.put("cores", coreStates(kind(file), cores));
        res.put("warnings", cores.isEmpty() ? null : redis.hget(rulesKey(cores.get(0), file), "_warnings"));
        if (!defaultFile(file)) {
            String type = serviceType(customerOf(file));
            res.put("serviceType", type);
            res.put("defaultFile", type == null || type.isEmpty() ? null : type + RoutingText.DEFAULT_FILE_SUFFIX);
            if (numbersFile(file)) {
                res.put("numberTotal", ruleMapper.countNumbersOfFile(file));
            } else {
                // 这个客户的号码路由在号码页面（5.4）
                String num = file + RoutingText.NUMBER_FILE_SUFFIX;
                res.put("numberRules", ruleMapper.selectCount(new EntityWrapper<RoutingRule>().eq("gateway", gateway).eq("file_name", num).ne("status", 3)));
                res.put("numberTotal", ruleMapper.countNumbersOfFile(num));
            }
        }
        res.put("firstPublish", lastPublish(file) == null);
        return res;
    }

    static boolean containsIgnoreCase(String list, String q) {
        return list != null && list.toLowerCase(Locale.ROOT).contains(q.trim().toLowerCase(Locale.ROOT));
    }

    private Map<String, Object> view(RoutingRule r, Map<String, Integer> channels) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("id", r.getId());
        m.put("layer", r.getLayer());
        m.put("level", r.getLevel());
        m.put("groupKeys", r.getGroupKeys());
        m.put("priority", r.getPriority());
        m.put("relay", r.getRelay());
        m.put("relayMode", RoutingText.relayMode(r.getRelay()));
        List<Map<String, Object>> ch = new ArrayList<Map<String, Object>>();
        for (String p : r.getRelay().split(",")) {
            String[] nw = p.split(":");
            Map<String, Object> c = new LinkedHashMap<String, Object>();
            c.put("name", nw[0].trim());
            c.put("ssid", channels.get(nw[0].trim()));
            c.put("weight", nw.length > 1 ? nw[1].trim() : null);
            ch.add(c);
        }
        m.put("channels", ch);
        m.put("sender", r.getSender());
        m.put("keywordId", r.getKeywordId());
        m.put("excludeSender", r.getExcludeSender());
        m.put("excludeKeywordId", r.getExcludeKeywordId());
        m.put("excludePhonePrefix", r.getExcludePhonePrefix());
        m.put("templateId", r.getTemplateId());
        m.put("templateBySender", r.getTemplateBySender());
        m.put("remark", r.getRemark());
        m.put("status", r.getStatus());
        m.put("numberCount", r.getNumberCount());
        m.put("updatedBy", r.getUpdatedBy());
        m.put("updatedAt", r.getUpdatedAt());
        return m;
    }

    static String rulesKey(String module, String file) {
        return "routingInfo" + module.split(":")[0] + ".Rules:" + file;
    }

    /** 每条规则的生效状态（5.1 状态列）：和各 Core 的 Rules 比较 */
    private void status(String file, RoutingRule r, List<String> cores, Map<String, Integer> channels, Map<String, Object> m) {
        int s = r.getStatus();
        if (s != RoutingRule.PUBLISHED) {
            m.put("statusText", s == RoutingRule.ADDED ? "新增待发布" : s == RoutingRule.MODIFIED ? "修改待发布" : "删除待发布");
            return;
        }
        if (cores.isEmpty()) {
            m.put("statusText", "未知（没有 Core 的记录）");
            return;
        }
        List<String> keys = new ArrayList<String>();
        if ("number".equals(r.getLayer())) {
            keys.addAll(r.getNumbers());
        } else {
            keys.addAll(RoutingText.list(r.getGroupKeys()));
            if (keys.isEmpty()) keys.add(RoutingText.ALL);
        }
        String prefix = gatewayLayer(r.getLayer()) + ":" + r.getLevel() + ":";
        List<Integer> expected = new ArrayList<Integer>();
        boolean known = true;
        for (String n : RoutingText.relayChannels(r.getRelay())) {
            Integer x = channels.get(n);
            if (x == null) known = false;
            else expected.add(x);
        }
        int min = Integer.MAX_VALUE, max = 0;
        boolean missingChannel = false, otherRelay = false;
        List<String> behind = new ArrayList<String>();
        for (String core : cores) {
            int found = 0;
            for (int i = 0; i < keys.size(); i += 1000) {
                List<String> fields = new ArrayList<String>();
                for (String k : keys.subList(i, Math.min(keys.size(), i + 1000))) fields.add(prefix + k + ":" + r.getPriority());
                for (String v : redis.hmget(rulesKey(core, file), fields)) {
                    if (v == null) continue;
                    found++;
                    List<Integer> got = ssids(JSON.parseObject(v).getString("Relay"));
                    if (got.contains(-1)) missingChannel = true;
                    else if (known && !new HashSet<Integer>(got).equals(new HashSet<Integer>(expected))) otherRelay = true;
                }
            }
            if (found < keys.size()) behind.add(core.split(":")[0]);
            min = Math.min(min, found);
            max = Math.max(max, found);
        }
        String text;
        if (max == 0) {
            text = "未生效";
        } else if (missingChannel) {
            text = "通道不在cm.cfg";
        } else if (otherRelay) {
            text = "通道和网关不一致";
        } else if (min < keys.size()) {
            text = min == 0 && max == keys.size() ? "Core不一致：" + behind + " 没有" : "部分生效";
        } else {
            text = "生效";
        }
        if ("number".equals(r.getLayer())) text += " " + min + "/" + keys.size();
        m.put("statusText", text);
    }

    private List<Map<String, Object>> coreStates(String kind, List<String> cores) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (String core : cores) {
            Map<String, String> h = loadState(core);
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("module", core);
            m.put("loadedAt", h.get(kind + ".loadedAt"));
            m.put("result", h.get(kind + ".result"));
            m.put("failed", h.get(kind + ".failed"));
            m.put("failReason", h.get(kind + ".failReason"));
            out.add(m);
        }
        return out;
    }

    /** 客户的业务类型（cm.cfg 的 CustomerServiceType，网关写在 config:file:cm:{版本}） */
    private String serviceType(String customer) {
        String v = version("cm");
        String json = v == null ? null : redis.hget("config:file:cm:" + v, customer);
        if (json == null) return null;
        JSONObject o = JSON.parseObject(json);
        for (String k : o.keySet()) {
            if ("CustomerServiceType".equalsIgnoreCase(k)) return o.getString(k);
        }
        return null;
    }

    // ---- 编辑 ----

    static String trim(String s) {
        return s == null || s.trim().isEmpty() ? null : s.trim();
    }

    /** ; 分隔的值：去空白、去重 */
    static String clean(String s) {
        List<String> l = RoutingText.list(s);
        return l.isEmpty() ? null : RoutingText.join(l);
    }

    private static String publishedJson(RoutingRule r) {
        JSONObject o = new JSONObject(true);
        o.put("layer", r.getLayer());
        o.put("level", r.getLevel());
        o.put("groupKeys", r.getGroupKeys());
        o.put("priority", r.getPriority());
        o.put("relay", r.getRelay());
        o.put("sender", r.getSender());
        o.put("keywordId", r.getKeywordId());
        o.put("excludeSender", r.getExcludeSender());
        o.put("excludeKeywordId", r.getExcludeKeywordId());
        o.put("excludePhonePrefix", r.getExcludePhonePrefix());
        o.put("templateId", r.getTemplateId());
        o.put("templateBySender", r.getTemplateBySender());
        o.put("remark", r.getRemark());
        return o.toJSONString();
    }

    private static void fill(RoutingRule r, JSONObject o) {
        r.setLayer(trim(o.getString("layer")));
        r.setLevel(o.getInteger("level") == null ? 0 : o.getInteger("level"));
        r.setGroupKeys(clean(o.getString("groupKeys")));
        r.setPriority(o.getInteger("priority"));
        r.setRelay(o.getString("relay") == null ? null : o.getString("relay").replace(" ", ""));
        r.setSender(clean(o.getString("sender")));
        r.setKeywordId(clean(o.getString("keywordId")));
        r.setExcludeSender(clean(o.getString("excludeSender")));
        r.setExcludeKeywordId(clean(o.getString("excludeKeywordId")));
        r.setExcludePhonePrefix(clean(o.getString("excludePhonePrefix")));
        r.setTemplateId(trim(o.getString("templateId")));
        r.setTemplateBySender(o.getIntValue("templateBySender") == 1 ? 1 : 0);
        r.setRemark(trim(o.getString("remark")));
        if (("main".equals(r.getLayer()) || "sec".equals(r.getLayer())) && r.getGroupKeys() == null) {
            r.setGroupKeys(RoutingText.ALL);
        }
    }

    private List<RoutingRule> others(String file, Integer id) {
        List<RoutingRule> out = new ArrayList<RoutingRule>();
        for (RoutingRule o : rowsOf(file)) {
            if (o.getStatus() != RoutingRule.DELETED && (id == null || !id.equals(o.getId()))) out.add(o);
        }
        return out;
    }

    @Override
    public Map<String, Object> save(AdminInfo admin, JSONObject o) throws Exception {
        RoutingV2ServiceImpl w = o.getIntValue("id") > 0 ? onRule(o.getIntValue("id")) : on(o.getString("gw"));
        if (w != this) return w.save(admin, o);
        Map<String, Object> res = new LinkedHashMap<String, Object>();
        List<String> errors = new ArrayList<String>(), warnings = new ArrayList<String>();
        res.put("errors", errors);
        res.put("warnings", warnings);
        int id = o.getIntValue("id");
        RoutingRule old = id > 0 ? ruleMapper.selectById(id) : null;
        String file = old != null ? old.getFileName() : trim(o.getString("file"));
        if (file == null || !GatewayFiles.safeName(file)) {
            errors.add("文件名不对：" + file);
            return res;
        }
        if (id > 0 && old == null) {
            errors.add("规则 " + id + " 不存在（可能已发布删除）");
            return res;
        }
        // changed by someone else after this page read it: not written over, docs/Portal新版路由页面优化.md 3
        if (old != null && o.containsKey("updatedAt") && !sameTime(old.getUpdatedAt(), expected(o))) {
            errors.add(changedMeanwhile(old));
            return res;
        }
        int ossid = ossidOf(file);
        if (ossid < 0) {
            errors.add("找不到客户 " + customerOf(file));
            return res;
        }
        RoutingRule r = new RoutingRule();
        fill(r, o);
        if (old != null && !old.getLayer().equals(r.getLayer())) {
            errors.add("不能改层，删掉后新增");
            return res;
        }
        RuleChecker.check(r, numbersFile(file), others(file, old == null ? null : old.getId()), channels().keySet(), errors, warnings);
        if ("number".equals(r.getLayer()) && old != null && !old.getPriority().equals(r.getPriority())) {
            conflicts(file, id, r.getPriority(), ruleMapper.selectNumbers(id), errors);
        }
        if (!errors.isEmpty()) {
            return res;
        }
        r.setGateway(gateway);
        r.setFileName(file);
        r.setOssid(ossid);
        r.setUpdatedBy(admin.getUsername());
        r.setUpdatedAt(new Date());
        if (old == null) {
            r.setStatus(RoutingRule.ADDED);
            ruleMapper.insert(r);
        } else {
            r.setId(id);
            if (old.getStatus() == RoutingRule.ADDED) {
                r.setStatus(RoutingRule.ADDED);
            } else {
                r.setStatus(RoutingRule.MODIFIED);
                r.setPublished(old.getPublished() != null ? old.getPublished() : publishedJson(old));
            }
            ruleMapper.updateById(r);
        }
        res.put("id", r.getId());
        return res;
    }

    @Override
    public String delete(AdminInfo admin, int id, Long updatedAt) {
        RoutingV2ServiceImpl w = onRule(id);
        if (w != this) return w.delete(admin, id, updatedAt);
        RoutingRule r = ruleMapper.selectById(id);
        if (r == null) return "规则不存在";
        if (updatedAt != null && !sameTime(r.getUpdatedAt(), updatedAt)) return changedMeanwhile(r);
        if (r.getStatus() == RoutingRule.ADDED) {
            ruleMapper.deleteAllNumbers(id);
            ruleMapper.deleteById(id);
            return null;
        }
        RoutingRule u = new RoutingRule();
        u.setId(id);
        u.setStatus(RoutingRule.DELETED);
        if (r.getPublished() == null) u.setPublished(publishedJson(r));
        u.setUpdatedBy(admin.getUsername());
        u.setUpdatedAt(new Date());
        ruleMapper.updateById(u);
        return null;
    }

    @Override
    public String revert(AdminInfo admin, int id, Long updatedAt) {
        RoutingV2ServiceImpl w = onRule(id);
        if (w != this) return w.revert(admin, id, updatedAt);
        RoutingRule r = ruleMapper.selectById(id);
        if (r == null) return "规则不存在";
        if (updatedAt != null && !sameTime(r.getUpdatedAt(), updatedAt)) return changedMeanwhile(r);
        if (r.getStatus() == RoutingRule.ADDED) {
            ruleMapper.deleteAllNumbers(id);
            ruleMapper.deleteById(id);
            return null;
        }
        if (r.getStatus() == RoutingRule.PUBLISHED) return null;
        if (r.getPublished() != null) {
            fill(r, JSON.parseObject(r.getPublished()));
        }
        r.setStatus(RoutingRule.PUBLISHED);
        r.setPublished(null);
        r.setUpdatedBy(admin.getUsername());
        r.setUpdatedAt(new Date());
        ruleMapper.updateAllColumnById(r);
        return "number".equals(r.getLayer()) ? "规则已恢复；号码的增删不能撤销，需要时回滚到某次发布" : null;
    }

    // ---- 预览、发布 ----

    /** the last publish whose file stayed on the gateway: a failed one was put back (restore), docs/Portal新版路由页面优化.md 1 */
    private RoutingPublish lastPublish(String file) {
        List<RoutingPublish> l = publishMapper.selectList(new EntityWrapper<RoutingPublish>().eq("gateway", gateway).eq("file_name", file).ne("result", "failed")
                .orderBy("id", false).last("LIMIT 1"));
        return l == null || l.isEmpty() ? null : l.get(0);
    }

    /** 网关在用的内容一行一条规则（显示差异用），配置名: (属性=值,...) */
    static List<String> rawLines(Map<String, String> lines) {
        List<String> out = new ArrayList<String>();
        if (lines == null) return out;
        for (Map.Entry<String, String> e : lines.entrySet()) {
            if ("CCBSSID".equalsIgnoreCase(e.getKey())) {
                out.add("CCBSSID: " + e.getValue());
                continue;
            }
            for (Map<String, String> g : RoutingText.groups(e.getValue())) {
                List<String> kv = new ArrayList<String>();
                for (Map.Entry<String, String> a : g.entrySet()) kv.add(a.getKey() + "=" + a.getValue());
                out.add(e.getKey() + ": (" + String.join(",", kv) + ")");
            }
        }
        return out;
    }

    /** 一行的规范形式（比较用） */
    static String lineKey(String line) {
        return RoutingText.normalize(RoutingText.lines(line));
    }

    private List<String> problems(String file, List<RoutingRule> rules, Map<String, Integer> channels) {
        List<String> out = new ArrayList<String>();
        int total = 0;
        Map<String, Integer> seen = new HashMap<String, Integer>();
        for (RoutingRule r : rules) {
            List<String> e = new ArrayList<String>(), w = new ArrayList<String>();
            List<RoutingRule> others = new ArrayList<RoutingRule>(rules);
            others.remove(r);
            RuleChecker.check(r, numbersFile(file), others, channels.keySet(), e, w);
            for (String x : e) out.add("规则 #" + r.getId() + "（" + RoutingText.configName(r.getLayer(), r.getLevel()) + " " + r.getGroupKeys() + "）：" + x);
            if ("number".equals(r.getLayer())) {
                if (r.getNumbers().isEmpty()) out.add("规则 #" + r.getId() + " 没有号码");
                total += r.getNumbers().size();
                for (String n : r.getNumbers()) {
                    Integer other = seen.put(n + ":" + r.getPriority(), r.getId());
                    if (other != null) out.add("号码 " + n + " 在规则 #" + other + " 和 #" + r.getId() + " 里优先级都是 " + r.getPriority());
                }
            }
        }
        if (total > RuleChecker.MAX_NUMBERS_PER_FILE) out.add("号码总数 " + total + " 超过 " + RuleChecker.MAX_NUMBERS_PER_FILE);
        if (out.size() > 50) {
            List<String> cut = new ArrayList<String>(out.subList(0, 50));
            cut.add("……共 " + out.size() + " 个问题");
            return cut;
        }
        return out;
    }

    /** 成本高于报价（钉钉告警的内容）：待发布的新增、修改规则 */
    private List<String> costAlerts(AdminInfo admin, String file, List<RoutingRule> rules, Map<String, Integer> channels) {
        List<String> out = new ArrayList<String>();
        int ossid = ossidOf(file);
        if (ossid <= 0) return out;
        Map<String, String> price = new HashMap<String, String>();
        try {
            for (UnitPriceResponse p : unitPriceService.queryUnitPrices(admin, 0)) {
                price.put(p.getSsid() + ":" + p.getCountryCode(), p.getUnitPrice());
            }
        } catch (Exception e) {
            log.warn("routing v2: unit prices not read, no cost check", e);
            return out;
        }
        Map<String, CountryInfo> countries = countries();
        String customer = customerOf(file);
        for (RoutingRule r : rules) {
            if (r.getStatus() != RoutingRule.ADDED && r.getStatus() != RoutingRule.MODIFIED) continue;
            for (String cc : countryCodes(r, countries)) {
                String cp = price.get(ossid + ":" + cc);
                for (String ch : RoutingText.relayChannels(r.getRelay())) {
                    Integer vs = channels.get(ch);
                    String vp = vs == null ? null : price.get(vs + ":" + cc);
                    try {
                        if (cp != null && vp != null && Double.parseDouble(vp) > Double.parseDouble(cp)) {
                            CountryInfo c = countries.get(cc);
                            out.add(customer + "--->" + (c == null ? cc : c.getName()) + "--->" + ch + ", price:cost--->" + cp + ":" + vp);
                        }
                    } catch (NumberFormatException e) {
                        // a price that is no number: not compared
                    }
                }
            }
        }
        return out;
    }

    @Override
    public Map<String, Object> preview(AdminInfo admin, String gw, String file) throws Exception {
        RoutingV2ServiceImpl w = on(gw);
        if (w != this) return w.preview(admin, gw, file);
        Map<String, Object> res = new LinkedHashMap<String, Object>();
        List<RoutingRule> all = rowsOf(file);
        List<RoutingRule> live = new ArrayList<RoutingRule>();
        int added = 0, modified = 0, deleted = 0;
        for (RoutingRule r : all) {
            if (r.getStatus() == RoutingRule.DELETED) deleted++;
            else live.add(r);
            if (r.getStatus() == RoutingRule.ADDED) added++;
            if (r.getStatus() == RoutingRule.MODIFIED) modified++;
        }
        loadNumbers(live);
        Map<String, Integer> channels = channels();
        int ossid = ossidOf(file);
        String text = RoutingText.fileText(null, ossid, live);
        Map<String, String> current = gatewayLines(file);
        List<String> now = rawLines(current), next = rawLines(RoutingText.lines(text));
        Set<String> nowKeys = new HashSet<String>(), nextKeys = new HashSet<String>();
        for (String l : now) nowKeys.add(lineKey(l));
        for (String l : next) nextKeys.add(lineKey(l));
        List<String> removedLines = new ArrayList<String>(), addedLines = new ArrayList<String>();
        for (String l : now) if (!nextKeys.contains(lineKey(l))) removedLines.add(l);
        for (String l : next) if (!nowKeys.contains(lineKey(l))) addedLines.add(l);
        RoutingPublish last = lastPublish(file);
        String base = current == null ? null : md5(RoutingText.normalize(current));
        res.put("text", text);
        res.put("added", added);
        res.put("modified", modified);
        res.put("deleted", deleted);
        res.put("removedLines", cut(removedLines));
        res.put("addedLines", cut(addedLines));
        res.put("costAlerts", costAlerts(admin, file, all, channels));
        List<String> problems = problems(file, live, channels);
        // 文件级的：找不到客户写不出 CCBSSID；没有规则是空文件，网关不接受
        if (ossid < 0) problems.add(0, "找不到客户 " + customerOf(file) + "（不在客户列表里），写不出 CCBSSID");
        if (live.isEmpty()) problems.add(0, "一条规则都没有：网关不接受空的路由文件");
        res.put("problems", problems);
        res.put("baseMd5", base);
        res.put("firstPublish", last == null && current != null);
        res.put("manualChange", last != null && current != null && !base.equals(md5(RoutingText.normalize(RoutingText.lines(last.getFileText())))));
        if (!numbersFile(file) && !defaultFile(file)) {
            res.put("opFile", gatewayLines("routing", file + "_OP") != null);
        }
        if (numbersFile(file)) {
            Map<String, String> main = gatewayLines("routing", customerOf(file));
            res.put("mainHasNumbers", main != null && hasNumberRouting(main));
        }
        return res;
    }

    /** 差异最多显示 500 行 */
    static List<String> cut(List<String> l) {
        if (l.size() <= 500) return l;
        List<String> out = new ArrayList<String>(l.subList(0, 500));
        out.add("……共 " + l.size() + " 行");
        return out;
    }

    static boolean hasNumberRouting(Map<String, String> lines) {
        for (String k : lines.keySet()) {
            if (k.trim().equalsIgnoreCase("A2PNumberRouting")) return true;
        }
        return false;
    }

    @Override
    public Map<String, Object> publish(final AdminInfo admin, String gw, final String file, String baseMd5, boolean force) throws Exception {
        RoutingV2ServiceImpl w = on(gw);
        if (w != this) return w.publish(admin, gw, file, baseMd5, force);
        Map<String, Object> res = new LinkedHashMap<String, Object>();
        if (!GatewayFiles.safeName(file)) {
            res.put("error", "文件名不对：" + file);
            return res;
        }
        final String lock = gateway + "|" + file;   // the same file name on two gateways is two files
        if (!publishing.add(lock)) {
            res.put("error", "这个文件正在发布，等它结束再发布");
            return res;
        }
        boolean started = false;
        try {
            Map<String, Object> p = preview(admin, gateway, file);
            @SuppressWarnings("unchecked")
            List<String> problems = (List<String>) p.get("problems");
            if (!problems.isEmpty()) {
                res.put("error", "有不能发布的问题：" + problems.get(0));
                res.put("problems", problems);
                return res;
            }
            String base = (String) p.get("baseMd5");
            if (baseMd5 != null && !baseMd5.isEmpty() && !baseMd5.equals(base)) {
                res.put("error", "预览之后网关上的内容变了，请重新预览");
                return res;
            }
            boolean manual = Boolean.TRUE.equals(p.get("manualChange")), first = Boolean.TRUE.equals(p.get("firstPublish"));
            if ((manual || first) && !force) {
                res.put("needForce", true);
                res.put("error", manual ? "网关上的文件在上次发布后被手工改过：先“从网关导入”，或确认覆盖"
                        : "网关上已有这个文件、这里没有发布过：先“从网关导入”，或确认覆盖（原文件会先备份）");
                return res;
            }
            String ts = new SimpleDateFormat("yyyyMMddHHmmss").format(new Date());
            String header = "generated by portal " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()) + " " + admin.getUsername()
                    + ". Do not edit by hand: changes here are lost on the next publish from the portal.";
            String text = "# " + header + "\n" + p.get("text");
            List<String> detail = new ArrayList<String>();
            if (manual) detail.add("覆盖了网关上手工修改的内容（已确认）");
            // 第一次发布先备份网关上的原文件（第 11 节问题 8）
            boolean backup = lastPublish(file) == null;
            // what each file was before: put back when the Cores do not load this publish (docs/Portal新版路由页面优化.md 1)
            final Map<String, String> undo = new LinkedHashMap<String, String>();
            undo.put(relPath(file), files.read(relPath(file)));
            files.write(relPath(file), text, backup ? ts : null);
            if (backup) detail.add("原文件备份为 " + relPath(file) + ".bak." + ts + "（如有）");
            if (Boolean.TRUE.equals(p.get("opFile"))) {
                String op = customerOf(file) + "_OP_routingInfo.cfg", opText = files.read(op);
                if (files.moveAside(op, ts)) {
                    undo.put(op, opText);
                    detail.add(op + " 改名为 .bak." + ts);
                }
            }
            if (Boolean.TRUE.equals(p.get("mainHasNumbers"))) {
                detail.add(stripNumbersFromMain(admin, customerOf(file), ts, undo));
            }
            // the cost alerts: all in this publish's detail; to DingTalk (@all) only those the last publish of this file did
            // not have, not the same ones on every publish (docs/Portal新版路由页面优化.md 5)
            @SuppressWarnings("unchecked")
            List<String> alerts = (List<String>) p.get("costAlerts");
            List<String> fresh = freshAlerts(file, alerts);
            for (String a : alerts) detail.add(ALERT + a);
            RoutingPublish row = new RoutingPublish();
            row.setGateway(gateway);
            row.setFileName(file);
            row.setOssid(ossidOf(file));
            row.setFileText(text);
            row.setFileMd5(md5(text));
            row.setBaseMd5(base);
            row.setResult("running");
            row.setDetail(String.join("\n", detail));
            row.setPublishedBy(admin.getUsername());
            row.setPublishedAt(new Date());
            publishMapper.insert(row);
            // 发布的是这一刻的规则：之后又改了的不算发布了
            final Map<Integer, Date> snapshot = new HashMap<Integer, Date>();
            for (RoutingRule r : rowsOf(file)) snapshot.put(r.getId(), r.getUpdatedAt());
            // 加载结果的时间是网关的时钟：记下 reload 前的值，变了就是这次 reload 之后的结果
            final Map<String, Map<String, String>> before = new HashMap<String, Map<String, String>>();
            for (String core : cores()) before.put(core, loadState(core));
            reload();
            if (!fresh.isEmpty()) {
                dingding("路由发布 " + file + "（" + admin.getUsername() + "）成本高于报价：\n" + String.join("\n", fresh)
                        + (fresh.size() < alerts.size() ? "\n（另有 " + (alerts.size() - fresh.size()) + " 条上次发布时已告警）" : ""));
            }
            final int id = row.getId();
            final String stamp = ts;
            poller.execute(new Runnable() {
                public void run() {
                    try {
                        confirm(id, file, before, snapshot, undo, stamp);
                    } catch (Exception e) {
                        log.error("routing v2: publish {} of {} not confirmed", id, file, e);
                    } finally {
                        publishing.remove(lock);
                    }
                }
            });
            started = true;
            res.put("id", id);
            return res;
        } finally {
            if (!started) publishing.remove(lock);
        }
    }

    /** 号码文件第一次发布时：从客户文件去掉 A2PNumberRouting（不去也对：有号码文件时它不生效，只是 WARN） */
    private String stripNumbersFromMain(AdminInfo admin, String customer, String ts, Map<String, String> undo) {
        try {
            String rel = customer + "_routingInfo.cfg", raw = files.read(rel);
            if (raw == null) return "客户文件不存在，没有改";
            StringBuilder b = new StringBuilder();
            for (String line : raw.split("\n", -1)) {
                if (!line.trim().toLowerCase(Locale.ROOT).startsWith("a2pnumberrouting")) b.append(line).append('\n');
            }
            String text = b.toString().replaceAll("\n+$", "\n");
            undo.put(rel, raw);
            files.write(rel, text, ts);
            if (lastPublish(customer) != null) {
                // 客户文件由这里管：记一次发布，下次不会当成手工修改
                RoutingPublish row = new RoutingPublish();
                row.setGateway(gateway);
                row.setFileName(customer);
                row.setOssid(ossidOf(customer));
                row.setFileText(text);
                row.setFileMd5(md5(text));
                row.setResult("ok");
                row.setDetail("号码路由移到号码文件：去掉 A2PNumberRouting");
                row.setPublishedBy(admin.getUsername());
                row.setPublishedAt(new Date());
                publishMapper.insert(row);
            }
            return "客户文件去掉了 A2PNumberRouting（原文件备份为 " + rel + ".bak." + ts + "）";
        } catch (Exception e) {
            log.warn("routing v2: A2PNumberRouting not removed from {}", customer, e);
            return "客户文件里的 A2PNumberRouting 没去掉（" + e.getMessage() + "），不影响号码路由：有号码文件时它不生效";
        }
    }

    private void reload() {
        if ("telnet".equalsIgnoreCase(reloadMode)) {
            for (String h : reloadHosts.split(",")) {
                if (!h.trim().isEmpty()) ThirdPartyLoginHelper.reloadRoute(h.trim());
            }
        } else {
            redis.publish(CONTROL, "RELOAD_ROUTING:-a");
        }
    }

    /** reload 之后这个字段变了（有值且和 reload 前不同） */
    static boolean changed(Map<String, String> now, Map<String, String> before, String field) {
        String v = now.get(field);
        return v != null && !v.isEmpty() && (before == null || !v.equals(before.get(field)));
    }

    /** 等各 Core 加载（6.3）：都加载了这个文件 → ok，规则标为已发布；有 Core 报这个文件失败 → failed；超时 → timeout */
    void confirm(int id, String file, Map<String, Map<String, String>> before, Map<Integer, Date> snapshot, Map<String, String> undo,
            String ts) throws Exception {
        String kind = kind(file);
        List<String> cores = new ArrayList<String>(before.keySet());
        Collections.sort(cores);
        Map<String, String> state = new TreeMap<String, String>();
        String result = null;
        long end = System.currentTimeMillis() + WAIT_MS;
        while (result == null) {
            Thread.sleep(2000);
            boolean all = true;
            for (String core : cores) {
                Map<String, String> h = loadState(core);
                String failed = h.get(kind + ".failed");
                if ("failed".equals(h.get(kind + ".result")) && changed(h, before.get(core), kind + ".failedAt")) {
                    state.put(core, "整次 reload 被拒绝：" + h.get(kind + ".failReason"));
                    result = "failed";
                } else if (changed(h, before.get(core), kind + ".loadedAt")) {
                    String mine = failedOf(failed, file);
                    if (mine != null) {
                        state.put(core, "这个文件加载失败：" + mine);
                        result = "failed";
                    } else {
                        state.put(core, "已加载 " + h.get(kind + ".loadedAt"));
                    }
                } else {
                    state.put(core, "还没加载");
                    all = false;
                }
            }
            if (result == null && all) result = cores.isEmpty() ? "unknown" : "ok";
            if (result == null && System.currentTimeMillis() > end) result = "timeout";
        }
        if ("ok".equals(result) || "unknown".equals(result)) {
            for (RoutingRule r : rowsOf(file)) {
                Date at = snapshot.get(r.getId());
                if (!snapshot.containsKey(r.getId()) || (at == null ? r.getUpdatedAt() != null : !at.equals(r.getUpdatedAt()))) {
                    continue;   // changed after the publish
                }
                if (r.getStatus() == RoutingRule.DELETED) {
                    ruleMapper.deleteAllNumbers(r.getId());
                    ruleMapper.deleteById(r.getId());
                } else if (r.getStatus() != RoutingRule.PUBLISHED) {
                    r.setStatus(RoutingRule.PUBLISHED);
                    r.setPublished(null);
                    ruleMapper.updateAllColumnById(r);
                }
            }
        }
        RoutingPublish row = publishMapper.selectById(id);
        StringBuilder d = new StringBuilder(row.getDetail() == null ? "" : row.getDetail());
        if (cores.isEmpty()) d.append(d.length() > 0 ? "\n" : "").append("没有找到 Core 的加载记录（").append(MODULES).append("），没有确认");
        for (Map.Entry<String, String> e : state.entrySet()) d.append(d.length() > 0 ? "\n" : "").append(e.getKey()).append("：").append(e.getValue());
        if ("failed".equals(result) && undo != null && !undo.isEmpty()) {
            d.append(d.length() > 0 ? "\n" : "").append(restore(file, undo, ts));
        } else if ("timeout".equals(result)) {
            d.append(d.length() > 0 ? "\n" : "").append("文件已写到网关，没有恢复：还没加载的 Core 在下次 reload 或重启时加载它");
        }
        row.setResult(result);
        row.setDetail(d.toString());
        publishMapper.updateById(row);
        log.info("routing v2: publish {} of {}: {}", id, file, result);
    }

    /** routing.failed（文件:原因;文件:原因）里这个文件的原因 */
    static String failedOf(String failed, String file) {
        if (failed == null || failed.isEmpty()) return null;
        for (String part : failed.split(";")) {
            if (part.startsWith(file + ":")) return part.substring(file.length() + 1);
        }
        return null;
    }

    private void dingding(String content) {
        if (dingdingUrl == null || dingdingUrl.isEmpty()) return;
        try {
            Map<String, Object> text = new HashMap<String, Object>();
            text.put("content", content);
            Map<String, Object> at = new HashMap<String, Object>();
            at.put("isAtAll", true);
            at.put("atMobiles", new ArrayList<String>());
            Map<String, Object> req = new HashMap<String, Object>();
            req.put("msgtype", "text");
            req.put("text", text);
            req.put("at", at);
            HttpUtil.postJson(dingdingUrl, JSON.toJSONString(req));
        } catch (Exception e) {
            log.warn("routing v2: dingding not sent: {}", content, e);
        }
    }

    @Override
    public Map<String, Object> publishStatus(int id) {
        RoutingPublish row = publishMapper.selectById(id);
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        if (row != null) {
            m.put("id", row.getId());
            m.put("file", row.getFileName());
            m.put("result", row.getResult());
            m.put("detail", row.getDetail());
            m.put("publishedBy", row.getPublishedBy());
            m.put("publishedAt", row.getPublishedAt());
        }
        return m;
    }

    // ---- 导入、回滚 ----

    /** 网关在用的内容（第 8 节）：客户文件加上旧的 {客户}_OP；号码文件没有时取客户文件和 _OP 里的号码规则 */
    private Map<String, String> importSource(String file, List<String> notes) {
        Map<String, String> lines = new LinkedHashMap<String, String>();
        if (numbersFile(file)) {
            Map<String, String> num = gatewayLines("routingNumber", file);
            if (num != null) {
                lines.putAll(num);
                notes.add("来自网关的号码文件 " + file);
                return lines;
            }
        }
        String main = numbersFile(file) ? customerOf(file) : file;
        merge(lines, gatewayLines("routing", main));
        if (!defaultFile(main)) {
            Map<String, String> op = gatewayLines("routing", main + "_OP");
            if (op != null) {
                merge(lines, op);
                notes.add("合并了旧的 " + main + "_OP_routingInfo.cfg（发布时它会改名为 .bak）");
            }
        }
        return lines;
    }

    private static void merge(Map<String, String> into, Map<String, String> from) {
        if (from == null) return;
        for (Map.Entry<String, String> e : from.entrySet()) {
            String old = into.get(e.getKey());
            into.put(e.getKey(), old == null || "CCBSSID".equalsIgnoreCase(e.getKey()) ? e.getValue() : old + ";" + e.getValue());
        }
    }

    @Override
    public Map<String, Object> importFromGateway(AdminInfo admin, String gw, String file, boolean confirm) throws Exception {
        RoutingV2ServiceImpl w = on(gw);
        if (w != this) return w.importFromGateway(admin, gw, file, confirm);
        Map<String, Object> res = new LinkedHashMap<String, Object>();
        List<String> notes = new ArrayList<String>();
        Map<String, String> lines = importSource(file, notes);
        List<RoutingRule> parsed = RoutingText.parse(lines, numbersFile(file), notes);
        return replaceRules(admin, file, parsed, notes, confirm, res);
    }

    /** 用 parsed 替换这个文件的全部规则（都是待发布）；confirm=false 只返回预览和检查结果 */
    private Map<String, Object> replaceRules(AdminInfo admin, String file, List<RoutingRule> parsed, List<String> notes, boolean confirm,
            Map<String, Object> res) {
        int ossid = ossidOf(file);
        Map<String, Integer> channels = channels();
        List<Map<String, Object>> view = new ArrayList<Map<String, Object>>();
        int i = 0;
        for (RoutingRule r : parsed) {
            r.setId(--i);   // temporary, for the checks and the messages
            r.setStatus(RoutingRule.ADDED);
            r.setNumberCount(r.getNumbers() == null ? null : r.getNumbers().size());
        }
        List<String> problems = problems(file, parsed, channels);
        for (RoutingRule r : parsed) view.add(view(r, channels));
        res.put("rules", view);
        res.put("notes", notes);
        res.put("problems", problems);
        res.put("ossid", ossid);
        if (!confirm) return res;
        if (ossid < 0) {
            res.put("error", "找不到客户 " + customerOf(file));
            return res;
        }
        for (RoutingRule old : rowsOf(file)) ruleMapper.deleteAllNumbers(old.getId());
        ruleMapper.delete(new EntityWrapper<RoutingRule>().eq("gateway", gateway).eq("file_name", file));
        for (RoutingRule r : parsed) {
            r.setId(null);
            r.setGateway(gateway);
            r.setFileName(file);
            r.setOssid(ossid);
            r.setStatus(RoutingRule.ADDED);
            r.setUpdatedBy(admin.getUsername());
            r.setUpdatedAt(new Date());
            if (r.getPriority() == null) r.setPriority(-1);
            ruleMapper.insert(r);
            if (r.getNumbers() != null) insertNumbers(r.getId(), file, r.getNumbers());
        }
        res.put("imported", parsed.size());
        return res;
    }

    private void insertNumbers(int ruleId, String file, List<String> numbers) {
        for (int i = 0; i < numbers.size(); i += 1000) {
            ruleMapper.insertNumbers(ruleId, file, numbers.subList(i, Math.min(numbers.size(), i + 1000)));
        }
    }

    @Override
    public List<Map<String, Object>> history(String gw, String file) {
        RoutingV2ServiceImpl w = on(gw);
        if (w != this) return w.history(gw, file);
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        List<RoutingPublish> rows = publishMapper.selectList(new EntityWrapper<RoutingPublish>().eq("gateway", gateway).eq("file_name", file).orderBy("id", false).last("LIMIT 200"));
        if (rows == null) return out;
        for (RoutingPublish r : rows) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("id", r.getId());
            m.put("publishedAt", r.getPublishedAt());
            m.put("publishedBy", r.getPublishedBy());
            m.put("result", r.getResult());
            m.put("detail", r.getDetail());
            m.put("fileMd5", r.getFileMd5());
            out.add(m);
        }
        return out;
    }

    @Override
    public Map<String, Object> historyText(int id) {
        RoutingPublish r = publishMapper.selectById(id);
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        if (r != null) {
            m.put("id", r.getId());
            m.put("file", r.getFileName());
            m.put("text", r.getFileText());
        }
        return m;
    }

    @Override
    public String rollback(AdminInfo admin, int publishId) {
        RoutingPublish row = publishMapper.selectById(publishId);
        if (row == null) return "发布记录不存在";
        RoutingV2ServiceImpl w = on(row.getGateway());
        if (w != this) return w.rollback(admin, publishId);
        List<String> notes = new ArrayList<String>();
        List<RoutingRule> parsed = RoutingText.parseText(row.getFileText(), numbersFile(row.getFileName()), notes);
        Map<String, Object> res = replaceRules(admin, row.getFileName(), parsed, notes, true, new LinkedHashMap<String, Object>());
        return (String) res.get("error");
    }

    // ---- 通道反查 ----

    @Override
    public Map<String, Object> channel(String gw, String name) {
        RoutingV2ServiceImpl w = on(gw);
        if (w != this) return w.channel(gw, name);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        for (String kind : new String[] { "routing", "routingNumber" }) {
            String v = version(kind);
            String json = v == null ? null : redis.hget("config:file:" + kind + ":" + v + ":channel", name);
            out.put(kind, json == null ? new JSONArray() : JSON.parseArray(json));
        }
        return out;
    }

    @Override
    public Object channelRoutes(String gw, String name, String customer) {
        RoutingV2ServiceImpl w = on(gw);
        if (w != this) return w.channelRoutes(gw, name, customer);
        String kind = numbersFile(customer) ? "routingNumber" : "routing";
        String v = version(kind);
        String json = v == null ? null : redis.hget("config:file:" + kind + ":" + v + ":channelRoutes", name + "|" + customer);
        return json == null ? new JSONArray() : JSON.parseArray(json);
    }

    // ---- 号码 ----

    private RoutingRule numberRule(int ruleId) {
        RoutingRule r = ruleMapper.selectById(ruleId);
        return r != null && "number".equals(r.getLayer()) ? r : null;
    }

    @Override
    public Map<String, Object> numbers(int ruleId, String q, int page, int size, boolean onlyInactive) throws Exception {
        RoutingV2ServiceImpl w = onRule(ruleId);
        if (w != this) return w.numbers(ruleId, q, page, size, onlyInactive);
        Map<String, Object> res = new LinkedHashMap<String, Object>();
        RoutingRule r = numberRule(ruleId);
        if (r == null) return res;
        size = Math.max(1, Math.min(size, 500));
        page = Math.max(1, page);
        Map<String, CountryInfo> countries = countries();
        List<String> numbers;
        int total;
        Set<String> inactive = null;
        if (onlyInactive) {
            List<String> all = ruleMapper.selectNumbers(ruleId);
            inactive = inactive(r, all);
            List<String> l = new ArrayList<String>();
            for (String n : all) if (inactive.contains(n) && (q == null || q.isEmpty() || n.startsWith(q))) l.add(n);
            total = l.size();
            numbers = l.subList(Math.min(l.size(), (page - 1) * size), Math.min(l.size(), page * size));
        } else {
            total = ruleMapper.countNumbersLike(ruleId, q);
            numbers = ruleMapper.pageNumbers(ruleId, q, (page - 1) * size, size);
            if (r.getStatus() == RoutingRule.PUBLISHED) inactive = inactive(r, numbers);
        }
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        for (String n : numbers) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("number", n);
            String cc = countryCode(n, countries);
            m.put("country", cc == null ? null : countries.get(cc).getName());
            m.put("status", r.getStatus() != RoutingRule.PUBLISHED ? "待发布" : inactive != null && inactive.contains(n) ? "未生效" : "生效");
            rows.add(m);
        }
        res.put("total", total);
        res.put("rows", rows);
        return res;
    }

    /** 这些号码里，有哪个 Core 的 Rules 没有的 */
    private Set<String> inactive(RoutingRule r, List<String> numbers) {
        Set<String> out = new HashSet<String>();
        for (String core : cores()) {
            for (int i = 0; i < numbers.size(); i += 1000) {
                List<String> part = numbers.subList(i, Math.min(numbers.size(), i + 1000)), fields = new ArrayList<String>();
                for (String n : part) fields.add("number:0:" + n + ":" + r.getPriority());
                List<String> v = redis.hmget(rulesKey(core, r.getFileName()), fields);
                for (int k = 0; k < part.size(); k++) if (v.get(k) == null) out.add(part.get(k));
            }
        }
        return out;
    }

    @Override
    public String exportNumbers(int ruleId) {
        RoutingRule r = numberRule(ruleId);
        return r == null ? "" : String.join("\n", ruleMapper.selectNumbers(ruleId)) + "\n";
    }

    /** 同一文件里同优先级的其他规则已有的号码 */
    private void conflicts(String file, int ruleId, int priority, List<String> numbers, List<String> errors) {
        int n = 0;
        for (int i = 0; i < numbers.size(); i += 1000) {
            List<Map<String, Object>> c = ruleMapper.numbersOfOtherRules(file, ruleId, priority, numbers.subList(i, Math.min(numbers.size(), i + 1000)));
            for (Map<String, Object> m : c) {
                if (n++ < 20) errors.add("号码 " + m.get("number") + " 在规则 #" + m.get("ruleId") + " 里优先级也是 " + priority);
            }
        }
        if (n > 20) errors.add("……同优先级冲突共 " + n + " 个号码");
    }

    @Override
    public Map<String, Object> uploadNumbers(AdminInfo admin, int ruleId, String mode, String text, boolean confirm) {
        RoutingV2ServiceImpl w = onRule(ruleId);
        if (w != this) return w.uploadNumbers(admin, ruleId, mode, text, confirm);
        Map<String, Object> res = new LinkedHashMap<String, Object>();
        List<String> errors = new ArrayList<String>();
        res.put("errors", errors);
        RoutingRule r = numberRule(ruleId);
        if (r == null) {
            errors.add("号码规则不存在");
            return res;
        }
        List<String> bad = new ArrayList<String>();
        List<String> valid = RuleChecker.numbers(Arrays.asList((text == null ? "" : text).split("[\\r\\n,;\\s]+")), bad);
        Set<String> existing = new HashSet<String>(ruleMapper.selectNumbers(ruleId));
        List<String> toAdd = new ArrayList<String>(), toDelete = new ArrayList<String>();
        int dup = 0, missing = 0;
        if ("delete".equals(mode)) {
            for (String n : valid) {
                if (existing.contains(n)) toDelete.add(n);
                else missing++;
            }
        } else if ("replace".equals(mode)) {
            Set<String> keep = new LinkedHashSet<String>(valid);
            for (String n : valid) if (!existing.contains(n)) toAdd.add(n);
            for (String n : existing) if (!keep.contains(n)) toDelete.add(n);
        } else {
            for (String n : valid) {
                if (existing.contains(n)) dup++;
                else toAdd.add(n);
            }
        }
        conflicts(r.getFileName(), ruleId, r.getPriority(), toAdd, errors);
        int after = ruleMapper.countNumbersOfFile(r.getFileName()) + toAdd.size() - toDelete.size();
        if (after > RuleChecker.MAX_NUMBERS_PER_FILE) {
            errors.add("这个文件的号码会有 " + after + " 个，超过 " + RuleChecker.MAX_NUMBERS_PER_FILE);
        }
        res.put("valid", valid.size());
        res.put("duplicate", dup);
        res.put("missing", missing);
        res.put("bad", bad.size());
        res.put("badLines", bad.size() > 100 ? bad.subList(0, 100) : bad);
        res.put("toAdd", toAdd.size());
        res.put("toDelete", toDelete.size());
        res.put("total", existing.size() + toAdd.size() - toDelete.size());
        if (!confirm || !errors.isEmpty() || toAdd.isEmpty() && toDelete.isEmpty()) {
            return res;
        }
        insertNumbers(ruleId, r.getFileName(), toAdd);
        for (int i = 0; i < toDelete.size(); i += 1000) {
            ruleMapper.deleteNumbers(ruleId, toDelete.subList(i, Math.min(toDelete.size(), i + 1000)));
        }
        RoutingRule u = new RoutingRule();
        u.setId(ruleId);
        if (r.getStatus() == RoutingRule.PUBLISHED) {
            u.setStatus(RoutingRule.MODIFIED);
            u.setPublished(publishedJson(r));
        }
        u.setUpdatedBy(admin.getUsername());
        u.setUpdatedAt(new Date());
        ruleMapper.updateById(u);
        res.put("saved", true);
        return res;
    }

    // ---- showRoutingCompare（9.1）----

    @Override
    public Map<String, Object> compare(int ssid, String file, boolean numbers, String gw) throws Exception {
        if (!gateways.isEmpty() && (gw == null || gw.trim().isEmpty())) {
            // no gateway given (the callers of before): the customer's gateway; a default file: the first gateway having it
            if (file == null || file.isEmpty()) return onSite(siteOf(ssid)).compare(ssid, file, numbers, null);
            Map<String, Object> first = null;
            for (RoutingV2ServiceImpl g : gateways.values()) {
                Map<String, Object> r = g.compare(ssid, file, numbers, null);
                if (r.get("rules") instanceof List && !((List<?>) r.get("rules")).isEmpty()) return r;
                if (first == null) first = r;
            }
            return first;
        }
        RoutingV2ServiceImpl w = on(gw);
        if (w != this) return w.compare(ssid, file, numbers, gw);
        Map<Integer, String> names = namesBySsid();
        String customer = file != null && !file.isEmpty() ? file : names.get(ssid);
        Map<String, Object> res = new LinkedHashMap<String, Object>();
        res.put("ossid", ssid);
        if (!gateway.isEmpty()) res.put("gateway", gateway);
        res.put("customer", customer);
        if (customer == null) return res;
        if (!defaultFile(customer)) {
            String type = serviceType(customer);
            res.put("defaultFile", type == null || type.isEmpty() ? null : type + RoutingText.DEFAULT_FILE_SUFFIX);
        }
        List<Map<String, Object>> rules = new ArrayList<Map<String, Object>>();
        for (String core : cores()) {
            Map<String, String> main = redis.hgetAll(rulesKey(core, customer));
            Map<String, String> num = defaultFile(customer) ? new HashMap<String, String>()
                    : redis.hgetAll(rulesKey(core, customer + RoutingText.NUMBER_FILE_SUFFIX));
            if (main.isEmpty() && num.isEmpty()) continue;
            res.put("loadedAt", loadState(core).get("routing.loadedAt"));
            boolean numberFile = !num.isEmpty();
            rules.addAll(compareRules(main, numberFile, false, names, numbers));
            rules.addAll(compareRules(num, false, true, names, numbers));
            break;
        }
        res.put("rules", rules);
        return res;
    }

    /** Rules 的字段（层:级:分组:优先级 → JSON）按 Source 合成一条一项；skipNumbers：有号码文件时客户文件的号码规则不生效 */
    static List<Map<String, Object>> compareRules(Map<String, String> fields, boolean skipNumbers, boolean numberFile,
            Map<Integer, String> names, boolean withNumbers) {
        Map<String, Map<String, Object>> bySource = new LinkedHashMap<String, Map<String, Object>>();
        for (Map.Entry<String, String> e : new TreeMap<String, String>(fields).entrySet()) {
            if (e.getKey().startsWith("_")) continue;
            String[] k = e.getKey().split(":");
            if (k.length < 4) continue;
            String layer = "second".equals(k[0]) ? "sec" : k[0];
            if (skipNumbers && "number".equals(layer)) continue;
            String group = String.join(":", Arrays.asList(k).subList(2, k.length - 1));
            JSONObject v = JSON.parseObject(e.getValue());
            String source = v.getString("Source");
            Map<String, Object> m = bySource.get(source);
            if (m == null) {
                m = new LinkedHashMap<String, Object>();
                m.put("layer", layer);
                m.put("level", Integer.parseInt(k[1]));
                m.put("groups", new ArrayList<String>());
                m.put("priority", Integer.parseInt(k[k.length - 1]));
                for (String c : new String[] { "Sender", "KeywordId", "ExcludeSender", "ExcludeKeywordId", "ExcludePhonePrefix" }) {
                    m.put(Character.toLowerCase(c.charAt(0)) + c.substring(1), v.getString(c));
                }
                m.put("template", v.getString("ReplaceContentByTemplate"));
                String relay = v.getString("Relay");
                Map<String, Object> rel = new LinkedHashMap<String, Object>();
                rel.put("mode", relay.contains(":") ? "weight" : relay.contains(",") ? "rr" : "single");
                List<Map<String, Object>> vendors = new ArrayList<Map<String, Object>>();
                for (String p : relay.split(",")) {
                    String[] sw = p.split(":");
                    Map<String, Object> x = new LinkedHashMap<String, Object>();
                    int s = Integer.parseInt(sw[0].trim());
                    x.put("ssid", s);
                    x.put("name", names.get(s));
                    x.put("ratio", sw.length > 1 ? Integer.valueOf(sw[1].trim()) : relay.contains(",") ? null : Integer.valueOf(100));
                    vendors.add(x);
                }
                rel.put("vendors", vendors);
                m.put("relay", rel);
                m.put("source", source);
                bySource.put(source, m);
            }
            @SuppressWarnings("unchecked")
            List<String> groups = (List<String>) m.get("groups");
            groups.add(group);
        }
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> m : bySource.values()) {
            if ("number".equals(m.get("layer"))) {
                @SuppressWarnings("unchecked")
                List<String> g = (List<String>) m.remove("groups");
                m.put("numberCount", g.size());
                if (withNumbers) m.put("numbers", g);
            }
            out.add(m);
        }
        return out;
    }

    /**
     * A publish the Cores did not load: each file back to what it was before (one that was not there is renamed
     * .bak.failed.{time}), then RELOAD_ROUTING, so the files and the Cores' memory agree. The new file left there would be
     * loaded at the next reload or restart of a Core, and a file that fails at start leaves the customer without routing
     * (A2PCustomerManager keeps the previous routing of a failed file only while running). docs/Portal新版路由页面优化.md 1
     */
    String restore(String file, Map<String, String> undo, String ts) {
        List<String> done = new ArrayList<String>();
        try {
            for (Map.Entry<String, String> e : undo.entrySet()) {
                if (e.getValue() != null) {
                    files.write(e.getKey(), e.getValue(), null);
                    done.add(e.getKey() + " 恢复为发布前的内容");
                } else if (files.moveAside(e.getKey(), "failed." + ts)) {
                    done.add(e.getKey() + " 发布前没有，改名为 " + e.getKey() + ".bak.failed." + ts);
                }
            }
            reload();
            done.add("已重新发送 RELOAD_ROUTING");
            return "发布失败，已恢复：" + String.join("；", done);
        } catch (Exception ex) {
            log.error("routing v2: files of {} not put back", file, ex);
            String msg = "路由发布失败，网关上的文件没能恢复（" + file + "：" + ex.getMessage() + "）。各 Core 仍用原来的规则，"
                    + "但重启时会加载这个失败的文件，这个客户会没有路由：请尽快改正后重新发布，或手工恢复文件";
            dingding(msg);
            done.add(msg);
            return String.join("；", done);
        }
    }

    /**
     * Publishes still "running" when Portal starts were cut by a restart: their confirm thread is gone. Marked interrupted
     * (the page polling them stops). docs/Portal新版路由页面优化.md 2
     */
    @PostConstruct
    public void markInterrupted() {
        try {
            List<RoutingPublish> l = publishMapper.selectList(new EntityWrapper<RoutingPublish>().eq("result", "running"));
            for (RoutingPublish r : l) {
                String d = r.getDetail() == null ? "" : r.getDetail();
                r.setResult("interrupted");
                r.setDetail((d.isEmpty() ? "" : d + "\n") + "Portal 在等各 Core 加载时重启，没有确认结果，文件没有恢复："
                        + "看规则页面上各 Core 的加载状态，有问题改正后重新发布");
                publishMapper.updateById(r);
            }
            if (!l.isEmpty()) log.warn("routing v2: {} publish(es) cut by a restart marked interrupted", l.size());
        } catch (Exception e) {
            log.warn("routing v2: publishes left running not checked", e);
        }
    }

    /** the updatedAt the page read (null: none sent, not checked); Portal writes dates to the second */
    public static Long expected(JSONObject o) {
        if (o == null || !o.containsKey("updatedAt")) return null;
        Date d = o.getDate("updatedAt");
        return d == null ? 0L : d.getTime();
    }

    /** to the second (DATETIME, and the date format of the answers); 0 = the page read none */
    static boolean sameTime(Date stored, Long read) {
        long a = stored == null ? 0L : stored.getTime() / 1000, b = read == null || read == 0L ? 0L : read / 1000;
        return a == b;
    }

    static String changedMeanwhile(RoutingRule r) {
        return "这条规则在你打开之后被 " + (r.getUpdatedBy() == null ? "别人" : r.getUpdatedBy()) + " 改过（"
                + (r.getUpdatedAt() == null ? "" : new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(r.getUpdatedAt()))
                + "）：这次操作没有执行，刷新后再改";
    }

    static final String ALERT = "成本告警：";

    /** the alerts the last publish of this file did not have (any result: they were sent then), docs/Portal新版路由页面优化.md 5 */
    private List<String> freshAlerts(String file, List<String> alerts) {
        List<RoutingPublish> l = publishMapper.selectList(new EntityWrapper<RoutingPublish>().eq("gateway", gateway).eq("file_name", file).orderBy("id", false).last("LIMIT 1"));
        Set<String> before = new HashSet<String>(alertsIn(l == null || l.isEmpty() ? null : l.get(0).getDetail()));
        List<String> out = new ArrayList<String>();
        for (String a : alerts) {
            if (!before.contains(a)) out.add(a);
        }
        return out;
    }

    /** the cost alerts a publish's detail lists */
    static List<String> alertsIn(String detail) {
        List<String> out = new ArrayList<String>();
        if (detail == null) return out;
        for (String line : detail.split("\n")) {
            if (line.startsWith(ALERT)) out.add(line.substring(ALERT.length()));
        }
        return out;
    }

    // ---- the gateways (docs/Portal路由页面多网关设计.md) ----

    /** routing.v2.gateways: one instance per gateway; not set: one gateway, this instance */
    @PostConstruct
    public void initGateways() {
        String list = env == null ? "" : env.getProperty("routing.v2.gateways", "").trim();
        for (String part : list.split(",")) {
            String key = part.trim();
            if (key.isEmpty()) continue;
            String p = "routing.v2.gateway." + key + ".";
            String which = env.getProperty(p + "redis", "").trim();
            GatewayRedis r = "primary".equalsIgnoreCase(which) || "secondary".equalsIgnoreCase(which) ? redis.using(which)
                    : GatewayRedis.connect(need(p + "redis.host"), Integer.parseInt(env.getProperty(p + "redis.port", "6379").trim()),
                            env.getProperty(p + "redis.password", ""), Integer.parseInt(env.getProperty(p + "redis.database", "0").trim()));
            GatewayFiles f = GatewayFiles.of(need(p + "upload.hosts"), env.getProperty(p + "upload.passwords", ""),
                    env.getProperty(p + "upload.dst-dir", uploadDir));
            gateways.put(key, forGateway(key, env.getProperty(p + "name", key), r, f, env.getProperty(p + "reload.hosts", reloadHosts)));
        }
        if (!gateways.isEmpty()) log.info("routing v2: gateways {}", gateways.keySet());
        try {
            int blank = ruleMapper.selectCount(new EntityWrapper<RoutingRule>().eq("gateway", ""));
            if (!gateways.isEmpty() && blank > 0) {
                log.warn("routing v2: {} rule(s) have no gateway (from before routing.v2.gateways): see db/2026-12-10-routing-v2-gateway.sql step 2", blank);
            }
        } catch (Exception e) {
            log.error("routing v2: no column gateway, run db/2026-12-10-routing-v2-gateway.sql first: {}", e.toString());
        }
    }

    private String need(String key) {
        String v = env.getProperty(key, "").trim();
        if (v.isEmpty()) throw new IllegalStateException(key + " is not set (routing.v2.gateways, docs/Portal路由页面多网关设计.md 2.1)");
        return v;
    }

    /** the instance doing the work of one gateway: this one's mappers and settings, that gateway's Redis and machines */
    RoutingV2ServiceImpl forGateway(String key, String name, GatewayRedis r, GatewayFiles f, String reload) {
        RoutingV2ServiceImpl w = new RoutingV2ServiceImpl();
        w.ruleMapper = ruleMapper;
        w.publishMapper = publishMapper;
        w.customerMapper = customerMapper;
        w.countryMapper = countryMapper;
        w.unitPriceService = unitPriceService;
        w.reloadMode = reloadMode;
        w.dingdingUrl = dingdingUrl;
        w.reloadHosts = reload == null ? "" : reload;
        w.redis = r;
        w.files = f;
        w.gateway = key;
        w.site = key;
        w.gatewayName = name;
        return w;
    }

    /** the instance of this gateway: one gateway, this; blank, the first one */
    RoutingV2ServiceImpl on(String gw) {
        if (gateways.isEmpty()) return this;
        if (gw == null || gw.trim().isEmpty()) return gateways.values().iterator().next();
        RoutingV2ServiceImpl w = gateways.get(gw.trim());
        if (w == null) throw new IllegalArgumentException("没有这个网关：" + gw);
        return w;
    }

    /** the instance of the gateway a rule is on */
    private RoutingV2ServiceImpl onRule(int id) {
        if (gateways.isEmpty()) return this;
        RoutingRule r = ruleMapper.selectById(id);
        return r == null ? this : on(r.getGateway());
    }

    /** the gateway of a customer_info.site (not case sensitive); none: the first */
    private RoutingV2ServiceImpl onSite(String s) {
        for (Map.Entry<String, RoutingV2ServiceImpl> e : gateways.entrySet()) {
            if (s != null && e.getKey().equalsIgnoreCase(s.trim())) return e.getValue();
        }
        return on(null);
    }

    private String siteOf(int ssid) {
        for (CustomerInfo c : everyCustomer()) {
            if (String.valueOf(ssid).equals(c.getSsid() == null ? null : c.getSsid().trim()) && !CustomerInfo.isChannelRole(c.getRole())) return c.getSite();
        }
        return null;
    }

    private List<Map<String, Object>> gatewayList() {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        Collection<RoutingV2ServiceImpl> all = gateways.isEmpty() ? Collections.singletonList(this) : gateways.values();
        for (RoutingV2ServiceImpl g : all) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("key", g.gateway);
            m.put("name", g.gatewayName);
            out.add(m);
        }
        return out;
    }

    /** customers on no gateway: their site is empty or not in routing.v2.gateways (docs/Portal路由页面多网关设计.md 2.4) */
    private List<String> unassigned() {
        List<String> out = new ArrayList<String>();
        if (gateways.isEmpty()) return out;
        Set<String> keys = new HashSet<String>();
        for (String k : gateways.keySet()) keys.add(k.toLowerCase(Locale.ROOT));
        for (CustomerInfo c : everyCustomer()) {
            String s = c.getSite() == null ? "" : c.getSite().trim().toLowerCase(Locale.ROOT);
            if (!CustomerInfo.isChannelRole(c.getRole()) && !keys.contains(s)) out.add(c.getCustomerName() + (s.isEmpty() ? "" : "（" + c.getSite().trim() + "）"));
        }
        return out;
    }
}
