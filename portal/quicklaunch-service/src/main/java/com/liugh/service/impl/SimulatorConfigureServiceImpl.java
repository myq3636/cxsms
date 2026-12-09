package com.liugh.service.impl;


import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import lombok.extern.slf4j.Slf4j;

import com.google.common.util.concurrent.RateLimiter;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import com.liugh.entity.RoutingInfo;
import com.liugh.entity.SimulatorConfigure;
import com.liugh.mapper.SimulatorConfigureMapper;
import com.liugh.service.ISimulatorConfigService;
import com.liugh.service.entity.SimulatorConfigureDTO;
import com.liugh.service.util.ThirdPartyLoginHelper;
import com.liugh.util.QuotaManagerUtil;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.service.impl.ServiceImpl;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author liugh123
 * @since 2019-01-18
 */
@Service
@Slf4j
public class SimulatorConfigureServiceImpl extends ServiceImpl<SimulatorConfigureMapper, SimulatorConfigure> implements ISimulatorConfigService {

	private Random r = new Random();
	
	private static final String sSperater = ",";
    private static final String sGroup = "\\|";
    private static final String sRandomPrefix = "&";
    private static final String sRandomSpe = "%";
    private static Map<String, String> mReplaceValue = new HashMap<String, String> ();
    private static Random random = new Random();
    @Value("${simulator.recipentCountryRandom:628999999999}")
	private String recipientCountryRandom;
    //sender: List<>(1:前缀开始*后缀，2：前缀结束)
    public static Map<String, List<Long>> mValue = new HashMap<String, List<Long>> ();
    
    @Value("${simulator.reset.rssid:0}")
	private String resetRssid; 
    @Value("${simulator.reset.ossid:0}")
	private String resetOssid;
    
    @Value("${simulator.reset.rssids:0:CU;}")
	private String resetRssids; 
    @Value("${simulator.reset.ossids:0}")
	private String resetOssids;
    
    @Value("${customer.reset.rssids:0}")
	private String customerResetRssids; 
    @Value("${customer.reset.ossids:0}")
	private String customerResetOssids;
    
    @Value("${simulator.reset.smsgw.url:122}")
	private String resetSMSGWUrl; 
    @Value("${simulator.count.smsgw.url:122}")
	private String querySMSGWUrl; 
    @Value("${simulator.gap.url:122}")
   	private String gapURL; 
    
    @Value("${simulator.reset.country.smsgw.url:122}")
	private String resetCountrySMSGWUrl; 
    @Value("${simulator.delete.country.smsgw.url:122}")
	private String deleteCountrySMSGWUrl; 
    @Value("${simulator.count.country.smsgw.url:122}")
	private String queryCountrySMSGWUrl; 
    
    @Autowired
	private RedisService redisService;

	@Override
	public void initSimulatorConfigure() {		
		try {
			List<SimulatorConfigure> simulators = this.baseMapper.selectList(new EntityWrapper<SimulatorConfigure>());
			if(simulators == null || simulators.isEmpty()){
				log.info("simulator not configure in db");
				return;
			}
			SimulatorConfigure simulator = simulators.get(0);
			int totalMsg = simulator.getDailyMsgCount();
			int msgCountRandom = simulator.getDailyMsgRandom();
			int sign = Math.random()<0.5? 1:-1;
	    	int total = (int)(totalMsg*(1+sign*Math.random()*msgCountRandom/100));
	    	int dailyPeakTime = simulator.getDailyPeakTime();
	    	int dailySquaredCount =simulator.getDailySquaredCount();
	    	int dailyPeakCount = simulator.getDailyPeakCount();
	    	log.info("simulator send total msg is {}", total);
	    	int total1 = total*70/100;
			Map<Integer, Integer> ratio = new HashMap();
			for(int i=0; i<total1; i++){
				int t = (int)(r.nextGaussian() * Math.sqrt(dailySquaredCount) + dailyPeakTime*60);
				if(t<0 ||t>1440){
					t = (int)(Math.abs(Math.random()*1440));
				}
				if(t>=0 || t<=1440){
					Integer count = ratio.get(t);
					if(count == null){
						ratio.put(t, 1);
					}else{
						ratio.put(t, count+1);
					}
				}
			}
			
			int dailyPeakTime2 = simulator.getDailyPeakTime2();
	    	int dailySquaredCount2 =simulator.getDailySquaredCount2();
	    	Map<Integer, Integer> ratio2 = new HashMap();
	    	
	    	int total2 = total*30/100;
			for(int i=0; i<total2; i++){
				int t = (int)(r.nextGaussian() * Math.sqrt(dailySquaredCount2) + dailyPeakTime2*60);
				if(t<0 ||t>1440){
					t = (int)(Math.abs(Math.random()*1440));
				}
				if(t>=0 || t<=1440){
					Integer count = ratio2.get(t);
					if(count == null){
						ratio2.put(t, 1);
					}else{
						ratio2.put(t, count+1);
					}
				}
			}
			
			int random = (int)(Math.random()*5);
			
			for(int i=0; i<1440;i++){
				Integer value = ratio.get(i+random);
				Integer value2 = ratio2.get(i+random);
				if(value == null){
					value = 0;
				}
				if(value2 == null){
					value2 = 0;
				}
				//小波峰
				value = value+value2;
				log.info("simulator rate map key:{}, value:{}", i, value);
				SimulatorConfigureDTO.ratioMap.put(i, value);
			}
	    	SimulatorConfigureDTO.dailyMsgCount = simulator.getDailyMsgCount();
	    	SimulatorConfigureDTO.dailyMsgRandom = msgCountRandom;
	    	SimulatorConfigureDTO.dailyPeakTime = dailyPeakTime;
	    	SimulatorConfigureDTO.dailyPeakTime2 = dailyPeakTime2;
	    	SimulatorConfigureDTO.dailyPeakCount = dailyPeakCount;
	    	SimulatorConfigureDTO.dailySquaredCount = dailySquaredCount;
	    	SimulatorConfigureDTO.dailySquaredCount2 = dailySquaredCount2;
	    	SimulatorConfigureDTO.sender = simulator.getSender();
	    	SimulatorConfigureDTO.ssid = simulator.getSsid();
	    	SimulatorConfigureDTO.textContent = simulator.getTextContent();
	    	SimulatorConfigureDTO.status = simulator.getStatus();
	    	SimulatorConfigureDTO.recipientAddress = simulator.getRecipientAddress();
	    	
	    	//init recipient
	    	String recipientRegex = SimulatorConfigureDTO.recipientAddress;
			String prefixRegex[] = recipientRegex.split(";");
			int totalRatio = 0;
			Map<Integer, String> cc = new HashMap<Integer, String>();
			for(int i = 0; i< prefixRegex.length; i++){
				String prefix = prefixRegex[i].split(":")[0];
				Integer prefixRatio = Integer.parseInt(prefixRegex[i].split(":")[1].trim());
				for(int t = totalRatio; t< totalRatio+prefixRatio; t++){
					cc.put(t, prefix);
				}
				totalRatio = totalRatio+prefixRatio;
			}
	    	SimulatorConfigureDTO.CCMap.clear();
	    	SimulatorConfigureDTO.CCMap.putAll(cc);
	    	parseValue(recipientCountryRandom);
	    	log.info("simulator status: {}", SimulatorConfigureDTO.status);
		} catch (Exception e) {
			log.error("init simulator config failed");
		} 
	}

	@Override
	public SimulatorConfigure querySimulatorConfigure() {
		List<SimulatorConfigure> simulators = this.baseMapper.selectList(new EntityWrapper<SimulatorConfigure>());
		if(simulators == null || simulators.isEmpty()){
			log.info("simulator not configure in db");
			return null;
		}
		
		SimulatorConfigure simulator = simulators.get(0);
		return simulator;
	}

	@Override
	public boolean updateSimulatorConfigure(JSONObject requestJson) {
		int ssid = requestJson.getIntValue("ssid");
		List<SimulatorConfigure> simulators = this.baseMapper.selectList(new EntityWrapper<SimulatorConfigure>().where("ssid={0}", ssid));
		SimulatorConfigure sc = null;
		if(simulators != null && !simulators.isEmpty()){
			sc = simulators.get(0);
			sc.setSsid(requestJson.getIntValue("ssid"));
			sc.setCustomerName(requestJson.getString("customerName"));
			sc.setDailyMsgCount(requestJson.getIntValue("dailyMsgCount"));
			sc.setDailyMsgRandom(requestJson.getIntValue("dailyMsgRandom"));
			sc.setDailyPeakCount(requestJson.getIntValue("dailyPeakCount"));
			sc.setDailyPeakTime(requestJson.getIntValue("dailyPeakTime"));
			sc.setDailyPeakTime2(requestJson.getIntValue("dailyPeakTime2"));
			sc.setDailySquaredCount(requestJson.getIntValue("dailySquaredCount"));
			sc.setDailySquaredCount2(requestJson.getIntValue("dailySquaredCount2"));
			sc.setStatus(requestJson.getString("action"));
			sc.setTextContent(requestJson.getString("textContent"));
			sc.setSender(requestJson.getString("sender"));
			sc.setRecipientAddress(requestJson.getString("recipientAddress"));
			this.baseMapper.updateById(sc);
		}else{
			sc = new SimulatorConfigure();
			sc.setSsid(requestJson.getIntValue("ssid"));
			sc.setCustomerName(requestJson.getString("customerName"));
			sc.setDailyMsgCount(requestJson.getIntValue("dailyMsgCount"));
			sc.setDailyMsgRandom(requestJson.getIntValue("dailyMsgRandom"));
			sc.setDailyPeakCount(requestJson.getIntValue("dailyPeakCount"));
			sc.setDailyPeakTime(requestJson.getIntValue("dailyPeakTime"));
			sc.setDailyPeakTime2(requestJson.getIntValue("dailyPeakTime2"));
			sc.setDailySquaredCount(requestJson.getIntValue("dailySquaredCount"));
			sc.setDailySquaredCount2(requestJson.getIntValue("dailySquaredCount2"));
			sc.setStatus(requestJson.getString("action"));
			sc.setTextContent(requestJson.getString("textContent"));
			sc.setSender(requestJson.getString("sender"));
			sc.setRecipientAddress(requestJson.getString("recipientAddress"));
			this.baseMapper.insert(sc);
		}		 
		initSimulatorConfigure();
		return true;
	}

	@Override
	public boolean stop() {
		List<SimulatorConfigure> simulators = this.baseMapper.selectList(new EntityWrapper<SimulatorConfigure>());
		if(simulators == null || simulators.isEmpty()){
			log.info("simulator not configure in db");
			return false;
		}
		SimulatorConfigure simulator = simulators.get(0);
		simulator.setStatus("stop");
		this.baseMapper.updateById(simulator);
		SimulatorConfigureDTO.status = "stop";
		return true;
	}

	@Override
	public boolean start() {
		List<SimulatorConfigure> simulators = this.baseMapper.selectList(new EntityWrapper<SimulatorConfigure>());
		if(simulators == null || simulators.isEmpty()){
			log.info("simulator not configure in db");
			return false;
		}
		SimulatorConfigure simulator = simulators.get(0);
		simulator.setStatus("start");
		this.baseMapper.updateById(simulator);
		SimulatorConfigureDTO.status = "start";
		SimulatorConfigureDTO.lastKeepAliveTime = System.currentTimeMillis();
		return true;
	}

	@Override
	public int queryRate(int ssid) {
		long currentTime = System.currentTimeMillis();
    	String currentDay = QuotaManagerUtil.getCurrentDayString("GMT+8", "yyyyMMdd");
    	long currentDayTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(currentDay, "yyyyMMdd", "GMT+8");
		Integer rate = SimulatorConfigureDTO.ratioMap.get((int)((currentTime-currentDayTime)/1000/60));
		return rate == null? 0:rate;
	}
	
	 public boolean parseValue(String value) {

	        if(value == null || value.equals(""))
	            return false;

	        boolean bResult  = false;

	        String[] group = value.split(this.sGroup);
	        for(int i = 0 ; i < group.length ; i++){
	            String[] temp = group[i].split(this.sSperater);
	            if(temp.length != 2){
	                continue;
	            }
	            String replace = temp[1].trim();
	            String key = temp[0].trim();
	            this.mReplaceValue.put(key,replace);
	            if (replace.contains(sRandomPrefix)) {
	            	//1586666-1586669%4 & 1586651-1586665%4
	            	List<Long> replaceList = mValue.get(key);
	            	if (replaceList == null) {
	            		replaceList = new ArrayList<Long>();
						mValue.put(key, replaceList);
					}
	            	String[] replaces  = replace.split(sRandomPrefix);
	            	for (int j = 0; j < replaces.length; j++) {
	            		//1586666-1586669%4
	    				if (replaces[j].contains(sRandomSpe)) {
	    					String suffer = replaces[j].split(sRandomSpe)[1];
	                    	String prefix = replaces[j].split(sRandomSpe)[0];
	                    	//1586666-1586669
	                    	String start = prefix;
	                    	String end = prefix;
	                    	if (prefix.contains("-")) {
	                    		start = prefix.split("-")[0];
	        					end = prefix.split("-")[1];
							}                    	
	                    	for (int k = 0; k < Integer.parseInt(suffer); k++) {
	                    		start+="0";
	                    		end+="9";
							}
	                    	replaceList.add(Long.parseLong(start));
	                    	replaceList.add(Long.parseLong(end));
	    				}
					}            									
				}
	        }

	        if(!this.mReplaceValue.isEmpty()){
	            bResult = true;
	        }

	        return bResult;

	    }

	    public String replacePrefix(String addr, String prefix, String replace){
	        if("All".equalsIgnoreCase(prefix)){
	        	//and random replace
	        	if(!mValue.isEmpty() && mValue.get(prefix) != null 
	            		&& !mValue.get(prefix).isEmpty()){
	            	String random = doRandomReplaceNumber(prefix);
	            	if (random != null) {
	                    return random;
					}
	            }
	            return null;
	        }        
	        if (addr != null && prefix != null) {
	        	//and random replace
	            if(addr.startsWith(prefix) && !mValue.isEmpty() && mValue.get(prefix) != null 
	            		&& !mValue.get(prefix).isEmpty()){
	            	String random = doRandomReplaceNumber(prefix);
	            	if (random != null) {
	                    return random;
					}
	            }
	        	/*if(prefix.endsWith("*") && prefix.length()>1 && addr.startsWith(prefix.substring(0, prefix.length()-1))){
	                return replace;
	        	}
	        	if(addr.startsWith(prefix)){
	                return replace;
	        	}
	            */
	        }

	        return "";
	    }

		private String doRandomReplaceNumber(String prefix) {
			List<Long> perfixList = mValue.get(prefix);
			String replace = null;
			if (perfixList != null && !perfixList.isEmpty()) {
				long start = 0L;
				long end = 0L;
				if (perfixList.size() == 2) {
					start = perfixList.get(0);
					end = perfixList.get(1);
				}else {
					int listIndex = random.nextInt(perfixList.size());
					if (listIndex%2 != 0) {
						listIndex--;
					}
					start = perfixList.get(listIndex);
					end = perfixList.get(listIndex+1);
				}
				long suffer= 0;
				if (end-start>0) {
					if (end-start>=Integer.MAX_VALUE) {
						long inteval = end-start;
						String inteval1 = String.valueOf(inteval).substring(0, 8);					
						String inteval2 = String.valueOf(inteval).substring(8);
						int suffer1 = random.nextInt(Integer.parseInt(inteval1));
						int suffer2 = random.nextInt(Integer.parseInt(inteval2));
						suffer = Long.parseLong(suffer1+""+suffer2);
					}else {
						suffer=random.nextInt(Integer.parseInt((end-start)+""));
					}
					
				}
				 
				replace = String.valueOf(start+suffer);
			}
			return replace;
		}

		@Override
		public boolean reset() {
			List<SimulatorConfigure> simulators = this.baseMapper.selectList(new EntityWrapper<SimulatorConfigure>());
			if(simulators == null || simulators.isEmpty()){
				log.info("simulator not configure in db for reset operation");
				return false;
			}
			SimulatorConfigure simulator = simulators.get(0);
			if(resetOssid.contains(";") || resetRssid.contains(";")){
				if(resetOssid.contains(";") && resetRssid.contains(";")){
					String[] ossids = resetOssid.split(";");
					String[] rssids = resetRssid.split(";");
					for(int i=0; i<ossids.length; i++){
						for(int j=0; j<ossids.length; j++){
							ThirdPartyLoginHelper.reset(resetSMSGWUrl, Integer.parseInt(ossids[i].trim()), Integer.parseInt(rssids[i].trim()));
						}
					}
				}else if(resetOssid.contains(";")){
					String[] ossids = resetOssid.split(";");
					for(int i=0; i<ossids.length; i++){
						ThirdPartyLoginHelper.reset(resetSMSGWUrl, Integer.parseInt(ossids[i].trim()), Integer.parseInt(resetRssid));
					}
				}else if(resetRssid.contains(";")){
					String[] rssids = resetRssid.split(";");
					for(int i=0; i<rssids.length; i++){
						ThirdPartyLoginHelper.reset(resetSMSGWUrl, Integer.parseInt(resetOssid), Integer.parseInt(rssids[i].trim()));
					}
				}
				return true;
			}else{
				return ThirdPartyLoginHelper.reset(resetSMSGWUrl, Integer.parseInt(resetOssid), Integer.parseInt(resetRssid));
			}						
		}
		
		@Override
		public boolean resetCountry(JSONObject requestJson) {
			List<SimulatorConfigure> simulators = this.baseMapper.selectList(new EntityWrapper<SimulatorConfigure>());
			if(simulators == null || simulators.isEmpty()){
				log.info("simulator not configure in db for reset operation");
				return false;
			}
			String source = requestJson.getString("source");
			String ossids = resetOssids;
			String rssids = resetRssids;
			if("Customer".equalsIgnoreCase(source)){
				ossids = customerResetRssids;
				rssids = customerResetOssids;
			}
			List<Integer> ossidList = new ArrayList<>();
			List<Integer> rssidList = new ArrayList<>();
			if(ossids.contains(";") || rssids.contains(";")){					
				if(ossids.contains(";") && rssids.contains(";")){
					String[] ossidCountry = ossids.split(";");
					String[] rssidCountry = rssids.split(";");					
					for(int i=0; i<ossidCountry.length; i++){						
						ossidList.add(Integer.parseInt(ossidCountry[i]));						
					}
                    for(int i=0; i<rssidCountry.length; i++){						
                    	rssidList.add(Integer.parseInt(rssidCountry[i]));
					}					
				}else if(ossids.contains(";")){
					String[] ossidCountry = ossids.split(";");
					for(int i=0; i<ossidCountry.length; i++){						
						ossidList.add(Integer.parseInt(ossidCountry[i]));						
					}
					rssidList.add(Integer.parseInt(rssids.trim()));					
				}else if(rssids.contains(";")){
					String[] ossidCountry = rssids.split(";");
					for(int i=0; i<ossidCountry.length; i++){						
						rssidList.add(Integer.parseInt(ossidCountry[i]));						
					}
					ossidList.add(Integer.parseInt(ossids.trim()));
				}				
			}else{
				ossidList.add(Integer.parseInt(ossids.trim()));
				rssidList.add(Integer.parseInt(rssids.trim()));
			}	
			return ThirdPartyLoginHelper.resetAll(deleteCountrySMSGWUrl, ossidList, rssidList);
		}

		@Override
		public Map<String, Long> queryMsgCount() {	
			long inMsgCount = 0;
			long outMsgCount = 0;
			if(resetOssid.contains(";")){
					String[] ossids = resetOssid.split(";");
					for(int i=0; i<ossids.length; i++){
						Map<String, Object> map = ThirdPartyLoginHelper.queryMsgCount(querySMSGWUrl, Integer.parseInt(ossids[i].trim()), 0);
						if(map != null && map.get("InMsgCount") != null){
							inMsgCount = inMsgCount+Long.parseLong(""+map.get("InMsgCount"));
						}
					}
			}else{
				Map<String, Object> map = ThirdPartyLoginHelper.queryMsgCount(querySMSGWUrl, Integer.parseInt(resetOssid), 0);
				if(map != null && map.get("InMsgCount") != null){
					inMsgCount = inMsgCount+Long.parseLong(""+map.get("InMsgCount"));
				}
			}
					
			if(resetRssid.contains(";")){
					String[] rssids = resetRssid.split(";");
					for(int i=0; i<rssids.length; i++){
						Map<String, Object> map = ThirdPartyLoginHelper.queryMsgCount(querySMSGWUrl, 0, Integer.parseInt(rssids[i].trim()));
						if(map != null && map.get("OutMsgCount") != null){
							outMsgCount = outMsgCount+Long.parseLong(""+map.get("OutMsgCount"));
						}
					}
			}else{
				Map<String, Object> map = ThirdPartyLoginHelper.queryMsgCount(querySMSGWUrl, 0, Integer.parseInt(resetRssid));
				if(map != null && map.get("OutMsgCount") != null){
					outMsgCount = outMsgCount+Long.parseLong(""+map.get("OutMsgCount"));
				}
			}		
					
			Map<String, Long> map = new HashMap<String, Long>();
			map.put("inCount", inMsgCount);
			map.put("outCount", outMsgCount);
			return map;
		}
		
		@Override
		public Map<String, String> queryOutMsgCount() {	
			StringBuilder inMsgCount = new StringBuilder();
			StringBuilder outMsgCount = new StringBuilder();
			if(resetOssids.contains(";")){
					String[] ossids = resetOssids.split(";");
					for(int i=0; i<ossids.length; i++){
						Map<String, Object> map = ThirdPartyLoginHelper.queryMsgCount(querySMSGWUrl, Integer.parseInt(ossids[i].trim()), 0);
						if(map != null && map.get("InMsgCount") != null){
							inMsgCount.append(ossids[i].trim()).append(":").append(map.get("InMsgCount"));
						}
						inMsgCount.append(";");
					}
			}else{
				Map<String, Object> map = ThirdPartyLoginHelper.queryMsgCount(querySMSGWUrl, Integer.parseInt(resetOssids), 0);
				if(map != null && map.get("InMsgCount") != null){
					inMsgCount.append(resetOssids.trim()).append(":").append(map.get("InMsgCount"));
				}
			}
					
			if(resetRssids.contains(";")){
					String[] rssids = resetRssids.split(";");
					for(int i=0; i<rssids.length; i++){
						Map<String, Object> map = ThirdPartyLoginHelper.queryMsgCount(querySMSGWUrl, 0, Integer.parseInt(rssids[i].trim()));
						if(map != null && map.get("OutMsgCount") != null){
							outMsgCount.append(rssids[i].trim()).append(":").append(map.get("OutMsgCount"));
						}
						outMsgCount.append(";");
					}
			}else{
				Map<String, Object> map = ThirdPartyLoginHelper.queryMsgCount(querySMSGWUrl, 0, Integer.parseInt(resetRssids));
				if(map != null && map.get("OutMsgCount") != null){
					outMsgCount.append(resetRssids).append(":").append(map.get("OutMsgCount"));
				}
			}		
					
			Map<String, String> map = new HashMap<String, String>();
			map.put("inCount", inMsgCount.toString());
			map.put("outCount", outMsgCount.toString());
			return map;
		}
		
		@Override
		public Map<String, List<String>> queryMsgCountryCount() {	
			long inMsgCount = 0;
			long outMsgCount = 0;
			String ossids = resetOssids;
			String rssids = resetRssids;
			List<Integer> ossidList = new ArrayList<>();
			List<Integer> rssidList = new ArrayList<>();
			if(ossids.contains(";") || rssids.contains(";")){					
				if(ossids.contains(";") && rssids.contains(";")){
					String[] ossidCountry = ossids.split(";");
					String[] rssidCountry = rssids.split(";");					
					for(int i=0; i<ossidCountry.length; i++){						
						ossidList.add(Integer.parseInt(ossidCountry[i]));						
					}
                    for(int i=0; i<rssidCountry.length; i++){						
                    	rssidList.add(Integer.parseInt(rssidCountry[i]));
					}					
				}else if(ossids.contains(";")){
					String[] ossidCountry = ossids.split(";");
					for(int i=0; i<ossidCountry.length; i++){						
						ossidList.add(Integer.parseInt(ossidCountry[i]));						
					}
					rssidList.add(Integer.parseInt(rssids.trim()));					
				}else if(rssids.contains(";")){
					String[] ossidCountry = rssids.split(";");
					for(int i=0; i<ossidCountry.length; i++){						
						rssidList.add(Integer.parseInt(ossidCountry[i]));						
					}
					ossidList.add(Integer.parseInt(ossids.trim()));
				}				
			}else{
				ossidList.add(Integer.parseInt(ossids.trim()));
				rssidList.add(Integer.parseInt(rssids.trim()));
			}	
			Map<String, Object> map = ThirdPartyLoginHelper.queryMsgCountryCount(queryCountrySMSGWUrl, ossidList, rssidList);
			/*"data": {
		        "5": {
		            "ES": {
		                "InMsgCount": 2
		            }
		        },
		        "303": {
		            "ES": {
		                "OutDRMsgCount": 1,
		                "OutMsgCount": 1
		            },
		            "MY": {
		                "OutMsgCount": 2
		            }
		        },
		        "304": {
		            "MY": {
		                "OutMsgCount": 2
		            }
		        }
		    }*/
			Map<String, Integer> cc = new HashMap<>();
			Map<String, Integer> occ = new HashMap<>();
			if(map!=null){				
				for(Integer ssid: ossidList){
					Map<String, Object>countryMap = (Map<String, Object>)map.get(""+ssid);
					if(countryMap!=null){
						for(Map.Entry<String, Object> countryEntry: countryMap.entrySet()){
							String country = countryEntry.getKey();
							Map<String, Integer> inCountMap = (Map<String, Integer>)countryEntry.getValue();
							if(inCountMap!=null){
								Integer incount = inCountMap.get("InMsgCount");
								Integer count = cc.get(country);
								if(count == null){
									cc.put(country, incount);
								}else{
									cc.put(country, incount+count);
								}								
							}
						}
					}
				}
				
				//OUT				
				for(Integer ssid: rssidList){
					Map<String, Object>countryMap = (Map<String, Object>)map.get(""+ssid);
					if(countryMap!=null){
						for(Map.Entry<String, Object> countryEntry: countryMap.entrySet()){
							String country = countryEntry.getKey();
							Map<String, Integer> inCountMap = (Map<String, Integer>)countryEntry.getValue();
							if(inCountMap!=null){
								Integer incount = inCountMap.get("OutMsgCount");
								Integer count = occ.get(country);
								if(count == null){
									occ.put(country, incount);
								}else{
									occ.put(country, incount+count);
								}								
							}
						}
					}
				}
			}
			
			Map<String, List<String>> result = new HashMap<String, List<String>>();
			int intotal = 0;
			int outtotal = 0;
			for(Map.Entry<String, Integer> entry : cc.entrySet()){
				List<String> incc = result.get("inCount");
				if( incc == null){
					incc = new ArrayList<>();
					result.put("inCount", incc);
				}
				
				if(entry.getValue() != null){
					incc.add(entry.getKey()+":"+entry.getValue());
					intotal= intotal+entry.getValue();
				}
							
			}
			List<String> incc = result.get("inCount");
			if( incc == null){
				incc = new ArrayList<>();
				result.put("inCount", incc);
			}
			incc.add("total:"+intotal);	
			for(Map.Entry<String, Integer> entry : occ.entrySet()){
				List<String> outcc = result.get("outCount");
				if( outcc == null){
					outcc = new ArrayList<>();
					result.put("outCount", outcc);
				}				
				if(entry.getValue()!=null){
					outcc.add(entry.getKey()+":"+entry.getValue());
					outtotal= outtotal+entry.getValue();
				}				
			}
			List<String> outcc = result.get("outCount");
			if( outcc == null){
				outcc = new ArrayList<>();
				result.put("outCount", outcc);
			}
			outcc.add("total:"+outtotal);
			return result;
		}

		@Override
		public int queryGap(int ssid) {
			int gap = ThirdPartyLoginHelper.queryGap(gapURL);
			return gap;
		}

		@Override
		public boolean setGap(int gap) {
			return ThirdPartyLoginHelper.setGap(gapURL, gap);
		}

		@Override
		public Map<String, String> queryPortalMsgCount() {
			StringBuilder inMsgCount = new StringBuilder();
			StringBuilder outMsgCount = new StringBuilder();
			if(resetOssids.contains(";")){
					String[] ossids = resetOssids.split(";");
					for(int i=0; i<ossids.length; i++){
						Object c = redisService.getHashNum("StMsgCount", "IN:"+ossids[i]);
						if(c != null){
							inMsgCount.append(ossids[i].trim()).append(":").append(c);
						}
						inMsgCount.append(";");
					}
			}else{
				Object c = redisService.getHashNum("StMsgCount", "IN:"+resetOssids);
				if(c != null){
					inMsgCount.append(resetOssids).append(":").append(c);
				}
				inMsgCount.append(";");
			}
					
			if(resetRssids.contains(";")){
					String[] rssids = resetRssids.split(";");
					for(int i=0; i<rssids.length; i++){
						Object c = redisService.getHashNum("StMsgCount", "OUT:"+rssids[i]);
						if(c != null){
							outMsgCount.append(rssids[i].trim()).append(":").append(c);
						}
						outMsgCount.append(";");
					}
			}else{
				Object c = redisService.getHashNum("StMsgCount", "OUT:"+resetRssids);
				if(c != null){
					outMsgCount.append(resetRssids).append(":").append(c);
				}
			}		
					
			Map<String, String> map = new HashMap<String, String>();
			map.put("inCount", inMsgCount.toString());
			map.put("outCount", outMsgCount.toString());
			return map;
		}				
	
}
