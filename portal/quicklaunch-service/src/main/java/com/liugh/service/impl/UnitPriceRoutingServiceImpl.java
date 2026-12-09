package com.liugh.service.impl;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import lombok.extern.slf4j.Slf4j;

import com.liugh.base.BusinessException;
import com.liugh.base.Constant;
import com.liugh.base.PublicResultConstant;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.CountryInfo;
import com.liugh.entity.UnitPriceRouting;
import com.liugh.mapper.CountryInfoMapper;
import com.liugh.mapper.UnitPriceRoutingMapper;
import com.liugh.service.IAdminInfoService;
import com.liugh.service.ICustomerInfoService;
import com.liugh.service.IUnitPriceRoutingService;
import com.liugh.service.entity.UnitPriceRequest;
import com.liugh.service.entity.UnitPriceResponse;
import com.liugh.service.entity.Way;
import com.liugh.service.util.CountryInfoDictCacheManager;
import com.liugh.service.util.ThirdPartyLoginHelper;
import com.liugh.util.ComUtil;
import com.liugh.util.SsidLocalCache;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.service.impl.ServiceImpl;

import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author liugh123
 * @since 2019-06-03
 */
@Service
@Slf4j
public class UnitPriceRoutingServiceImpl extends ServiceImpl<UnitPriceRoutingMapper, UnitPriceRouting> implements IUnitPriceRoutingService {

	@Value("${billing.system.url}")
	private String billingURL;
	//private static final String price_query_part = "/price/query";
	private static final String price_query_part = "/price/queryforcc";
	@Autowired
	private IAdminInfoService adminInfoService;
	
	@Autowired
	private ICustomerInfoService customerInfoService;
	
	@Autowired
	CountryInfoMapper countryMapper;
	
	@Autowired
	UnitPriceRoutingMapper unitMapper;
	
	@Override
	public void doLoadPriceOfCountry() {
		
		loadCountryInfo();
		//query price from billing system
		try {
			loadPriceFromBillToDB();
		} catch (Exception e) {
			log.error("load price from billing to db error", e);
		}
		
		/*try {
			List<Object> ssidList  = customerInfoService.selectObjs(new EntityWrapper().setSqlSelect("ssid"));
			List<Integer> deleteList = new ArrayList<>();
			if (ssidList !=null && !ssidList.isEmpty()) {
				for (Object ssid : ssidList) {
					//{"code":0,"price":{"0":{"0":"0.085"},"62":{"0":"0.028"}},"message":"SUCCESS","ssid":"66"}
					//{"0":{"0":"0.085"},"62":{"0":"0.028"}}
					Map<String, Map<String, String>> unitPriceCountrys = ThirdPartyLoginHelper.queryUnitPrice(Integer.parseInt(String.valueOf(ssid)), billingURL+price_query_part);
					if (unitPriceCountrys!=null) {						
						List<UnitPriceRouting> list = selectList(new EntityWrapper<UnitPriceRouting>().where("ssid={0}", Integer.parseInt(String.valueOf(ssid))));						
						if(list!=null && !list.isEmpty()){	
							for(UnitPriceRouting priceRouting: list){
								if(!unitPriceCountrys.keySet().contains(priceRouting.getSn())){
									deleteList.add(priceRouting.getId());
								}
							}
						}
						for (Map.Entry<String, Map<String, String>> entry : unitPriceCountrys.entrySet()) {
							//{"0":"0.085"};{"0":"0.028"}						
							Map<String, String> unitPrices = entry.getValue();
							if (unitPrices !=null) {
								if (unitPrices.size() ==0) {
									continue;
								}else {
									//TODO.阶梯单价。
									String price = unitPrices.get("0");
									UnitPriceRouting unitPriceRouting = selectOne(new EntityWrapper<UnitPriceRouting>().where("ssid={0} and sn={1}", Integer.parseInt(String.valueOf(ssid)), entry.getKey()));
									CountryInfoDictCacheManager<String, Object> countryInfoDictCacheManager = CountryInfoDictCacheManager.getInstance();
									String cc = (String)countryInfoDictCacheManager.get("cc_"+entry.getKey());																	
									if(cc==null){
										cc = "0";
									}
									if (unitPriceRouting == null) {
										unitPriceRouting = new UnitPriceRouting();																														
										unitPriceRouting.setCountryCode(cc);
										unitPriceRouting.setSn(entry.getKey());
										unitPriceRouting.setSsid(Integer.parseInt(String.valueOf(ssid)));									
									}else{
										if(cc.equals(unitPriceRouting.getCountryCode())
												&& entry.getKey().equals(unitPriceRouting.getSn())
												&& price.equals(unitPriceRouting.getUnit())){
											continue;
										}
									}						
									unitPriceRouting.setUnit(price);
									insertOrUpdate(unitPriceRouting);								
								}
							}
						}
					}
				}		
			}
			if(deleteList!=null && !deleteList.isEmpty()){
				this.deleteBatchIds(deleteList);
			}
		} catch (Exception e) {
			log.error("query unit price from billing system throw exception", e);
		}*/
		
		
		//load price to system
		loadUnitToSystem();
	}

	private void loadCountryInfo() {
		try {
	        	CountryInfoDictCacheManager<String, Object> countryInfoDictCacheManager = CountryInfoDictCacheManager.getInstance();			
	        	List<CountryInfo> infos = countryMapper.selectList(new EntityWrapper<CountryInfo>());
				for (CountryInfo info : infos) {
					countryInfoDictCacheManager.put(info.getSn(), info.getName());
					countryInfoDictCacheManager.put("cc_"+info.getSn(), info.getCountryCode());
				}							
			} catch (Exception e) {
				log.error("load CustomerName and SSID mapping task error", e);
			}
	}

	public boolean loadUnitToSystem() {
		try {
        	List<UnitPriceRouting> unitPriceList = selectList(new EntityWrapper<UnitPriceRouting>());
        	if (unitPriceList!=null && !unitPriceList.isEmpty()) {
        		Map<Integer, List<Map<String, String>>> ssidMap = new HashMap<Integer, List<Map<String, String>>>();
				for (UnitPriceRouting unitPrice : unitPriceList) {
					int ssid = unitPrice.getSsid();
					if (ssid != 0) {
						List<Map<String, String>> countryCodeOrderList = ssidMap.get(ssid);
						if (countryCodeOrderList == null) {
							//初始化arrayList。country code的位数不能超过10个。
							countryCodeOrderList = new ArrayList<Map<String,String>>();
							countryCodeOrderList.add(new HashMap<String, String>());
							countryCodeOrderList.add(new HashMap<String, String>());
							countryCodeOrderList.add(new HashMap<String, String>());
							countryCodeOrderList.add(new HashMap<String, String>());
							countryCodeOrderList.add(new HashMap<String, String>());
							countryCodeOrderList.add(new HashMap<String, String>());
							countryCodeOrderList.add(new HashMap<String, String>());
							countryCodeOrderList.add(new HashMap<String, String>());
							ssidMap.put(ssid, countryCodeOrderList);
						}
						String countryCode = unitPrice.getCountryCode();
						if (!ComUtil.isEmpty(countryCode)) {
							int countryCodeLen = countryCode.length();
							Map<String, String> countryCodeMap = countryCodeOrderList.get(countryCodeLen);
							if (countryCodeMap == null) {
								countryCodeMap = new HashMap<String, String>();
								countryCodeOrderList.add(countryCodeLen, countryCodeMap);
							}
							countryCodeMap.put(countryCode, unitPrice.getUnit());													
						}						
					}
				}
				//to cache
				SsidLocalCache.cache.put("unitPrice", ssidMap);				
			}
        	return true;
		} catch (Exception e) {			
			log.error("doLoadPriceOfCountry error", e);
			return false;
		}
	}
	
	private void loadPriceFromBillToDB(){
		List<UnitPriceRouting> billingPrices = ThirdPartyLoginHelper.queryPriceList(billingURL);
		if (billingPrices!= null && !billingPrices.isEmpty()) {
			unitMapper.truncateTable();
			this.insertBatch(billingPrices);
			/*
			 * for (UnitPriceRouting unitPriceRouting : billingPrices) {
			 * List<UnitPriceRouting> dbPrices = this.selectList(new
			 * EntityWrapper<UnitPriceRouting>() .where("ssid = {0} and sn= {1}",
			 * unitPriceRouting.getSsid(), unitPriceRouting.getSn())); if (dbPrices!= null
			 * && !dbPrices.isEmpty()) { for (UnitPriceRouting dbPrice : dbPrices) { //修改单价
			 * if (!unitPriceRouting.getUnit().equals(dbPrice.getUnit())) {
			 * dbPrice.setUnit(unitPriceRouting.getUnit()); this.updateById(dbPrice); } }
			 * }else { List<CountryInfo> countries = countryMapper.selectList(new
			 * EntityWrapper<CountryInfo>().where("sn={0}", unitPriceRouting.getSn())); if
			 * (countries !=null && !countries.isEmpty()) {
			 * unitPriceRouting.setCountryCode(countries.get(0).getCountryCode()); }
			 * this.insert(unitPriceRouting); } }
			 */
		}
	} 
	
	@Override
	public List<UnitPriceResponse> queryUnitPriceLists(AdminInfo admin) throws Exception {
		if (Constant.RoleType.ADMIN != admin.getRole()) {
			throw new BusinessException(PublicResultConstant.USER_NO_PERMITION);
		}
		List<AdminInfo> adminInfos = adminInfoService.selectList(new EntityWrapper<AdminInfo>().and("ssid>0"));
		if (adminInfos == null || adminInfos.isEmpty()) {
			return null;
		}
		List<UnitPriceResponse> responses = new ArrayList<UnitPriceResponse>();
		for (AdminInfo adminInfo : adminInfos) {
			List<UnitPriceRouting> uprList = selectList(new EntityWrapper<UnitPriceRouting>().and("ssid = {0}", adminInfo.getSsid()));
			if (uprList == null || uprList.isEmpty()) {
				continue;
			}
			for (UnitPriceRouting unitPriceRouting : uprList) {
				UnitPriceResponse response = new UnitPriceResponse();
				response.setId(unitPriceRouting.getId());
				response.setCountryCode(unitPriceRouting.getCountryCode());
				response.setCustomerName(adminInfo.getCustomerName());
				response.setSsid(adminInfo.getSsid());
				response.setSn(unitPriceRouting.getSn());
				response.setUnitPrice(unitPriceRouting.getUnit());
				response.setUsername(adminInfo.getUsername());
				response.setWay(unitPriceRouting.getWay()==1?Way.OUT:Way.IN);
				responses.add(response);
			}			
		}				
		return responses;
	}
	
	@Override
	public List<UnitPriceResponse> queryUnitPrices(AdminInfo admin, int ssid) throws Exception {
		if (Constant.RoleType.ADMIN != admin.getRole() && 6 != admin.getRole()) {
			throw new BusinessException(PublicResultConstant.USER_NO_PERMITION);
		}
		List<UnitPriceResponse> responses = new ArrayList<UnitPriceResponse>();
		List<UnitPriceRouting> uprList = this.selectList(new EntityWrapper<UnitPriceRouting>());
		if (uprList == null || uprList.isEmpty()) {
			return responses;
		}
		for (UnitPriceRouting unitPriceRouting : uprList) {
			UnitPriceResponse response = new UnitPriceResponse();
			response.setId(unitPriceRouting.getId());
			response.setCountryCode(unitPriceRouting.getCountryCode());
			response.setSsid(unitPriceRouting.getSsid());
			response.setSn(unitPriceRouting.getSn());
			response.setUnitPrice(unitPriceRouting.getUnit());
			response.setWay(unitPriceRouting.getWay()==1?Way.OUT:Way.IN);
			responses.add(response);
		}					
		return responses;
	}
	@Override
	public boolean updateUnitPrice(AdminInfo admin, JSONObject request) throws Exception {
		if (Constant.RoleType.ADMIN != admin.getRole()) {
			throw new BusinessException(PublicResultConstant.USER_NO_PERMITION);
		}
		int ssid= request.getIntValue("ssid");
		int id= request.getIntValue("id");
	    String countryCode = request.getString("countryCode");
	    int way = Way.IN.name().equals(request.getString("way"))?0:1;
	    String unitPrice = request.getString("unitPrice");
	    UnitPriceRouting unit = new UnitPriceRouting();
		unit.setCountryCode(countryCode);
		unit.setSsid(ssid);
		unit.setWay(way);
		unit.setUnit(unitPrice);
	    if (id>0) {
	    	unit.setId(id);
	    	updateById(unit);
		}else {
			insert(unit);
		}	
	    return loadUnitToSystem();
	}
	
	@Override
	public void delete(JSONObject requestJson) throws Exception{
		int id = requestJson.getInteger("id");
		this.delete(new EntityWrapper<UnitPriceRouting>().where("id = {0}", id));
	}
	
	
	public static void main(String[] args) {
		System.out.println(Way.IN.name());
	}
}
