package com.liugh.job;

import java.sql.Date;
import java.text.SimpleDateFormat;
import java.util.List;
import java.util.TimeZone;

import org.springframework.beans.factory.annotation.Autowired;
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
import com.liugh.service.util.CustomerSSIDDictCacheManager;
import com.liugh.util.QuotaManagerUtil;
import com.liugh.util.SsidLocalCache;

import lombok.extern.slf4j.Slf4j;

@Component
@Slf4j
public class BackupCdrTask {

	private static final String timezone = "GMT+8";
	
	@Autowired
	ICdrService cdrService;
	
	@Autowired
	ISmsCdrInfoService smsCdrService;
	
	@Autowired
	ISmsFileInfoService smsFileService;
	
	@Autowired
	ICustomerInfoService customerInfoService;
	
	@Autowired
	ICustomerConfigService customerConfigService;
	
    @Scheduled(cron="4 1 0/1 * * ?")     
    public void backupCDRJOB(){   	
        
    	deleteSMSCDRInfo();  
                
    }
    
	/*@Async("cdrStatusExecutor")
	@Scheduled(cron="1 2 1 * * ?")      
    public void backupSMSCDRJOB(){   	        
        
        //backup sms_file_info
        backupSMSFileInfo();
        
        //backup sms_cdr_info
        backupSMSCDRInfo();
    }*/
    
    

	private void backupSMSCDRInfo() {
		try {
        	long time = System.currentTimeMillis();
        	String currentYYYYMM = getLongToDate(time);
        	String currTable = "sms_cdr_info_"+currentYYYYMM;
        	if (smsCdrService.existTable(currTable)==0) {
        		smsCdrService.createNewTable(currTable);
			}
        	long effectiveEndTime = time-4*24*60*60*1000;
        	boolean isCdr = true;
        	while (isCdr) {
        		List<SmsCdrInfo> cdrs = smsCdrService.selectList(new EntityWrapper<SmsCdrInfo>().and("timemark <= FROM_UNIXTIME("+effectiveEndTime+"/1000)").last(" limit 100"));
				if (cdrs == null || cdrs.isEmpty()) {
					isCdr = false;
				}				
				backupSMSCdrs(currTable, cdrs);
			}
        	
        	/*Page<SmsCdrInfo> cdrs = smsCdrService.selectPageByConditionUser(new Page<SmsCdrInfo>(1, pageCount), -1, 1+"", -1, effectiveEndTime+"",admin);        	
        	backupSMSCdrs(currTable, cdrs);
        	if (cdrs.getTotal()>pageCount) {
				int index = cdrs.getTotal()/pageCount + cdrs.getTotal()%pageCount==0?0:1;
				for (int i = 1; i < index; i++) {
					Page<SmsCdrInfo> historyCdrs = smsCdrService.selectPageByConditionUser(new Page<SmsCdrInfo>(i, pageCount), -1, 1+"", -1, effectiveEndTime+"",admin);
					backupSMSCdrs(currTable, historyCdrs);
				}
			}*/
		} catch (Exception e) {
			log.error("backup sms_cdr_info error", e);
		}
	}
	
	private void deleteSMSCDRInfo() {
		try {
        	long time = System.currentTimeMillis();
        	long effectiveEndTime = time-60*60*1000;
        	// 10000 rows a batch by the CDRTime index, 100 ms between, at most 500 batches (5 million rows) a run:
        	// each batch locks a little, the readers and writers of cdr go on (docs/Portal表结构与SQL改造说明.md)
        	long deleted = cdrService.purgeCdrBefore(effectiveEndTime, 10000, 100, 500);
        	log.info("cdr: {} rows before {} deleted in {} ms", deleted, effectiveEndTime, System.currentTimeMillis() - time);
        	
        	/*Page<SmsCdrInfo> cdrs = smsCdrService.selectPageByConditionUser(new Page<SmsCdrInfo>(1, pageCount), -1, 1+"", -1, effectiveEndTime+"",admin);        	
        	backupSMSCdrs(currTable, cdrs);
        	if (cdrs.getTotal()>pageCount) {
				int index = cdrs.getTotal()/pageCount + cdrs.getTotal()%pageCount==0?0:1;
				for (int i = 1; i < index; i++) {
					Page<SmsCdrInfo> historyCdrs = smsCdrService.selectPageByConditionUser(new Page<SmsCdrInfo>(i, pageCount), -1, 1+"", -1, effectiveEndTime+"",admin);
					backupSMSCdrs(currTable, historyCdrs);
				}
			}*/
		} catch (Exception e) {
			log.error("delete cdr error", e);
		}
	}

	private void backupSMSFileInfo() {
		try {
        	long time = System.currentTimeMillis();
        	String currentYYYYMM = getLongToDate(time);
        	String currTable = "sms_file_info_"+currentYYYYMM;
        	if (smsFileService.existTable(currTable)==0) {
        		smsFileService.createNewTable(currTable);
			}
        	
        	List<SmsFileInfo> infos = smsFileService.selectList(new EntityWrapper<SmsFileInfo>().where("end_time<{0} and end_time>0 and send!=3", time-4*60*60*1000));
        	if (infos!=null && !infos.isEmpty()) {
        		for (SmsFileInfo info: infos) {
    				info.setSend(3);
    				smsFileService.updateById(info);
    			}
			}
        	
        	List<SmsFileInfo> smsFileInfos = smsFileService.selectList(new EntityWrapper<SmsFileInfo>().where("end_time<{0} and end_time>0", time-4*24*60*60*1000));

        	for (SmsFileInfo info: smsFileInfos) {
				smsFileService.insertCdr(currTable,info);
				smsFileService.deleteById(info);
			}        	
        
			  
		} catch (Exception e) {
			log.error("backup sms_file_info error", e);
		}
	}

	private void backupCDR() {
		try {
        	cdrService.dropTable("cdr_bak");
        	cdrService.renameTable("cdr_bak");
        	cdrService.createNewTable("cdr");
        	 	
		} catch (Exception e) {
			// TODO Auto-generated catch block
			//e.printStackTrace();
			log.error("do delete expired message task error", e);
		}
	}

	private void backupCdrs(String historyTable, List<Cdr> cdrs) {
		if (cdrs == null || cdrs.isEmpty()) {
			return;
		}
		for (Cdr cdr : cdrs) {
			//cdrService.insert(historyTable, cdr);
			cdrService.deleteById(cdr);
		}
	}
	
	private void backupSMSCdrs(String historyTable, List<SmsCdrInfo> cdrs) {
		if (cdrs == null || cdrs.isEmpty()) {
			return;
		}
		for (SmsCdrInfo cdr : cdrs) {
			smsCdrService.insertCdr(historyTable, cdr);
			smsCdrService.deleteById(cdr);
		}
	}
    
    /**
     * @Description: long类型生成没有符号的日期格式
     *
     * @param lo 日期毫秒数
     * @return String yyyyMMddHHmmss
     */
    public static String getLongToDate(long lo){
        Date date = new Date(lo);
        SimpleDateFormat sd = new SimpleDateFormat("yyyyMM");
        return sd.format(date);
    }

}
