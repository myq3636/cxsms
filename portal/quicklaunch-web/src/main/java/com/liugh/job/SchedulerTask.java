package com.liugh.job;

import java.io.File;
import java.sql.Date;
import java.text.SimpleDateFormat;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.plugins.Page;
import com.google.common.cache.Cache;
import com.liugh.base.Constant;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.Cdr;
import com.liugh.entity.CountryInfo;
import com.liugh.entity.CustomerConfig;
import com.liugh.entity.CustomerInfo;
import com.liugh.entity.SmsCdrInfo;
import com.liugh.entity.SmsFileInfo;
import com.liugh.mapper.CountryInfoMapper;
import com.liugh.mapper.CustomerInfoMapper;
import com.liugh.service.IAdminInfoService;
import com.liugh.service.ICdrService;
import com.liugh.service.ICustomerConfigService;
import com.liugh.service.ICustomerInfoService;
import com.liugh.service.IMessageService;
import com.liugh.service.ISmsCdrInfoService;
import com.liugh.service.ISmsFileInfoService;
import com.liugh.service.util.CountryInfoDictCacheManager;
import com.liugh.service.util.CustomerSSIDDictCacheManager;
import com.liugh.service.util.SSIDSiteDictCacheManager;
import com.liugh.service.util.ThirdPartyLoginHelper;
import com.liugh.util.QuotaManagerUtil;
import com.liugh.util.SsidLocalCache;

import lombok.extern.slf4j.Slf4j;

@Component
@Slf4j
public class SchedulerTask {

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
	CountryInfoMapper countryMapper;
	
	@Autowired
	CustomerInfoMapper customerMapper;
	
	@Autowired
	IAdminInfoService adminInfoService;
	
	@Autowired
	ICustomerConfigService customerConfigService;
	
	@Value("${billing.monitor.url}")
	private String billingCdrUrl;
	
	@Value("${excel.path}")
	private String downloadDir;

    @Scheduled(cron="0 0/8 * * * ?")
    private void process(){
    	
    	//load customer list and country list
        try {
			List<CountryInfo> countryInfos = ThirdPartyLoginHelper.queryCountryList(billingCdrUrl);
			if (countryInfos!=null && !countryInfos.isEmpty()) {
				for (CountryInfo countryInfo : countryInfos) {
					Map<String, Object> map = new HashMap<String, Object>();
					map.put("name", countryInfo.getName());
					List<CountryInfo> result = countryMapper.selectByMap(map);
					if (result == null || result.isEmpty()) {
						countryMapper.insert(countryInfo);
					}
				}
			}
			
		} catch (Exception e) {
			log.error("load country list task error", e);
		}
        
        try {
			List<CustomerInfo> countryInfos = ThirdPartyLoginHelper.queryCustomerList(billingCdrUrl);
			if (countryInfos!=null && !countryInfos.isEmpty()) {
				for (CustomerInfo info : countryInfos) {
										Map<String, Object> map = new HashMap<String, Object>();
					map.put("ssid", info.getSsid());
					List<CustomerInfo> result = customerMapper.selectByMap(map);
					if (result == null || result.isEmpty()) {
						customerMapper.insert(info);
					} else {
						for (CustomerInfo dbInfo : result) {
							if ((dbInfo.getValid() != info.getValid())
									|| dbInfo.getCustomerName() != info.getCustomerName()
									|| dbInfo.getMo() != info.getMo()
									|| dbInfo.getRole() != info.getRole()) {
								dbInfo.setValid(info.getValid());
								dbInfo.setCustomerName(info.getCustomerName());
								dbInfo.setMo(info.getMo());
								dbInfo.setRole(info.getRole());
								dbInfo.setEname(info.getCustomerName());
								dbInfo.setCname(info.getCname());
								if(StringUtils.isNoneBlank(info.getSite())) {
									dbInfo.setSite(info.getSite()); // Update site value
								}								
								customerMapper.updateById(dbInfo);
							}
						}
					}
				}
			}
			
		} catch (Exception e) {
			log.error("load customer list task error", e);
		}
        
    	
    	//load CustomerName and SSID mapping
        try {
        	CustomerSSIDDictCacheManager<String, String> customerSSIDDictCacheManager = CustomerSSIDDictCacheManager.getInstance();
        	SSIDSiteDictCacheManager<String, String> ssidSiteDictCacheManager = SSIDSiteDictCacheManager.getInstance();
        	List<CustomerInfo> infos = customerInfoService.selectList(new EntityWrapper<CustomerInfo>());
			
			for (CustomerInfo info : infos) {
				customerSSIDDictCacheManager.put(info.getSsid(), info.getCustomerName());
				ssidSiteDictCacheManager.put(info.getSsid(), info.getSite());
				if (info.getMo() == 1) {
					customerSSIDDictCacheManager.put("mo_"+info.getSsid(), info.getCustomerName());
				}
			}
			Thread.sleep(1000);
		} catch (Exception e) {
			log.error("load CustomerName and SSID mapping task error", e);
		}
        
        //load CountryInfo
        try {
        	CountryInfoDictCacheManager<String, Object> countryInfoDictCacheManager = CountryInfoDictCacheManager.getInstance();			
        	List<CountryInfo> infos = countryMapper.selectList(new EntityWrapper<CountryInfo>());
			for (CountryInfo info : infos) {
				countryInfoDictCacheManager.put(info.getSn(), info.getName());
			}			
			Thread.sleep(1000);
		} catch (Exception e) {
			log.error("load CustomerName and SSID mapping task error", e);
		}
        
        try {
			List<CustomerConfig> infos = customerConfigService.selectList(new EntityWrapper<CustomerConfig>());
			if (infos != null) {
				for (CustomerConfig customer : infos) {
					SsidLocalCache.cache.put(Constant.CUSTOMER_CONFIG_CACHE_PREFIX+customer.getSsid(), customer);					
				}
			}
			
		} catch (Exception e) {
			log.error("load Customer config task error", e);
		}
        //load admininfo
        
        adminInfoService.doLoadAdminInfo();
        
        
        //delete download file 
        try {
			File baseDir = new File(downloadDir);
			if (baseDir.isDirectory()) {
				File[] ssidDir = baseDir.listFiles();
				if (ssidDir!=null && ssidDir.length>0) {
					for (int i = 0; i < ssidDir.length; i++) {
						String dirName = ssidDir[i].getName();
						String downloadName = dirName+"/output";
						File dstPath = new File(downloadName);
						if (dstPath.exists()) {
							File[] dstFile = dstPath.listFiles();
							if (dstFile!=null && dstFile.length>0) {
								for (int j = 0; j < dstFile.length; j++) {
									long fileTime = dstFile[j].lastModified();
									if (System.currentTimeMillis()-fileTime>60*60*1000) {
										dstFile[j].delete();
									}
								}
							}
						}
					}
				}
			}
		} catch (Exception e) {
			log.error("delete download file error", e);
		}
        
    }

	
    /**
     * @Description: long类型生成没有符号的日期格式
     *
     * @param lo 日期毫秒数
     * @return String yyyyMMddHHmmss
     */
    public static String getLongToDate(long lo){
        Date de = new Date(lo);
        SimpleDateFormat sd = new SimpleDateFormat("yyyyMM");
        return sd.format(de);
    }

}
