package com.liugh.job;

import java.util.List;







import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Async;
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

@Component
@Slf4j
public class CdrStatisticsLatest1DaySchedulerTask {		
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
	
    //@Scheduled(cron="1 7 3 * * ?")
    @Async("cdrStatusExecutor")
    public void process(){
    	//send Message    	
        try {
        	log.info("start do cdr summary with 2day job");
        	//sendFileMsg(Constant.FINISH);
        	Thread.sleep(60*1000);
		} catch (Exception e) {
			// TODO Auto-generated catch block
			//e.printStackTrace();
			log.error("start do cdr summary with 2day job", e);
		}                
    }
	
    private void sendFileMsg(int status) {
    	long twoDayBeforeTimeMark = System.currentTimeMillis()-24*2*60*60*1000;
		List<SmsFileInfo> smsInfoList = smsFileInfoService.selectList(new EntityWrapper<SmsFileInfo>().where("filename is not null and filename !='' and send="+status+" and start_time>"+twoDayBeforeTimeMark));
		if (smsInfoList!=null && !smsInfoList.isEmpty()) {
			for (SmsFileInfo smsFileInfo : smsInfoList) {
				updateSMSFileInfoStatusFromGroupBy(smsFileInfo);								
			}        		
		}
	}
    
    private void updateSMSFileInfoStatusFromGroupBy(SmsFileInfo smsFileInfo) {
		List<Map<String, Object>> statusList = smsCdrInfoService.groupByCdrStatus(smsFileInfo.getFilename());
		if (statusList == null || statusList.isEmpty()) {
			return;
		}
		int fail = 0;
		int success = 0;
		int deliveryFail = 0;
		int sent = 0;
		for (Map<String, Object> statusMap: statusList) {
			int status = (int)statusMap.get("status");			
			switch (status) {
			case Constant.CDRStatus.FAILED:
				fail = ((Long)statusMap.get("count")).intValue();
				break;
			case Constant.CDRStatus.SUCCESS:
				success = ((Long)statusMap.get("count")).intValue();
				break;
			case Constant.CDRStatus.DELVERYFAILED:
				deliveryFail = ((Long)statusMap.get("count")).intValue();
				break;
			case Constant.CDRStatus.SENT:
				sent = ((Long)statusMap.get("count")).intValue();
				break;
			default:
				break;
			}
		}
		
		int allCount = fail+success+deliveryFail;
		int totalSent = sent+success+deliveryFail;
		if (smsFileInfo.getFileLines() == allCount) {
			smsFileInfo.setInSendCount(totalSent);
			smsFileInfo.setInSuccessCount(success);
			smsFileInfo.setInFailedCount(deliveryFail);
			smsFileInfo.setSend(Constant.FINISH);
			smsFileInfoService.updateById(smsFileInfo);
		}else{
			//as can't update send field, so set 0. 
			if (smsFileInfo.getInFailedCount()<deliveryFail 
					|| smsFileInfo.getInSuccessCount()<success
					|| smsFileInfo.getInSendCount()<totalSent) {
				smsFileInfo.setInSendCount(totalSent);
				smsFileInfo.setInSuccessCount(success);
				smsFileInfo.setInFailedCount(deliveryFail);
				smsFileInfo.setSend(Constant.FINISH);
				smsFileInfoService.updateFileInfo(smsFileInfo);
			}
		}
		
	}
	
}
