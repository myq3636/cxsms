package com.liugh.service;

import com.liugh.base.BusinessException;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.UserInfo;

import java.util.Map;

import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.plugins.Page;
import com.baomidou.mybatisplus.service.IService;

/**
 * <p>
 * 用户表 服务类
 * </p>
 *
 * @author liugh123
 * @since 2018-12-26
 */
public interface IUserService extends IService<UserInfo> {

	Page<UserInfo> selectPageByConditionUser(Page<UserInfo> page, String groupIds, int isRegitser, String startTime,
			String endTime,int order);
	boolean groupUser(String userIds, String groupName, String groupIds, int isRegitser, String startTime,
			String endTime,int order)throws Exception;
	public String excel(AdminInfo admin, int statusCode, String startTime, String endTime, int order)
			throws Exception;
	Map<String, Object> checkAccountAndPasswd(JSONObject requestJson) throws Exception;

	Map<String, Object> register(JSONObject requestJson) throws Exception;
	boolean updatePwd(long userId, String pwd) throws Exception;

	void forgetPassword(JSONObject requestJson) throws Exception;
	void resetPassword(JSONObject requestJson) throws Exception;
}
