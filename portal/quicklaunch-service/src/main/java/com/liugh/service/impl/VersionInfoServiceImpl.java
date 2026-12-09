package com.liugh.service.impl;

import com.liugh.base.BusinessException;
import com.liugh.base.PublicResultConstant;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.UserInfo;
import com.liugh.entity.VersionInfo;
import com.liugh.mapper.VersionInfoMapper;
import com.liugh.service.IVersionInfoService;
import com.liugh.service.entity.VersionResponse;
import com.liugh.util.ComUtil;
import com.liugh.util.FileUtil;
import com.liugh.util.JWTUtil;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.service.impl.ServiceImpl;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author liugh123
 * @since 2019-01-01
 */
@Service
public class VersionInfoServiceImpl extends ServiceImpl<VersionInfoMapper, VersionInfo> implements IVersionInfoService {
	@Value("${project.version.path}")
	private String versionPath;
	@Value("${project.url}")
	private String projectURL;
	@Override
	public Map<String, Object> queryVersion(JSONObject requestJson) throws Exception{
		String clientVersion = requestJson.getString("clientVersion");
		VersionInfo info = null;
		if (ComUtil.isEmpty(clientVersion)) {
			throw new BusinessException(PublicResultConstant.PARAM_ERROR);
		}else {
			info = this.selectOne(new EntityWrapper<VersionInfo>().where("version_desc = {0}", clientVersion));
		}
        
        if (null == info) {
        	Map<String, Object> result = null;
	        return result;
        }else{
        	VersionResponse res = new VersionResponse();
			res.setId(info.getId());
			res.setVersion(info.getVersion());
			res.setVersionDesc(info.getVersionDesc());
			//res.setUploader(info.getUploader());
			//res.setUploaderTime(info.getUploaderTime());
			res.setDescription(info.getDescription());
			// construct url
			String packPath = info.getPackageUrl();
			String fileName = packPath.substring(packPath.lastIndexOf("/")+1);
			String url = projectURL + "versions/" + fileName;
			res.setPackageUrl(url);
			Map<String, Object> result = new HashMap<>();
			result.put("versionInfo", res);
	        return result;
        }
	}
	
	@Override
	public Map<String, Object> queryVersionList() throws Exception{
		List<VersionInfo> infoList = new ArrayList<VersionInfo>();
		infoList = this.selectList(new EntityWrapper<VersionInfo>());
        
        if (null == infoList || infoList.isEmpty()) {
        	Map<String, Object> result = null;
	        return result;
        }else{
        	List<VersionResponse> resList = new ArrayList<VersionResponse>();
        	String url = null;
        	for (VersionInfo info : infoList){
        		VersionResponse res = new VersionResponse();
        		res.setId(info.getId());
    			res.setVersion(info.getVersion());
    			res.setVersionDesc(info.getVersionDesc());
    			res.setUploader(info.getUploader());
    			res.setUploaderTime(info.getUploaderTime());
    			res.setDescription(info.getDescription());
    			// construct url
    			String packPath = info.getPackageUrl();
    			String fileName = packPath.substring(packPath.lastIndexOf("/")+1);
    			url = projectURL + "versions/" + fileName;
    			res.setPackageUrl(url);
    			resList.add(res);
        	}
			Map<String, Object> result = new HashMap<>();
			result.put("versionInfo", resList);
	        return result;
        }
	}
	
	@Override
	public Map<String, Object> update(JSONObject requestJson) throws Exception{
		String clientVersion = requestJson.getString("clientVersion");
//		float versionFloat = Float.parseFloat(clientVersion);
//		int versionInt = (int)versionFloat*10;
		List<VersionInfo> infoList = null;
		if (ComUtil.isEmpty(clientVersion)) {
			throw new BusinessException(PublicResultConstant.PARAM_ERROR);
		}else {
			VersionInfo clientVersionInfo = this.selectOne(new EntityWrapper<VersionInfo>().where("version_desc = {0}", clientVersion));
			if (null == clientVersionInfo){
				throw new BusinessException(PublicResultConstant.PARAM_ERROR);
			}
			int clientVersionInt = clientVersionInfo.getVersion();
			infoList = this.selectList(new EntityWrapper<VersionInfo>().where("version > {0}", clientVersionInt));
		}
        
        if (null == infoList) {
        	Map<String, Object> result = null;
	        return result;
        }else{
        	VersionResponse res = null;
        	String url = null;
        	for (VersionInfo info: infoList){
        		if (res == null){
        			res = new VersionResponse();
        			res.setId(info.getId());
        			res.setVersion(info.getVersion());
        			res.setVersionDesc(info.getVersionDesc());
        			//res.setUploader(info.getUploader());
        			//res.setUploaderTime(info.getUploaderTime());
        			res.setDescription(info.getDescription());
        			// construct url
        			String packPath = info.getPackageUrl();
        			String fileName = packPath.substring(packPath.lastIndexOf("/")+1);
        			url = projectURL + "versions/" + fileName;
        			res.setPackageUrl(url);
        		}else if (info.getVersion() > res.getVersion()){
        			res = new VersionResponse();
        			res.setId(info.getId());
        			res.setVersion(info.getVersion());
        			res.setVersionDesc(info.getVersionDesc());
        			//res.setUploader(info.getUploader());
        			//res.setUploaderTime(info.getUploaderTime());
        			res.setDescription(info.getDescription());
        			// construct url
        			String packPath = info.getPackageUrl();
        			String fileName = packPath.substring(packPath.lastIndexOf("/")+1);
        			url = projectURL + "versions/" + fileName;
        			res.setPackageUrl(url);
        		}
        	}
        	
			Map<String, Object> result = new HashMap<>();
			result.put("versionInfo", res);
	        return result;
        }
	}
	
	@Override
	public void upload(MultipartFile[] file, JSONObject requestJson) throws Exception{
		// request para: {\"version\":\"1.0\", \"description\":\"xxxxx\", \"uploader\":\"adminName\"}
		String versionDesc = requestJson.getString("version");
		float versionFloat = Float.parseFloat(versionDesc);
		int versionInt = (int)(versionFloat * 10);
		// 组装package path
		File folder = new File(versionPath);
		if (!folder.exists()){
			folder.mkdirs();
		}
		String packagePath = versionPath + com.liugh.util.FileUtil.safeFileName(file[0].getOriginalFilename());
		String description = requestJson.getString("description");
		String uploader = requestJson.getString("uploader");
		long currentTimes = System.currentTimeMillis();
		String uploadDate = getFormatTimeFromMsWithTimeZone(currentTimes, "yyyy-MM-dd HH:mm:ss", "GMT+8:00");
		
		// 上传文件
		if(!ComUtil.isNull(file) && !ComUtil.isEmpty(file) && file.length != 0) {
            int fileType =  FileUtil.getFileType(com.liugh.util.FileUtil.safeFileName(file[0].getOriginalFilename()));
            FileUtil.saveFile(file[0].getInputStream(), fileType, com.liugh.util.FileUtil.safeFileName(file[0].getOriginalFilename()), null);
        }
		
		VersionInfo versionInfo = new VersionInfo();
		versionInfo.setVersion(versionInt);
		versionInfo.setVersionDesc(versionDesc);
		versionInfo.setPackageUrl(packagePath);
		versionInfo.setDescription(description);
		versionInfo.setUploader(uploader);
		versionInfo.setUploaderTime(uploadDate);
		// 添加记录
		this.insert(versionInfo);
	}
	
	@Override
	public void delete(JSONObject requestJson) throws Exception{
		String id = requestJson.getString("id");
		this.delete(new EntityWrapper<VersionInfo>().where("id = {0}", id));
	}
	
	private String getFormatTimeFromMsWithTimeZone(long timems,
            String timeFormat, String timeZone) {
        Date d = new Date(timems);
        SimpleDateFormat sdf = new SimpleDateFormat(timeFormat);
        sdf.setTimeZone(TimeZone.getTimeZone(timeZone));
        return sdf.format(d);
    }
}
