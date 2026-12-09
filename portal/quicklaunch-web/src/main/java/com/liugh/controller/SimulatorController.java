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

import com.alibaba.fastjson.JSONObject;
import com.liugh.annotation.CurrentUser;
import com.liugh.annotation.Log;
import com.liugh.base.EnumberDTO;
import com.liugh.base.OperatorReportResponse;
import com.liugh.base.Result;
import com.liugh.config.ResponseHelper;
import com.liugh.config.ResponseModel;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.SimulatorConfigure;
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
import com.liugh.service.IUnitPriceRoutingService;
import com.liugh.service.IUserGroupService;
import com.liugh.service.IUserService;
import com.liugh.service.IVersionInfoService;

import io.swagger.annotations.Api;

import javax.annotation.PostConstruct;

import lombok.extern.slf4j.Slf4j;

@RestController
@Api(description="模拟器")
@RequestMapping("/admin")
@Slf4j
public class SimulatorController {
 
    @Autowired
    ISimulatorConfigService simulatorConfigService;
    
	@Value("${sms.file.path}")
	private String filePath;
	
	@PostConstruct
    public void init(){
		try {
			simulatorConfigService.initSimulatorConfigure();
		} catch (Exception e) {
			
		}
		
	}    
    
    @GetMapping("/simulator/query")
    public ResponseModel querySimulatorConfigure() throws Exception{		
    	SimulatorConfigure simulatorConfigure = simulatorConfigService.querySimulatorConfigure();
		return ResponseHelper.buildSuccessfulResponseModel(simulatorConfigure);
    }
    
    @PostMapping("/simulator/update")
    @Log(action="更新模拟器配置信息",modelName= "更新模拟器配置信息",description="更新模拟器配置信息接口")
    public ResponseModel<Map<String, Object>> updateSimulatorConfig(
            @RequestBody JSONObject requestJson) throws Exception{		
    	boolean result = simulatorConfigService.updateSimulatorConfigure(requestJson);
    	if (result) {
			return ResponseHelper.successSimpleResponse();
		}
		return ResponseHelper.errorSimpleResponse("更新配置失败");
    }
    
    @PostMapping("/simulator/status/update")
    public ResponseModel updateStatus(
    @RequestBody JSONObject requestJson) throws Exception{
    	if("start".equalsIgnoreCase(requestJson.getString("action"))){
    		simulatorConfigService.start();
    	}else{
    		simulatorConfigService.stop();
    	}    	
        return ResponseHelper.successSimpleResponse();
    }
    
}

