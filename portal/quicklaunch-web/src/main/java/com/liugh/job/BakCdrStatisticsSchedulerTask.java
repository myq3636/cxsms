package com.liugh.job;

import java.util.List;
import java.util.ArrayList;







import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.liugh.base.Constant;
import com.liugh.entity.Cdr;
import com.liugh.entity.SmsCdrInfo;
import com.liugh.entity.SmsFileInfo;
import com.liugh.service.IAdminInfoService;
import com.liugh.service.ICdrService;
import com.liugh.service.ISmsCdrInfoService;
import com.liugh.service.ISmsFileInfoService;
import com.liugh.service.IUnitPriceRoutingService;
import com.liugh.service.entity.GmmsMessage;
import com.liugh.service.impl.AsyncService;





import com.liugh.service.impl.CdrServiceImpl;
import com.liugh.util.SsidLocalCache;

import lombok.extern.slf4j.Slf4j;

/**
 * Not a leftover despite its name (docs/Portal安全与性能改造说明.md P2): CdrStatisticsSchedulerTask only counts the line
 * statuses the DR push (ReportController) set; this task looks the lines of the last 2 hours up in cdr (kept 1-2 hours) and
 * sets the statuses no DR was pushed for (a submit that failed). Both are needed.
 */
@Component
public class BakCdrStatisticsSchedulerTask {
	private final static Logger log = LoggerFactory.getLogger(BakCdrStatisticsSchedulerTask.class);
	@Autowired
	IAdminInfoService adminService;
	
	@Autowired
	ISmsFileInfoService smsFileInfoService;
	@Autowired
	ISmsCdrInfoService smsCdrInfoService;
	
	@Autowired
	ICdrService cdrService;
	
	@Autowired
	AsyncService asyncService;
	
	@Autowired
    IUnitPriceRoutingService unitPriceRoutingService;
    @Scheduled(cron="1 0/5 * * * ?")
    /*private void process(){
    	//send Message    	
         log.debug("start cdr schedule!!!!");  
         try {
			Thread.sleep(1000);
		} catch (InterruptedException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}
    }*/
    
    
    private void process(){
    	//send Message    	
        try {
        	sendFileMsg(Constant.SENDING);
        	sendFileMsg(Constant.SENT);
        	updateCdrNotFile();
        	Thread.sleep(1000);
		} catch (Exception e) {
			// TODO Auto-generated catch block
			//e.printStackTrace();
			log.error("send message task error", e);
		}               
    }
	
    private void sendFileMsg(int status) {
		List<SmsFileInfo> smsInfoList = smsFileInfoService.selectList(new EntityWrapper<SmsFileInfo>().where("filename is not null and filename !='' and send="+status+" and schedule_delivery_time<"+System.currentTimeMillis()));
		if (smsInfoList!=null && !smsInfoList.isEmpty()) {
			for (SmsFileInfo smsFileInfo : smsInfoList) {
				if (SsidLocalCache.cache.getIfPresent(Constant.CDR_STATISTICS_CACHE_PREFIX+smsFileInfo.getFilename()) == null) {
					SsidLocalCache.cache.put(Constant.CDR_STATISTICS_CACHE_PREFIX+smsFileInfo.getFilename(), "true");
					asyncService.updateFileSMSCdrStatusLatest2Hours(smsFileInfo);
				}								
			}        		
		}
	}
	
	public void updateCdrNotFile() {
		List<SmsFileInfo> smsInfoList = smsFileInfoService.selectList(new EntityWrapper<SmsFileInfo>().where("(filename is null or filename ='') and send !=3 and schedule_delivery_time<"+System.currentTimeMillis()));
		if (smsInfoList!=null && !smsInfoList.isEmpty()) {
			for (SmsFileInfo smsFileInfo : smsInfoList) {
				updateSMSCdrStatus(smsFileInfo);				
			}        		
		}
	}			
		
	private void updateSMSCdrStatus(SmsFileInfo smsFileInfo) {
		List<SmsCdrInfo> failedSMSList = smsCdrInfoService.selectList(new EntityWrapper<SmsCdrInfo>().where("batch="+smsFileInfo.getBatch()+" and status=3 and ssid="+smsFileInfo.getSsid()));		
		if (failedSMSList!=null && !failedSMSList.isEmpty()) {
			smsFileInfo.setInSendCount(failedSMSList.size());
			smsFileInfo.setInFailedCount(failedSMSList.size());
			if (smsFileInfo.getFileLines() == failedSMSList.size()) {
				smsFileInfo.setSend(Constant.FINISH);
			}		    
			smsFileInfoService.updateById(smsFileInfo);
		}
		
		List<SmsCdrInfo> cdrInfos = smsCdrInfoService.selectList(new EntityWrapper<SmsCdrInfo>().where("batch="+smsFileInfo.getBatch()+" and status=0 and ssid="+smsFileInfo.getSsid()));		
		if (cdrInfos ==null || cdrInfos.isEmpty()) {
			return;
		}
		int success = 0;
		int failed = 0;
		int deliveryFailed = 0;
		// the CDRs of the batch in two queries (was two full scans of cdr a line), docs/Portal安全与性能改造说明.md P1
		List<String> ids = new ArrayList<String>();
		for (SmsCdrInfo smsCdrInfo : cdrInfos) {
			ids.add(smsCdrInfo.getMsgId());
		}
		Map<String, Cdr> submits = cdrService.findByInMsgIds("OUT_SUBMIT", ids);
		Map<String, Cdr> reports = cdrService.findByInMsgIds("OUT_DELI_REP", ids);
		for (SmsCdrInfo smsCdrInfo : cdrInfos) {
			Cdr submit = submits.get(smsCdrInfo.getMsgId());
			if (submit == null || submit.getId()<0) {
				continue;
			}
			if (!"0".equalsIgnoreCase(submit.getStatusCode())) {
				smsCdrInfo.setStatus(Constant.CDRStatus.DELVERYFAILED);
				smsCdrInfoService.updateById(smsCdrInfo);
				smsFileInfo.setInSendCount(cdrInfos.size());
				smsFileInfo.setInFailedCount(cdrInfos.size());
			    smsFileInfo.setSend(Constant.FINISH);
				smsFileInfoService.updateById(smsFileInfo);
				continue;
			}
			Cdr cdr = reports.get(smsCdrInfo.getMsgId());
		    if (cdr == null || cdr.getId() <0) {
				continue;
			}
		    if (Constant.MESSAGE_STATUS_SUCCESS.equalsIgnoreCase(cdr.getStatusCode())) {
				smsCdrInfo.setStatus(Constant.CDRStatus.SUCCESS);	
				success++;
			}else{
				smsCdrInfo.setStatus(Constant.CDRStatus.DELVERYFAILED);
				deliveryFailed++;
			}
		    if ((Constant.CDRStatus.FAILED == smsCdrInfo.getStatus())) {
				failed++;
			}
		    smsCdrInfoService.updateById(smsCdrInfo);
		}
		
		smsFileInfo.setInSendCount(cdrInfos.size()-failed);
		smsFileInfo.setInFailedCount(deliveryFailed);
		smsFileInfo.setInSuccessCount(success);
		if ((cdrInfos.size()-failed) == (deliveryFailed+success)) {
			smsFileInfo.setSend(Constant.FINISH);			
		}
		smsFileInfoService.updateById(smsFileInfo);
	}
	
	public static void main(String[] args) {
		Long a = 10L;
		int b =a.intValue();
		System.out.println(b);
	}
	
}
