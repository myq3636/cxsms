package com.liugh.controller;


import java.util.List;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.alibaba.fastjson.JSONObject;
import com.liugh.annotation.CurrentUser;
import com.liugh.annotation.Log;
import com.liugh.base.EnumberDTO;
import com.liugh.base.OperatorReportResponse;
import com.liugh.base.Result;
import com.liugh.config.ResponseHelper;
import com.liugh.config.ResponseModel;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.Quotation;
import com.liugh.entity.SenderBlacklist;
import com.liugh.entity.SenderWhiteFilelist;
import com.liugh.entity.SenderWhitelist;
import com.liugh.entity.SimulatorConfigure;
import com.liugh.entity.WhitelistNum;
import com.liugh.entity.ssir.SsirPaList;
import com.liugh.entity.ssir.SsirSenderRegistry;
import com.liugh.entity.ssir.SsirSyncLog;
import com.liugh.entity.ssir.SsirSyncResult;
import com.liugh.service.IAdminInfoService;
import com.liugh.service.IAppInfoService;
import com.liugh.service.ICdrService;
import com.liugh.service.ICreditService;
import com.liugh.service.ICustomerInfoService;
import com.liugh.service.IGroupInfoService;
import com.liugh.service.IMessageService;
import com.liugh.service.IOperatorInfoService;
import com.liugh.service.IQuotationService;
import com.liugh.service.IRoutingInfoService;
import com.liugh.service.ISenderBlacklistService;
import com.liugh.service.ISenderWhitelistService;
import com.liugh.service.IShortCodeInfoService;
import com.liugh.service.ISimulatorConfigService;
import com.liugh.service.ISmsCdrInfoService;
import com.liugh.service.ISmsFileInfoService;
import com.liugh.service.IUnitPriceRoutingService;
import com.liugh.service.IUserGroupService;
import com.liugh.service.IUserService;
import com.liugh.service.IVersionInfoService;
import com.liugh.service.IWhitelistService;
import com.liugh.service.entity.UnitPriceResponse;

import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;

import javax.annotation.PostConstruct;

import lombok.extern.slf4j.Slf4j;

@RestController
@Api(description="senderlist")
@RequestMapping("/admin")
@Slf4j
public class senderlistController {
 
    @Autowired
    ISenderWhitelistService whitelistService;
    
    @Autowired
    ISenderBlacklistService blacklistService;
    
	@PostConstruct
    public void init(){
				
	}    
    
	@PostMapping("/sender/whitelist/list")
    public ResponseModel getWhiteList(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{			
		List<SenderWhitelist> list = whitelistService.findList(requestJson);
		return ResponseHelper.buildSuccessfulResponseModel(list);
    } 
	
	@PostMapping("/sender/whitelist/file/list")
    public ResponseModel getWhiteFileList(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{			
		List<SenderWhiteFilelist> list = whitelistService.findFileList(requestJson);
		return ResponseHelper.buildSuccessfulResponseModel(list);
    }
    
    @PostMapping("/sender/whitelist/add")
    public ResponseModel addSenderWhitelist(@CurrentUser AdminInfo admin, @RequestParam("file")MultipartFile file,
			 @RequestParam("sender") String sender, @RequestParam("customer") int ssid, @RequestParam("comment") String comment,
			 @RequestParam("action") String action, @RequestParam("country") String country, @RequestParam("pa") String pa) throws Exception{	
    	try {
    		if (whitelistService.insertWhitelist(admin, file, sender, ssid, action, country, comment, pa)){
    			return ResponseHelper.successSimpleResponse("添加成功");
    		}else {
    			return ResponseHelper.errorSimpleResponse("添加失败");
    		}
		} catch (Exception e) {
			return ResponseHelper.errorSimpleResponse(e.getMessage());
		}
				

    }
    
    @PostMapping("/sender/whitelist/delete")
    public ResponseModel delWhitelist(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{			
		if (whitelistService.delWhitelist(requestJson)){
			return ResponseHelper.successSimpleResponse("删除成功");
		}else {
			return ResponseHelper.errorSimpleResponse("删除失败");
		}
    }
    
    @PostMapping("/sender/whitelist/upload")
    public ResponseModel uploadSenderWhitelistFile(@CurrentUser AdminInfo admin, @RequestParam("file")MultipartFile file,
			  @RequestParam("country") String country) throws Exception{	
		if (whitelistService.uploadWhitelistFile(admin, file, country)){
			return ResponseHelper.successSimpleResponse("添加成功");
		}else {
			return ResponseHelper.errorSimpleResponse("添加失败");
		}		

    }
    
    @PostMapping("/sender/blacklist/list")
    public ResponseModel getBlackList(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{			
		List<SenderBlacklist> list = blacklistService.findList(requestJson);
		return ResponseHelper.buildSuccessfulResponseModel(list);
    }   
    
    @PostMapping("/sender/blacklist/add")
    public ResponseModel addSenderBlacklist(@CurrentUser AdminInfo admin, @RequestParam("file")MultipartFile file,
			 @RequestParam("sender") String sender, @RequestParam("customer") int ssid, @RequestParam("comment") String comment,
			 @RequestParam("country") String country) throws Exception{	
		if (blacklistService.insertBlacklist(admin, file, sender, ssid, country, comment)){
			return ResponseHelper.successSimpleResponse("添加成功");
		}else {
			return ResponseHelper.errorSimpleResponse("添加失败");
		}		

    }
    
    @PostMapping("/sender/noc/blacklist/add")
    public ResponseModel addSenderBlacklistForNoc(@CurrentUser AdminInfo admin, @RequestParam("file")MultipartFile file,
			 @RequestParam("sender") String sender, @RequestParam("customer") int ssid, @RequestParam("comment") String comment,
			 @RequestParam("country") String country) throws Exception{	
    	if(StringUtils.isNotBlank(country)&& country.startsWith("65")){
    		return ResponseHelper.errorSimpleResponse("SG 不允许添加黑名单");
    	}
		if (blacklistService.insertBlacklist(admin, file, sender, ssid, country, comment)){
			return ResponseHelper.successSimpleResponse("添加成功");
		}else {
			return ResponseHelper.errorSimpleResponse("添加失败");
		}		

    }
    
    @PostMapping("/sender/blacklist/delete")
    public ResponseModel delBlacklist(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{			
		if (blacklistService.delBlacklist(requestJson)){
			return ResponseHelper.successSimpleResponse("删除成功");
		}else {
			return ResponseHelper.errorSimpleResponse("删除失败");
		}
    }

    // ================================================================
    //   SSIR (SMS Sender ID Registry) 手动触发与状态查询
    // ================================================================

    /**
     * 手动触发 SSIR Sender ID 同步
     * POST /admin/sender/ssir/sync
     *
     * <p>使用配置文件中的默认参数，即刻拉取 ComReg SSIR API 并同步数据库。</p>
     */
    @PostMapping("/sender/ssir/sync")
    //@Log(modelName = "SenderList", action = "SSIR同步", description = "手动触发SSIR Sender ID同步")
    public ResponseModel triggerSsirSync(@CurrentUser AdminInfo admin) {
        log.info("admin [{}] triggered SSIR sync manually", admin.getUsername());
        try {
            SsirSyncResult result = whitelistService.triggerSsirSync("MANUAL", admin.getUsername());
            if (result.isSuccess()) {
                return ResponseHelper.buildSuccessfulResponseModel(result);
            } else {
                return ResponseHelper.errorSimpleResponse("SSIR同步失败: " + result.getErrorMsg());
            }
        } catch (Exception e) {
            log.error("SSIR sync API error", e);
            return ResponseHelper.errorSimpleResponse("SSIR同步异常: " + e.getMessage());
        }
    }

    /**
     * 查询 SSIR 同步状态：返回当前 IE 地区白名单数量
     * POST /admin/sender/ssir/status
     */
    @PostMapping("/sender/ssir/status")
    public ResponseModel getSsirStatus(@CurrentUser AdminInfo admin) {
        try {
            JSONObject requestJson = new JSONObject();
            requestJson.put("country", "353");
            requestJson.put("ssid", -1);
            List<SenderWhitelist> list = whitelistService.findList(requestJson);
            JSONObject status = new JSONObject();
            status.put("ieWhitelistCount", list == null ? 0 : list.size());
            status.put("country", "353");
            status.put("queryTime",
                    new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new java.util.Date()));
            return ResponseHelper.buildSuccessfulResponseModel(status);
        } catch (Exception e) {
            log.error("SSIR status query error", e);
            return ResponseHelper.errorSimpleResponse("SSIR状态查询异常: " + e.getMessage());
        }
    }

    // ================================================================
    //   SSIR 同步日志 & Sender/PA 注册列表查询
    // ================================================================

    /**
     * 查询 SSIR 同步日志列表（按时间倒序）
     * POST /admin/sender/ssir/log/list
     */
    @PostMapping("/sender/ssir/log/list")
    public ResponseModel getSsirSyncLogList(@CurrentUser AdminInfo admin) {
        try {
            List<SsirSyncLog> list = whitelistService.findSyncLogList();
            return ResponseHelper.buildSuccessfulResponseModel(list);
        } catch (Exception e) {
            log.error("SSIR sync log query error", e);
            return ResponseHelper.errorSimpleResponse("同步日志查询异常: " + e.getMessage());
        }
    }

    /**
     * 查询 SSIR Sender 注册列表
     * POST /admin/sender/ssir/registry/list
     */
    @PostMapping("/sender/ssir/registry/list")
    public ResponseModel getSsirSenderRegistryList(@CurrentUser AdminInfo admin,
            @RequestBody(required = false) JSONObject requestJson) {
        try {
            List<SsirSenderRegistry> list = whitelistService.findSenderRegistryList(requestJson);
            return ResponseHelper.buildSuccessfulResponseModel(list);
        } catch (Exception e) {
            log.error("SSIR sender registry query error", e);
            return ResponseHelper.errorSimpleResponse("Sender注册列表查询异常: " + e.getMessage());
        }
    }

    /**
     * 查询 SSIR PA/MSP 列表
     * POST /admin/sender/ssir/pa/list
     */
    @PostMapping("/sender/ssir/pa/list")
    public ResponseModel getSsirPaList(@CurrentUser AdminInfo admin) {
        try {
            List<SsirPaList> list = whitelistService.findPaList();
            return ResponseHelper.buildSuccessfulResponseModel(list);
        } catch (Exception e) {
            log.error("SSIR PA list query error", e);
            return ResponseHelper.errorSimpleResponse("PA列表查询异常: " + e.getMessage());
        }
    }

}
