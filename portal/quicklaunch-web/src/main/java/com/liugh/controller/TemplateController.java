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
import com.liugh.annotation.Pass;
import com.liugh.base.EnumberDTO;
import com.liugh.base.OperatorReportResponse;
import com.liugh.base.Result;
import com.liugh.config.ResponseHelper;
import com.liugh.config.ResponseModel;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.CMTemplateContent;
import com.liugh.entity.Quotation;
import com.liugh.entity.SimulatorConfigure;
import com.liugh.entity.TemplateContent;
import com.liugh.entity.TemplateValueContent;
import com.liugh.entity.WhitelistNum;
import com.liugh.service.IAdminInfoService;
import com.liugh.service.IAppInfoService;
import com.liugh.service.ICMTemplateService;
import com.liugh.service.ICdrService;
import com.liugh.service.ICreditService;
import com.liugh.service.ICustomerInfoService;
import com.liugh.service.IGroupInfoService;
import com.liugh.service.IMessageService;
import com.liugh.service.IOperatorInfoService;
import com.liugh.service.IQuotationService;
import com.liugh.service.IRoutingInfoService;
import com.liugh.service.IShortCodeInfoService;
import com.liugh.service.ISimulatorConfigService;
import com.liugh.service.ISmsCdrInfoService;
import com.liugh.service.ISmsFileInfoService;
import com.liugh.service.ITemplateService;
import com.liugh.service.ITemplateValueService;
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
@Api(description="template")
@RequestMapping("/admin")
@Slf4j
public class TemplateController {
 
    @Autowired
    ITemplateService templateService;
    
    @Autowired
    ITemplateValueService templateVService;
    
    @Autowired
    ICMTemplateService cmtemplateService;
    
    @Value("${upload.whitelist.source.dir}")
	private String uploadRoutingSourceDir;
	
	@PostConstruct
    public void init(){
				
	}    
    
	@PostMapping("/template/list")
    public ResponseModel getWhiteList(@CurrentUser AdminInfo admin, @RequestBody JSONObject requestJson) throws Exception{			
		String name = requestJson.getString("contentKey");
		List<TemplateContent> list = templateService.findList(name);
		return ResponseHelper.buildSuccessfulResponseModel(list);
    } 
	
	@PostMapping("/template/active")
	@Pass
    public ResponseModel activeTemplate(@CurrentUser AdminInfo admin) throws Exception{			
		try {
			if(admin!=null) {
				log.info(admin.getUsername()+": access the url of /template/active");
			}			
	   		if (templateService.activeTemplate()){
	   			return ResponseHelper.successSimpleResponse("更新成功");
	   		}else {
	   			return ResponseHelper.errorSimpleResponse("更新失败");
	   		}
		} catch (Exception e) {
			return ResponseHelper.errorSimpleResponse(e.getMessage());
		}
    }
	
    
    @PostMapping("/template/add")
    public ResponseModel addTemplatelist(@CurrentUser AdminInfo admin, 
			 @RequestParam("contentKey") String contentKey, @RequestParam("content") String content, @RequestParam("language") String language) throws Exception{	
	   	try {
	   		if(admin!=null) {
				log.info(admin.getUsername()+": access the url of /template/add"+" contentKey:"+contentKey+"; content:"+content+"; language:"+language);
			}
	   		if (templateService.insertTemplate(admin, contentKey, content, language)){
	   			return ResponseHelper.successSimpleResponse("添加成功");
	   		}else {
	   			return ResponseHelper.errorSimpleResponse("添加失败");
	   		}
		} catch (Exception e) {
			return ResponseHelper.errorSimpleResponse(e.getMessage());
		}				
   
    }
    
    @PostMapping("/template/del")
    public ResponseModel delTemplatelist(@CurrentUser AdminInfo admin, 
			 @RequestParam("contentKey") String contentKey, @RequestParam("content") String content, @RequestParam("language") String language) throws Exception{	
	   	try {
	   		if(admin!=null) {
				log.info(admin.getUsername()+": access the url of /template/del"+" contentKey:"+contentKey+"; content:"+content+"; language:"+language);
			}else {
				return ResponseHelper.errorSimpleResponse("删除失败");
			}
	   		if (templateService.delTemplate(admin, contentKey, content, language)){
	   			return ResponseHelper.successSimpleResponse("删除成功");
	   		}else {
	   			return ResponseHelper.errorSimpleResponse("删除失败");
	   		}
		} catch (Exception e) {
			return ResponseHelper.errorSimpleResponse(e.getMessage());
		}				
   
    }
    
    @PostMapping("/cmtemplate/list")
    public ResponseModel getcmTemplateList(@CurrentUser AdminInfo admin, @RequestBody JSONObject requestJson) throws Exception{			
		String name = requestJson.getString("name");
    	List<CMTemplateContent> list = cmtemplateService.findList(name);
		return ResponseHelper.buildSuccessfulResponseModel(list);
    }
    
    @PostMapping("/templatevalue/list")
    public ResponseModel getTemplateList(@CurrentUser AdminInfo admin, @RequestBody JSONObject requestJson) throws Exception{			
		String contentKey = requestJson.getString("contentKey");
		String content = requestJson.getString("content");
    	List<TemplateValueContent> list = templateVService.findList(contentKey,content);
		return ResponseHelper.buildSuccessfulResponseModel(list);
    }
    
    @PostMapping("/templatevalue/del")
    public ResponseModel delTemplateValuelist(@CurrentUser AdminInfo admin, 
    		@RequestBody JSONObject requestJson) throws Exception{	
	   	try {
	   		if(admin!=null) {
				log.info(admin.getUsername()+": access the url of /templatevalue/del"+" resquestJson:"+requestJson);
			}else {
				return ResponseHelper.errorSimpleResponse("删除失败");
			}
	   		int id = requestJson.getIntValue("id");
	   		if (templateVService.delTemplate(admin, id)){
	   			return ResponseHelper.successSimpleResponse("删除成功");
	   		}else {
	   			return ResponseHelper.errorSimpleResponse("删除失败");
	   		}
		} catch (Exception e) {
			return ResponseHelper.errorSimpleResponse(e.getMessage());
		}				
   
    }
    
}

