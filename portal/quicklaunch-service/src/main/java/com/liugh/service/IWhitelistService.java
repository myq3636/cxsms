package com.liugh.service;


import java.io.File;
import java.util.List;

import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

import com.liugh.entity.AdminInfo;
import com.liugh.entity.WhitelistNum;
import com.liugh.service.entity.QuotationRequest;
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
public interface IWhitelistService extends IService<WhitelistNum> {

	List<WhitelistNum> findList(JSONObject request);
	boolean insertWhitelist(AdminInfo admin, MultipartFile file, String msisdn, String customer) throws Exception;
	boolean updateWhitelist(JSONObject request);
	boolean delWhitelist(JSONObject request);
	boolean batchInsert(List<QuotationRequest> quotations);
	boolean uploadWhitelistFile(File file, String fileType);
	String exportWhitelistFile(Integer ssid);
}
