package com.liugh.controller;


import java.util.List;
import java.util.Map;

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
import com.liugh.entity.ContentBlacklist;
import com.liugh.entity.ContentWhitelist;
import com.liugh.entity.SimulatorConfigure;
import com.liugh.entity.WhitelistNum;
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
import com.liugh.service.IContentBlacklistService;
import com.liugh.service.IContentWhitelistService;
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
@Api(description="contentlist")
@RequestMapping("/admin")
@Slf4j
public class contentlistController {
 
    @Autowired
    IContentWhitelistService whitelistService;
    
    @Autowired
    IContentBlacklistService blacklistService;
    
	@PostConstruct
    public void init(){
				
	}    
    
	@PostMapping("/content/whitelist/list")
    public ResponseModel getWhiteList(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{			
		List<ContentWhitelist> list = whitelistService.findList(requestJson);
		return ResponseHelper.buildSuccessfulResponseModel(list);
    }   
    
    @PostMapping("/content/whitelist/add")
    public ResponseModel addContentWhitelist(@CurrentUser AdminInfo admin, @RequestParam("file")MultipartFile file,
			 @RequestParam("content") String content, @RequestParam("customer") int ssid, @RequestParam("comment") String comment,
			 @RequestParam("country") String country) throws Exception{	
		if (whitelistService.insertWhitelist(admin, file, content, ssid, country, comment)){
			return ResponseHelper.successSimpleResponse("添加成功");
		}else {
			return ResponseHelper.errorSimpleResponse("添加失败");
		}		

    }
    @PostMapping("/content/whitelist/delete")
    public ResponseModel delWhitelist(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{			
		if (whitelistService.delWhitelist(requestJson)){
			return ResponseHelper.successSimpleResponse("删除成功");
		}else {
			return ResponseHelper.errorSimpleResponse("删除失败");
		}
    }
    
    @PostMapping("/content/blacklist/list")
    public ResponseModel getBlackList(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{			
		List<ContentBlacklist> list = blacklistService.findList(requestJson);
		return ResponseHelper.buildSuccessfulResponseModel(list);
    }   
    
    @PostMapping("/content/blacklist/add")
    public ResponseModel addContentBlacklist(@CurrentUser AdminInfo admin, @RequestParam("file")MultipartFile file,
			 @RequestParam("content") String content, @RequestParam("customer") int ssid, @RequestParam("comment") String comment,
			 @RequestParam("country") String country) throws Exception{	
		if (blacklistService.insertBlacklist(admin, file, content, ssid, country, comment)){
			return ResponseHelper.successSimpleResponse("添加成功");
		}else {
			return ResponseHelper.errorSimpleResponse("添加失败");
		}		

    }
    @PostMapping("/content/blacklist/delete")
    public ResponseModel delBlacklist(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{			
		if (blacklistService.delBlacklist(requestJson)){
			return ResponseHelper.successSimpleResponse("删除成功");
		}else {
			return ResponseHelper.errorSimpleResponse("删除失败");
		}
    }
    
}

