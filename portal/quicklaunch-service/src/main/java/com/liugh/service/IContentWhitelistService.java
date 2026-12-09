package com.liugh.service;


import java.util.List;

import org.springframework.web.multipart.MultipartFile;

import com.liugh.entity.AdminInfo;
import com.liugh.entity.ContentWhitelist;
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
public interface IContentWhitelistService extends IService<ContentWhitelist> {

	public List<ContentWhitelist> findList(JSONObject request);
	public boolean insertWhitelist(AdminInfo admin, MultipartFile file, String sender, int ssid, String country, String comment) throws Exception;
	public boolean updateWhitelist(JSONObject request);
	public boolean delWhitelist(JSONObject request);
	public boolean batchInsert(List<ContentWhitelist> bls);
	public void refreshWhitelistToFile(int ssid);
	public void refreshWhitelistToFileForUpload(int ssid, String country, List<ContentWhitelist> bls);
}
