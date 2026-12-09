package com.liugh.service.impl;

import java.io.File;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import lombok.extern.slf4j.Slf4j;

import com.liugh.base.RouteRecordResponse;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.CountryInfo;
import com.liugh.entity.CustomerInfo;
import com.liugh.entity.Quotation;
import com.liugh.entity.UnitPriceRouting;
import com.liugh.mapper.CountryInfoMapper;
import com.liugh.mapper.CustomerInfoMapper;
import com.liugh.mapper.QuotationMapper;
import com.liugh.mapper.UnitPriceRoutingMapper;
import com.liugh.service.IQuotationService;
import com.liugh.service.entity.QuotationRequest;
import com.liugh.service.entity.UnitPriceRequest;
import com.liugh.service.entity.UnitPriceResponse;
import com.liugh.service.entity.Way;
import com.liugh.service.util.CustomerSSIDDictCacheManager;
import com.liugh.service.util.ThirdPartyLoginHelper;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.service.impl.ServiceImpl;

import org.apache.commons.io.FileUtils;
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
 * @since 2019-04-30
 */
@Service
@Slf4j
public class QuotationServiceImpl extends ServiceImpl<QuotationMapper, Quotation> implements IQuotationService {
	
	@Autowired
	private CountryInfoMapper countryInfoMapper;
	
	@Autowired
	private UnitPriceRoutingMapper unitPriceRoutingMapper;
	
	@Autowired
	private CustomerInfoMapper customerInfoMapper;
	
	@Value("${backend.monitor.url}")
	private String billingFileUrl;
	
	@Value("${download.dir:/usr/local/download/}")
	private String downloadDir;
	
	public List<Quotation> findList(JSONObject request) {
		String country = request.getString("country");
		Integer customer = request.getInteger("customer");
		Integer dc = request.getInteger("dc");
		if (customer == null || customer ==0) {
			return new ArrayList<Quotation>();
		}
		Object[] data = new Object[3];
		data[0] = customer;
		StringBuilder sql= new StringBuilder("cid={0} ");
		
		if(StringUtils.isNoneBlank(country)){
			sql.append(" and sn={1}");
			data[1] = country;
		}
		
		if (dc!=null && dc>0) {
			sql.append(" and vid={2}");
			data[2] = dc;
		}
		
		List<Quotation> quotations = this.selectList(new EntityWrapper<Quotation>().where(sql.toString(), data));
		if (quotations!=null) {
			Collections.sort(quotations);
		}		
		return quotations;
	}

	@Override
	public boolean insertQuotation(JSONObject request) {
		String country = request.getString("country");
		Integer ossid = request.getInteger("customer");
		Integer rssid = request.getInteger("dc");
		if (ossid == null || ossid ==0) {
			return false;
		}		
    	String customer = (String)CustomerSSIDDictCacheManager.getInstance().get(""+ossid);
    	
		Quotation quotation = new Quotation();	
		quotation.setCid(ossid);
		quotation.setCustomer(customer);
		List<CountryInfo> infos = null;
		if(StringUtils.isNoneBlank(country)){
			infos = countryInfoMapper.selectList(new EntityWrapper<CountryInfo>().eq("sn", country));	    	
		}
		
		String countryCode = request.getString("countryCode");
		if (StringUtils.isNoneBlank(countryCode)) {
			infos = countryInfoMapper.selectList(new EntityWrapper<CountryInfo>().eq("country_code", countryCode));			
		}
		String prefix = request.getString("prefix");
		if (StringUtils.isNoneBlank(prefix)) {
			infos = countryInfoMapper.selectList(new EntityWrapper<CountryInfo>().eq("country_code", prefix));	
		}
		
    	if (infos!=null) {
    		StringBuilder cc = new StringBuilder(",");
			for (CountryInfo info : infos) {
				cc.append(info.getCountryCode());
				quotation.setSn(info.getSn());
			}
			String ccode = cc.substring(1, cc.length());
			quotation.setCountryCode(ccode);
			quotation.setPrefix(ccode);
		}
    	List<UnitPriceRouting> unitPrices = null;
		if (rssid == null || rssid == 0) {
			//没有配置DC，自动选择符合条件的最便宜的路由。
			unitPrices = unitPriceRoutingMapper.selectList(new EntityWrapper<UnitPriceRouting>().where("way=1 and country_code in ({0})", quotation.getCountryCode()));
		}else {
			unitPrices = unitPriceRoutingMapper.selectList(new EntityWrapper<UnitPriceRouting>().where("way=1 and country_code in ({0}) and ssid={1}", quotation.getCountryCode(), rssid));
			quotation.setVid(rssid);
			String vendor = (String)CustomerSSIDDictCacheManager.getInstance().get(""+rssid);
			quotation.setVendor(vendor);
		}
		if (unitPrices ==null || unitPrices.size() ==0) {
			log.info("can't get the appropriate unit price from unit_price_routing table.");
			return false;
		}
		Collections.sort(unitPrices);
		String cost = unitPrices.get(0).getUnit();
		quotation.setCost(cost);
		if (rssid == null || rssid == 0) {
			quotation.setVid(unitPrices.get(0).getSsid());
			String vendor = (String)CustomerSSIDDictCacheManager.getInstance().get(""+unitPrices.get(0).getSsid());
			quotation.setVendor(vendor);
		}
		Integer ratio = request.getInteger("ratio");
		if (ratio == null || ratio == 0) {
			ratio = 100;
		}
		Integer margin = request.getInteger("margin");
		if (margin == null || margin == 0) {
			margin =100;
		}
		quotation.setMargin(margin);
		quotation.setRatio(ratio);
		///double price = (qCost+qCost*margin/100)*ratio/100;
		BigDecimal bCost = new BigDecimal(quotation.getCost());
		BigDecimal bMargin = new BigDecimal(margin);
		BigDecimal bRatio = new BigDecimal(ratio);
		BigDecimal b100 = new BigDecimal(100);
		BigDecimal temp = bCost.multiply(bMargin);
		temp = temp.divide(b100, 5, BigDecimal.ROUND_HALF_UP);
		temp = temp.add(bCost);
		temp = temp.multiply(bRatio);
		temp = temp.divide(b100, 5, BigDecimal.ROUND_HALF_UP);
		
		DecimalFormat   df = new DecimalFormat("######0.#####");  
		String ds = df.format(temp.doubleValue());
		quotation.setPrice(ds);
		if (ratio<100) {
			List<Quotation> dbQuotations = this.selectList(new EntityWrapper<Quotation>().where("cid={0} and country_code = {1}", quotation.getCid(), quotation.getCountryCode()));			
			if (dbQuotations!=null) {				
				for (Quotation dbQuotation : dbQuotations) {
					int dbMargin = dbQuotation.getMargin();
					int dbRatio = dbQuotation.getRatio();
					BigDecimal bdbCost = new BigDecimal(dbQuotation.getCost());
					BigDecimal bdbMargin = new BigDecimal(dbMargin);
					BigDecimal bdbRatio = new BigDecimal(dbRatio);
					BigDecimal dbTemp = bCost.multiply(bdbMargin);
					dbTemp = dbTemp.divide(b100, 5, BigDecimal.ROUND_HALF_UP);
					dbTemp = dbTemp.add(bdbCost);
					dbTemp = dbTemp.multiply(bdbRatio);
					dbTemp = dbTemp.divide(b100, 5, BigDecimal.ROUND_HALF_UP);
					temp = temp.add(dbTemp);
					//price = price+(dbCost+dbCost*dbMargin/100)*dbRatio/100;
				}
				String priceString = df.format(temp.doubleValue());
				quotation.setPrice(priceString);
				
				for (Quotation quotation2 : dbQuotations) {
					quotation2.setPrice(priceString);
					this.updateById(quotation2);
				}
			}
		}
		
		String priceRequest = request.getString("price");		
		if (StringUtils.isNotBlank(priceRequest)) {
			quotation.setPrice(priceRequest);
		}
		this.insert(quotation);
		return true;
	}

	@Override
	public boolean updateQuotation(JSONObject request) {		
		Integer qid = request.getInteger("id");
		Quotation quotation = this.selectById(qid);
		String priceRequest = request.getString("price");		
		if (StringUtils.isNotBlank(priceRequest)) {
			quotation.setPrice(priceRequest);
			this.updateById(quotation);
		}		
		return true;
	}

	@Override
	public boolean delQuotation(JSONObject request) {
		String ids = request.getString("id");
		if (StringUtils.isNoneBlank(ids)) {
			String[] arr = ids.split(",");
			for (int i = 0; i < arr.length; i++) {
				String id = arr[i];
				if (StringUtils.isNotBlank(id)) {
					this.deleteById(Integer.parseInt(id));
				}
			}
		}		
		return true;
	}

	@Override
	public boolean batchInsert(List<QuotationRequest> quotations) {
		
		if (quotations!=null) {
			for (QuotationRequest object : quotations) {
				insertQuotation(JSONObject.parseObject(JSONObject.toJSONString(object)));
			}
		}
		return true;
	}

	@Override
	public String exportRoutingFile(Integer ssid) {
		List<Quotation> quotations = this.selectList(new EntityWrapper<Quotation>().where("cid={0}", ssid));
		if (quotations!=null) {
			Collections.sort(quotations);
		}
		Map<String, String> map = new HashMap<String, String>();
		String customerName = "";
		for (Quotation quotation : quotations) {
			/**more SMPP5_SMS_routingInfo.cfg
			#A2PRoutingRelay:(ReplaceContentByTemplate=tpl_A,PhonePrefix=89,Relay=SMS7_SMS)
			A2PContentKeywordRoutingRelay:(PhonePrefix=89,KeywordId=id1, Relay=SMS7_SMS)
			A2PContentKeywordRoutingRelay:(PhonePrefix=89,KeywordId=id2, Relay=SMS7_SMS)
			A2PSenderRoutingRelay:(PhonePrefix=86,Sender=1234;abc,Relay=SMS11_SMS)
			A2PSenderRoutingRelay:(ReplaceContentByTemplate=tpl_A,PhonePrefix=89,Sender=1234;abc,Relay=SMS7_SMS)
			CCBSSID:5
			**/
			String relay = map.get(quotation.getPrefix());
			String dc = quotation.getVendor();
			customerName = quotation.getCustomer();
			int ratio = quotation.getRatio();
			String relayRatio = dc+":"+ratio;
			if (ratio ==0 || ratio==100) {
				relayRatio = dc;
			}
			if (relay == null) {
				map.put(quotation.getPrefix(), relayRatio);
			}else {
				relay = relay+","+relayRatio;
				map.put(quotation.getPrefix(), relay);
			}
		}
		List<String> routings = new ArrayList<String>();
		String ccbssid = "CCBSSID:"+ssid;
		routings.add(ccbssid);
		for (Map.Entry<String, String> entry: map.entrySet()) {
			String prefix = entry.getKey();
			String value = entry.getValue();
			String[] prefixList = prefix.split(",");
			for (int i = 0; i < prefixList.length; i++) {
				if (StringUtils.isNotBlank(prefixList[i])) {
					String record = "A2PRoutingRelay:(PhonePrefix="
				                    +prefixList[i].trim()+",Relay="+value+")";
					routings.add(record);
				}
			}
		}
		
		File dir = new File(downloadDir + "/" + ssid + "/routing/");
		if (!dir.exists()) {
			dir.mkdir();
		}
		String filename = com.liugh.util.FileUtil.safeFileName(customerName.trim())+"_routingInfo.cfg";
		File file = new File(dir + "/" + filename);
		try {
			FileUtils.writeLines(file, "UTF-8", routings, false);
		} catch (Exception e) {
			log.error("export routing file error", e);
		}		
		return filename;
	}

	@Override
	public List<UnitPriceResponse> findUnitList(JSONObject request) {
		String country = request.getString("country");		
		List<CustomerInfo> customerInfos  = customerInfoMapper.selectList(new EntityWrapper<CustomerInfo>().where("role={0}", "vendor"));
		if(customerInfos == null){
			return null;
		}
		
		List<UnitPriceRouting> routings = new ArrayList<>();		
		for(CustomerInfo cust : customerInfos){
			List<UnitPriceRouting> list = unitPriceRoutingMapper.selectList(new EntityWrapper<UnitPriceRouting>().where("ssid = {0} and sn = {1}", cust.getSsid(), country));
			if(list!=null && !list.isEmpty()){
				routings.addAll(list);
			}
		}
		
		
		List<UnitPriceResponse> responses = new ArrayList<UnitPriceResponse>();
		for (UnitPriceRouting unitPriceRouting : routings) {
			UnitPriceResponse response = new UnitPriceResponse();
			response.setId(unitPriceRouting.getId());
			response.setCountryCode(unitPriceRouting.getCountryCode());
			String vendor = (String)CustomerSSIDDictCacheManager.getInstance().get(""+unitPriceRouting.getSsid());
			response.setCustomerName(vendor);
			response.setSsid(unitPriceRouting.getSsid());
			response.setSn(unitPriceRouting.getSn());
			response.setUnitPrice(unitPriceRouting.getUnit());			
			response.setWay(unitPriceRouting.getWay()==1?Way.OUT:Way.IN);
			responses.add(response);
		}					
		return responses;				
	}

	@Override
	public boolean uploadBillingFile(File file, String fileType) {
		return ThirdPartyLoginHelper.uploadFile2BillingServer(billingFileUrl, file, fileType);
	}

	
	
	
}
