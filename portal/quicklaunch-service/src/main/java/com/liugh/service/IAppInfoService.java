package com.liugh.service;

import com.liugh.entity.AppInfo;
import com.liugh.entity.UserInfo;

import java.util.Map;

import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.service.IService;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author liugh123
 * @since 2018-12-31
 */
public interface IAppInfoService extends IService<AppInfo> {
	void addUserAppClickNumber(JSONObject requestJson, UserInfo userInfo) throws Exception;
	public Map<String, Object> getAppClickNumberInfo();
}
