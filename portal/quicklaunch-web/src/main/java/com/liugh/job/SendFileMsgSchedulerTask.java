package com.liugh.job;

import java.util.List;



import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.liugh.base.Constant;
import com.liugh.entity.SmsFileInfo;
import com.liugh.service.IAdminInfoService;
import com.liugh.service.ISmsFileInfoService;
import com.liugh.service.IUnitPriceRoutingService;
import com.liugh.service.impl.AsyncService;





import com.liugh.util.SsidLocalCache;

import lombok.extern.slf4j.Slf4j;

@Component
@Slf4j
public class SendFileMsgSchedulerTask {		
	@Autowired
	IAdminInfoService adminService;
	
	@Autowired
	ISmsFileInfoService smsFileInfoService;
	
	@Value("${sms.file.batch.order}")
	private String batchOrder;
	
	@Autowired
	AsyncService asyncService;
	
	@Autowired
    IUnitPriceRoutingService unitPriceRoutingService;
    @Scheduled(cron="0 0/5 * * * ?")
    private void process(){
    	//send Message    	
        try {
        	sendFileMsg(Constant.SENDING);
        	sendFileMsg(Constant.NOT_SENT); 
        	Thread.sleep(1000);
		} catch (Exception e) {
			// TODO Auto-generated catch block
			//e.printStackTrace();
			log.error("send message task error", e);
		}
        
        
    }
	private void sendFileMsg(int status) {
		// Content files carry explicit recipients and are dispatched by sendMessage2 after commit.
		List<SmsFileInfo> smsInfoList = smsFileInfoService.selectList(new EntityWrapper<SmsFileInfo>().where(
				"filename is not null and filename !='' and (msisdn is null or msisdn='') and send={0} and schedule_delivery_time<{1}",
				status, System.currentTimeMillis()));
		
		if (smsInfoList!=null && !smsInfoList.isEmpty()) {
			for (SmsFileInfo smsFileInfo : smsInfoList) {
				//if				
				if (!"true".equalsIgnoreCase(batchOrder)) {
					if (SsidLocalCache.fileSendingMap.containsKey(Constant.FILE_SENDING_CACHE_PREFIX+smsFileInfo.getSsid())) {
						continue;
					}
				}												
				if (SsidLocalCache.fileSendingMap.containsKey(smsFileInfo.getFilename())) {
					continue;
				}else {
					SsidLocalCache.fileSendingMap.put(smsFileInfo.getFilename(), "true");
					SsidLocalCache.fileSendingMap.put(Constant.FILE_SENDING_CACHE_PREFIX+smsFileInfo.getSsid(),smsFileInfo.getFilename());					
					asyncService.sendSMSWithFile(smsFileInfo);
				}
			}        		
		}
	}
	
}
