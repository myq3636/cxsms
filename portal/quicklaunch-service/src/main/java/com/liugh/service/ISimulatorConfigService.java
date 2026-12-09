package com.liugh.service;


import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.RequestBody;

import com.liugh.entity.SimulatorConfigure;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.service.IService;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author liugh123
 * @since 2020-04-10
 */
public interface ISimulatorConfigService extends IService<SimulatorConfigure> {

	public void initSimulatorConfigure();
	public SimulatorConfigure querySimulatorConfigure();
	public boolean updateSimulatorConfigure(@RequestBody JSONObject requestJson);
	public boolean stop();
	public boolean start();
	public boolean reset();
	public boolean resetCountry(JSONObject requestJson);
	public Map<String, Long> queryMsgCount();
	public Map<String, String> queryOutMsgCount();
	public Map<String, String> queryPortalMsgCount();
	public Map<String, List<String>> queryMsgCountryCount();
	public int queryRate(int ssid);
	public int queryGap(int ssid);
	public boolean setGap(int gap);
	public String replacePrefix(String addr, String prefix, String replace);
	
}
