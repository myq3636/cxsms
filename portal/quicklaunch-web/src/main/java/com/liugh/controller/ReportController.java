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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.liugh.annotation.CurrentUser;
import com.liugh.annotation.Pass;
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
public class ReportController {

	 @Autowired
	 IUserService userService;
	 @Value("${excel.path}")
	 private String downloadExcelPath;
	 
	 @Value("${project.url}")
	 private String projectURL;
	 
	 @Autowired
	 private ISmsCdrInfoService smsCdrInfoService;
	
    @PostMapping(value ="/user/report")    
    @Pass
    public String excel(@RequestParam(name = "received", defaultValue = "-1", required = false) String msisdn,
    		                         @RequestParam(name = "statuscode", defaultValue = "-1", required = false) Integer statusCode,
                                     @RequestParam(name = "reference", defaultValue = "", required = false) String inmsgid,
                                     @RequestParam(name = "description", defaultValue = "", required = false) String description,
                                     @RequestParam(name = "sent", defaultValue = "", required = false) String sent                                   
                                     ) throws Exception{
    	//statuscode 0=interval dr, 2=delivery dr, 3= delivery failed, 1=reject;
        smsCdrInfoService.updateDRStatus(msisdn, inmsgid, statusCode);
        
        return "0";   
    }
}
