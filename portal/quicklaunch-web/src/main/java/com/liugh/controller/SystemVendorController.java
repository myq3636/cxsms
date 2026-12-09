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
import com.liugh.entity.Quotation;
import com.liugh.entity.SimulatorConfigure;
import com.liugh.entity.TemplateContent;
import com.liugh.entity.VendorRPRecord;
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
import com.liugh.service.IShortCodeInfoService;
import com.liugh.service.ISimulatorConfigService;
import com.liugh.service.ISmsCdrInfoService;
import com.liugh.service.ISmsFileInfoService;
import com.liugh.service.ITemplateService;
import com.liugh.service.IUnitPriceRoutingService;
import com.liugh.service.IUserGroupService;
import com.liugh.service.IUserService;
import com.liugh.service.IVendorRPService;
import com.liugh.service.IVersionInfoService;
import com.liugh.service.IWhitelistService;
import com.liugh.service.entity.UnitPriceResponse;
import com.liugh.service.entity.VendorRPRecordResponse;

import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;

import javax.annotation.PostConstruct;

import lombok.extern.slf4j.Slf4j;

@RestController
@Api(description="vendor")
@RequestMapping("/admin")
@Slf4j
public class SystemVendorController {
 
    @Autowired
    IVendorRPService vendorRPService;
	
	@PostConstruct
    public void init(){
				
	}    
    
	@PostMapping("/vendorrp/list")
    public ResponseModel getWhiteList(@CurrentUser AdminInfo admin) throws Exception{			
		List<VendorRPRecordResponse> list = vendorRPService.findList();
		return ResponseHelper.buildSuccessfulResponseModel(list);
    } 
	
	@PostMapping("/vendorrp/delete")
	@Pass
    public ResponseModel delVendorRP(@CurrentUser AdminInfo admin,  @RequestBody JSONObject requestJson) throws Exception{			
		try {
			if(admin!=null) {
				log.info(admin.getUsername()+": access the url of /vendorrp/delete");
			}
			Integer id = requestJson.getInteger("id");
	   		if (vendorRPService.delVendorRPRecord(id)){
	   			return ResponseHelper.successSimpleResponse("删除成功");
	   		}else {
	   			return ResponseHelper.errorSimpleResponse("删除失败");
	   		}
		} catch (Exception e) {
			return ResponseHelper.errorSimpleResponse(e.getMessage());
		}
    }
	
    
    @PostMapping("/vendorrp/add")
    public ResponseModel addTemplatelist(@CurrentUser AdminInfo admin, 
			 @RequestParam("country") String country, 
			 @RequestParam("comment") String comment, 
			 @RequestParam("rssid") String rssid, 
			 @RequestParam("rpssid") String rpssid, 
			 @RequestParam("ossid") String ossid) throws Exception{	
	   	try {
	   		if(admin!=null) {
				log.info(admin.getUsername()+": access the url of /vendorrp/add");
			}
	   		if (vendorRPService.insertVendorRPRecord(admin, country, ossid, rssid, rpssid, comment)){
	   			return ResponseHelper.successSimpleResponse("添加成功");
	   		}else {
	   			return ResponseHelper.errorSimpleResponse("添加失败");
	   		}
		} catch (Exception e) {
			return ResponseHelper.errorSimpleResponse(e.getMessage());
		}				
   
    }
    
}

