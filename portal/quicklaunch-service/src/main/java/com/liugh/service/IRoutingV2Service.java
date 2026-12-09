package com.liugh.service;

import java.util.List;
import java.util.Map;

import com.alibaba.fastjson.JSONObject;
import com.liugh.entity.AdminInfo;

/**
 * 新版路由页面（docs/Portal新版路由页面设计.md）：规则页面编辑客户文件和默认路由文件，号码路由页面编辑号码文件
 * {客户}_num（网关《号码路由单独文件设计》）。文件名参数都是去掉 _routingInfo.cfg 的名字。
 */
public interface IRoutingV2Service {

    /** 文件列表：客户（含号码文件的待发布数）、默认路由文件 */
    /** gw: the gateway, customer_info.site; "" with one gateway, blank: the first (docs/Portal路由页面多网关设计.md 2.5) */
    Map<String, Object> files(String gw);

    /** 一个文件的规则、每条的生效状态、各 Core 的加载结果；filters：country（sn）、layer、level、channel、sender、number */
    Map<String, Object> rules(String gw, String file, Map<String, String> filters) throws Exception;

    /** 新增或修改：返回 errors（不为空时没有保存）、warnings、id */
    Map<String, Object> save(AdminInfo admin, JSONObject rule) throws Exception;

    /** updatedAt: what the page read (null: not checked), docs/Portal新版路由页面优化.md 3 */
    String delete(AdminInfo admin, int id, Long updatedAt);

    String revert(AdminInfo admin, int id, Long updatedAt);

    /** 生成的文件、和网关在用内容的差异、成本告警、手工修改检查、不能发布的问题 */
    Map<String, Object> preview(AdminInfo admin, String gw, String file) throws Exception;

    /** 返回 id（发布记录）或 error；force：确认覆盖网关上被手工改过（或未导入过）的文件 */
    Map<String, Object> publish(AdminInfo admin, String gw, String file, String baseMd5, boolean force) throws Exception;

    Map<String, Object> publishStatus(int id);

    /** confirm=false：转换预览；true：用网关在用的内容替换这个文件的全部规则（待发布） */
    Map<String, Object> importFromGateway(AdminInfo admin, String gw, String file, boolean confirm) throws Exception;

    Map<String, Object> channel(String gw, String name);

    Object channelRoutes(String gw, String name, String customer);

    List<Map<String, Object>> history(String gw, String file);

    Map<String, Object> historyText(int id);

    String rollback(AdminInfo admin, int publishId);

    /** 号码路由：一条规则的号码，分页 */
    Map<String, Object> numbers(int ruleId, String q, int page, int size, boolean onlyInactive) throws Exception;

    String exportNumbers(int ruleId);

    /** mode：append / delete / replace；confirm=false 只返回检查结果 */
    Map<String, Object> uploadNumbers(AdminInfo admin, int ruleId, String mode, String text, boolean confirm);

    /** /routing/showRoutingCompare 的新格式（9.1）：网关在用的规则 */
    /** gw: blank, the customer's gateway (ssid), or the first gateway having file */
    Map<String, Object> compare(int ssid, String file, boolean numbers, String gw) throws Exception;
}
