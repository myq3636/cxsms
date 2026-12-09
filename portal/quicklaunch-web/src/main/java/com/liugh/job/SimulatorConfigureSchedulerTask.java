package com.liugh.job;


import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;





import com.liugh.service.IAdminInfoService;
import com.liugh.service.ICreditService;
import com.liugh.service.ISimulatorConfigService;
import com.liugh.service.IUnitPriceRoutingService;
import com.liugh.service.entity.SimulatorConfigureDTO;
import com.liugh.util.QuotaManagerUtil;

import lombok.extern.slf4j.Slf4j;

@Component
@Slf4j
public class SimulatorConfigureSchedulerTask {		
	@Autowired
	IAdminInfoService adminService;
	
	@Autowired
	ICreditService creditService;
	
	@Autowired
    IUnitPriceRoutingService unitPriceRoutingService;
	
	@Autowired
    ISimulatorConfigService simulatorConfigService;
	
    @Scheduled(cron="3 0 0 * * ?")
    private void process(){
    	
        try {
        	/*long currentTime = System.currentTimeMillis();
	    	String currentDay = QuotaManagerUtil.getCurrentDayString("GMT+8", "yyyyMMdd");
	    	//String nextDay = QuotaManagerUtil.getNextDayString("GMT+8", "yyyyMMdd", currentDay);
	    	//long endTimemark = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(nextDay, "yyyyMMdd", "GMT+8");
	    	int totalMsg = SimulatorConfigureDTO.dailyMsgCount;
	    	int msgCountRandom = SimulatorConfigureDTO.dailyMsgRandom;
	    	int dailyPeakCount = SimulatorConfigureDTO.dailyPeakCount;
	    	int dailyPeakTime = SimulatorConfigureDTO.dailyPeakTime;
	    	int dailySquaredCount = SimulatorConfigureDTO.dailySquaredCount;
	    	int sign = Math.random()<0.5? 1:-1;
	    	int total = (int)(totalMsg*(1+sign*Math.random()*msgCountRandom/100));
	    	int t = (int)(r.nextGaussian() * Math.sqrt(10) + 53);
	    	int hour = QuotaManagerUtil.getCurrentHour("GMT+8");*/
	    	
	    	simulatorConfigService.initSimulatorConfigure();
		} catch (Exception e) {
			// TODO: handle exception
		}                
        
    }
	
}
