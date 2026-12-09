package com.liugh.job;

import java.util.List;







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

@Component
public class CdrStatisticsSchedulerTask {
	private final static Logger log = LoggerFactory.getLogger(CdrStatisticsSchedulerTask.class);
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
    @Scheduled(cron="1 2,7,12,17,22,27,32,37,42,47,52,57 * * * ?")
    private void process(){
    	//send Message    	
         log.debug("start cdr schedule!!!!");  
         try {
			
			updateCdrNotFile();
			sendFileMsg(Constant.SENDING);
        	sendFileMsg(Constant.SENT);
        	Thread.sleep(1000);
		} catch (InterruptedException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}
    }
    
    
    /**private void process(){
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
    }**/
    
    private void updateSMSFileInfoStatus(SmsFileInfo smsFileInfo) {
		int fail = smsCdrInfoService.selectCount(new EntityWrapper<SmsCdrInfo>().eq("filename", smsFileInfo).eq("status", 1));
		int success = smsCdrInfoService.selectCount(new EntityWrapper<SmsCdrInfo>().eq("filename", smsFileInfo).eq("status", 2));
		int deliveryFail = smsCdrInfoService.selectCount(new EntityWrapper<SmsCdrInfo>().eq("filename", smsFileInfo).eq("status", 3));
		int sent = smsCdrInfoService.selectCount(new EntityWrapper<SmsCdrInfo>().eq("filename", smsFileInfo).eq("status", 0));
		
		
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
					&& smsFileInfo.getInSuccessCount()<success
					&& smsFileInfo.getInSendCount()<totalSent) {
				smsFileInfo.setInSendCount(totalSent);
				smsFileInfo.setInSuccessCount(success);
				smsFileInfo.setInFailedCount(deliveryFail);
				smsFileInfoService.updateFileInfo(smsFileInfo);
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
				smsFileInfoService.updateFileInfo(smsFileInfo);
			}
		}
		
	}
    
    
    private void sendFileMsg(int status) {
		List<SmsFileInfo> smsInfoList = smsFileInfoService.selectList(new EntityWrapper<SmsFileInfo>().where("filename is not null and filename !='' and send="+status+" and schedule_delivery_time<"+System.currentTimeMillis()));
		if (smsInfoList!=null && !smsInfoList.isEmpty()) {
			for (SmsFileInfo smsFileInfo : smsInfoList) {
				//updateSMSFileInfoStatus(smsFileInfo);							
				updateSMSFileInfoStatusFromGroupBy(smsFileInfo);							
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
		
		List<SmsCdrInfo> cdrInfos = smsCdrInfoService.selectList(new EntityWrapper<SmsCdrInfo>().where("batch="+smsFileInfo.getBatch()+" and ssid="+smsFileInfo.getSsid()));		
		if (cdrInfos ==null || cdrInfos.isEmpty()) {
			return;
		}
		int success = 0;
		int failed = 0;
		int deliveryFailed = 0;
		for (SmsCdrInfo smsCdrInfo : cdrInfos) {
		    if (Constant.CDRStatus.SUCCESS==smsCdrInfo.getStatus()) {
				smsCdrInfo.setStatus(Constant.CDRStatus.SUCCESS);	
				success++;
			}else if (Constant.CDRStatus.DELVERYFAILED==smsCdrInfo.getStatus()) {
				smsCdrInfo.setStatus(Constant.CDRStatus.DELVERYFAILED);
				deliveryFailed++;
			}else if ((Constant.CDRStatus.FAILED == smsCdrInfo.getStatus())) {
				failed++;
			}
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
