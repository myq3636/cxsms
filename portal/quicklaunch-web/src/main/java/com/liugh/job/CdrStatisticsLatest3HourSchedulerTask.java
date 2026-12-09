package com.liugh.job;

import java.util.List;







import java.util.Map;

import org.apache.commons.lang3.StringUtils;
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
@Slf4j
public class CdrStatisticsLatest3HourSchedulerTask {		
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
    @Scheduled(cron="1 1 0/3 * * ?")
    private void process(){
    	//send Message    	
        try {
        	log.info("start do cdr statistic with 3hour job");
        	sendFileMsg(Constant.SENDING);
        	sendFileMsg(Constant.SENT);
        	Thread.sleep(60*1000);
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
				if (SsidLocalCache.cache.getIfPresent(Constant.CDR_STATISTICS_CACHE_PREFIX_3_HOUE+smsFileInfo.getFilename()) == null) {
					SsidLocalCache.cache.put(Constant.CDR_STATISTICS_CACHE_PREFIX_3_HOUE+smsFileInfo.getFilename(), "true");
					asyncService.updateFileSMSCdrStatusLatest3Hour(smsFileInfo);
				}								
			}        		
		}
	}
	
}
