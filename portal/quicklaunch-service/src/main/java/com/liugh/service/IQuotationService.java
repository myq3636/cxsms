package com.liugh.service;


import java.io.File;
import java.util.List;

import com.liugh.base.RouteRecordResponse;
import com.liugh.entity.Quotation;
import com.liugh.service.entity.QuotationRequest;
import com.liugh.service.entity.UnitPriceResponse;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.service.IService;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author liugh123
 * @since 2019-04-30
 */
public interface IQuotationService extends IService<Quotation> {

	List<Quotation> findList(JSONObject request);
	List<UnitPriceResponse> findUnitList(JSONObject request);
	boolean insertQuotation(JSONObject request);
	boolean updateQuotation(JSONObject request);
	boolean delQuotation(JSONObject request);
	boolean batchInsert(List<QuotationRequest> quotations);
	boolean uploadBillingFile(File file, String fileType);
	String exportRoutingFile(Integer ssid);
	
}
