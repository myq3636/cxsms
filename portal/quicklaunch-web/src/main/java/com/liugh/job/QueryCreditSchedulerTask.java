package com.liugh.job;

import java.sql.Date;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.Map.Entry;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.plugins.Page;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.Cdr;
import com.liugh.entity.CreditInfo;
import com.liugh.entity.CustomerInfo;
import com.liugh.entity.UnitPriceRouting;
import com.liugh.service.IAdminInfoService;
import com.liugh.service.ICdrService;
import com.liugh.service.ICreditService;
import com.liugh.service.ICustomerInfoService;
import com.liugh.service.IMessageService;
import com.liugh.service.IUnitPriceRoutingService;
import com.liugh.service.util.CustomerSSIDDictCacheManager;
import com.liugh.util.ComUtil;
import com.liugh.util.QuotaManagerUtil;
import com.liugh.util.SsidLocalCache;

import lombok.extern.slf4j.Slf4j;

@Component
@Slf4j
public class QueryCreditSchedulerTask {		
	@Autowired
	IAdminInfoService adminService;
	
	@Autowired
	ICreditService creditService;
	
	@Autowired
    IUnitPriceRoutingService unitPriceRoutingService;
	
    @Scheduled(cron="${sync.unit.price.cron:3 1 1 * * ?}")
    private void process(){
    	//query credit    	
        /*try {
        	List<AdminInfo> userList = adminService.selectList(new EntityWrapper<AdminInfo>().where("role = 0"));
        	if (userList!=null && !userList.isEmpty()) {
				for (AdminInfo adminInfo : userList) {
					if (adminInfo.getSsid() != 0) {
						CreditInfo creditInfo = creditService.queryCredit(adminInfo.getSsid());
						adminInfo.setCredit(creditInfo.getCredit());
						adminInfo.setRemainCount(creditInfo.getRemainCount());
						adminService.updateById(adminInfo);
					}
				}
			}
		} catch (Exception e) {
			// TODO Auto-generated catch block
			//e.printStackTrace();
			log.error("query credit task error", e);
		}*/
        try {
        	unitPriceRoutingService.doLoadPriceOfCountry();
            Thread.sleep(1000);
		} catch (Exception e) {
			// TODO: handle exception
		}                
        
    }
	
}
