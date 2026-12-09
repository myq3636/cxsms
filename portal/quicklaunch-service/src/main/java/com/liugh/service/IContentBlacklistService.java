package com.liugh.service;


import java.util.List;

import org.springframework.web.multipart.MultipartFile;

import com.liugh.entity.AdminInfo;
import com.liugh.entity.ContentBlacklist;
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
public interface IContentBlacklistService extends IService<ContentBlacklist> {

	public List<ContentBlacklist> findList(JSONObject request);
	public boolean insertBlacklist(AdminInfo admin, MultipartFile file, String sender, int ssid, String country, String comment) throws Exception;
	public boolean updateBlacklist(JSONObject request);
	public boolean delBlacklist(JSONObject request);
	public boolean batchInsert(List<ContentBlacklist> bls);
	public void refreshBlacklistToFile(int ssid);
	public void refreshBlacklistToFileForUpload(int ssid, String country, List<ContentBlacklist> bls);
}
