package com.liugh.job;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import lombok.extern.slf4j.Slf4j;

import org.apache.commons.io.FileUtils;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.alibaba.fastjson.JSON;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.util.concurrent.RateLimiter;
import com.liugh.service.ISimulatorConfigService;
import com.liugh.service.entity.SimulatorConfigureDTO;
import com.liugh.service.impl.AsyncService;
import com.liugh.service.impl.RedisService;
import com.liugh.util.HttpUtil;
import com.liugh.util.QuotaManagerUtil;

@Component
@Slf4j
public class SimulatorSendMsgThread implements DisposableBean, Runnable { 

	    private Thread thread; 
	    private volatile boolean someCondition = true; 
	    @Autowired
		private AsyncService asyncService;
	    private boolean isSendStopDiDi = false;
	    private boolean isSendStartDiDi = false;
	    @Value("${simulator.dd.url:${simulator.dd.default-url:}}")
	    private String dingDURL;
	    @Value("${cod.alert.name:CMISG}")
	    private String codAlertName;
	    
	    @Autowired
	    ISimulatorConfigService simulatorConfigService;
	    
	    @Autowired
		private RedisService redisService;

	    SimulatorSendMsgThread(){ 
	         this.thread = new Thread(this); 
	         thread.start();
	    }
	    @Override 
	    public void run(){ 
		     log.info("Simulator start to send msg");		     
		     while(someCondition){ 		
		 		try {
		 			if("start".equalsIgnoreCase(SimulatorConfigureDTO.status) 
			 				&& System.currentTimeMillis()-SimulatorConfigureDTO.lastKeepAliveTime<1000*60*3){		 			
			 			sendMsg();
			 			isSendStopDiDi = false;
			 			if(!isSendStartDiDi){
			 				//TODO simulator need to open
			 			    //doSendDingDing("["+codAlertName+"]模拟器开始发送，请知悉dd");
			 				isSendStartDiDi = true;
			 			}
			 		}else{
			 			Thread.sleep(1000);	
			 			isSendStartDiDi = false;
			 			if(!isSendStopDiDi){
			 				//TODO simulator need to open
			 				//doSendDingDing("["+codAlertName+"]模拟器停止发送，请知悉dd");
			 				simulatorConfigService.stop();
			 				isSendStopDiDi = true;
			 			}
			 		}
				} catch (Exception e) {
					log.error("Simulator thread send msg exception", e);
				}
		 		
		     } 
		     log.info("Simulator end to send msg");
	    } 

	    @Override 
	    public void destroy(){ 
	        someCondition = false; 
	    } 

	    public void sendMsg(){
	    	try {
	    		/*long currentTime = System.currentTimeMillis();
		    	String currentDay = QuotaManagerUtil.getCurrentDayString("GMT+8", "yyyyMMdd");
		    	//String nextDay = QuotaManagerUtil.getNextDayString("GMT+8", "yyyyMMdd", currentDay);
		    	//long endTimemark = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(nextDay, "yyyyMMdd", "GMT+8");
		    	int totalMsg = SimulatorConfigure.dailyMsgCount;
		    	int msgCountRandom = SimulatorConfigure.dailyMsgRandom;
		    	int dailyPeakCount = SimulatorConfigure.dailyPeakCount;
		    	int dailyPeakTime = SimulatorConfigure.dailyPeakTime;
		    	int dailySquaredCount = SimulatorConfigure.dailySquaredCount;*/
		    	/*int sign = Math.random()<0.5? 1:-1;
		    	int total = (int)(totalMsg*(1+sign*Math.random()*msgCountRandom/100));
		    	int t = (int)(r.nextGaussian() * Math.sqrt(10) + 53);*/
	    		long currentTime = System.currentTimeMillis();
	        	String currentDay = QuotaManagerUtil.getCurrentDayString("GMT+8", "yyyyMMdd");
	        	long currentDayTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(currentDay, "yyyyMMdd", "GMT+8");
	        	int index = (int)(currentTime-currentDayTime)/1000/60;
	    		Integer rate = SimulatorConfigureDTO.ratioMap.get(index);
	    		log.info("simluator rate: {}, index:{}", rate, index);
		    	if(rate == null || rate  == 0){
		    		Thread.sleep(1000*10);
		    	}else{
		    		int sleepInterval = rate;
		    		while(rate>0){
		    			asyncService.simulatorSendMessage(SimulatorConfigureDTO.textContent, SimulatorConfigureDTO.sender, rate);
		    			Thread.sleep(60*1000/sleepInterval);
		    			rate--;
		    		}
		    		redisService.incrementForHash("StMsgCount", "OUT:"+SimulatorConfigureDTO.ssid, rate);
		    	}		    			    			    		 		    	 	    
			} catch (Exception e) {
				log.error("Simulator send msg throw exception", e);
			}	 		
	    }
	    
	    
	    public static void main(String[] args) {
	    	Random r = new Random();
	    	int totalMsg = 1000000;
			int msgCountRandom = 0;
			int sign = Math.random()<0.5? 1:-1;
	    	int total = (int)(totalMsg*(1+sign*Math.random()*msgCountRandom/100));
	    	int dailyPeakTime = 15;
	    	int dailySquaredCount =20000;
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
			
			int dailyPeakTime2 = 8;
	    	int dailySquaredCount2 =20000;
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
			//int random = 0;
			List<String> counts = new ArrayList<String>();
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
				counts.add(i+","+value);
			}
			File file = new File("C:\\king\\upload\\simulator_chat.csv");
			try {
				FileUtils.writeLines(file, counts);
			} catch (IOException e) {
				// TODO Auto-generated catch block
				e.printStackTrace();
			}
		}
	    
	    private static String buildReqStr(String content, boolean isAtAll, List<String> mobileList) {
	        //消息内容
	        Map<String, String> contentMap = Maps.newHashMap();
	        contentMap.put("content", content);

	        //通知人
	        Map<String, Object> atMap = Maps.newHashMap();
	        //1.是否通知所有人
	        atMap.put("isAtAll", isAtAll);
	        //2.通知具体人的手机号码列表
	        atMap.put("atMobiles", mobileList);

	        Map<String, Object> reqMap = Maps.newHashMap();
	        reqMap.put("msgtype", "text");
	        reqMap.put("text", contentMap);
	        reqMap.put("at", atMap);

	        return JSON.toJSONString(reqMap);
	    }
	    
	    private void doSendDingDing (String content) {
	    	List<String> mobileList = Lists.newArrayList();
	        //组装请求内容
	        String reqStr = buildReqStr(content, true, mobileList);
	        //推送消息（http请求）
	        String result = HttpUtil.postJson(dingDURL, reqStr);
	        log.info("send dingding message, the response is:{}", result);
		}
	
} 