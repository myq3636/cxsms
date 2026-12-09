package com.liugh.controller;

import java.util.HashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.alibaba.fastjson.JSONObject;
import com.liugh.annotation.CurrentUser;
import com.liugh.annotation.Log;
import com.liugh.base.Constant;
import com.liugh.config.ResponseHelper;
import com.liugh.config.ResponseModel;
import com.liugh.entity.AdminInfo;
import com.liugh.service.IRoutingV2Service;
import com.liugh.service.impl.RoutingV2ServiceImpl;

/**
 * 新版路由页面的接口（docs/Portal新版路由页面设计.md 第 9 节）：/api/v1/admin/routing2/*。
 * 查看所有管理员都可以；增删改、导入、发布、回滚只给 role=1（第 11 节问题 7）。
 */
@RestController
@RequestMapping("/admin/routing2")
public class RoutingV2Controller {

    @Autowired
    private IRoutingV2Service service;

    private static boolean canEdit(AdminInfo admin) {
        return admin != null && admin.getRole() != null && admin.getRole() == Constant.RoleType.ADMIN;
    }

    /** a gateway that is not configured ("没有这个网关：X"): its message to the page, here only (docs/Portal路由页面多网关设计.md 2.5) */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseModel<String> badGateway(IllegalArgumentException e) {
        return ResponseHelper.validationFailure(e.getMessage());
    }

    private static <T> ResponseModel<T> denied() {
        return ResponseHelper.validationFailure("只有管理员（role=1）可以修改和发布路由");
    }

    private static <T> ResponseModel<T> done(String error) {
        return error == null ? ResponseHelper.<T>successSimpleResponse() : ResponseHelper.<T>validationFailure(error);
    }

    @GetMapping("/files")
    public ResponseModel files(@CurrentUser AdminInfo admin, @RequestParam(name = "gw", defaultValue = "") String gw) {
        Map<String, Object> m = service.files(gw);
        m.put("canEdit", canEdit(admin));
        return ResponseHelper.buildSuccessfulResponseModel(m);
    }

    @GetMapping("/rules")
    public ResponseModel rules(@CurrentUser AdminInfo admin, @RequestParam("file") String file,
            @RequestParam(name = "country", required = false) String country, @RequestParam(name = "layer", required = false) String layer,
            @RequestParam(name = "level", required = false) String level, @RequestParam(name = "channel", required = false) String channel,
            @RequestParam(name = "sender", required = false) String sender, @RequestParam(name = "number", required = false) String number,
            @RequestParam(name = "gw", defaultValue = "") String gw) throws Exception {
        Map<String, String> f = new HashMap<String, String>();
        f.put("country", country);
        f.put("layer", layer);
        f.put("level", level);
        f.put("channel", channel);
        f.put("sender", sender);
        f.put("number", number);
        Map<String, Object> m = service.rules(gw, file, f);
        m.put("canEdit", canEdit(admin));
        return ResponseHelper.buildSuccessfulResponseModel(m);
    }

    @PostMapping("/rule/save")
    @Log(action = "保存路由规则", modelName = "新版路由", description = "保存路由规则")
    public ResponseModel save(@CurrentUser AdminInfo admin, @RequestBody JSONObject rule) throws Exception {
        if (!canEdit(admin)) return denied();
        return ResponseHelper.buildSuccessfulResponseModel(service.save(admin, rule));
    }

    @PostMapping("/rule/delete")
    @Log(action = "删除路由规则", modelName = "新版路由", description = "删除路由规则（发布后生效）")
    public ResponseModel delete(@CurrentUser AdminInfo admin, @RequestBody JSONObject req) {
        if (!canEdit(admin)) return denied();
        return done(service.delete(admin, req.getIntValue("id"), RoutingV2ServiceImpl.expected(req)));
    }

    @PostMapping("/rule/revert")
    @Log(action = "撤销路由规则的修改", modelName = "新版路由", description = "撤销未发布的修改")
    public ResponseModel revert(@CurrentUser AdminInfo admin, @RequestBody JSONObject req) {
        if (!canEdit(admin)) return denied();
        String note = service.revert(admin, req.getIntValue("id"), RoutingV2ServiceImpl.expected(req));
        return note == null || note.startsWith("规则已恢复") ? ResponseHelper.successSimpleResponse(note == null ? "已撤销" : note)
                : ResponseHelper.validationFailure(note);
    }

    @GetMapping("/preview")
    public ResponseModel preview(@CurrentUser AdminInfo admin, @RequestParam("file") String file, @RequestParam(name = "gw", defaultValue = "") String gw)
            throws Exception {
        if (!canEdit(admin)) return denied();
        return ResponseHelper.buildSuccessfulResponseModel(service.preview(admin, gw, file));
    }

    @PostMapping("/publish")
    @Log(action = "发布路由文件", modelName = "新版路由", description = "生成路由文件、上传、reload")
    public ResponseModel publish(@CurrentUser AdminInfo admin, @RequestBody JSONObject req) throws Exception {
        if (!canEdit(admin)) return denied();
        return ResponseHelper.buildSuccessfulResponseModel(service.publish(admin, req.getString("gw"), req.getString("file"), req.getString("baseMd5"),
                req.getBooleanValue("force")));
    }

    @GetMapping("/publish/status")
    public ResponseModel publishStatus(@RequestParam("id") int id) {
        return ResponseHelper.buildSuccessfulResponseModel(service.publishStatus(id));
    }

    @PostMapping("/import")
    @Log(action = "从网关导入路由", modelName = "新版路由", description = "用网关在用的内容替换规则")
    public ResponseModel importFromGateway(@CurrentUser AdminInfo admin, @RequestBody JSONObject req) throws Exception {
        if (!canEdit(admin)) return denied();
        return ResponseHelper.buildSuccessfulResponseModel(service.importFromGateway(admin, req.getString("gw"), req.getString("file"), req.getBooleanValue("confirm")));
    }

    @GetMapping("/channel")
    public ResponseModel channel(@RequestParam("name") String name, @RequestParam(name = "gw", defaultValue = "") String gw) {
        return ResponseHelper.buildSuccessfulResponseModel(service.channel(gw, name));
    }

    @GetMapping("/channel/routes")
    public ResponseModel channelRoutes(@RequestParam("name") String name, @RequestParam("customer") String customer,
            @RequestParam(name = "gw", defaultValue = "") String gw) {
        return ResponseHelper.buildSuccessfulResponseModel(service.channelRoutes(gw, name, customer));
    }

    @GetMapping("/history")
    public ResponseModel history(@RequestParam("file") String file, @RequestParam(name = "gw", defaultValue = "") String gw) {
        return ResponseHelper.buildSuccessfulResponseModel(service.history(gw, file));
    }

    @GetMapping("/history/text")
    public ResponseModel historyText(@RequestParam("id") int id) {
        return ResponseHelper.buildSuccessfulResponseModel(service.historyText(id));
    }

    @PostMapping("/rollback")
    @Log(action = "回滚路由", modelName = "新版路由", description = "用某次发布的文件替换规则（待发布）")
    public ResponseModel rollback(@CurrentUser AdminInfo admin, @RequestBody JSONObject req) {
        if (!canEdit(admin)) return denied();
        return done(service.rollback(admin, req.getIntValue("id")));
    }

    @GetMapping("/number/numbers")
    public ResponseModel numbers(@RequestParam("rule") int rule, @RequestParam(name = "q", required = false) String q,
            @RequestParam(name = "page", defaultValue = "1") int page, @RequestParam(name = "size", defaultValue = "50") int size,
            @RequestParam(name = "onlyInactive", defaultValue = "false") boolean onlyInactive) throws Exception {
        return ResponseHelper.buildSuccessfulResponseModel(service.numbers(rule, q, page, size, onlyInactive));
    }

    @GetMapping("/number/export")
    public ResponseModel exportNumbers(@RequestParam("rule") int rule) {
        return ResponseHelper.buildSuccessfulResponseModel(service.exportNumbers(rule));
    }

    @PostMapping("/number/upload")
    @Log(action = "修改号码路由的号码", modelName = "新版路由", description = "追加 / 删除 / 替换号码")
    public ResponseModel uploadNumbers(@CurrentUser AdminInfo admin, @RequestBody JSONObject req) {
        if (!canEdit(admin)) return denied();
        return ResponseHelper.buildSuccessfulResponseModel(service.uploadNumbers(admin, req.getIntValue("rule"), req.getString("mode"),
                req.getString("text"), req.getBooleanValue("confirm")));
    }
}
