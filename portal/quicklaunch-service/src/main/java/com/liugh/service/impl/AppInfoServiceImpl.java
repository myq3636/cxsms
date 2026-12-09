package com.liugh.service.impl;

import com.liugh.entity.AppInfo;
import com.liugh.entity.UserInfo;
import com.liugh.mapper.AppInfoMapper;
import com.liugh.mapper.UserInfoMapper;
import com.liugh.service.IAppInfoService;
import com.liugh.service.entity.CdrStatusResponse;
import com.liugh.util.ComUtil;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.service.impl.ServiceImpl;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author liugh123
 * @since 2018-12-31
 */
@Service
public class AppInfoServiceImpl extends ServiceImpl<AppInfoMapper, AppInfo> implements IAppInfoService {
	@Autowired
	private AppInfoMapper appMapper;
	
	@Autowired
	private UserInfoMapper mapper;
	
	public void addUserAppClickNumber(JSONObject requestJson, UserInfo userInfo) throws Exception{
		String appName = requestJson.getString("appName");
		AppInfo app = this.selectOne(new EntityWrapper<AppInfo>().where("app_name={0}", appName).and("user_id={0}", userInfo.getId()));
		long totalNumber = 0;
		boolean isZoom = false;
		if(BusinessConstants.ZOOM_APP.equalsIgnoreCase(appName)) {
			isZoom = true;
		}
		if (null == app){
			app = new AppInfo();
			String appDesc = "";
			if (isZoom){
				appDesc = userInfo.getUsername().substring(0, 3) + BusinessConstants.DEFAULT_ZOOM_PASSWORD_SUFFIX;
			}
			app.setAppName(appName);
			app.setAppDesc(appDesc);
			app.setUserId(userInfo.getId());
			totalNumber =1L;
			app.setTotalClickNumber(totalNumber);
		}else{
			totalNumber =app.getTotalClickNumber()+1L;
			app.setTotalClickNumber(totalNumber);
		}
		this.insertOrUpdate(app);
		//update zoomClickNumber to userinfo
		if(isZoom) {
			userInfo.setZoomCount(totalNumber);
			mapper.insert(userInfo);
		}
	}
	public Map<String, Object> getAppClickNumberInfo(){
		List<AppInfo> list = appMapper.selectAppClickNumber();
		List<CdrStatusResponse> res = new ArrayList<CdrStatusResponse>();
		Map<String, Object> result = new HashMap<>();
		if (null != list && !list.isEmpty()){
			CdrStatusResponse temp = null;
			for (AppInfo app : list){
				temp = new CdrStatusResponse();
				//temp.setErrorCode(app.getAppName());
				//temp.setAppNumber(app.getAppTotalCount());
				res.add(temp);
			}
		}
		result.put("appClickInfo", res);
		return result;
	} 
}
