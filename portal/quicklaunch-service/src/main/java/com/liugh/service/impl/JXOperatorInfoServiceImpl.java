package com.liugh.service.impl;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.annotation.PostConstruct;

import lombok.extern.slf4j.Slf4j;

import com.liugh.base.OperatorInfoResponse;
import com.liugh.base.TexterJsonResult;
import com.liugh.base.TexterResponse;
import com.liugh.entity.CountryInfo;
import com.liugh.entity.CustomerInfo;
import com.liugh.entity.JXOperatorInfo;
import com.liugh.entity.OperatorInfo;
import com.liugh.entity.TexterMsgInfo;
import com.liugh.entity.UnitPriceRouting;
import com.liugh.mapper.CustomerInfoMapper;
import com.liugh.mapper.JXOperatorInfoMapper;
import com.liugh.mapper.OperatorInfoMapper;
import com.liugh.mapper.TexterMsgInfoMapper;
import com.liugh.service.ICustomerInfoService;
import com.liugh.service.IJXOperatorInfoService;
import com.liugh.service.IOperatorInfoService;
import com.liugh.service.util.CountryInfoDictCacheManager;
import com.liugh.service.util.CustomerSSIDDictCacheManager;
import com.liugh.service.util.ThirdPartyLoginHelper;
import com.liugh.util.QuotaManagerUtil;
import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.plugins.Page;
import com.baomidou.mybatisplus.service.impl.ServiceImpl;

import org.apache.commons.lang3.StringUtils;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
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
public class JXOperatorInfoServiceImpl extends ServiceImpl<JXOperatorInfoMapper, JXOperatorInfo> implements IJXOperatorInfoService {
	
	@Value("${billing.system.url}")
	private String billingURL;
	
	@Autowired
    private JXOperatorInfoMapper operatorInfoMapper;        
    
    private Map<String, String> mccCountry = new HashMap<String, String>();
    
    @PostConstruct
    public void init() {
    	List<JXOperatorInfo> infos = selectList(new EntityWrapper<JXOperatorInfo>());
    	if (infos!= null && !infos.isEmpty()) {
			mccCountry.clear();
			for (JXOperatorInfo info : infos) {
				mccCountry.put(info.getMccmnc(), info.getCountryName()+"("+info.getCountryCode()+")-"+info.getOperatorName()+"("+info.getMccmnc()+")");				
			}			
    	}
	}
    
    @Override
	public void doLoadJXOPInfo() {
		//query price from billing system
		try {
			loadJXOpFromBillToDB();
		} catch (Exception e) {
			log.error("load jx operator info from billing to db error", e);
		}
		
    }
	
    private void loadJXOpFromBillToDB(){
		List<JXOperatorInfo> billingPrices = ThirdPartyLoginHelper.queryJXOpList(billingURL);
		if (billingPrices!= null && !billingPrices.isEmpty()) {						
			this.insertOrUpdateBatch(billingPrices);			
		}
		try {
        	CountryInfoDictCacheManager<String, Object> countryInfoDictCacheManager = CountryInfoDictCacheManager.getInstance();			        	
			for (JXOperatorInfo info : billingPrices) {	
				Set<JXOperatorInfo> list = (Set)countryInfoDictCacheManager.get("opInfo_"+info.getSn());
				if(list == null) {
					list = new HashSet<>();					
					countryInfoDictCacheManager.put("opInfo_"+info.getSn(), list);
				}
				list.add(info);	
				String name = info.getOperatorShortName();
				if(StringUtils.isBlank(name)) {
					name = info.getOperatorName();
				}
				countryInfoDictCacheManager.put("opname_"+name, info);
				countryInfoDictCacheManager.put("opmccmnc_"+info.getMccmnc(), info);
				countryInfoDictCacheManager.put("opid_"+info.getId(), info);
			}			
			Thread.sleep(1000);
		} catch (Exception e) {
			log.error("load jx operator info mapping task error", e);
		}
	}

	@Override
	public List<OperatorInfoResponse> queryMccMncList() {
		// TODO Auto-generated method stub
		return null;
	}

	@Override
	public TexterResponse queryTexter(String mccmnc, String duration) {
		// TODO Auto-generated method stub
		return null;
	}

	@Override
	public Page<TexterMsgInfo> queryTexterResult(Page<TexterMsgInfo> page, String messageKey) {
		// TODO Auto-generated method stub
		return null;
	}
	
}
