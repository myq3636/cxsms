package com.liugh.controller;

import java.io.File;

import org.apache.commons.io.FileUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.plugins.Page;
import com.liugh.annotation.CurrentUser;
import com.liugh.annotation.Pass;
import com.liugh.base.SMSLogging;
import com.liugh.config.ResponseHelper;
import com.liugh.config.ResponseModel;
import com.liugh.entity.AdminInfo;
import com.liugh.service.ISmsCdrInfoService;
import com.liugh.service.IUserService;

import io.swagger.annotations.ApiImplicitParam;
import io.swagger.annotations.ApiImplicitParams;
import io.swagger.annotations.ApiOperation;

/**
 * Created by liugh on 2018/11/10.
 * 注意！！excel 模板文件中的        定义符	               描述	           优先级(大到小)
                                 $appoint_line_style	当前行样式	           3
                                $single_line_style	   单行样式	               2
                                $double_line_style	   双行样式	               2
                                $default_style	       默认样式	               1
                                $data_index	          数据插入的起始位置	   -
                                $serial_number    	  插入序号标记             -
 *
 */
@RestController
@RequestMapping("/admin")
public class ExcelController {

	 @Autowired
	 IUserService userService;
	 @Value("${excel.path}")
	 private String downloadExcelPath;
	 
	 @Value("${excel.url}")
	 private String projectURL;
	 
	 @Autowired
	 private ISmsCdrInfoService smsCdrInfoService;
	
    @PostMapping(value ="/user/excel")
    @ApiOperation(value="导出用户信息到excel中", notes="需要header里加入Authorization")
    @ApiImplicitParams({
            @ApiImplicitParam(name = "startTime", value = "开始时间"
                    , dataType = "Long",paramType="query"),
            @ApiImplicitParam(name = "userIds", value = "用户ids， 多个用','分割"
            , dataType = "String",paramType="query"),
            @ApiImplicitParam(name = "groupIds", value = "分组查询ids， 多个用','分割"
            , dataType = "String",paramType="query"),
            @ApiImplicitParam(name = "endTime", value = "结束时间"
                    , dataType = "Long",paramType="query")
    })
    @Pass
    public String excel(@RequestParam(name = "order", defaultValue = "-1", required = false) Integer order,
    		                         @RequestParam(name = "statusCode", defaultValue = "-1", required = false) Integer statusCode,
    		                         @RequestParam(name = "batch", defaultValue = "-1", required = false) Integer batch,
                                     @RequestParam(name = "startTime", defaultValue = "", required = true) String startTime,
                                     @RequestParam(name = "endTime", defaultValue = "", required = true) String endTime,
                                     @CurrentUser AdminInfo admin) throws Exception{
    	HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_OCTET_STREAM);
       // headers.setContentDispositionFormData("attachment", "common.xls");
        //我们需要拿到准确的文件路径，一般是罗列给前端进行选择，选择好后就去文件服务器拿嘛
        String fileName = smsCdrInfoService.excel(admin, statusCode, startTime, endTime, order, batch);
        if (fileName == null) {
			fileName = "error.txt";
		}       
        return projectURL+"/downloadfiles/"+admin.getSsid()+"/"+fileName;   
    }
    
    
    @PostMapping("/sms/customer/excel")
    public String smsCustomerLogging(@CurrentUser AdminInfo admin,
            @RequestBody JSONObject requestJson) throws Exception{			
    	String fileName = smsCdrInfoService.downloadSMSCustomerLogging(admin, requestJson);
		if (fileName == null) {
			fileName = "error.txt";
		}
       
        return projectURL+"/downloadfiles/portalcustomers/"+fileName; 
    }
    
}
