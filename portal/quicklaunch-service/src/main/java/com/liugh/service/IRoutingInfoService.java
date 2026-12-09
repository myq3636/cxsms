package com.liugh.service;

import java.util.List;

import com.liugh.base.Result;
import com.liugh.base.RouteRecordResponse;
import com.liugh.base.RoutingInfoResponse;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.RoutingInfo;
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
public interface IRoutingInfoService extends IService<RoutingInfo> {

	public RoutingInfoResponse queryRoutingInfos(int ossid, String countrySN);
	public RoutingInfoResponse queryRoutingInfosWithCountryCode(String customer, String country, String countryCode);
	public Result editRouting(AdminInfo admin,JSONObject request);
	public Result deleteRouting(AdminInfo admin,JSONObject request);
	List<RouteRecordResponse> findRoutingRecords(Integer ssid);
}
