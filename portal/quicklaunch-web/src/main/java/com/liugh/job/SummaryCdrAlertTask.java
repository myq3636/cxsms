package com.liugh.job;

import java.io.File;
import java.sql.Date;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

import org.apache.commons.io.FileUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.plugins.Page;
import com.google.common.cache.Cache;
import com.liugh.base.Constant;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.Cdr;
import com.liugh.entity.CustomerConfig;
import com.liugh.entity.CustomerInfo;
import com.liugh.entity.SmsCdrInfo;
import com.liugh.entity.SmsFileInfo;
import com.liugh.service.ICdrService;
import com.liugh.service.ICustomerConfigService;
import com.liugh.service.ICustomerInfoService;
import com.liugh.service.IMessageService;
import com.liugh.service.ISmsCdrInfoService;
import com.liugh.service.ISmsFileInfoService;
import com.liugh.service.impl.MailServiceImpl;
import com.liugh.service.util.CustomerSSIDDictCacheManager;
import com.liugh.util.QuotaManagerUtil;
import com.liugh.util.SsidLocalCache;

import lombok.extern.slf4j.Slf4j;

@Component
@Slf4j
public class SummaryCdrAlertTask {

	private static final String timezone = "GMT+8";
	
	@Autowired
	private MailServiceImpl mailService;
	
	@Value("${download.dir:/usr/local/download/}")
	private String downloadDir;
	
	//s,m,h,w,month
    @Scheduled(cron="4 9 9 * * ?")     
    public void sendCdrAlertMail(){   	
        
    	doCdrAlertMail();  
                
    }
    
	/*@Async("cdrStatusExecutor")
	@Scheduled(cron="1 2 1 * * ?")      
    public void backupSMSCDRJOB(){   	        
        
        //backup sms_file_info
        backupSMSFileInfo();
        
        //backup sms_cdr_info
        backupSMSCDRInfo();
    }*/
    
    

	private void doCdrAlertMail() {
		try {
			
            String alertFileName = "cdrAlertFile.txt";
            File alertFile = new File(downloadDir+alertFileName);
            if(!alertFile.exists()) {
            	alertFile.createNewFile();
            }
            List<String[]> list = new ArrayList<>();            
            List<String> lines = FileUtils.readLines(alertFile, "UTF-8");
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
	    	list.add(header);           
            if(lines!=null && !lines.isEmpty()) {
            	for(String line : lines) {           		
            		String[] lineArr = line.split(",");
            		String[] body = new String[lineArr.length];
            		for(int i= 0; i<body.length; i++) {
            			String[] value = lineArr[i].split(":");
            			if(value.length>1) {
            				body[i] = value[1];
            			}
            			
            		}
            		list.add(body);
            	}
            	
            }
            
	    	
            //mailService.sendSimpleMail("jxcore@jxintelink.com", "Download cdr file weekly summary", newText.toString());
	    	
            
            String mailContent = mailService.generateHtml(list);
            mailService.sendHtmlMail("cdrlogging@jxintelink.com", "Download cdr file weekly summary", mailContent);
            FileUtils.writeStringToFile(alertFile, "", "UTF-8", false);
		} catch (Exception e) {
			log.error("backup sms_cdr_info error", e);
		}
	}
	
	public static void main(String[] args) {
		String[] header = new String[9];
    	header[0]="操作人";
    	header[1]="客户";
    	header[2]="通道";
    	header[3]="开始时间";
    	header[4]="结束时间";
    	header[5]="outsubmitcode";
    	header[6]="outdrcode";
    	header[7]="indrcode";
    	header[8]="文件名称";
    	List<String[]> list = new ArrayList();
    	list.add(header);
    	System.out.println(header);
	}

}
