package com.liugh.service;

import java.util.List;

import org.springframework.web.multipart.MultipartFile;

import com.liugh.base.Result;
import com.liugh.base.RouteRecordResponse;
import com.liugh.base.RoutingInfoResponse;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.OPRoutingInfo;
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
public interface IOPRoutingInfoService extends IService<OPRoutingInfo> {

	public RoutingInfoResponse queryRoutingInfos(int ossid, String countrySN);
	public RoutingInfoResponse queryNumberRoutingInfos(int ossid, String countrySN);
	public RoutingInfoResponse queryRoutingInfosWithCountryCode(String customer, String country, String countryCode);
	public Result editRouting(AdminInfo admin,JSONObject request);
	public Result addRouting(AdminInfo admin,JSONObject request);
	public Result activeRouting(AdminInfo admin,JSONObject request);
	public Result activeNumRouting(AdminInfo admin, JSONObject request);
	public Result deleteRouting(AdminInfo admin,JSONObject request);
	public Result deleteNumRouting(AdminInfo admin, String number, int ossid);
	List<RouteRecordResponse> findRoutingRecords(Integer ssid);
	public Result insertNumRouting(AdminInfo admin, MultipartFile file, String msisdn, int customer, int dc );
	public Result editNumRouting(AdminInfo admin, JSONObject request);
}
