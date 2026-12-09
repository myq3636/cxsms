package com.liugh.service;

import java.util.Map;

import org.springframework.web.multipart.MultipartFile;

import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.service.IService;
import com.liugh.entity.VersionInfo;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author liugh123
 * @since 2019-01-01
 */
public interface IVersionInfoService extends IService<VersionInfo> {
	public Map<String, Object> queryVersion(JSONObject requestJson) throws Exception;
	public Map<String, Object> update(JSONObject requestJson) throws Exception;
	public Map<String, Object> queryVersionList() throws Exception;
	public void upload(MultipartFile[] file, JSONObject requestJson) throws Exception;
	void delete(JSONObject requestJson) throws Exception;
}
