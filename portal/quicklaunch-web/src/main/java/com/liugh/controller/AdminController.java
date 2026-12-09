package com.liugh.controller;

import java.io.File;
import java.io.FileOutputStream;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.plugins.Page;
import com.liugh.annotation.AccessLimit;
import com.liugh.annotation.CurrentUser;
import com.liugh.annotation.Log;
import com.liugh.annotation.Pass;
import com.liugh.annotation.ValidationParam;
import com.liugh.base.BusinessException;
import com.liugh.base.PostpayDailyLimitException;
import com.liugh.base.ChargeResponse;
import com.liugh.base.Constant;
import com.liugh.base.DailyReport;
import com.liugh.base.EnumberDTO;
import com.liugh.base.MonitorCRReportResponse;
import com.liugh.base.MonitorChartReport;
import com.liugh.base.MonitorCountryReport;
import com.liugh.base.MonitorCountryReportResponse;
import com.liugh.base.MonitorDuplicateNumResponse;
import com.liugh.base.MonitorLatencyDistributeResponse;
import com.liugh.base.MonitorLatencyReport;
import com.liugh.base.MonitorLatencyReportResponse;
import com.liugh.base.MonitorReport;
import com.liugh.base.MonitorRequest;
import com.liugh.base.MonitorSecondLatencyDistributeResponse;
import com.liugh.base.MonitorTopSenderDetailRequest;
import com.liugh.base.MonitorTopSenderDetailResponse;
import com.liugh.base.MonitorTopSenders;
import com.liugh.base.OperatorInfoResponse;
import com.liugh.base.OperatorReportResponse;
import com.liugh.base.PeerVolumeResponse;
import com.liugh.base.ProvinceReportWithOPResponse;
import com.liugh.base.PublicResultConstant;
import com.liugh.base.Result;
import com.liugh.base.RouteRecordResponse;
import com.liugh.base.RoutingInfoResponse;
import com.liugh.base.SMSLogging;
import com.liugh.base.StBillingBalance;
import com.liugh.base.TexterResponse;
import com.liugh.config.IOtools;
import com.liugh.config.ResponseHelper;
import com.liugh.config.ResponseModel;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.Cdr;
import com.liugh.entity.Message;
import com.liugh.entity.Quotation;
import com.liugh.entity.ShortCodeInfo;
import com.liugh.entity.SmsCdrInfo;
import com.liugh.entity.SmsFileInfo;
import com.liugh.entity.TexterMsgInfo;
import com.liugh.entity.UserInfo;
import com.liugh.service.IAdminInfoService;
import com.liugh.service.IAppInfoService;
import com.liugh.service.ICdrService;
import com.liugh.service.ICreditService;
import com.liugh.service.ICustomerInfoService;
import com.liugh.service.IGroupInfoService;
import com.liugh.service.IJXOperatorInfoService;
import com.liugh.service.IMessageService;
import com.liugh.service.IOPRoutingInfoService;
import com.liugh.service.IOperatorInfoService;
import com.liugh.service.IQuotationService;
import com.liugh.service.IRoutingInfoService;
import com.liugh.service.IShortCodeInfoService;
import com.liugh.service.ISmsCdrInfoService;
import com.liugh.service.ISmsFileInfoService;
import com.liugh.service.IUnitPriceRoutingService;
import com.liugh.service.IUserGroupService;
import com.liugh.service.IUserService;
import com.liugh.service.IVersionInfoService;
import com.liugh.service.entity.CountryResponse;
import com.liugh.service.entity.CustomerResponse;
import com.liugh.service.entity.QuotationRequest;
import com.liugh.service.entity.UnitPriceResponse;
import com.liugh.service.impl.MailServiceImpl;
import com.liugh.service.util.CountryInfoDictCacheManager;
import com.liugh.service.util.CustomerSSIDDictCacheManager;
import com.liugh.service.util.ThirdPartyLoginHelper;
import com.liugh.util.ComUtil;
import com.liugh.util.DateTimeUtil;
import com.liugh.util.QuotaManagerUtil;

import io.swagger.annotations.Api;
import io.swagger.annotations.ApiImplicitParam;
import io.swagger.annotations.ApiImplicitParams;
import io.swagger.annotations.ApiOperation;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.PostConstruct;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import lombok.extern.slf4j.Slf4j;

import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.shiro.authz.annotation.Logical;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.apache.shiro.authz.annotation.RequiresRoles;
import org.apache.tools.zip.ZipOutputStream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

/**
 * <p>
 *  前端控制器
 * </p>
 *
 * @author liugh123
 * @since 2019-01-04
 */
@RestController
@Api(description="管理端模块")
@RequestMapping("/admin")
@Slf4j
public class AdminController {

    /** 旧路由页面的写接口：停用，改用新版路由页面（RoutingV2Controller） */
    private static final boolean ROUTING_V1_WRITE = false;

    @Autowired
    private com.liugh.service.IRoutingV2Service routingV2Service;
 
	 @Autowired
	 IUserService userService;
	    
    @Autowired
    IAdminInfoService adminInfoService;
    
    @Autowired
    IMessageService messageService;
	
	@Autowired
    IUserGroupService userGroupService;
	
	@Autowired
    IGroupInfoService groupService;
	
	@Autowired
	IVersionInfoService versionService;
	
	@Autowired
	IShortCodeInfoService shortcodeService;
	
	@Autowired
    IAppInfoService appInfoService;
	
	@Autowired
	private ISmsFileInfoService smsFileInfoService;
	
	@Autowired
	private ISmsCdrInfoService smsCdrInfoService;
	
	@Autowired
	private IRoutingInfoService routingInfoService;
	
	@Autowired
	private IOPRoutingInfoService oproutingInfoService;
	
	@Autowired
	private IJXOperatorInfoService jxOperatorInfoService;
	
	@Autowired
	private ICustomerInfoService customerInfoService;
	
	@Autowired
    ICdrService cdrService;
	
	@Autowired
	IQuotationService quotationService;
	
	@Autowired
    IUnitPriceRoutingService unitPriceRoutingService;
	
	@Autowired
	IOperatorInfoService texterMsgService;
	
	@Autowired
	ICreditService creditService;
	
	@Autowired
	private MailServiceImpl mailService;
	
	@Value("${backend.monitor.url}")
	private String monitorURL;
	
	@Value("${logging.cdr.url}")
	private String loggingCdrUrl;
	
	@Value("${project.url}")
	 private String projectURL;

	@Value("${excel.path}")
	 private String downloadExcelPath;
	
	@Value("${excel.file.password.prefix:jxintelink}")
	 private String filePwdPrefix;
	
	@Value("${download.dir:/usr/local/download/}")
	private String downloadDir;
	
	@Value("${output.dir:/downloadfiles/}")
	private String outputDir;
	
	@Value("${failcdr.dir:/data/downloadfiles/}")
	private String failecdrDir;
	
	@Value("${sms.file.path}")
	private String filePath;
	
    @Value("${detailcdr.dir:/home/databackup/downloadfiles/portalcustomers/}")
    private String detailcdrDir;
	
	@PostConstruct
    public void init(){
		//init priceOfCountry
		try {
			unitPriceRoutingService.doLoadPriceOfCountry();
		} catch (Exception e) {
			// TODO: handle exception
		}
		
		try {
			customerInfoService.doLoadCustomerInfo();
		} catch (Exception e) {
			
		}
		
		try {
			adminInfoService.doLoadAdminInfo();
		} catch (Exception e) {
			
		}
		
		try {
			jxOperatorInfoService.doLoadJXOPInfo();
		} catch (Exception e) {
			
		}
		
	}
	 
    @GetMapping("/user/infoList")
    @ApiOperation(value="获取cdr列表", notes="需要header里加入Authorization")
    @ApiImplicitParams({
            @ApiImplicitParam(name = "pageIndex", value = "第几页"
                    , dataType = "String",paramType="query"),
            @ApiImplicitParam(name = "pageSize", value = "每页多少条"
                    , dataType = "String",paramType="query"),
            @ApiImplicitParam(name = "groupIds", value = "分组查询，组id列表，多个id用','分割"
            , dataType = "String",paramType="query"),
            @ApiImplicitParam(name = "startTime", value = "开始时间"
                    , dataType = "Long",paramType="query"),
            @ApiImplicitParam(name = "endTime", value = "结束时间"
                    , dataType = "Long",paramType="query")
    })
    @Pass
    public ResponseModel findInfoList(@RequestParam(name = "pageIndex", defaultValue = "1", required = false) Integer pageIndex,
                                     @RequestParam(name = "pageSize", defaultValue = "10", required = false) Integer pageSize,
                                     @RequestParam(name = "cdrType", defaultValue = "", required = false) String cdrType,
                                     @RequestParam(name = "order", defaultValue = "0", required = false) int order,
                                     @RequestParam(name = "statusCode", defaultValue = "-1", required = false) Integer statusCode,
                                     @RequestParam(name = "startTime", defaultValue = "", required = false) String startTime,
                                     @RequestParam(name = "endTime", defaultValue = "", required = false) String endTime,
                                     @RequestParam(name = "reciptAddress", defaultValue = "", required = false) String address
                                     ) throws Exception{        
        if (StringUtils.isNotBlank(address)) {
        	Page<Cdr> userPage = cdrService.selectCdrByAddr(new Page<Cdr>(pageIndex, pageSize),statusCode, cdrType, startTime, order, endTime,address);
            return ResponseHelper.buildSuccessfulResponseModel(userPage);
		}else {
			Page<Cdr> userPage = cdrService.selectPageByConditionUser(new Page<Cdr>(pageIndex, pageSize),statusCode, cdrType, startTime, order, endTime);
	        return ResponseHelper.buildSuccessfulResponseModel(userPage);
		}
        
    }
    
    @GetMapping("/sms/cdrList")
    @ApiOperation(value="获取cdr列表", notes="需要header里加入Authorization")
    @ApiImplicitParams({
            @ApiImplicitParam(name = "pageIndex", value = "第几页"
                    , dataType = "String",paramType="query"),
            @ApiImplicitParam(name = "pageSize", value = "每页多少条"
                    , dataType = "String",paramType="query"),
            @ApiImplicitParam(name = "groupIds", value = "分组查询，组id列表，多个id用','分割"
            , dataType = "String",paramType="query"),
            @ApiImplicitParam(name = "startTime", value = "开始时间"
                    , dataType = "Long",paramType="query"),
            @ApiImplicitParam(name = "endTime", value = "结束时间"
                    , dataType = "Long",paramType="query")
    })
    public ResponseModel findcdrList(@RequestParam(name = "pageIndex", defaultValue = "1", required = false) Integer pageIndex,
                                     @RequestParam(name = "pageSize", defaultValue = "10", required = false) Integer pageSize,
                                     @RequestParam(name = "order", defaultValue = "0", required = false) int order,
                                     @RequestParam(name = "statusCode", defaultValue = "-1", required = false) Integer statusCode,
                                     @RequestParam(name = "batch", defaultValue = "-1", required = false) Integer batch,
                                     @RequestParam(name = "startTime", defaultValue = "", required = true) String startTime,
                                     @RequestParam(name = "endTime", defaultValue = "", required = true) String endTime, @CurrentUser AdminInfo admin) throws Exception{
        //自定义分页关联查询列表
        //TODO
        Page<SmsCdrInfo> userPage = smsCdrInfoService.selectPageByConditionUser(new Page<SmsCdrInfo>(pageIndex, pageSize),statusCode, startTime, order, endTime, admin, batch);
        return ResponseHelper.buildSuccessfulResponseModel(userPage);
    }
    
    @GetMapping("/sms/provinceList")
    public ResponseModel findprovinceList(
                                     @RequestParam(name = "batch", defaultValue = "-1", required = false) Integer batch,
                                     @RequestParam(name = "startTime", defaultValue = "", required = true) String startTime,
                                     @RequestParam(name = "endTime", defaultValue = "", required = true) String endTime, @CurrentUser AdminInfo admin) throws Exception{
        
    	List<ProvinceReportWithOPResponse> responses = smsFileInfoService.queryprovinceList(batch, startTime, endTime, admin);
        return ResponseHelper.buildSuccessfulResponseModel(responses);
    }
    
    @GetMapping("/sms/batchList")
    public ResponseModel findbatchList(                                     
                                     @RequestParam(name = "startTime", defaultValue = "", required = true) String startTime,
                                     @RequestParam(name = "endTime", defaultValue = "", required = true) String endTime, @CurrentUser AdminInfo admin) throws Exception{
        
        List<Integer> result = smsFileInfoService.queryBatchList(startTime, endTime, admin);
        return ResponseHelper.buildSuccessfulResponseModel(result);
    }
    
    @GetMapping("/billing/stbalance")
    public ResponseModel findStBalance(                                     
                                     @RequestParam(name = "startTime", defaultValue = "", required = true) String startTime,
                                      @CurrentUser AdminInfo admin) throws Exception{
        
        List<StBillingBalance> result = creditService.queryStBalance(startTime);
        return ResponseHelper.buildSuccessfulResponseModel(result);
    }
    
    @GetMapping("/routing/showRouting")
    public ResponseModel findRouting(                                     
                                     @RequestParam(name = "customer", defaultValue = "", required = true) String customer,
                                     @RequestParam(name = "country", defaultValue = "", required = false) String country, 
                                     @RequestParam(name = "countryCode", defaultValue = "", required = false) String countryCode,
                                     @CurrentUser AdminInfo admin) throws Exception{
        
        RoutingInfoResponse response = routingInfoService.queryRoutingInfos(Integer.parseInt(customer), country);
        return ResponseHelper.buildSuccessfulResponseModel(response);
    }
    
    @GetMapping("/routing/showRoutingCompare")
    @Pass
    public ResponseModel showRoutingCompare(                                     
                                     @RequestParam(name = "ssid", defaultValue = "", required = true) int ssid,
                                     @RequestParam(name = "file", required = false) String file,
                                     @RequestParam(name = "numbers", defaultValue = "false") boolean numbers) throws Exception{
        
    	// 新格式（docs/Portal新版路由页面设计.md 9.1）：网关在用的规则
        return ResponseHelper.buildSuccessfulResponseModel(routingV2Service.compare(ssid, file, numbers));
    }
    
    @GetMapping("/routing/syncUnitPrice")
    public ResponseModel syncUnitPrice(@CurrentUser AdminInfo admin) throws Exception{ 
    	if(admin.getRole() == 1){
    		unitPriceRoutingService.doLoadPriceOfCountry();
    	}else{
    		return ResponseHelper.successSimpleResponse("该用户没有权限，请联系管理员");
    	}
        
        return ResponseHelper.successSimpleResponse();
    }
    
    @PostMapping("/routing/edit")
    @Log(action="编辑路由信息",modelName= "编辑路由信息模块",description="编辑路由信息接口")
    public ResponseModel<Map<String, Object>> editRouting(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{		
    	Result result = routingInfoService.editRouting(admin, requestJson);
    	if (result.getCode()==Result.SUCCESS.getCode()) {
			return ResponseHelper.successSimpleResponse();
		}
		return ResponseHelper.errorResponse(result);
    }
    
    @PostMapping("/sms/logging")
    //@Log(action="消息logging信息",modelName= "消息logging信息模块",description="消息logging信息接口")
    public ResponseModel smsLogging(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{			
		Page<SMSLogging> pages = smsCdrInfoService.querySMSLogging(admin, requestJson);
		return ResponseHelper.buildSuccessfulResponseModel(pages);
    }
    
    @PostMapping("/sms/customer/logging")
    //@Log(action="消息logging信息",modelName= "消息logging信息模块",description="消息logging信息接口")
    public ResponseModel smsCustomerLogging(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{			
		Page<SMSLogging> pages = smsCdrInfoService.querySMSCustomerLogging(admin, requestJson);
		return ResponseHelper.buildSuccessfulResponseModel(pages);
    }
    
    @PostMapping("/sms/download")
    @Pass
    public String downloadZip(@RequestParam(name = "ssid", defaultValue = "-1", required = false) Integer ssid,
            @RequestParam(name = "startTime", defaultValue = "", required = true) String startTimeDate,
            @RequestParam(name = "endTime", defaultValue = "", required = true) String endTimeDate,
            HttpServletResponse response){
		if (StringUtils.isBlank(endTimeDate)) {
			endTimeDate = QuotaManagerUtil.getCurrentDayString("GMT+8", "yyyy-MM-dd");
		}
		long startTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(startTimeDate, "yyyy-MM-dd", "GMT+8");
		long endTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(endTimeDate, "yyyy-MM-dd", "GMT+8");
		long interval = 1000*60*60*24;
		ArrayList<File> fileList = new ArrayList<File>();
		for (int i = 0; i <= (endTime-startTime)/interval; i++) {
			long dayTime = startTime+i*interval;
			String startDate = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(dayTime, "yyyyMMdd", "GMT+8");
			try {
				File file = new File(downloadDir+ssid+"/"+startDate+".csv");
				if (file.exists()) {					
					fileList.add(file);
				}else {
					log.warn("download file {} is not existed", ssid+"/"+startDate+".csv");
				}
				
			} catch (Exception e) {
				log.error("create file error with {}", startDate, e);
			}
			
		}
		try {
			String zipName = ssid+"_"+UUID.randomUUID().toString()+".zip";
	    	String outFile = downloadDir+ssid+"/output/"+zipName;
	    	File ouFile = new File(outFile);
	    	 if(!ouFile.getParentFile().exists()) {
	             if(!ouFile.getParentFile().mkdirs()) {
	                 log.error("create file dir failed");
	             }
	         }
	    	String currentDay = QuotaManagerUtil.getCurrentDayString("GMT+8", "yyyyMMdd");
	    	String password= filePwdPrefix+currentDay;
	        IOtools.compressMultiFiles(fileList, outFile, password);	        	        
	        response.setHeader("Access-Control-Allow-Origin", "*");  
        	response.setHeader("Access-Control-Allow-Methods", "POST, GET, OPTIONS, DELETE");
    		//用来指定本次预检请求的有效期，单位为秒，在此期间不用发出另一条预检请求
    		response.setHeader("Access-Control-Max-Age", "60");
    		//请求包含的字段内容，如有多个可用哪个逗号分隔如下
    		response.setHeader("Access-Control-Allow-Headers", "content-type,x-requested-with,Authorization, x-ui-request,lang");
    		//访问控制允许凭据，true为允许
    		response.setHeader("Access-Control-Allow-Credentials", "true");
	        return projectURL+outputDir+ssid+"/output/"+zipName;
		} catch (Exception e) {
			log.error("download file error", e);
		}    	
        return null;
    }
    
    @PostMapping("/failcdr/download")
    @Pass
    public String downloadFailedCDRZip(@RequestParam(name = "ssid", defaultValue = "-1", required = false) Integer ssid,
    		@RequestParam(name = "rssid", defaultValue = "-1", required = false) Integer rssid,
            @RequestParam(name = "startTime", defaultValue = "", required = true) String startTimeDate,
            @RequestParam(name = "outsubmitcode", defaultValue = "-2", required = true) Integer outsubmitcode,
            @RequestParam(name = "outdrcode", defaultValue = "0", required = true) Integer outdrcode,
            @RequestParam(name = "endTime", defaultValue = "", required = true) String endTimeDate,
            HttpServletResponse response){
		if (StringUtils.isBlank(endTimeDate)) {
			endTimeDate = QuotaManagerUtil.getCurrentDayString("GMT+8", "yyyy-MM-dd");
		}
		long startTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(startTimeDate, "yyyy-MM-dd", "GMT+8");
		long endTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(endTimeDate, "yyyy-MM-dd", "GMT+8");
		ArrayList<File> fileList = new ArrayList<File>();
		
		try {
			String fileName = ThirdPartyLoginHelper.downloadFailedCDRFile(ssid, rssid, outsubmitcode, outdrcode, startTime, endTime, monitorURL);
			if(StringUtils.isNotBlank(fileName)){
				
		    	String fileDir = failecdrDir+fileName;
		    	File file = new File(fileDir);
		    	 if(!file.getParentFile().exists()) {
		             if(!file.getParentFile().mkdirs()) {
		                 log.error("create file dir failed");
		             }
		         }
		    	fileList.add(file);
		    	String zipName = ssid+"_"+UUID.randomUUID().toString()+".zip";
		    	String outFile = failecdrDir+zipName;
		    	String currentDay = QuotaManagerUtil.getCurrentDayString("GMT+8", "yyyyMMdd");
		    	String password= filePwdPrefix+currentDay;
		        IOtools.compressMultiFiles(fileList, outFile, password);	        	        
		        response.setHeader("Access-Control-Allow-Origin", "*");  
	        	response.setHeader("Access-Control-Allow-Methods", "POST, GET, OPTIONS, DELETE");
	    		//用来指定本次预检请求的有效期，单位为秒，在此期间不用发出另一条预检请求
	    		response.setHeader("Access-Control-Max-Age", "60");
	    		//请求包含的字段内容，如有多个可用哪个逗号分隔如下
	    		response.setHeader("Access-Control-Allow-Headers", "content-type,x-requested-with,Authorization, x-ui-request,lang");
	    		//访问控制允许凭据，true为允许
	    		response.setHeader("Access-Control-Allow-Credentials", "true");
		        return projectURL+"download/"+zipName;
			}
			
			return null;
		} catch (Exception e) {
			log.error("download file error", e);
		}    	
        return null;
    }
    
    @PostMapping("/sms/customer/download")
    @Pass
    public String downloadCustomerZip(@CurrentUser AdminInfo admin, 
            @RequestParam(name = "startTime", defaultValue = "", required = true) String startTimeDate,
            @RequestParam(name = "endTime", defaultValue = "", required = true) String endTimeDate,
            HttpServletResponse response){
		if (StringUtils.isBlank(endTimeDate)) {
			endTimeDate = QuotaManagerUtil.getCurrentDayString("GMT+8", "yyyy-MM-dd");
		}
		long startTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(startTimeDate, "yyyy-MM-dd", "GMT+8");
		long endTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(endTimeDate, "yyyy-MM-dd", "GMT+8");
		long interval = 1000*60*60*24;
		int ssid = admin.getSsid();
		ArrayList<File> fileList = new ArrayList<File>();
		for (int i = 0; i <= (endTime-startTime)/interval; i++) {
			long dayTime = startTime+i*interval;
			String startDate = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(dayTime, "yyyyMMdd", "GMT+8");
			try {
				File file = new File(downloadDir+ssid+"/"+startDate+".csv");
				if (file.exists()) {					
					fileList.add(file);
				}else {
					log.warn("download file {} is not existed", ssid+"/"+startDate+".csv");
				}
				
			} catch (Exception e) {
				log.error("create file error with {}", startDate, e);
			}
			
		}
		try {
			String zipName = ssid+"_"+UUID.randomUUID().toString()+".zip";
	    	String outFile = downloadDir+ssid+"/output/"+zipName;
	    	File ouFile = new File(outFile);
	    	 if(!ouFile.getParentFile().exists()) {
	             if(!ouFile.getParentFile().mkdirs()) {
	                 log.error("create file dir failed");
	             }
	         }
	    	String currentDay = QuotaManagerUtil.getCurrentDayString("GMT+8", "yyyyMMdd");
	    	String password= filePwdPrefix+currentDay;
	        IOtools.compressMultiFiles(fileList, outFile, password);	        	        
	        response.setHeader("Access-Control-Allow-Origin", "*");  
        	response.setHeader("Access-Control-Allow-Methods", "POST, GET, OPTIONS, DELETE");
    		//用来指定本次预检请求的有效期，单位为秒，在此期间不用发出另一条预检请求
    		response.setHeader("Access-Control-Max-Age", "60");
    		//请求包含的字段内容，如有多个可用哪个逗号分隔如下
    		response.setHeader("Access-Control-Allow-Headers", "content-type,x-requested-with,Authorization, x-ui-request,lang");
    		//访问控制允许凭据，true为允许
    		response.setHeader("Access-Control-Allow-Credentials", "true");
	        return projectURL+outputDir+ssid+"/output/"+zipName;
		} catch (Exception e) {
			log.error("download file error", e);
		}    	
        return null;
    }
    
    @GetMapping("/sms/enumquery")
    //@Log(action="消息logging信息",modelName= "消息logging信息模块",description="消息logging信息接口")
    public ResponseModel enumquery(@CurrentUser AdminInfo admin,
    		@RequestParam(name = "number", defaultValue = "", required = true) String number) throws Exception{		
    	EnumberDTO enumberDTO = smsCdrInfoService.queryEnum(admin, number);
		return ResponseHelper.buildSuccessfulResponseModel(enumberDTO);
    }
    
    @PostMapping("/routing/delete")
    @Log(action="删除路由信息",modelName= "删除路由信息模块",description="删除路由信息接口")
    public ResponseModel<Map<String, Object>> deleteRouting(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{		
        // 旧的路由页面写旧配置名、另写 _OP_ 文件，新版网关不生效（docs/Portal新版路由页面设计.md 第 1、9 节）
        if (!ROUTING_V1_WRITE) return ResponseHelper.errorResponse(Result.ROUTING_V1_DISABLED);
    	Result result = routingInfoService.deleteRouting(admin, requestJson);
    	if (result.getCode()==Result.SUCCESS.getCode()) {
			return ResponseHelper.successSimpleResponse();
		}
		return ResponseHelper.errorResponse(result);
    }
    
    @GetMapping("/sms/opList")
    public ResponseModel findopList(                                     
                                     @RequestParam(name = "startTime", defaultValue = "", required = true) String startTime,
                                     @RequestParam(name = "endTime", defaultValue = "", required = true) String endTime, @CurrentUser AdminInfo admin) throws Exception{
    	 
    	List<OperatorReportResponse> result = smsFileInfoService.queryOpList(startTime, endTime, admin);
        return ResponseHelper.buildSuccessfulResponseModel(result);
    }
    
    @GetMapping("/sms/dailyReport")
    @ApiOperation(value="获取dailyReport", notes="需要header里加入Authorization")
    @ApiImplicitParams({
            @ApiImplicitParam(name = "pageIndex", value = "第几页"
                    , dataType = "String",paramType="query"),
            @ApiImplicitParam(name = "pageSize", value = "每页多少条"
                    , dataType = "String",paramType="query"),
            @ApiImplicitParam(name = "groupIds", value = "分组查询，组id列表，多个id用','分割"
            , dataType = "String",paramType="query"),
            @ApiImplicitParam(name = "startTime", value = "开始时间"
                    , dataType = "Long",paramType="query"),
            @ApiImplicitParam(name = "endTime", value = "结束时间"
                    , dataType = "Long",paramType="query")
    })
    public ResponseModel findDailyReport(@RequestParam(name = "pageIndex", defaultValue = "1", required = false) Integer pageIndex,
                                     @RequestParam(name = "pageSize", defaultValue = "10", required = false) Integer pageSize,
                                     @RequestParam(name = "order", defaultValue = "0", required = false) int order,
                                     @RequestParam(name = "startTime", defaultValue = "", required = true) String startTime,
                                     @RequestParam(name = "endTime", defaultValue = "", required = true) String endTime, @CurrentUser AdminInfo admin) throws Exception{
        //自定义分页关联查询列表
        //TODO
        Page<DailyReport> userPage = smsFileInfoService.queryDailyReport(new Page<SmsFileInfo>(pageIndex, pageSize),startTime, order, endTime, admin);
        return ResponseHelper.buildSuccessfulResponseModel(userPage);
    }
    
    @GetMapping("/chart/monitorSubmit")
    public ResponseModel findMonitorSubmitReport(@RequestParam(name = "customerId", defaultValue = "0", required = false) int customerId,
                                     @RequestParam(name = "dc", defaultValue = "0", required = false) int dc,
                                     @RequestParam(name = "country", defaultValue = "0", required = false) String country,
                                     @RequestParam(name = "startTime", defaultValue = "", required = false) String startTime,
                                     @RequestParam(name = "period", defaultValue = "6h", required = false) String period,
                                     @RequestParam(name = "endTime", defaultValue = "", required = false) String endTime, @CurrentUser AdminInfo admin) throws Exception{
        //TODO
    	MonitorRequest request = new MonitorRequest();
    	request.setCountry(country);
    	request.setOssid(customerId);
    	request.setRssid(dc);
    	String type = "5m";
    	long effectiveStartTime = 0L;
    	long effectiveEndTime = System.currentTimeMillis();
    	switch (period) {
		case "6h":
			effectiveStartTime = effectiveEndTime - 6*60*60*1000l;
			break;
		case "24h":
			effectiveStartTime = effectiveEndTime - 24*60*60*1000l;
			break;
		case "w":
			effectiveStartTime = effectiveEndTime - 7*24*60*60*1000l;
			type = "h";
			break;
		case "m":
			effectiveStartTime = effectiveEndTime - 31*24*60*60*1000l;
			type = "d";
			break;
		case "y":
			effectiveStartTime = effectiveEndTime - 12*31*24*60*60*1000l;
			type = "d";
			break;
		default:
			effectiveStartTime = effectiveEndTime - 6*60*60*1000l;
			break;
		}
    	request.setType(type);
    	request.setEndTime(effectiveEndTime);
    	request.setStartTime(effectiveStartTime);
    	MonitorReport report = smsCdrInfoService.querySubmitSummaryForMonitor(request, monitorURL);
    	
    	if (report !=null) {
			MonitorChartReport chartReport = report.convertToChartReport();
			return ResponseHelper.buildSuccessfulResponseModel(chartReport);
		}
		return ResponseHelper.buildSuccessfulResponseModel(null);
		
        
    }
    
    @GetMapping("/chart/customer/monitorSubmit")
    public ResponseModel findMonitorCustomerSubmitReport(@CurrentUser AdminInfo adminInfo, @RequestParam(name = "customerId", defaultValue = "0", required = false) int customerId,
                                     @RequestParam(name = "dc", defaultValue = "0", required = false) int dc,
                                     @RequestParam(name = "country", defaultValue = "0", required = false) String country,
                                     @RequestParam(name = "startTime", defaultValue = "", required = false) String startTime,
                                     @RequestParam(name = "period", defaultValue = "6h", required = false) String period,
                                     @RequestParam(name = "endTime", defaultValue = "", required = false) String endTime, @CurrentUser AdminInfo admin) throws Exception{
        //TODO
    	MonitorRequest request = new MonitorRequest();
    	request.setCountry(country);
    	request.setOssid(adminInfo.getSsid());
    	request.setRssid(dc);
    	String type = "5m";
    	long effectiveStartTime = 0L;
    	long effectiveEndTime = System.currentTimeMillis();
    	switch (period) {
		case "6h":
			effectiveStartTime = effectiveEndTime - 6*60*60*1000l;
			break;
		case "24h":
			effectiveStartTime = effectiveEndTime - 24*60*60*1000l;
			break;
		case "w":
			effectiveStartTime = effectiveEndTime - 7*24*60*60*1000l;
			type = "h";
			break;
		case "m":
			effectiveStartTime = effectiveEndTime - 31*24*60*60*1000l;
			type = "d";
			break;
		case "y":
			effectiveStartTime = effectiveEndTime - 12*31*24*60*60*1000l;
			type = "d";
			break;
		default:
			effectiveStartTime = effectiveEndTime - 6*60*60*1000l;
			break;
		}
    	request.setType(type);
    	request.setEndTime(effectiveEndTime);
    	request.setStartTime(effectiveStartTime);
    	MonitorReport report = smsCdrInfoService.querySubmitSummaryForMonitor(request, monitorURL);
    	
    	if (report !=null) {
			MonitorChartReport chartReport = report.convertToChartReport();
			return ResponseHelper.buildSuccessfulResponseModel(chartReport);
		}
		return ResponseHelper.buildSuccessfulResponseModel(null);
		
        
    }
    
    @GetMapping("/chart/monitorCurrentMsg")
    public ResponseModel findMonitorCurrentOutSubmitReport(@RequestParam(name = "customerId", defaultValue = "0", required = false) int customerId,
                                     @RequestParam(name = "dc", defaultValue = "0", required = false) int dc,
                                     @RequestParam(name = "country", defaultValue = "0", required = false) String country,
                                     @RequestParam(name = "startTime", defaultValue = "", required = false) String startTime,
                                     @RequestParam(name = "period", defaultValue = "6h", required = false) String period,
                                     @RequestParam(name = "endTime", defaultValue = "", required = false) String endTime, @CurrentUser AdminInfo admin) throws Exception{
        //TODO
    	MonitorRequest request = new MonitorRequest();
    	request.setCountry(country);
    	request.setOssid(customerId);
    	request.setRssid(dc);
    	String type = "1m";
    	long effectiveStartTime = 0L;
    	long effectiveEndTime = System.currentTimeMillis();
		effectiveStartTime = effectiveEndTime - 3*60*60*1000l;
    	request.setType(type);
    	request.setEndTime(effectiveEndTime);
    	request.setStartTime(effectiveStartTime);
    	MonitorReport report = smsCdrInfoService.queryCurrentOutSubmitSummaryForMonitor(request, monitorURL);
    	MonitorChartReport chartReport = null;
    	if (report !=null) {
			chartReport = report.convertToChartReport();			
		}
        report = smsCdrInfoService.queryCurrentInDRSummaryForMonitor(request, monitorURL);    	
    	if (report !=null) {
			MonitorChartReport chartReport1 = report.convertToChartReport();
			chartReport.setTotalINDRNum(chartReport1.getTotalINDRNum());
		}
    	if (chartReport == null) {
			chartReport = new MonitorChartReport();
		}
    	return ResponseHelper.buildSuccessfulResponseModel(chartReport);
		        
    }  
    
    @GetMapping("/chart/monitorSystemCdr")
    public ResponseModel findMonitorSystemCdrReport(@RequestParam(name = "startTime", defaultValue = "", required = false) String startTime,
    		                         @RequestParam(name = "period", defaultValue = "6h", required = false) String period,
                                     @RequestParam(name = "endTime", defaultValue = "", required = false) String endTime, @CurrentUser AdminInfo admin) throws Exception{
    	MonitorRequest request = new MonitorRequest();    	
    	String type = "1m";
    	long effectiveStartTime = 0L;
    	long effectiveEndTime = System.currentTimeMillis();    	
		effectiveStartTime = effectiveEndTime - 3*60*60*1000l;	
    	request.setType(type);
    	request.setEndTime(effectiveEndTime);
    	request.setStartTime(effectiveStartTime);
    	MonitorReport report = smsCdrInfoService.querySystemCdrSummaryForMonitor(request, monitorURL);    	
    	if (report !=null) {
			MonitorChartReport chartReport = report.convertToChartReport();
			return ResponseHelper.buildSuccessfulResponseModel(chartReport);
		}else {
			MonitorChartReport chartReport =new MonitorChartReport();
			return ResponseHelper.buildSuccessfulResponseModel(chartReport);
		}
		
		        
    }
    
    @GetMapping("/chart/monitorLoggingSystemCdr")
    public ResponseModel findMonitorLoggingSystemCdrReport(@RequestParam(name = "startTime", defaultValue = "", required = false) String startTime,
    		                         @RequestParam(name = "period", defaultValue = "6h", required = false) String period,
                                     @RequestParam(name = "endTime", defaultValue = "", required = false) String endTime, @CurrentUser AdminInfo admin) throws Exception{
    	MonitorRequest request = new MonitorRequest();    	
    	String type = "1m";
    	long effectiveStartTime = 0L;
    	long effectiveEndTime = System.currentTimeMillis();    	
		effectiveStartTime = effectiveEndTime - 3*60*60*1000l;	
    	request.setType(type);
    	request.setEndTime(effectiveEndTime);
    	request.setStartTime(effectiveStartTime);
    	MonitorReport report = smsCdrInfoService.querySystemLoggingCdrSummaryForMonitor(request, monitorURL);    	
    	if (report !=null) {
			MonitorChartReport chartReport = report.convertToChartReport();
			return ResponseHelper.buildSuccessfulResponseModel(chartReport);
		}else {
			MonitorChartReport chartReport =new MonitorChartReport();
			return ResponseHelper.buildSuccessfulResponseModel(chartReport);
		}
		
		        
    }
        
    
    @GetMapping("/chart/monitorDuplicateNum")
    public ResponseModel findMonitorDuplicateNum(@RequestParam(name = "customerId", defaultValue = "0", required = false) int customerId,
                                     @RequestParam(name = "dc", defaultValue = "0", required = false) int dc,
                                     @RequestParam(name = "country", defaultValue = "0", required = false) String country,
                                     @RequestParam(name = "startTime", defaultValue = "", required = false) String startTime,
                                     @RequestParam(name = "period", defaultValue = "6h", required = false) String period,
                                     @RequestParam(name = "endTime", defaultValue = "", required = false) String endTime, @CurrentUser AdminInfo admin) throws Exception{
        //TODO
    	MonitorRequest request = new MonitorRequest();
    	request.setCountry(country);
    	request.setOssid(customerId);
    	request.setRssid(dc);
    	String type = "h";
    	long effectiveStartTime = 0L;
    	long effectiveEndTime = System.currentTimeMillis();
    	effectiveStartTime = effectiveEndTime - 24*60*60*1000l;    	
    	request.setType(type);
    	request.setEndTime(effectiveEndTime);
    	request.setStartTime(effectiveStartTime);
    	MonitorDuplicateNumResponse report = smsCdrInfoService.queryMonitorDuplicateNumForMonitor(request, monitorURL);    	    	
    	if (report == null) {
			report = new MonitorDuplicateNumResponse();
		}
    	return ResponseHelper.buildSuccessfulResponseModel(report);
		
        
    }
    
    @GetMapping("/chart/monitorPeerVolumnSum")
    public ResponseModel findPeervolumnsum(@RequestParam(name = "customerId", defaultValue = "0", required = false) int customerId,
                                     @RequestParam(name = "dc", defaultValue = "0", required = false) int dc,
                                     @RequestParam(name = "country", defaultValue = "0", required = false) String country,
                                     @RequestParam(name = "startTime", defaultValue = "", required = false) String startTime,
                                     @RequestParam(name = "period", defaultValue = "6h", required = false) String period,
                                     @RequestParam(name = "endTime", defaultValue = "", required = false) String endTime, @CurrentUser AdminInfo admin) throws Exception{
        //TODO
    	MonitorRequest request = new MonitorRequest();
    	request.setCountry(country);
    	request.setOssid(customerId);
    	request.setRssid(dc);
    	String type = "h";
    	long effectiveStartTime = 0L;
    	long effectiveEndTime = System.currentTimeMillis();
    	String yyyyMMdd = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(effectiveEndTime, "yyyy-MM-dd", "GMT+8");
    	effectiveStartTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(yyyyMMdd, "yyyy-MM-dd", "GMT+8");
    	//long effectiveStartTime = 1518814660000L;
    	//long effectiveEndTime = 1618836260000L;
    	request.setType(type);
    	request.setEndTime(effectiveEndTime);
    	request.setStartTime(effectiveStartTime);
    	List<PeerVolumeResponse> report = smsCdrInfoService.queryPeervolumnsumForMonitor(request, monitorURL);    	    	
    	if (report == null) {
			report = new ArrayList<PeerVolumeResponse>();
		}
    	return ResponseHelper.buildSuccessfulResponseModel(report);
		
        
    }
    
    @GetMapping("/chart/monitorPeerPointVolumnSum")
    public ResponseModel findPeerPointvolumnsum(@RequestParam(name = "customerId", defaultValue = "0", required = false) int customerId,
                                     @RequestParam(name = "dc", defaultValue = "0", required = false) int dc,
                                     @RequestParam(name = "country", defaultValue = "0", required = false) String country,
                                     @RequestParam(name = "startTime", defaultValue = "", required = false) String startTime,
                                     @RequestParam(name = "period", defaultValue = "6h", required = false) String period,
                                     @RequestParam(name = "endTime", defaultValue = "", required = false) String endTime, @CurrentUser AdminInfo admin) throws Exception{
        //TODO
    	MonitorRequest request = new MonitorRequest();
    	request.setCountry(country);
    	request.setOssid(customerId);
    	request.setRssid(dc);
    	String type = "h";
    	String startTimeString = URLDecoder.decode(startTime, "UTF-8");
    	long effectiveStartTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(startTimeString, "yy-MM-dd HH:mm", "GMT+8");
    	long effectiveEndTime = effectiveStartTime+5*60*1000L-1L;
    	request.setType(type);
    	request.setEndTime(effectiveEndTime);
    	request.setStartTime(effectiveStartTime);
    	List<PeerVolumeResponse> report = smsCdrInfoService.queryPeervolumnsumForMonitor(request, monitorURL);    	    	
    	if (report == null) {
			report = new ArrayList<PeerVolumeResponse>();
		}
    	return ResponseHelper.buildSuccessfulResponseModel(report);
		
        
    }
    
    @GetMapping("/chart/monitorLatencyDistribute")
    public ResponseModel findMonitorLatencyDistribute(@RequestParam(name = "customerId", defaultValue = "0", required = false) int customerId,
                                     @RequestParam(name = "dc", defaultValue = "0", required = false) int dc,
                                     @RequestParam(name = "country", defaultValue = "0", required = false) String country,
                                     @RequestParam(name = "startTime", defaultValue = "", required = false) String startTime,
                                     @RequestParam(name = "period", defaultValue = "6h", required = false) String period,
                                     @RequestParam(name = "endTime", defaultValue = "", required = false) String endTime, @CurrentUser AdminInfo admin) throws Exception{
        //TODO
    	MonitorRequest request = new MonitorRequest();
    	request.setCountry(country);
    	request.setOssid(customerId);
    	request.setRssid(dc);
    	String type = "h";
    	long effectiveStartTime = 0L;
    	long effectiveEndTime = System.currentTimeMillis();
    	effectiveStartTime = effectiveEndTime - 24*60*60*1000l;    	
    	request.setType(type);
    	request.setEndTime(effectiveEndTime);
    	request.setStartTime(effectiveStartTime);
    	MonitorLatencyDistributeResponse report = smsCdrInfoService.queryLatencyDistributeForMonitor(request, monitorURL);
		if (report == null) {
			report = new MonitorLatencyDistributeResponse();
		}
    	return ResponseHelper.buildSuccessfulResponseModel(report);		        
    }
    
    @GetMapping("/chart/monitorSecondLatencyDistribute")
    public ResponseModel findMonitorSecondLatencyDistribute(@RequestParam(name = "customerId", defaultValue = "0", required = false) int customerId,
                                     @RequestParam(name = "dc", defaultValue = "0", required = false) int dc,
                                     @RequestParam(name = "country", defaultValue = "0", required = false) String country,
                                     @RequestParam(name = "startTime", defaultValue = "", required = false) String startTime,
                                     @RequestParam(name = "period", defaultValue = "6h", required = false) String period,
                                     @RequestParam(name = "endTime", defaultValue = "", required = false) String endTime, @CurrentUser AdminInfo admin) throws Exception{
        //TODO
    	MonitorRequest request = new MonitorRequest();
    	request.setCountry(country);
    	request.setOssid(customerId);
    	request.setRssid(dc);
    	String type = "h";
    	long effectiveStartTime = 0L;
    	long effectiveEndTime = System.currentTimeMillis();
    	effectiveStartTime = effectiveEndTime - 24*60*60*1000l;    	
    	request.setType(type);
    	request.setEndTime(effectiveEndTime);
    	request.setStartTime(effectiveStartTime);
    	MonitorSecondLatencyDistributeResponse report = smsCdrInfoService.querySecondLatencyDistributeForMonitor(request, monitorURL);
		if (report == null) {
			report = new MonitorSecondLatencyDistributeResponse();
		}
    	return ResponseHelper.buildSuccessfulResponseModel(report);		        
    }
    
    @GetMapping("/chart/monitorDR")
    public ResponseModel findMonitorDRReport(@RequestParam(name = "customerId", defaultValue = "0", required = false) int customerId,
                                     @RequestParam(name = "dc", defaultValue = "0", required = false) int dc,
                                     @RequestParam(name = "country", defaultValue = "0", required = false) String country,
                                     @RequestParam(name = "startTime", defaultValue = "", required = false) String startTime,
                                     @RequestParam(name = "period", defaultValue = "6h", required = false) String period,
                                     @RequestParam(name = "endTime", defaultValue = "", required = false) String endTime, @CurrentUser AdminInfo admin) throws Exception{
        //TODO
    	MonitorRequest request = new MonitorRequest();
    	request.setCountry(country);
    	request.setOssid(customerId);
    	request.setRssid(dc);
    	String type = "5m";
    	long effectiveStartTime = 0L;
    	long effectiveEndTime = System.currentTimeMillis();
    	switch (period) {
		case "6h":
			effectiveStartTime = effectiveEndTime - 6*60*60*1000l;
			break;
		case "24h":
			effectiveStartTime = effectiveEndTime - 24*60*60*1000l;
			break;
		case "w":
			effectiveStartTime = effectiveEndTime - 7*24*60*60*1000l;
			type = "h";
			break;
		case "m":
			effectiveStartTime = effectiveEndTime - 31*24*60*60*1000l;
			type = "d";
			break;
		case "y":
			effectiveStartTime = effectiveEndTime - 12*31*24*60*60*1000;
			type = "d";
			break;
		default:
			effectiveStartTime = effectiveEndTime - 6*60*60*1000l;
			break;
		}
    	request.setType(type);
    	request.setEndTime(effectiveEndTime);
    	request.setStartTime(effectiveStartTime);
    	MonitorReport report = smsCdrInfoService.queryDRSummaryForMonitor(request, monitorURL);
    	
    	if (report !=null) {
			MonitorChartReport chartReport = report.convertToChartReport();
			return ResponseHelper.buildSuccessfulResponseModel(chartReport);
		}
			return ResponseHelper.buildSuccessfulResponseModel(null);
        
    }
    
    @GetMapping("/chart/customer/monitorDR")
    public ResponseModel findMonitorCustomerDRReport(@CurrentUser AdminInfo adminInfo, @RequestParam(name = "customerId", defaultValue = "0", required = false) int customerId,
                                     @RequestParam(name = "dc", defaultValue = "0", required = false) int dc,
                                     @RequestParam(name = "country", defaultValue = "0", required = false) String country,
                                     @RequestParam(name = "startTime", defaultValue = "", required = false) String startTime,
                                     @RequestParam(name = "period", defaultValue = "6h", required = false) String period,
                                     @RequestParam(name = "endTime", defaultValue = "", required = false) String endTime, @CurrentUser AdminInfo admin) throws Exception{
        //TODO
    	MonitorRequest request = new MonitorRequest();
    	request.setCountry(country);
    	request.setOssid(adminInfo.getSsid());
    	request.setRssid(dc);
    	String type = "5m";
    	long effectiveStartTime = 0L;
    	long effectiveEndTime = System.currentTimeMillis();
    	switch (period) {
		case "6h":
			effectiveStartTime = effectiveEndTime - 6*60*60*1000l;
			break;
		case "24h":
			effectiveStartTime = effectiveEndTime - 24*60*60*1000l;
			break;
		case "w":
			effectiveStartTime = effectiveEndTime - 7*24*60*60*1000l;
			type = "h";
			break;
		case "m":
			effectiveStartTime = effectiveEndTime - 31*24*60*60*1000l;
			type = "d";
			break;
		case "y":
			effectiveStartTime = effectiveEndTime - 12*31*24*60*60*1000;
			type = "d";
			break;
		default:
			effectiveStartTime = effectiveEndTime - 6*60*60*1000l;
			break;
		}
    	request.setType(type);
    	request.setEndTime(effectiveEndTime);
    	request.setStartTime(effectiveStartTime);
    	MonitorReport report = smsCdrInfoService.queryDRSummaryForMonitor(request, monitorURL);
    	
    	if (report !=null) {
			MonitorChartReport chartReport = report.convertToChartReport();
			return ResponseHelper.buildSuccessfulResponseModel(chartReport);
		}
			return ResponseHelper.buildSuccessfulResponseModel(null);
        
    }
    
    @GetMapping("/chart/monitorLatency")
    public ResponseModel findMonitorLatencyReport(@RequestParam(name = "customerId", defaultValue = "0", required = false) int customerId,
                                     @RequestParam(name = "dc", defaultValue = "0", required = false) int dc,
                                     @RequestParam(name = "country", defaultValue = "0", required = false) String country,
                                     @RequestParam(name = "startTime", defaultValue = "", required = false) String startTime,
                                     @RequestParam(name = "period", defaultValue = "6h", required = false) String period,
                                     @RequestParam(name = "endTime", defaultValue = "", required = false) String endTime, @CurrentUser AdminInfo admin) throws Exception{
        //TODO
    	MonitorRequest request = new MonitorRequest();
    	request.setCountry(country);
    	request.setOssid(customerId);
    	request.setRssid(dc);
    	String type = "5m";
    	long effectiveStartTime = 0L;
    	long effectiveEndTime = System.currentTimeMillis();
    	switch (period) {
		case "6h":
			effectiveStartTime = effectiveEndTime - 6*60*60*1000l;
			break;
		case "24h":
			effectiveStartTime = effectiveEndTime - 24*60*60*1000l;
			break;
		case "w":
			effectiveStartTime = effectiveEndTime - 7*24*60*60*1000l;
			type = "h";
			break;
		case "m":
			effectiveStartTime = effectiveEndTime - 31*24*60*60*1000l;
			type = "d";
			break;
		case "y":
			effectiveStartTime = effectiveEndTime - 12*31*24*60*60*1000l;
			type = "d";
			break;
		default:
			effectiveStartTime = effectiveEndTime - 6*60*60*1000l;
			break;
		}
    	request.setType(type);
    	request.setEndTime(effectiveEndTime);
    	request.setStartTime(effectiveStartTime);
    	MonitorLatencyReport report = smsCdrInfoService.queryLatencyForMonitor(request, monitorURL);
    	
    	if (report !=null) {
			MonitorLatencyReportResponse chartReport = report.convertToResponse();
			return ResponseHelper.buildSuccessfulResponseModel(chartReport);
		}
    	return ResponseHelper.buildSuccessfulResponseModel(null);
    }
    
    @GetMapping("/chart/monitorCountrySummary")
    public ResponseModel findMonitorCountrySummaryReport(@RequestParam(name = "customerId", defaultValue = "0", required = false) int customerId,
                                     @RequestParam(name = "dc", defaultValue = "0", required = false) int dc,
                                     @RequestParam(name = "country", defaultValue = "0", required = false) String country,
                                     @RequestParam(name = "startTime", defaultValue = "", required = false) String startTime,
                                     @RequestParam(name = "period", defaultValue = "6h", required = false) String period,
                                     @RequestParam(name = "endTime", defaultValue = "", required = false) String endTime, @CurrentUser AdminInfo admin) throws Exception{
        //TODO
    	MonitorRequest request = new MonitorRequest();
    	request.setCountry(country);
    	request.setOssid(customerId);
    	request.setRssid(dc);
    	String type = "5m";
    	long effectiveStartTime = 0L;
    	long effectiveEndTime = System.currentTimeMillis();
    	switch (period) {
		case "6h":
			effectiveStartTime = effectiveEndTime - 6*60*60*1000L;
			break;
		case "24h":
			effectiveStartTime = effectiveEndTime - 24*60*60*1000l;
			break;
		case "w":
			effectiveStartTime = effectiveEndTime - 7*24*60*60*1000l;
			type = "h";
			break;
		case "m":
			effectiveStartTime = effectiveEndTime - 31*24*60*60*1000l;
			type = "d";
			break;
		case "y":
			effectiveStartTime = effectiveEndTime - 12*31*24*60*60*1000l;
			type = "d";
			break;
		default:
			effectiveStartTime = effectiveEndTime - 6*60*60*1000l;
			break;
		}
    	request.setType(type);
    	request.setEndTime(effectiveEndTime);
    	request.setStartTime(effectiveStartTime);
    	List<MonitorCountryReport> countryReports = smsCdrInfoService.queryCountrySummaryForMonitor(request, monitorURL);    	    	
    	if (countryReports !=null) {
    		Collections.sort(countryReports);
			MonitorCountryReportResponse response = new MonitorCountryReportResponse();
			List<Integer> totalInSubmitNum = new ArrayList<Integer>();
			List<Integer> totalOutSubmitNum = new ArrayList<Integer>();
			List<Integer> totalINDRNum = new ArrayList<Integer>();
			List<Integer> totalOutDRNum = new ArrayList<Integer>();			
			List<Integer> failOutDRNum = new ArrayList<Integer>();
			List<Integer> failInDRNum = new ArrayList<Integer>();
			List<Integer> failOutSubmitNum = new ArrayList<Integer>();
			List<Integer> failInSubmitNum = new ArrayList<Integer>();
			List<String> snList = new ArrayList<String>();
			response.setFailInDRNum(failInDRNum);
			response.setFailInSubmitNum(failInSubmitNum);
			response.setFailOutDRNum(failOutDRNum);
			response.setFailOutSubmitNum(failOutSubmitNum);
			response.setSnList(snList);
			response.setTotalINDRNum(totalINDRNum);
			response.setTotalInSubmitNum(totalInSubmitNum);
			response.setTotalOutDRNum(totalOutDRNum);
			response.setTotalOutSubmitNum(totalOutSubmitNum);
			for (MonitorCountryReport report : countryReports) {
				String countryName = (String)CountryInfoDictCacheManager.getInstance().get(report.getCountry());
				if (countryName == null) {
					countryName = report.getCountry();
				}
				snList.add(countryName);
				totalINDRNum.add(report.getInDR().getTotalNum());
				totalInSubmitNum.add(report.getInSubmit().getTotalNum());
				totalOutDRNum.add(report.getOutDR().getTotalNum());
				totalOutSubmitNum.add(report.getOutSubmit().getTotalNum());
				failInDRNum.add(report.getInDR().getFailNum());
				failInSubmitNum.add(report.getInSubmit().getFailNum());
				failOutDRNum.add(report.getOutDR().getFailNum());
				failOutSubmitNum.add(report.getOutSubmit().getFailNum());
			}			
			return ResponseHelper.buildSuccessfulResponseModel(response);
		}
    	return ResponseHelper.buildSuccessfulResponseModel(null);
    }
    
    @GetMapping("/chart/monitorTop20SendersReport")
    public ResponseModel findMonitorTop20SendersReport(@RequestParam(name = "customerId", defaultValue = "0", required = false) int customerId,
                                     @RequestParam(name = "dc", defaultValue = "0", required = false) int dc,
                                     @RequestParam(name = "country", defaultValue = "0", required = false) String country,
                                     @RequestParam(name = "startTime", defaultValue = "", required = false) String startTime,
                                     @RequestParam(name = "period", defaultValue = "6h", required = false) String period,
                                     @RequestParam(name = "endTime", defaultValue = "", required = false) String endTime, @CurrentUser AdminInfo admin) throws Exception{
        //TODO
    	MonitorRequest request = new MonitorRequest();
    	request.setCountry(country);
    	request.setOssid(customerId);
    	request.setRssid(dc);
    	request.setType(period);
    	long effectiveStartTime = 0L;
    	long effectiveEndTime = 0;
    	
    	request.setEndTime(effectiveEndTime);
    	request.setStartTime(effectiveStartTime);
    	MonitorTopSenders countryReports = smsCdrInfoService.queryTop20SendersForMonitor(request, monitorURL);    	    	   	
    	return ResponseHelper.buildSuccessfulResponseModel(countryReports);
    }
    
    @PostMapping("/chart/monitorTopSendersDetail")
    public ResponseModel findMonitorTopSendersDetailReport(@RequestBody JSONObject requestJson,
    		                          @CurrentUser AdminInfo admin) throws Exception{
        
        int customerId = requestJson.getIntValue("customer");
    	int dc = requestJson.getIntValue("dc");
    	int top = requestJson.getIntValue("top");
    	String country = requestJson.getString("country");
    	String sender = requestJson.getString("senderAddress");
    	String startTime = requestJson.getString("startTime");
    	String period = requestJson.getString("period");
    	String endTime = requestJson.getString("endTime");
    	MonitorTopSenderDetailRequest request = new MonitorTopSenderDetailRequest();
    	request.setCountry(country);
    	request.setOssid(customerId);
    	request.setRssid(dc);
    	request.setType(period);
    	long effectiveStartTime = 0L;
    	long effectiveEndTime = 0;
		if (StringUtils.isBlank(startTime)) {
			effectiveStartTime = (System.currentTimeMillis()/1000-24*60*60);
		}else {
			effectiveStartTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(startTime, "yyyy-MM-dd HH:mm:ss", "GMT+8")/1000;
		}		
				
		if (StringUtils.isBlank(endTime)) {
			effectiveEndTime = System.currentTimeMillis()/1000;
		}else {
			effectiveEndTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(endTime, "yyyy-MM-dd HH:mm:ss", "GMT+8")/1000;
		}
    	request.setEndTime(effectiveEndTime);
    	request.setStartTime(effectiveStartTime);
    	request.setSender(sender);
    	request.setTop(top);
    	List<MonitorTopSenderDetailResponse> countryReports = smsCdrInfoService.queryTopSenderDetailsForMonitor(request, monitorURL);    	    	   	
    	return ResponseHelper.buildSuccessfulResponseModel(countryReports);
    }
    
    @GetMapping("/chart/customer/monitorCountrySummary")
    public ResponseModel findMonitorCustomerCountrySummaryReport(@CurrentUser AdminInfo adminInfo, @RequestParam(name = "customerId", defaultValue = "0", required = false) int customerId,
                                     @RequestParam(name = "dc", defaultValue = "0", required = false) int dc,
                                     @RequestParam(name = "country", defaultValue = "0", required = false) String country,
                                     @RequestParam(name = "startTime", defaultValue = "", required = false) String startTime,
                                     @RequestParam(name = "period", defaultValue = "6h", required = false) String period,
                                     @RequestParam(name = "endTime", defaultValue = "", required = false) String endTime, @CurrentUser AdminInfo admin) throws Exception{
        //TODO
    	MonitorRequest request = new MonitorRequest();
    	request.setCountry(country);
    	request.setOssid(adminInfo.getSsid());
    	request.setRssid(dc);
    	String type = "5m";
    	long effectiveStartTime = 0L;
    	long effectiveEndTime = System.currentTimeMillis();
    	switch (period) {
		case "6h":
			effectiveStartTime = effectiveEndTime - 6*60*60*1000L;
			break;
		case "24h":
			effectiveStartTime = effectiveEndTime - 24*60*60*1000l;
			break;
		case "w":
			effectiveStartTime = effectiveEndTime - 7*24*60*60*1000l;
			type = "h";
			break;
		case "m":
			effectiveStartTime = effectiveEndTime - 31*24*60*60*1000l;
			type = "d";
			break;
		case "y":
			effectiveStartTime = effectiveEndTime - 12*31*24*60*60*1000l;
			type = "d";
			break;
		default:
			effectiveStartTime = effectiveEndTime - 6*60*60*1000l;
			break;
		}
    	request.setType(type);
    	request.setEndTime(effectiveEndTime);
    	request.setStartTime(effectiveStartTime);
    	List<MonitorCountryReport> countryReports = smsCdrInfoService.queryCountrySummaryForMonitor(request, monitorURL);    	    	
    	if (countryReports !=null) {
    		Collections.sort(countryReports);
			MonitorCountryReportResponse response = new MonitorCountryReportResponse();
			List<Integer> totalInSubmitNum = new ArrayList<Integer>();
			List<Integer> totalOutSubmitNum = new ArrayList<Integer>();
			List<Integer> totalINDRNum = new ArrayList<Integer>();
			List<Integer> totalOutDRNum = new ArrayList<Integer>();			
			List<Integer> failOutDRNum = new ArrayList<Integer>();
			List<Integer> failInDRNum = new ArrayList<Integer>();
			List<Integer> failOutSubmitNum = new ArrayList<Integer>();
			List<Integer> failInSubmitNum = new ArrayList<Integer>();
			List<String> snList = new ArrayList<String>();
			response.setFailInDRNum(failInDRNum);
			response.setFailInSubmitNum(failInSubmitNum);
			response.setFailOutDRNum(failOutDRNum);
			response.setFailOutSubmitNum(failOutSubmitNum);
			response.setSnList(snList);
			response.setTotalINDRNum(totalINDRNum);
			response.setTotalInSubmitNum(totalInSubmitNum);
			response.setTotalOutDRNum(totalOutDRNum);
			response.setTotalOutSubmitNum(totalOutSubmitNum);
			for (MonitorCountryReport report : countryReports) {
				String countryName = (String)CountryInfoDictCacheManager.getInstance().get(report.getCountry());
				if (countryName == null) {
					countryName = report.getCountry();
				}
				snList.add(countryName);
				totalINDRNum.add(report.getInDR().getTotalNum());
				totalInSubmitNum.add(report.getInSubmit().getTotalNum());
				totalOutDRNum.add(report.getOutDR().getTotalNum());
				totalOutSubmitNum.add(report.getOutSubmit().getTotalNum());
				failInDRNum.add(report.getInDR().getFailNum());
				failInSubmitNum.add(report.getInSubmit().getFailNum());
				failOutDRNum.add(report.getOutDR().getFailNum());
				failOutSubmitNum.add(report.getOutSubmit().getFailNum());
			}			
			return ResponseHelper.buildSuccessfulResponseModel(response);
		}
    	return ResponseHelper.buildSuccessfulResponseModel(null);
    }
    
    
    
    @GetMapping("/customer/list")
    public ResponseModel findCustomerList(@CurrentUser AdminInfo admin,
    		@RequestParam(name = "site", defaultValue = "All", required = false) String site) throws Exception{
		CustomerResponse response = adminInfoService.selectCustomerPOPList(site);
		return ResponseHelper.buildSuccessfulResponseModel(response);
	}
    
    @GetMapping("/customer/pop/list")
    public ResponseModel findCustomerPOPList(@CurrentUser AdminInfo admin,
    		@RequestParam(name = "site", defaultValue = "POP1", required = false) String site) throws Exception{
		CustomerResponse response = adminInfoService.selectCustomerPOPList(site);
		return ResponseHelper.buildSuccessfulResponseModel(response);
	}
    
    @GetMapping("/mo/customer/list")
    public ResponseModel findMOCustomerList(@CurrentUser AdminInfo admin) throws Exception{
		CustomerResponse response = adminInfoService.selectMOCustomerList();
		return ResponseHelper.buildSuccessfulResponseModel(response);
	}
    
    @GetMapping("/texter/operator/list")
    public ResponseModel findTexterOperatorList(@CurrentUser AdminInfo admin) throws Exception{
    	List<OperatorInfoResponse> response = texterMsgService.queryMccMncList();
		return ResponseHelper.buildSuccessfulResponseModel(response);
	}
    
    @PostMapping("/texter/test")
    public ResponseModel Textertest(@RequestParam(name = "mccmnc", defaultValue = "", required = true) String mccmnc,
            @RequestParam(name = "duration", defaultValue = "5", required = false) String duration,
            @CurrentUser AdminInfo admin) throws Exception{
    	TexterResponse response = texterMsgService.queryTexter(mccmnc, duration);
		return ResponseHelper.buildSuccessfulResponseModel(response);
	}
    
    @GetMapping("/texter/test/result")
    public ResponseModel queryTexterResult(@RequestParam(name = "pageIndex", defaultValue = "1", required = false) Integer pageIndex,
            @RequestParam(name = "pageSize", defaultValue = "10", required = false) Integer pageSize,
    		@RequestParam(name = "msgKey", defaultValue = "", required = false) String msgKey,
            @CurrentUser AdminInfo admin) throws Exception{
    	Page<TexterMsgInfo> response = texterMsgService.queryTexterResult(new Page<TexterMsgInfo>(pageIndex, pageSize), msgKey);
		return ResponseHelper.buildSuccessfulResponseModel(response);
	}
    
    @GetMapping("/country/list")
    public ResponseModel findCountryList(@CurrentUser AdminInfo admin) throws Exception{
		CountryResponse response = adminInfoService.selectCountryList();
		return ResponseHelper.buildSuccessfulResponseModel(response);
	}
    
    
    @GetMapping("/user/charge")
    public ResponseModel charge(@RequestParam(name = "pageIndex", defaultValue = "1", required = false) Integer pageIndex,
	            @RequestParam(name = "pageSize", defaultValue = "10", required = false) Integer pageSize,
	            @CurrentUser AdminInfo admin) throws Exception{
	//自定义分页关联查询列表
	//TODO
	Page<ChargeResponse> userPage = adminInfoService.selectChargeRecord(new Page<ChargeResponse>(pageIndex, pageSize), admin);
	return ResponseHelper.buildSuccessfulResponseModel(userPage);
	}
    
    @PostMapping("/user/updatePwd")
    @ApiOperation(value="修改用户密码", notes="需要header里加入Authorization")
    @ApiImplicitParams({
            @ApiImplicitParam(name = "userId", value = "用户ID"
                    , dataType = "Long",paramType="query"),
            @ApiImplicitParam(name = "password", value = "用户新密码"
                    , dataType = "String",paramType="query")
    })
    //@Pass
    public ResponseModel updatePwd(@RequestParam(name = "userId", defaultValue = "1", required = false) Long userId,
                                     @RequestParam(name = "password", defaultValue = "", required = false) String password
                                     ) throws Exception{
        boolean result = userService.updatePwd(userId,password);
        if (result) {
        	return ResponseHelper.successSimpleResponse();
		}else {
			return ResponseHelper.errorResponse(Result.DEFAULT_ERROR);
		}
        
    }
    
    @PostMapping("/user/group")
    @ApiOperation(value="给用户分组", notes="需要header里加入Authorization")
    @ApiImplicitParams({
            @ApiImplicitParam(name = "startTime", value = "开始时间"
                    , dataType = "Long",paramType="query"),
            @ApiImplicitParam(name = "groupName", value = "组名字，每次只支持一个组名字"
            , dataType = "String",paramType="query"),
            @ApiImplicitParam(name = "userIds", value = "用户ids， 多个用','分割"
            , dataType = "String",paramType="query"),
            @ApiImplicitParam(name = "groupIds", value = "分组查询ids， 多个用','分割"
            , dataType = "String",paramType="query"),
            @ApiImplicitParam(name = "endTime", value = "结束时间"
                    , dataType = "Long",paramType="query")
    })
    @Pass
    public ResponseModel group(@RequestParam(name = "groupName", defaultValue = "", required = true) String groupName,
                                     @RequestParam(name = "userIds", defaultValue = "", required = false) String userIds,
                                     @RequestParam(name = "isRegister", defaultValue = "-1", required = false) Integer isRegister,
                                     @RequestParam(name = "order", defaultValue = "-1", required = false) Integer order,
                                     @RequestParam(name = "groupIds", defaultValue = "-1", required = false) String groupIds,
                                     @RequestParam(name = "startTime", defaultValue = "", required = true) String startTime,
                                     @RequestParam(name = "endTime", defaultValue = "", required = true) String endTime) throws Exception{
        if (userService.groupUser(userIds, groupName, groupIds, isRegister, startTime, endTime, order)) {
        	return ResponseHelper.successSimpleResponse("分组成功");
		} else {
			return ResponseHelper.errorResponse(Result.DEFAULT_ERROR);
		}        
    }
    
	@ApiOperation(value="管理员注册", notes="body体参数,不需要Authorization",produces = "application/json")
    @ApiImplicitParams({
            @ApiImplicitParam(name = "requestJson", value = "{\"username\":\"13888888888\",\"password\":\"123456\"，\"nickname\":\"XiaoMing\",\"imgBase64\":\"xxxxxx\",\"description\":\"管理员\",\"phoneNumber\":\"13888888888\"}"
                    , required = true, dataType = "String",paramType="body")
    })
    @PostMapping("/admin/register")
    @Log(action="管理员注册",modelName= "管理员管理模块",description="管理员注册接口")
    @Pass
    public ResponseModel<Map<String, Object>> register(@RequestBody JSONObject requestJson) throws Exception{
    	try{
    		adminInfoService.register(requestJson);
    	}catch(Exception e){
    		return ResponseHelper.errorResponse(Result.SHORT_CODE_ERROR);
    	}
        return ResponseHelper.successSimpleResponse("You've successfully become a member of JXInterlink, please wait for approval！");
    }
	
	@PostMapping("/admin/send/sms")
    @Log(action="管理员注册",modelName= "管理员管理模块",description="管理员注册接口发送短信")
    @Pass
    public ResponseModel<Map<String, Object>> sendSMSVerify(@RequestBody JSONObject requestJson) throws Exception{
    	try{
    		adminInfoService.sendsms(requestJson);
		} catch (PostpayDailyLimitException e) {
			throw e;
    	}catch(Exception e){
    		return ResponseHelper.errorResponse(Result.USERNAME_IS_EXISTED);
    	}
        return ResponseHelper.successSimpleResponse("You've successfully become a member of JXInterlink, please wait for approval！");
    }
	
	@ApiOperation(value="管理员登录", notes="body体参数,不需要Authorization",produces = "application/json")
    @ApiImplicitParams({
            @ApiImplicitParam(name = "requestJson", value = "{\"username\":\"13888888888\",\"password\":\"123456\"}"
                    , required = true, dataType = "String",paramType="body")
    })
    @PostMapping("/admin/login")
    @Log(action="管理员登录",modelName= "管理员管理模块",description="管理员登录接口")
    @Pass
    public ResponseModel<Map<String, Object>> login(@RequestBody JSONObject requestJson) throws Exception{
		Map<String, Object> obj = adminInfoService.checkAccountAndPasswd(requestJson);
		if (obj.isEmpty()){
			// 管理员未认证通过
			return ResponseHelper.errorResponse(Result.WAIT_APPLY);
		}else{
			// 登录成功
			return ResponseHelper.buildSuccessfulResponseModel(obj);
		}
    }

	@PostMapping("/admin/login/verify")
	@Log(action="管理员登录邮箱验证",modelName= "管理员管理模块",description="管理员登录邮箱验证码验证接口")
	@Pass
	public ResponseModel<Map<String, Object>> verifyAdminLogin(@RequestBody JSONObject requestJson) throws Exception{
		return ResponseHelper.buildSuccessfulResponseModel(adminInfoService.verifyAdminLogin(requestJson));
	}

	@PostMapping("/admin/login/resend")
	@Log(action="管理员登录验证码重发",modelName= "管理员管理模块",description="管理员登录邮箱验证码重发接口")
	@Pass
	public ResponseModel<Map<String, Object>> resendAdminLoginCode(@RequestBody JSONObject requestJson) throws Exception{
		return ResponseHelper.buildSuccessfulResponseModel(adminInfoService.resendAdminLoginCode(requestJson));
	}
	
	@ApiOperation(value="管理员登出", notes="body体参数,不需要Authorization",produces = "application/json")
    @GetMapping("/admin/logout")
    @Log(action="管理员登出",modelName= "管理员管理模块",description="管理员登出接口")
    @Pass
    public ResponseModel<Map<String, Object>> loginout(@CurrentUser AdminInfo admin) throws Exception{
		adminInfoService.logout(admin);
		return ResponseHelper.successSimpleResponse("退出登录成功！");
    }
	
	@ApiOperation(value="客户端用户忘记密码", notes="body体参数,不需要Authorization",produces = "application/json")
    @ApiImplicitParams({
        @ApiImplicitParam(name = "requestJson", value = "{\"username\":\"admin@163.com\"}"
                , required = true, dataType = "String",paramType="body")
    })
	@PostMapping("/admin/forgetpassword")
	@Log(action="管理员忘记密码",modelName= "管理员管理模块",description="管理员忘记密码接口")
    @Pass
    public ResponseModel<Map<String, Object>> forgetPassword(
            @RequestBody JSONObject requestJson) throws Exception{
        try{
        	adminInfoService.forgetPassword(requestJson);
        }catch(Exception e){
    		return ResponseHelper.errorSimpleResponse("发送验证码链接到邮箱失败");
    	}
        return ResponseHelper.successSimpleResponse("发送验证码链接到邮箱成功！");
    }
	
	@GetMapping("/admin/showlist")
	@ApiImplicitParams({
        @ApiImplicitParam(name = "pageIndex", value = "第几页"
                , dataType = "String",paramType="query"),
        @ApiImplicitParam(name = "pageSize", value = "每页多少条"
                , dataType = "String",paramType="query")
	})
    public ResponseModel showAdminList(
    		@RequestParam(name = "pageIndex", defaultValue = "1", required = false) Integer pageIndex,
            @RequestParam(name = "pageSize", defaultValue = "10", required = false) Integer pageSize,
            @CurrentUser AdminInfo admin) throws Exception{
		Page<AdminInfo> adminPage = adminInfoService.selectPageWithCondition(new Page<AdminInfo>(pageIndex, pageSize), admin);
        return ResponseHelper.buildSuccessfulResponseModel(adminPage);
        //return ResponseHelper.buildSuccessfulResponseModel(adminInfoService.showAdminList(admin));
    }
	
	@GetMapping("/unit/showlist")
    public ResponseModel showUnitPrice(
            @CurrentUser AdminInfo admin) throws Exception{
		List<UnitPriceResponse> responses = unitPriceRoutingService.queryUnitPriceLists(admin);
        return ResponseHelper.buildSuccessfulResponseModel(responses);
    }
	
	@GetMapping("/unit/showprice")
    public ResponseModel showPrice(
            @CurrentUser AdminInfo admin, 
            @RequestParam(name = "ssid", defaultValue = "0", required = true) int ssid) throws Exception{
		List<UnitPriceResponse> responses = unitPriceRoutingService.queryUnitPrices(admin, ssid);
        return ResponseHelper.buildSuccessfulResponseModel(responses);
    }
	
	@PostMapping("/unit/save")
    @Log(action="修改单价信息",modelName= "修改单价信息模块",description="修改单价信息接口")
    public ResponseModel<Map<String, Object>> saveUnit(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{		
		if (unitPriceRoutingService.updateUnitPrice(admin, requestJson)) {
			return ResponseHelper.successSimpleResponse("修改信息成功！");
		}else {
			return ResponseHelper.successSimpleResponse("修改单价失败，请尽快联系管理员处理！");
		}
		
    }
	
	@PostMapping("/unit/delete")
    @Log(action="删除单价",modelName= "删除单价",description="删除单价")
    public ResponseModel<Map<String, Object>> deleteUnit(@RequestBody JSONObject requestJson) throws Exception{
		unitPriceRoutingService.delete(requestJson);
		return ResponseHelper.successSimpleResponse("删除单价成功！");
    }
	
	@GetMapping("/admin/info")
    @Log(action="查看管理员信息",modelName= "管理员管理模块",description="查看管理员信息接口")
    @Pass
    public ResponseModel<Map<String, Object>> showInfo(@CurrentUser AdminInfo admin) throws Exception{
        return ResponseHelper.buildSuccessfulResponseModel(adminInfoService.showAdminInfo(admin));
    }
	
	@PostMapping("/admin/save")
    @Log(action="修改保存管理员信息",modelName= "管理员管理模块",description="修改保存管理员信息接口")
	@ApiImplicitParams({
        @ApiImplicitParam(name = "requestJson", value = "{\"password\":\"123456\"，\"nickname\":\"XiaoMing\",\"imgBase64\":\"xxxxxx\",\"description\":\"管理员\",\"phoneNumber\":\"13888888888\"}"
                , required = true, dataType = "String",paramType="body")
	})
    @Pass
    public ResponseModel<Map<String, Object>> save(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{
		adminInfoService.save(admin, requestJson);
		return ResponseHelper.successSimpleResponse("修改信息成功！");
    }
	
	
	@PostMapping("/admin/credit")
    @Log(action="修改保存管理员信息",modelName= "管理员管理模块",description="修改保存管理员信息接口")
	@ApiImplicitParams({
        @ApiImplicitParam(name = "requestJson", value = "{\"password\":\"123456\"，\"nickname\":\"XiaoMing\",\"imgBase64\":\"xxxxxx\",\"description\":\"管理员\",\"phoneNumber\":\"13888888888\"}"
                , required = true, dataType = "String",paramType="body")
	})
    //@Pass
    public ResponseModel<Map<String, Object>> credit(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{
		adminInfoService.credit(admin, requestJson);
		return ResponseHelper.successSimpleResponse("充值成功！");
    }
	
	
	@PostMapping("/admin/confirm")
    @Log(action="审批通过管理员申请",modelName= "管理员管理模块",description="审批通过管理员申请接口")
	@ApiImplicitParams({
        @ApiImplicitParam(name = "requestJson", value = "{\"username\":\"13888888888\"}"
                , required = true, dataType = "String",paramType="body")
	})
    @Pass
    public ResponseModel<Map<String, Object>> confirm(@RequestBody JSONObject requestJson) throws Exception{
		adminInfoService.confirm(requestJson);
		return ResponseHelper.successSimpleResponse("管理员申请审批成功！");
    }
	@PostMapping("/admin/delete")
    @Log(action="删除管理员申请",modelName= "删除管理员申请",description="删除管理员申请")
	@ApiImplicitParams({
        @ApiImplicitParam(name = "requestJson", value = "{\"username\":\"13888888888\"}"
                , required = true, dataType = "String",paramType="body")
	})
    @Pass
    public ResponseModel<Map<String, Object>> deleteAdmin(@RequestBody JSONObject requestJson) throws Exception{
		adminInfoService.delete(requestJson);
		return ResponseHelper.successSimpleResponse("删除管理员申请成功！");
    }
	
	
	@ApiOperation(value="查询所有发送状态", notes="",produces = "application/json")
    @GetMapping("/message/querylist")
    //@Log(action="查询所有消息列表",modelName= "消息管理模块",description="查询消息发送接口")
	//@Pass
    public ResponseModel queryMessage(
    		@RequestParam(name = "pageIndex", defaultValue = "1", required = false) Integer pageIndex,
            @RequestParam(name = "pageSize", defaultValue = "10", required = false) Integer pageSize,
            @CurrentUser AdminInfo admin) throws Exception{
		Page<SmsFileInfo> list = smsFileInfoService.queryList(new Page<SmsFileInfo>(pageIndex, pageSize),admin.getSsid());		
        return ResponseHelper.buildSuccessfulResponseModel(list);
    }
	
	@ApiOperation(value="发送消息", notes="",produces = "application/json")
    @PostMapping("/message/send")
    //@Log(action="发送消息",modelName= "消息管理模块",description="创建消息接口")
	//@Pass
	public ResponseModel<Map<String, Object>> send(@CurrentUser AdminInfo admin, @RequestParam("file")MultipartFile file,
			@RequestParam("content") String content, @RequestParam("sender") String sender, @RequestParam("msisdn") String msisdn, 
			@RequestParam("startTime") String dateTime, @RequestParam("dc") String rssid) throws Exception{
		if(admin.getSource()!=0){
			if (messageService.sendMessageForPostpay(admin, file, content, sender, msisdn, dateTime, rssid)) {
				return ResponseHelper.successSimpleResponse("消息已提交成功，正在发送。。。");
			}else{
				return ResponseHelper.successSimpleResponse("消息提交失败，请联系管理员！");
			}
		}else{
			if (messageService.sendMessage(admin, file, content, sender, msisdn, dateTime, rssid)) {
				return ResponseHelper.successSimpleResponse("消息已提交成功，正在发送。。。");
			}else{
				return ResponseHelper.successSimpleResponse("消息提交失败，请联系管理员！");
			}
		}		        
    }
	
	@ApiOperation(value="发送消息", notes="",produces = "application/json")
    @PostMapping("/message/push")
    //@Log(action="发送消息",modelName= "消息管理模块",description="创建消息接口")
	//@Pass
	public ResponseModel<Map<String, Object>> push(@CurrentUser AdminInfo admin, @RequestParam("file")MultipartFile file,
			@RequestParam("content") String content, @RequestParam("sender") String sender, @RequestParam("msisdn") String msisdn, 
			@RequestParam("startTime") String dateTime, @RequestParam(name = "dc", required = false) String rssid) throws Exception{
		if (messageService.sendMessageForPostpayWithContentFile(admin, file, content, sender, msisdn, dateTime, rssid)) {
			return ResponseHelper.successSimpleResponse("消息已提交成功，正在发送。。。");
		}else{
			return ResponseHelper.successSimpleResponse("消息提交失败，请联系管理员！");
		}	        
    }
	
	@ApiOperation(value="接收COD消息", notes="",produces = "application/json")
	@PostMapping("/codapp/receive")
	@Pass
	public ResponseModel<Map<String, Object>> reciveCOD(@RequestBody JSONObject requestJson) throws Exception{
		log.info("received msg from '/codapp/receive' interface:{}",requestJson);
		String outMsgId = smsCdrInfoService.receiveMsgFromGW(requestJson);
		if (StringUtils.isNoneBlank(outMsgId)) {
			return ResponseHelper.successSimpleResponse(outMsgId);
		}else{
			return ResponseHelper.errorSimpleResponse("failed");
		}

	}
	
	@ApiOperation(value="发送消息", notes="",produces = "application/json")
    @PostMapping("/enum/query")
    //@Log(action="发送消息",modelName= "消息管理模块",description="创建消息接口")
	//@Pass
	public ResponseModel enumQuery(@CurrentUser AdminInfo admin, @RequestParam("file")MultipartFile file,
			 @RequestParam("msisdn") String msisdn, @RequestParam("queryType") String queryType) throws Exception{
		List<EnumberDTO> enumberDTOs = smsCdrInfoService.enumQuery(admin, msisdn, queryType, file);		
		return ResponseHelper.buildSuccessfulResponseModel(enumberDTOs);		        
    }
	
	@ApiOperation(value="号码有效性查看", notes="",produces = "application/json")
    @PostMapping("/number/phoneverify")
    //@Log(action="发送消息",modelName= "消息管理模块",description="创建消息接口")
	//@Pass
	public ResponseModel phoneVerify(@CurrentUser AdminInfo admin, @RequestParam("file")MultipartFile file,
			 @RequestParam("msisdn") String msisdn) throws Exception{
		List<EnumberDTO> enumberDTOs = smsCdrInfoService.phoneVerify(admin, msisdn, file);		
		return ResponseHelper.buildSuccessfulResponseModel(enumberDTOs);		        
    }
	
	@ApiOperation(value="创建消息", notes="",produces = "application/json")
    @ApiImplicitParams({
            @ApiImplicitParam(name = "requestJson", value = "{\"messageType\":\"1\", \"messageText\":\"您好\", \"isHistoricalMessage\":\"0\", \"messageVersion\":\"1.0\", \"messageReceiver\":\"-1\", \"messageEffectiveStartTime\":\"1547091931841\", \"messageEffectiveEndTime\":\"1547091948918\", \"messageBlackList\":\"\", \"messageBlackUserGrouopList\":\"\"}"
                    , required = true, dataType = "String",paramType="body")
    })
    @PostMapping("/message/create")
    @Log(action="创建消息",modelName= "消息管理模块",description="创建消息接口")
	@Pass
	public ResponseModel<Map<String, Object>> create(@CurrentUser UserInfo user, @RequestBody JSONObject requestJson) throws Exception{
		messageService.createMessage(requestJson);
        return ResponseHelper.successSimpleResponse("创建消息成功！");
    }
	
	@ApiOperation(value="删除消息", notes="",produces = "application/json")
    @ApiImplicitParams({
            @ApiImplicitParam(name = "requestJson", value = "{\"messageId\":\"1\"}"
                    , required = true, dataType = "String",paramType="body")
    })
    @PostMapping("/message/delete")
    @Log(action="删除消息",modelName= "消息管理模块",description="删除消息接口")
	@Pass
	public ResponseModel<Map<String, Object>> deleteMessage(@RequestBody JSONObject requestJson) throws Exception{
		messageService.deleteMessage(requestJson);
        return ResponseHelper.successSimpleResponse("删除消息成功！");
    }
	
	@ApiOperation(value="查询组名称列表", notes="",produces = "application/json")
	@GetMapping("/code/list")
    @Log(action="查询组名称列表",modelName= "消息管理模块",description="查询组名称列表接口")
	@Pass
    public ResponseModel<Map<String, Object>> queryStatusList() throws Exception{
		return ResponseHelper.buildSuccessfulResponseModel(cdrService.selectCodes());
    }
	
	@GetMapping("/version/querylist")
    @Log(action="版本列表查询",modelName= "版本管理模块",description="版本列表查询接口")
    public ResponseModel<Map<String, Object>> queryVersion() throws Exception{
        return ResponseHelper.buildSuccessfulResponseModel(cdrService.groupByOSSIDAndStatus());
    }

	@ApiImplicitParams({
        @ApiImplicitParam(name = "requestJson", value = "{\"version\":\"1.0\", \"description\":\"xxxxx\", \"uploader\":\"adminName\"}"
                , required = true, dataType = "String",paramType="body")
	})
	@PostMapping("/version/upload")
	@Log(action="版本上传",modelName= "版本管理模块",description="版本上传接口")
	@Pass
    public ResponseModel<Map<String, Object>> upload(@RequestParam("file")MultipartFile[] file, @RequestBody JSONObject requestJson) throws Exception{
		versionService.upload(file, requestJson);
    	return ResponseHelper.successSimpleResponse("上传版本成功！");
    }
    
    @ApiImplicitParams({
        @ApiImplicitParam(name = "requestJson", value = "{\"versionId\":1}"
                , required = true, dataType = "String",paramType="body")
	})
	@PostMapping("/version/delete")
	@Log(action="版本删除",modelName= "版本管理模块",description="版本删除接口")
	@Pass
    public ResponseModel<Map<String, Object>> deleteVersion(@RequestBody JSONObject requestJson) throws Exception{
    	versionService.delete(requestJson);
		return ResponseHelper.successSimpleResponse("删除版本成功！");
    }
    
    @ApiOperation(value="密码重置", notes="",produces = "application/json")
    @ApiImplicitParams({
            @ApiImplicitParam(name = "requestJson", value = "{\"username\":\"user1\", \"newPassword\":\"654321\", \"verificationCode\":\"xujkny\", \"userType\":\"1\"}"
                    , required = true, dataType = "String",paramType="body")
    })
    @PostMapping("/admin/resetpwd")
    @Log(action="密码重置",modelName= "密码管理模块",description="密码重置接口")
	@Pass
	public ResponseModel<Map<String, Object>> resetPassword(@RequestBody JSONObject requestJson) throws Exception{
    	// 查询shortcode是否有效
    	ShortCodeInfo shortcode = shortcodeService.checkShortcode(requestJson);
    	if (null == shortcode){
    		return ResponseHelper.errorResponse(Result.SHORT_CODE_ERROR);
    	}
    	
    	// usertype:1 user 2: admin
    	String userType = requestJson.getString("userType");
    	if ("1".equals(userType)){
    		userService.resetPassword(requestJson);
    	}else if ("2".equals(userType)){
    		adminInfoService.resetPassword(requestJson);
    	}else{
    		return ResponseHelper.validationFailure("userType参数错误，请更正后重试！");
    	}
        return ResponseHelper.successSimpleResponse("密码重置成功！");
    }
    
    @ApiOperation(value="APP点击信息", notes="",produces = "application/json")
    @GetMapping("/app/clickinfo")
    @Log(action="APP点击信息查询",modelName= "APP点击管理模块",description="APP点击信息查询接口")
	@Pass
	public ResponseModel<Map<String, Object>> queryAppClickInfo() throws Exception{
		return ResponseHelper.buildSuccessfulResponseModel(cdrService.getCdrStatus());
    }
    
    @PostMapping("/quotation/list")
    public ResponseModel getQuotationList(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{			
		List<Quotation> list = quotationService.findList(requestJson);
		return ResponseHelper.buildSuccessfulResponseModel(list);
    }
    
    @PostMapping("/quotation/unitprice/list")
    public ResponseModel getQuotationUnitPriceList(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{			
		List<UnitPriceResponse> list = quotationService.findUnitList(requestJson);
		return ResponseHelper.buildSuccessfulResponseModel(list);
    }
    
    @PostMapping("/quotation/add")
    public ResponseModel addQuotation(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{			
		if (quotationService.insertQuotation(requestJson)){
			return ResponseHelper.successSimpleResponse("添加成功");
		}else {
			return ResponseHelper.errorSimpleResponse("添加失败");
		}
    }
    @PostMapping("/quotation/delete")
    public ResponseModel delQuotation(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{			
		if (quotationService.delQuotation(requestJson)){
			return ResponseHelper.successSimpleResponse("删除成功");
		}else {
			return ResponseHelper.errorSimpleResponse("删除失败");
		}
    }
    
    @ApiOperation(value="上传报价", notes="",produces = "application/json")
    @PostMapping("/quotation/upload")
    //@Log(action="发送消息",modelName= "消息管理模块",description="创建消息接口")
	//@Pass
	public ResponseModel<Map<String, Object>> uploadQuotation(@CurrentUser AdminInfo admin, @RequestParam("file")MultipartFile file) throws Exception{
    	if (!file.isEmpty()) {
			File folder = new File(filePath);
			if (!folder.exists()){
				folder.mkdirs();
			}
			String packagePath = filePath +"/upload/"+com.liugh.util.FileUtil.safeFileName(file.getOriginalFilename())+".tmp";
			if(!ComUtil.isNull(file) && !ComUtil.isEmpty(file)) {
	            File outFile = new File(packagePath);
	            //拷贝文件到输出文件对象
	            FileUtils.copyInputStreamToFile(file.getInputStream(), outFile);
	            List<String> records = FileUtils.readLines(outFile, "UTF-8");
	            List<QuotationRequest> list = new ArrayList<QuotationRequest>();
	            if (records!=null && records.size()>1) {
					for (int i = 1; i < records.size(); i++) {
						String[] arr = records.get(i).split(",");
						QuotationRequest quotation = new QuotationRequest();
						if (StringUtils.isNotBlank(arr[1])) {
							quotation.setCustomer(Integer.parseInt(arr[1]));
						}						
						
						quotation.setCountry(arr[2]);
						quotation.setCountryCode(arr[3]);
						quotation.setPrefix(arr[4]);
						quotation.setPrice(arr[5]);
						if (StringUtils.isNotBlank(arr[7])) {							
							quotation.setDc(Integer.parseInt(arr[7]));
						}						
						if (StringUtils.isNotBlank(arr[8])) {
							quotation.setRatio(Integer.parseInt(arr[8]));
						}
						if (StringUtils.isNotBlank(arr[9])) {
							quotation.setMargin(Integer.parseInt(arr[9]));
						}
						list.add(quotation);
					}
					
				}else {
					return ResponseHelper.successSimpleResponse("上传报价失败");
				}
	            quotationService.batchInsert(list);
	            File uploadFile = new File(filePath +"/upload/"+com.liugh.util.FileUtil.safeFileName(file.getOriginalFilename())+"."+System.currentTimeMillis());
	            FileUtils.copyFile(outFile, uploadFile);
	            FileUtils.deleteQuietly(outFile);
	            return ResponseHelper.successSimpleResponse("上传报价成功");
			}
			return ResponseHelper.successSimpleResponse("上传报价失败");
		}else{
			return ResponseHelper.successSimpleResponse("上传报价失败");
		}
        
    }
    
    @ApiOperation(value="上传账单", notes="",produces = "application/json")
    @PostMapping("/billing/upload")
    //@Log(action="发送消息",modelName= "消息管理模块",description="创建消息接口")
	//@Pass
	public ResponseModel<Map<String, Object>> uploadBillingFile(@CurrentUser AdminInfo admin, @RequestParam("file")MultipartFile file,@RequestParam("fileType")String fileType) throws Exception{
    	if (!file.isEmpty()) {
			File folder = new File(filePath+"/billing/");
			if (!folder.exists()){
				folder.mkdirs();
			}
			String orignFileName = com.liugh.util.FileUtil.safeFileName(file.getOriginalFilename());
			String outFileName = orignFileName.replaceAll(" ", "_");
			String packagePath = filePath +"/billing/"+outFileName;
			if(!ComUtil.isNull(file) && !ComUtil.isEmpty(file)) {
	            File outFile = new File(packagePath);
	            //拷贝文件到输出文件对象
	            FileUtils.copyInputStreamToFile(file.getInputStream(), outFile);
	            if(quotationService.uploadBillingFile(outFile, fileType)){
	            	FileUtils.deleteQuietly(outFile);
	            	return ResponseHelper.successSimpleResponse("上传文件成功");
	            }   	            	            
			}
			return ResponseHelper.successSimpleResponse("上传文件失败"); 
		}else{
			return ResponseHelper.successSimpleResponse("上传文件失败");
		}
        
    }
    
    @PostMapping(value ="/routing/download")
    @ApiOperation(value="导出路由", notes="导出路由")   
    public String excel(@RequestParam(name = "customer", defaultValue = "-1", required = false) Integer customer,    		                         
                                     @CurrentUser AdminInfo admin) throws Exception{    	
        String fileName = quotationService.exportRoutingFile(customer);
        if (fileName == null) {
			fileName = "error.txt";
		}
       
        return projectURL+outputDir+customer+"/routing/"+fileName;   
    }
    
    @PostMapping("/message/delivery")
    @Pass
    public String receiveDR(                                     
                                     @RequestParam(name = "reference", defaultValue = "", required = true) String inMsgId,
                                     @RequestParam(name = "statuscode", defaultValue = "", required = false) Integer statusCode, 
                                     @RequestParam(name = "received", defaultValue = "", required = false) String msisdn,
                                     @CurrentUser AdminInfo admin) throws Exception{
        
        smsCdrInfoService.updateDRStatus(msisdn, inMsgId, statusCode);
        return "0";
    }
    
    @PostMapping("/detailcdrbycondition/download")
    @Pass
    public String downloadDetailCDRZip(@RequestParam(name = "ossid", defaultValue = "0", required = false) String ssid,
            @RequestParam(name = "rssid", defaultValue = "0", required = false) String rssid,
            @RequestParam(name = "toCountry", defaultValue = "0", required = false) String toCountry,
            @RequestParam(name = "startTime", defaultValue = "", required = true) String startTimeDate,
            @RequestParam(name = "outsubmitcode", defaultValue = "-2", required = true) Integer outsubmitcode,
            @RequestParam(name = "outdrcode", defaultValue = "-2", required = true) Integer outdrcode,
            @RequestParam(name = "indrcode", defaultValue = "-2", required = true) Integer indrcode,
            @RequestParam(name = "endTime", defaultValue = "", required = true) String endTimeDate,
            @RequestParam(name = "comment", defaultValue = "", required = false) String comment,
            @CurrentUser AdminInfo admin,
            HttpServletResponse response){
    	if(admin.getRole()==0) {
    		return "下载失败用户权限不够";
    	}
        if (StringUtils.isBlank(endTimeDate)) {
            endTimeDate = QuotaManagerUtil.getCurrentDayString("GMT+8", "yyyy-MM-dd HH:mm:ss");
            
        }
        long startTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(startTimeDate, "yyyy-MM-dd HH:mm:ss", "GMT+8");
        long endTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(endTimeDate, "yyyy-MM-dd HH:mm:ss", "GMT+8");
        ArrayList<File> fileList = new ArrayList<File>();
        
        try {
            String fileName = ThirdPartyLoginHelper.downloadCDRFileByCondition(Integer.parseInt(ssid), Integer.parseInt(rssid), toCountry, outsubmitcode, outdrcode, indrcode, startTime, endTime, loggingCdrUrl);
            //String fileName= "2.csv";
        	if(StringUtils.isNotBlank(fileName)){                
                String fileDir = detailcdrDir+fileName;
                File file = new File(fileDir);
                 if(!file.getParentFile().exists()) {
                     if(!file.getParentFile().mkdirs()) {
                         log.error("create file dir failed");
                     }
                 }
                    
               fileList.add(file); 
               String zipName =ssid+"_"+UUID.randomUUID().toString()+".zip"; 
               String outFile =detailcdrDir+zipName; 
               String currentDay =QuotaManagerUtil.getCurrentDayString("GMT+8", "yyyyMMdd"); 
               String password=currentDay; 
               IOtools.compressMultiFiles(fileList, outFile,password);
                                             
                response.setHeader("Access-Control-Allow-Origin", "*");  
                response.setHeader("Access-Control-Allow-Methods", "POST, GET, OPTIONS, DELETE");
                //用来指定本次预检请求的有效期，单位为秒，在此期间不用发出另一条预检请求
                response.setHeader("Access-Control-Max-Age", "60");
                //请求包含的字段内容，如有多个可用哪个逗号分隔如下
                response.setHeader("Access-Control-Allow-Headers", "content-type,x-requested-with,Authorization, x-ui-request,lang");
                //访问控制允许凭据，true为允许
                response.setHeader("Access-Control-Allow-Credentials", "true");
                String user = admin.getUsername();
                StringBuilder newText = new StringBuilder("");
                String vendor = (String)CustomerSSIDDictCacheManager.getInstance().get(""+rssid);
		    	String customer = (String)CustomerSSIDDictCacheManager.getInstance().get(""+ssid); 
		    	String country = toCountry;
		    	if(StringUtils.isBlank(vendor)) {
		    		vendor="all";
		    	}
		    	String outsubmitcodeS = String.valueOf(outsubmitcode);
		    	if(outsubmitcode == -2) {
		    		outsubmitcodeS = "all";
		    	} 
		    	String outdrcodeS = String.valueOf(outdrcode);
		    	if(outdrcode == -2) {
		    		outdrcodeS = "all";
		    	} 
		    	String indrcodeS = String.valueOf(indrcode);
		    	if(indrcode == -2) {
		    		indrcodeS = "all";
		    	}
		    	if(StringUtils.isBlank(toCountry)) {
		    		country = toCountry;
		    	}
		    	String[] header = new String[11];
		    	header[0]="操作人";
		    	header[1]="客户";
		    	header[2]="通道";
		    	header[3]="国家";
		    	header[4]="开始时间";
		    	header[5]="结束时间";
		    	header[6]="outsubmitcode";
		    	header[7]="outdrcode";
		    	header[8]="indrcode";
		    	header[9]="文件名称";
		    	header[10]="备注";
		    	
		    	String[] body = new String[11];
		    	body[0]=user;
		    	body[1]=customer;
		    	body[2]=vendor;
		    	body[3]=country;
		    	body[4]=startTimeDate;
		    	body[5]=endTimeDate;
		    	body[6]=outsubmitcodeS;
		    	body[7]=outdrcodeS;
		    	body[8]=indrcodeS;
		    	body[9]=zipName;
		    	body[10]=comment;
		    	
                newText.append("操作人:").append(user).append(",客户:")
                .append(customer)
                .append(",通道:")
                .append(vendor)
                .append(",国家:")
                .append(country)
                .append(",开始时间:")
                .append(startTimeDate)
                .append(",结束时间:")
                .append(endTimeDate)
                .append(",outsubmitcode:")
                .append(outsubmitcodeS)
                .append(",outdrcode:")
                .append(outdrcodeS)
                .append(",indrcode:")
                .append(indrcodeS)
                .append(",文件名称:")
                .append(zipName)
                .append(",备注:")
                .append(comment); 
                
                List<String[]> list = new ArrayList<>();
                list.add(header);
                list.add(body);
                String mailContent = mailService.generateHtml(list);
                mailService.sendHtmlMail("cdrlogging@jxintelink.com", "下载cdr文件通知", mailContent);
                String alertFileName = "cdrAlertFile.txt";
                File alertFile = new File(downloadDir+alertFileName);
                if(!alertFile.exists()) {
                	alertFile.createNewFile();
                }
                
                List<String> lines = new ArrayList<>();
                lines.add(newText.toString());
                FileUtils.writeLines(alertFile, lines, "\r\n",true);
                return projectURL+"downloadfiles/portalcustomers/"+zipName;
            }
            
            return null;
        } catch (Exception e) {
            log.error("download file error", e);
        }        
        return null;
    }
    
    @GetMapping("/chart/monitorCR")
    public ResponseModel findMonitorCRReport(@RequestParam(name = "customerId", defaultValue = "0", required = false) int customerId,
                                     @RequestParam(name = "dc", defaultValue = "0", required = false) int dc,
                                     @RequestParam(name = "country", defaultValue = "0", required = false) String country,
                                     @RequestParam(name = "startTime", defaultValue = "", required = false) String startTime,
                                     @RequestParam(name = "period", defaultValue = "6h", required = false) String period,
                                     @RequestParam(name = "endTime", defaultValue = "", required = false) String endTime, @CurrentUser AdminInfo admin) throws Exception{
        //TODO
    	MonitorRequest request = new MonitorRequest();
    	request.setCountry(country);
    	request.setOssid(customerId);
    	request.setRssid(dc);
    	String type = "5m";
    	long effectiveStartTime = 0L;
    	long effectiveEndTime = System.currentTimeMillis();
    	switch (period) {
		case "6h":
			effectiveStartTime = effectiveEndTime - 6*60*60*1000l;
			break;
		case "24h":
			effectiveStartTime = effectiveEndTime - 24*60*60*1000l;
			break;
		case "w":
			effectiveStartTime = effectiveEndTime - 7*24*60*60*1000l;
			type = "h";
			break;
		case "m":
			effectiveStartTime = effectiveEndTime - 31*24*60*60*1000l;
			type = "d";
			break;
		case "y":
			effectiveStartTime = effectiveEndTime - 12*31*24*60*60*1000;
			type = "d";
			break;
		default:
			effectiveStartTime = effectiveEndTime - 6*60*60*1000l;
			break;
		}
    	request.setType(type);
    	request.setEndTime(effectiveEndTime);
    	request.setStartTime(effectiveStartTime);
    	MonitorCRReportResponse report = smsCdrInfoService.queryCRSummaryForMonitor(request, monitorURL);    	
    	if (report !=null) {	
    		report.convertToChartReport();
			return ResponseHelper.buildSuccessfulResponseModel(report);
		}
			return ResponseHelper.buildSuccessfulResponseModel(null);
        
    }
    
    @GetMapping("/chart/monitorHalfHourCR")
    public ResponseModel findMonitorHalfHourCRReport(@RequestParam(name = "customerId", defaultValue = "0", required = false) int customerId,
                                     @RequestParam(name = "dc", defaultValue = "0", required = false) int dc,
                                     @RequestParam(name = "country", defaultValue = "0", required = false) String country,
                                     @RequestParam(name = "startTime", defaultValue = "", required = false) String startTime,
                                     @RequestParam(name = "period", defaultValue = "6h", required = false) String period,
                                     @RequestParam(name = "endTime", defaultValue = "", required = false) String endTime, @CurrentUser AdminInfo admin) throws Exception{
        //TODO
    	MonitorRequest request = new MonitorRequest();
    	request.setCountry(country);
    	request.setOssid(customerId);
    	request.setRssid(dc);
    	String type = "5m";
    	long effectiveStartTime = 0L;
    	long effectiveEndTime = System.currentTimeMillis();
    	switch (period) {
		case "6h":
			effectiveStartTime = effectiveEndTime - 6*60*60*1000l;
			break;
		case "24h":
			effectiveStartTime = effectiveEndTime - 24*60*60*1000l;
			break;
		case "w":
			effectiveStartTime = effectiveEndTime - 7*24*60*60*1000l;
			type = "h";
			break;
		case "m":
			effectiveStartTime = effectiveEndTime - 31*24*60*60*1000l;
			type = "d";
			break;
		case "y":
			effectiveStartTime = effectiveEndTime - 12*31*24*60*60*1000;
			type = "d";
			break;
		default:
			effectiveStartTime = effectiveEndTime - 6*60*60*1000l;
			break;
		}
    	request.setType(type);
    	request.setEndTime(effectiveEndTime);
    	request.setStartTime(effectiveStartTime);
    	MonitorCRReportResponse report = smsCdrInfoService.queryHalfHourCRSummaryForMonitor(request, monitorURL);    	
    	if (report !=null) {	
    		report.convertToChartReport();
			return ResponseHelper.buildSuccessfulResponseModel(report);
		}
			return ResponseHelper.buildSuccessfulResponseModel(null);
        
    }
    
    @GetMapping("/chart/monitorHourCR")
    public ResponseModel findMonitorHourCRReport(@RequestParam(name = "customerId", defaultValue = "0", required = false) int customerId,
                                     @RequestParam(name = "dc", defaultValue = "0", required = false) int dc,
                                     @RequestParam(name = "country", defaultValue = "0", required = false) String country,
                                     @RequestParam(name = "startTime", defaultValue = "", required = false) String startTime,
                                     @RequestParam(name = "period", defaultValue = "6h", required = false) String period,
                                     @RequestParam(name = "endTime", defaultValue = "", required = false) String endTime, @CurrentUser AdminInfo admin) throws Exception{
        //TODO
    	MonitorRequest request = new MonitorRequest();
    	request.setCountry(country);
    	request.setOssid(customerId);
    	request.setRssid(dc);
    	String type = "5m";
    	long effectiveStartTime = 0L;
    	long effectiveEndTime = System.currentTimeMillis();
    	switch (period) {
		case "6h":
			effectiveStartTime = effectiveEndTime - 6*60*60*1000l;
			break;
		case "24h":
			effectiveStartTime = effectiveEndTime - 24*60*60*1000l;
			break;
		case "w":
			effectiveStartTime = effectiveEndTime - 7*24*60*60*1000l;
			type = "h";
			break;
		case "m":
			effectiveStartTime = effectiveEndTime - 31*24*60*60*1000l;
			type = "d";
			break;
		case "y":
			effectiveStartTime = effectiveEndTime - 12*31*24*60*60*1000;
			type = "d";
			break;
		default:
			effectiveStartTime = effectiveEndTime - 6*60*60*1000l;
			break;
		}
    	request.setType(type);
    	request.setEndTime(effectiveEndTime);
    	request.setStartTime(effectiveStartTime);
    	MonitorCRReportResponse report = smsCdrInfoService.queryHourCRSummaryForMonitor(request, monitorURL);    	
    	if (report !=null) {	
    		report.convertToChartReport();
			return ResponseHelper.buildSuccessfulResponseModel(report);
		}
			return ResponseHelper.buildSuccessfulResponseModel(null);
        
    }
    
    
    @GetMapping("/oprouting/showRouting")
    public ResponseModel findOPRouting(                                     
                                     @RequestParam(name = "customer", defaultValue = "", required = true) String customer,
                                     @RequestParam(name = "country", defaultValue = "", required = false) String country, 
                                     @RequestParam(name = "countryCode", defaultValue = "", required = false) String countryCode,
                                     @CurrentUser AdminInfo admin) throws Exception{
        
        RoutingInfoResponse response = oproutingInfoService.queryRoutingInfos(Integer.parseInt(customer), country);
        return ResponseHelper.buildSuccessfulResponseModel(response);
    }
    
    
    @PostMapping("/oprouting/edit")
    @Log(action="编辑路由信息",modelName= "编辑路由信息模块",description="编辑路由信息接口")
    public ResponseModel<Map<String, Object>> editOPRouting(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{		
        // 旧的路由页面写旧配置名、另写 _OP_ 文件，新版网关不生效（docs/Portal新版路由页面设计.md 第 1、9 节）
        if (!ROUTING_V1_WRITE) return ResponseHelper.errorResponse(Result.ROUTING_V1_DISABLED);
    	Result result = oproutingInfoService.editRouting(admin, requestJson);
    	if (result.getCode()==Result.SUCCESS.getCode()) {
			return ResponseHelper.successSimpleResponse();
		}
		return ResponseHelper.errorResponse(result);
    }
    
    @PostMapping("/oprouting/active")
    @Log(action="生效路由信息",modelName= "生效路由信息模块",description="生效路由信息接口")
    public ResponseModel<Map<String, Object>> activeOPRouting(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{		
        // 旧的路由页面写旧配置名、另写 _OP_ 文件，新版网关不生效（docs/Portal新版路由页面设计.md 第 1、9 节）
        if (!ROUTING_V1_WRITE) return ResponseHelper.errorResponse(Result.ROUTING_V1_DISABLED);
    	Result result = oproutingInfoService.activeRouting(admin, requestJson);
    	if (result.getCode()==Result.SUCCESS.getCode()) {
			return ResponseHelper.successSimpleResponse();
		}
		return ResponseHelper.errorResponse(result);
    }
    @PostMapping("/oprouting/add")
    @Log(action="添加路由信息",modelName= "添加路由信息模块",description="添加路由信息接口")
    public ResponseModel<Map<String, Object>> addOPRouting(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{		
        // 旧的路由页面写旧配置名、另写 _OP_ 文件，新版网关不生效（docs/Portal新版路由页面设计.md 第 1、9 节）
        if (!ROUTING_V1_WRITE) return ResponseHelper.errorResponse(Result.ROUTING_V1_DISABLED);
    	Result result = oproutingInfoService.addRouting(admin, requestJson);
    	if (result.getCode()==Result.SUCCESS.getCode()) {
			return ResponseHelper.successSimpleResponse();
		}
		return ResponseHelper.errorResponse(result);
    }
    @PostMapping("/oprouting/delete")
    @Log(action="删除路由信息",modelName= "删除路由信息模块",description="删除路由信息接口")
    public ResponseModel<Map<String, Object>> delOPRouting(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{		
        // 旧的路由页面写旧配置名、另写 _OP_ 文件，新版网关不生效（docs/Portal新版路由页面设计.md 第 1、9 节）
        if (!ROUTING_V1_WRITE) return ResponseHelper.errorResponse(Result.ROUTING_V1_DISABLED);
    	Result result = oproutingInfoService.deleteRouting(admin, requestJson);
    	if (result.getCode()==Result.SUCCESS.getCode()) {
			return ResponseHelper.successSimpleResponse();
		}
		return ResponseHelper.errorResponse(result);
    }
    
    @GetMapping("/oprouting/num/showRouting")
    public ResponseModel findOPNumRouting(                                     
                                     @RequestParam(name = "customer", defaultValue = "", required = true) String customer,
                                     @RequestParam(name = "country", defaultValue = "", required = false) String country, 
                                     @RequestParam(name = "countryCode", defaultValue = "", required = false) String countryCode,
                                     @CurrentUser AdminInfo admin) throws Exception{
        
        RoutingInfoResponse response = oproutingInfoService.queryNumberRoutingInfos(Integer.parseInt(customer), country);
        return ResponseHelper.buildSuccessfulResponseModel(response);
    }
    
    @PostMapping("/oprouting/num/add")
    public ResponseModel addnumberRouting(@CurrentUser AdminInfo admin, @RequestParam("file")MultipartFile file,
			 @RequestParam("msisdn") String msisdn, @RequestParam("customer") int customer,@RequestParam("dc") int dc) throws Exception{					
        // 旧的路由页面写旧配置名、另写 _OP_ 文件，新版网关不生效（docs/Portal新版路由页面设计.md 第 1、9 节）
        if (!ROUTING_V1_WRITE) return ResponseHelper.errorResponse(Result.ROUTING_V1_DISABLED);
		Result result = oproutingInfoService.insertNumRouting(admin, file, msisdn, customer, dc);
    	if (result.getCode()==Result.SUCCESS.getCode()) {
			return ResponseHelper.successSimpleResponse();
		}
		return ResponseHelper.errorResponse(result);
    }
    
    @PostMapping("/oprouting/num/active")
    @Log(action="生效路由信息",modelName= "生效路由信息模块",description="生效路由信息接口")
    public ResponseModel<Map<String, Object>> activeNumOPRouting(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{		
        // 旧的路由页面写旧配置名、另写 _OP_ 文件，新版网关不生效（docs/Portal新版路由页面设计.md 第 1、9 节）
        if (!ROUTING_V1_WRITE) return ResponseHelper.errorResponse(Result.ROUTING_V1_DISABLED);
    	Result result = oproutingInfoService.activeNumRouting(admin, requestJson);
    	if (result.getCode()==Result.SUCCESS.getCode()) {
			return ResponseHelper.successSimpleResponse();
		}
		return ResponseHelper.errorResponse(result);
    }
    
    @PostMapping("/oprouting/num/del")
    public ResponseModel delnumberRouting(@CurrentUser AdminInfo admin, 
			 @RequestParam("msisdn") String msisdn, @RequestParam("customer") int customer) throws Exception{					
        // 旧的路由页面写旧配置名、另写 _OP_ 文件，新版网关不生效（docs/Portal新版路由页面设计.md 第 1、9 节）
        if (!ROUTING_V1_WRITE) return ResponseHelper.errorResponse(Result.ROUTING_V1_DISABLED);
		Result result = oproutingInfoService.deleteNumRouting(admin, msisdn, customer);
    	if (result.getCode()==Result.SUCCESS.getCode()) {
			return ResponseHelper.successSimpleResponse();
		}
		return ResponseHelper.errorResponse(result);
    }
    
    @PostMapping("/oprouting/num/edit")
    @Log(action="编辑路由信息",modelName= "编辑路由信息模块",description="编辑路由信息接口")
    public ResponseModel<Map<String, Object>> editNumOPRouting(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{		
        // 旧的路由页面写旧配置名、另写 _OP_ 文件，新版网关不生效（docs/Portal新版路由页面设计.md 第 1、9 节）
        if (!ROUTING_V1_WRITE) return ResponseHelper.errorResponse(Result.ROUTING_V1_DISABLED);
    	Result result = oproutingInfoService.editNumRouting(admin, requestJson);
    	if (result.getCode()==Result.SUCCESS.getCode()) {
			return ResponseHelper.successSimpleResponse();
		}
		return ResponseHelper.errorResponse(result);
    }
}

