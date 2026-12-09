package com.liugh.service.impl;

import java.util.List;

import lombok.extern.slf4j.Slf4j;

import com.liugh.entity.CustomerInfo;
import com.liugh.mapper.CustomerInfoMapper;
import com.liugh.service.ICustomerInfoService;
import com.liugh.service.util.CustomerSSIDDictCacheManager;
import com.liugh.service.util.SSIDSiteDictCacheManager;
import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.service.impl.ServiceImpl;

import org.springframework.stereotype.Service;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author liugh123
 * @since 2019-04-30
 */
@Service
@Slf4j
public class CustomerInfoServiceImpl extends ServiceImpl<CustomerInfoMapper, CustomerInfo> implements ICustomerInfoService {

	@Override
	public void doLoadCustomerInfo() {
		 try {
	        	CustomerSSIDDictCacheManager<String, String> customerSSIDDictCacheManager = CustomerSSIDDictCacheManager.getInstance();
	        	SSIDSiteDictCacheManager<String, String> ssidSiteDictCacheManager = SSIDSiteDictCacheManager.getInstance();
				List<CustomerInfo> infos = this.selectList(new EntityWrapper<CustomerInfo>());
				
				for (CustomerInfo info : infos) {
					customerSSIDDictCacheManager.put(info.getSsid(), info.getCustomerName());
					ssidSiteDictCacheManager.put(info.getSsid(), info.getSite());
				}
				
			} catch (Exception e) {
				log.error("load CustomerName and SSID mapping task error", e);
			}
		
	}

	
}
