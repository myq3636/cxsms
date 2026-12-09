package com.liugh.service;

import java.util.List;

import com.liugh.entity.AdminInfo;
import com.liugh.entity.UnitPriceRouting;
import com.liugh.service.entity.UnitPriceRequest;
import com.liugh.service.entity.UnitPriceResponse;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.service.IService;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author liugh123
 * @since 2019-06-03
 */
public interface IUnitPriceRoutingService extends IService<UnitPriceRouting> {
	public void doLoadPriceOfCountry();
	public List<UnitPriceResponse> queryUnitPriceLists(AdminInfo admin) throws Exception ;
	public boolean updateUnitPrice(AdminInfo admin,JSONObject request) throws Exception ;
	public void delete(JSONObject requestJson) throws Exception;
	public List<UnitPriceResponse> queryUnitPrices(AdminInfo admin, int ssid) throws Exception;
}
