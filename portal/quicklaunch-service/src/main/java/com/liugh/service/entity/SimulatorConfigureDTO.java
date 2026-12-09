package com.liugh.service.entity;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import com.google.common.util.concurrent.RateLimiter;

import lombok.Data;

@Data
public class SimulatorConfigureDTO {

	public static int ssid = 0;
	public static String status = "stop"; //start or stop
	public static int rate=0;	
	public static String customerName;	
	public static String textContent;	
	public static String sender;	
	public static int dailyMsgCount;
	public static int dailyMsgRandom;
	public static int dailyPeakCount;
	public static int dailySquaredCount;
	public static int dailySquaredCount2;
	public static int dailyPeakTime; //hour
	public static int dailyPeakTime2; //hour
	public static long lastKeepAliveTime; //hour
	public static String recipientAddress; //hour
	
	public static Map<Integer, Integer> ratioMap = Collections.synchronizedMap(new HashMap<Integer, Integer>()); //half hour ratio map
	public static Map<Integer, String> CCMap = Collections.synchronizedMap(new HashMap<Integer, String>()); //country prefix ratio map
	
}
