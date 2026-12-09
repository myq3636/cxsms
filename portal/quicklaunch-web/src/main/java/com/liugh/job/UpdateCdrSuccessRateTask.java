package com.liugh.job;

import java.util.List;







import java.util.Map;
import java.util.Random;

import javax.annotation.PostConstruct;

import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.plugins.Page;
import com.google.common.util.concurrent.RateLimiter;
import com.liugh.base.Constant;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.Cdr;
import com.liugh.entity.CustomerConfig;
import com.liugh.entity.SmsCdrInfo;
import com.liugh.entity.SmsFileInfo;
import com.liugh.service.IAdminInfoService;
import com.liugh.service.ICdrService;
import com.liugh.service.ICustomerConfigService;
import com.liugh.service.ISmsCdrInfoService;
import com.liugh.service.ISmsFileInfoService;
import com.liugh.service.IUnitPriceRoutingService;
import com.liugh.service.entity.GmmsMessage;
import com.liugh.service.impl.AsyncService;





import com.liugh.service.impl.CdrServiceImpl;
import com.liugh.util.PhoneNumberGeo;
import com.liugh.util.SsidLocalCache;

import lombok.extern.slf4j.Slf4j;

@Component
@Slf4j
public class UpdateCdrSuccessRateTask {		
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
	ICustomerConfigService customerConfigService;
	
	@Autowired
    IUnitPriceRoutingService unitPriceRoutingService;
	
	private static Random random = new Random();
	
    @Scheduled(cron="0 12 0/2 * * ?")
    private void process(){
    	//send Message    	
        try {
        	List<CustomerConfig> infos = customerConfigService.selectList(new EntityWrapper<CustomerConfig>());
        	if (infos == null || infos.isEmpty()) {
				return;
			}
        	
        	/*for (CustomerConfig config : infos) {
				if (config.getSucessRate()!=null && config.getSucessRate()>0) {
					updateCdrStatus(config.getSsid(), config.getSucessRate());
				}
			}*/
        	
        	Thread.sleep(1000);
		} catch (Exception e) {
			// TODO Auto-generated catch block
			//e.printStackTrace();
			log.error("update cdr success rate task error", e);
		}                
    }	
		
	public void updateCdrStatus(int ssid, int rate) {
		try {
			long effectiveEndTime = System.currentTimeMillis()-3*60*60*1000;
			long effectiveStartTime = effectiveEndTime-2*60*60*1000;
			int pageCount =100;
	    	Page<SmsCdrInfo> cdrs = smsCdrInfoService.selectPageBySsid(new Page<SmsCdrInfo>(1, pageCount), 0, effectiveStartTime+"", -1, effectiveEndTime+"", ssid);
	    	if (cdrs == null || cdrs.getRecords()==null ||cdrs.getRecords().size() ==0) {
	    		return;
			}
	    	doUpdateCdrStatus(cdrs.getRecords(), rate);
	    	if (cdrs.getPages()>1) {
				for (int i = 2; i < cdrs.getPages()+1; i++) {
					Page<SmsCdrInfo> historyCdrs = smsCdrInfoService.selectPageBySsid(new Page<SmsCdrInfo>(i, pageCount), 0, effectiveStartTime+"", -1, effectiveEndTime+"", ssid);
					if (historyCdrs == null || historyCdrs.getRecords()==null ||historyCdrs.getRecords().size() ==0) {
						return;
					}
					doUpdateCdrStatus(historyCdrs.getRecords(), rate);
				}
	    	}
		} catch (Exception e) {
			// TODO: handle exception
		}				
	}
	
	private void doUpdateCdrStatus(List<SmsCdrInfo> records, int ratio) {
		for (SmsCdrInfo smsCdrInfo : records) {
			if (isModifySuccessDR(ratio)) {
				smsCdrInfo.setStatus(Constant.CDRStatus.SUCCESS);
				smsCdrInfoService.updateById(smsCdrInfo);
			}
		}
		
	}
	
	public static boolean isModifySuccessDR(int ratio){
		if(ratio==0){
			return false;
		}
		int i = random.nextInt(100);
		System.out.println(i);
		if (i<ratio) {
			return true;
		}else{
			return false;
		}
	}

	public static void main(String[] args) {
		long effectiveEndTime = System.currentTimeMillis()-2*60*60*1000;
		long effectiveStartTime = System.currentTimeMillis()-4*60*60*1000;
		System.out.println(System.currentTimeMillis()/1000);
	}
	
}
