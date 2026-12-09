package com.liugh.controller;

import java.util.ArrayList;
import java.util.HashMap;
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

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.liugh.annotation.CurrentUser;
import com.liugh.annotation.Log;
import com.liugh.annotation.Pass;
import com.liugh.config.ResponseHelper;
import com.liugh.config.ResponseModel;
import com.liugh.entity.AdminInfo;
import com.liugh.service.ICMTemplateService;
import com.liugh.service.ISimulatorConfigService;
import com.liugh.service.entity.SimulatorConfigureDTO;

import io.swagger.annotations.Api;


import lombok.extern.slf4j.Slf4j;


/**
 * <p>
 *  前端控制器
 * </p>
 *
 * @author liugh123
 * @since 2019-01-04
 */
@RestController
@Api(description="模拟器监控")
@RequestMapping("/admin")
@Slf4j
public class MonitorController {
 
	@Autowired
    ISimulatorConfigService simulatorConfigService;
    
	@Value("${sms.file.path}")
	private String filePath;
	
	@Autowired
	ICMTemplateService cmTemplateService;
	   
    
    @GetMapping("/monitor/keepalive")
    @Pass
    public ResponseModel keepalive(@CurrentUser AdminInfo admin) throws Exception{	
    	SimulatorConfigureDTO.lastKeepAliveTime = System.currentTimeMillis();
		return ResponseHelper.successSimpleResponse();
    }
    
    @PostMapping("/monitor/update")
    @Pass
    @Log(action="更新模拟器配置信息",modelName= "更新模拟器配置信息",description="更新模拟器配置信息接口")
    public ResponseModel<Map<String, Object>> updateSimulatorConfig(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{		
    	boolean result = simulatorConfigService.updateSimulatorConfigure(requestJson);
    	if (result) {
			return ResponseHelper.successSimpleResponse();
		}
		return ResponseHelper.errorSimpleResponse("更新配置失败");
    }
    
    @PostMapping("/monitor/simulator/status")
    @Pass
    public ResponseModel updateStatus(@CurrentUser AdminInfo admin,
    @RequestBody JSONObject requestJson) throws Exception{
    	if("start".equalsIgnoreCase(requestJson.getString("action"))){
    		simulatorConfigService.start();
    	}else{
    		simulatorConfigService.stop();
    	}
    	Map<String, Object> result = new HashMap<String, Object>();
    	result.put("status", SimulatorConfigureDTO.status);
    	result.put("ssid", requestJson.getString("ssid"));
        return ResponseHelper.buildSuccessfulResponseModel(result);
    }
    
    @PostMapping("/monitor/msgcount/query")
    @Pass
    public ResponseModel queryMsgCount(@CurrentUser AdminInfo admin,
    @RequestBody JSONObject requestJson) throws Exception{
    	Map<String, Long> result = simulatorConfigService.queryMsgCount();
        return ResponseHelper.buildSuccessfulResponseModel(result);
    }
    
    @PostMapping("/monitor/outmsgcount/query")
    @Pass
    public ResponseModel queryOutMsgCount(@CurrentUser AdminInfo admin,
    @RequestBody JSONObject requestJson) throws Exception{
    	Map<String, String> result = simulatorConfigService.queryOutMsgCount();
        return ResponseHelper.buildSuccessfulResponseModel(result);
    }
    
    @PostMapping("/monitor/portalmsgcount/query")
    @Pass
    public ResponseModel queryPortalMsgCount(@CurrentUser AdminInfo admin,
    @RequestBody JSONObject requestJson) throws Exception{
    	Map<String, String> result = simulatorConfigService.queryPortalMsgCount();
        return ResponseHelper.buildSuccessfulResponseModel(result);
    }
    
    @PostMapping("/monitor/msgcountrycount/query")
    @Pass
    public ResponseModel queryMsgCountryCount(@CurrentUser AdminInfo admin,
    @RequestBody JSONObject requestJson) throws Exception{
    	Map<String, List<String>> result = simulatorConfigService.queryMsgCountryCount();
        return ResponseHelper.buildSuccessfulResponseModel(result);
    }
    
    @PostMapping("/monitor/simulator/reset")
    @Pass
    public ResponseModel reset(@CurrentUser AdminInfo admin,
    @RequestBody JSONObject requestJson) throws Exception{
    	if("reset".equalsIgnoreCase(requestJson.getString("action"))){
    		if(simulatorConfigService.reset()){
    			return ResponseHelper.successSimpleResponse();
    		}else{
    			return ResponseHelper.errorSimpleResponse("reset 失败");
    		}
    	}
    	
        return ResponseHelper.errorSimpleResponse("reset 失败");
    }
    
    
    
    @PostMapping("/monitor/simulator/reset/country")
    @Pass
    public ResponseModel resetCountry(@CurrentUser AdminInfo admin,
    @RequestBody JSONObject requestJson) throws Exception{
    	if("reset".equalsIgnoreCase(requestJson.getString("action"))){
    		if(simulatorConfigService.resetCountry(requestJson)){
    			return ResponseHelper.successSimpleResponse();
    		}else{
    			return ResponseHelper.errorSimpleResponse("reset 失败");
    		}
    	}
    	
        return ResponseHelper.errorSimpleResponse("reset 失败");
    }
    
    @GetMapping("/monitor/rate/query")
    @Pass
    public ResponseModel queryRate(@CurrentUser AdminInfo admin, @RequestParam(name = "ssid", defaultValue = "0", required = false) int ssid) throws Exception{		
    	int rate = simulatorConfigService.queryRate(ssid);
    	Map<String, Object> result = new HashMap<String, Object>();
    	result.put("rate", rate);
    	result.put("ssid", ssid);
    	result.put("timemark", System.currentTimeMillis()/1000);
		return ResponseHelper.buildSuccessfulResponseModel(result);
    }
    
    @GetMapping("/monitor/rate/chart")
    @Pass
    public ResponseModel queryRateAll(@CurrentUser AdminInfo admin, @RequestParam(name = "ssid", defaultValue = "0", required = false) int ssid) throws Exception{		
    	Map<String, List<Object>> result = new HashMap<>();
    	List<Object> timeLine = new ArrayList<>();
    	List<Object> counts = new ArrayList<>();
    	for(Map.Entry<Integer, Integer> entry : SimulatorConfigureDTO.ratioMap.entrySet()){
    		Integer t = entry.getKey();   		
    		timeLine.add(t);
    		counts.add(entry.getValue());
    	}
    	result.put("timeLine", timeLine);
    	result.put("counts", counts);
		return ResponseHelper.buildSuccessfulResponseModel(result);
    }
    
    @PostMapping("/monitor/query/gap")
    @Pass
    public ResponseModel queryGap(@CurrentUser AdminInfo admin,
    @RequestBody JSONObject requestJson) throws Exception{
    	int gap = simulatorConfigService.queryGap(admin.getSsid());
    	Map<String, Integer> result = new HashMap<>();
    	result.put("gap", gap);
    	return ResponseHelper.buildSuccessfulResponseModel(result);
    }
    
    @PostMapping("/monitor/reset/gap")
    @Pass
    public ResponseModel resetGap(@CurrentUser AdminInfo admin,
    @RequestBody JSONObject requestJson) throws Exception{   	
		if(simulatorConfigService.setGap(requestJson.getIntValue("gap"))){
			return ResponseHelper.successSimpleResponse();
		}else{
			return ResponseHelper.errorSimpleResponse("reset 失败");
		}
    }
    
    @PostMapping("/monitor/cmtemplate/status")
    @Pass
    public ResponseModel queryCmtemplateStatus(@CurrentUser AdminInfo admin,
    @RequestBody JSONObject requestJson) throws Exception{   
    	log.info("received cm template status record:"+requestJson);
    	JSONObject channels = requestJson.getJSONObject("metaCallback");
    	JSONArray ay = channels.getJSONArray("changes");
    	for(int i=0; i<ay.size(); i++) {
    		JSONObject channel = ay.getJSONObject(i);
    		if("message_template_quality_update".equalsIgnoreCase(channel.getString("field"))) {
    			JSONObject templateQualityJson = channel.getJSONObject("value");
    			cmTemplateService.updateTemplate(templateQualityJson.getString("message_template_name"), templateQualityJson.getString("new_quality_score"));
    		}
    	}   	
    	return ResponseHelper.successSimpleResponse();
    }
    
    @PostMapping("/monitor/cmtemplate/sync")
    @Pass
    public ResponseModel syncCmtemplate(@CurrentUser AdminInfo admin) throws Exception{       	
    	cmTemplateService.syncTemplate(admin);	
    	return ResponseHelper.successSimpleResponse();
    }
}

