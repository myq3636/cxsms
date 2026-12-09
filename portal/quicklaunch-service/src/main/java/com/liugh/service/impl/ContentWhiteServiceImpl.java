package com.liugh.service.impl;

import java.io.File;
import java.io.FileInputStream;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import lombok.extern.slf4j.Slf4j;

import com.jcraft.jsch.ChannelSftp;
import com.liugh.base.BusinessException;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.ContentWhitelist;
import com.liugh.entity.CountryInfo;
import com.liugh.entity.CustomerInfo;
import com.liugh.entity.Quotation;
import com.liugh.entity.UnitPriceRouting;
import com.liugh.mapper.ContentWhitelistMapper;
import com.liugh.mapper.CountryInfoMapper;
import com.liugh.mapper.CustomerInfoMapper;
import com.liugh.mapper.UnitPriceRoutingMapper;
import com.liugh.service.IContentWhitelistService;
import com.liugh.service.IQuotationService;
import com.liugh.service.IWhitelistService;
import com.liugh.service.entity.QuotationRequest;
import com.liugh.service.entity.UnitPriceRequest;
import com.liugh.service.entity.UnitPriceResponse;
import com.liugh.service.entity.Way;
import com.liugh.service.util.CustomerSSIDDictCacheManager;
import com.liugh.service.util.ThirdPartyLoginHelper;
import com.liugh.util.ComUtil;
import com.liugh.util.QuotaManagerUtil;
import com.liugh.util.SFTPInfo;
import com.liugh.util.SFTPUtil;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.service.impl.ServiceImpl;

import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author liugh123
 * @since 2019-04-30
 */
@Service
@Slf4j
public class ContentWhiteServiceImpl extends ServiceImpl<ContentWhitelistMapper, ContentWhitelist> implements IContentWhitelistService {
	
	@Autowired
	private ContentWhitelistMapper whitelistMapper;
	
	@Autowired
	private CustomerInfoMapper customerInfoMapper;
	
	@Value("${sms.file.path}")
	private String filePath;
	
	@Value("${upload.routing.hosts}")
	private String uploadRoutingHosts;
	@Value("${upload.routing.ports}")
	private String uploadRoutingPorts;
	@Value("${upload.routing.passwords}")
	private String uploadRoutingPasswords;
	@Value("${upload.content.source.dir:/usr/local/king/sms/content/upload}")
	private String uploadRoutingSourceDir;
	
	@Value("${upload.content.dst.dir:/usr/local/a2p/conf/contentactiondir/}")
	private String uploadRoutingDstDir;
	
	
	
	public List<ContentWhitelist> findList(JSONObject request) {			
		String content = request.getString("content");
		List<ContentWhitelist> list = null;
		EntityWrapper<ContentWhitelist> wrapper = new EntityWrapper<ContentWhitelist>();
		EntityWrapper<ContentWhitelist> defaultWrapper = new EntityWrapper<ContentWhitelist>();
		if(StringUtils.isNotBlank(content)){			
			wrapper.eq("content", content);
			defaultWrapper.eq("content", content);
		}
		
		String ssid = request.getString("customer");
		if(StringUtils.isNotBlank(ssid)){
			wrapper.eq("ssid", Integer.parseInt(ssid));
		}
		String country = request.getString("country");
		if(StringUtils.isNotBlank(country)){			
			wrapper.eq("country", country);
			defaultWrapper.eq("country", country);
		}
		list = whitelistMapper.selectList(wrapper);
		if(list!=null && !list.isEmpty()){
			return list;
		}
		list = whitelistMapper.selectList(defaultWrapper);
		return list;
	}		

	@Override
	public boolean insertWhitelist(AdminInfo admin, MultipartFile file, String content, int ssid, String country, String comment) throws Exception{
		log.info("admin {} insert content whitelist file {} or msisdn {}", admin.getUsername(), file.getName(), content);
		
		if (StringUtils.isBlank(content) && file.isEmpty()) {
			throw new BusinessException("content和content文件不能同时为空");
		}
		
		if (StringUtils.isNotBlank(content) && !file.isEmpty()) {
			throw new BusinessException("content和content文件不能同时有值");
		}
		
		if(StringUtils.isBlank(country) ) {
			throw new BusinessException("country不能为空");
		}
		String customerName = (String)CustomerSSIDDictCacheManager.getInstance().get(""+ssid);
		String vendor = (String)CustomerSSIDDictCacheManager.getInstance().get(""+ssid);
		
		int isCustomer = -1;
		if(StringUtils.isNotBlank(customerName)){
			isCustomer = 0;
		}else if(StringUtils.isNotBlank(vendor)){
			isCustomer = 1;
		}else if(ssid==-1){
			isCustomer = 0;
		}else if(ssid==-2){
			isCustomer = 1;
		}
		
		if(isCustomer == -1){
			throw new BusinessException("ssid 不正确");
		}
		
		Set<String> numList = new HashSet();
		if (!file.isEmpty()) {
			File folder = new File(filePath);
			if (!folder.exists()){
				folder.mkdirs();
			}
			String packagePath = filePath +"/upload/"+com.liugh.util.FileUtil.safeFileName(file.getOriginalFilename())+".tmp";
			if(!ComUtil.isNull(file) && !ComUtil.isEmpty(file)) {
	            File outFile = new File(packagePath);
	            //拷贝文件到输出文件对象
	            FileUtils.copyInputStreamToFile(file.getInputStream(), outFile);
	            List<String> records = FileUtils.readLines(outFile, "UTF-8");
	            //String consume = checkFile(outFile, records, admin, content);
	            File uploadFile = new File(filePath +"/upload/"+com.liugh.util.FileUtil.safeFileName(file.getOriginalFilename())+"."+System.currentTimeMillis());
	            FileUtils.copyFile(outFile, uploadFile);
	            FileUtils.deleteQuietly(outFile);
	            
	            for(String num : records){
	            	if(StringUtils.isNotBlank(num)){
	            		numList.add(num.trim());
	            	}	            	
	            }	            
	        }			
		}else {
			if (content !=null) {
				String[] msisdns = content.split(";");
				for(int i =0; i<msisdns.length; i++){
					if(StringUtils.isNotBlank(msisdns[i])){						
	            		numList.add(msisdns[i].trim());
	            	}					
	            }	            
			}
		}
		List<ContentWhitelist> wns = new ArrayList<>();
		String currentTime = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(System.currentTimeMillis(), "yyyy-MM-dd HH:mm", "GMT+8");
		for(String num : numList){
			ContentWhitelist whitelist = new ContentWhitelist();	
			whitelist.setCountry(country);			
			whitelist.setSsid(ssid);
			whitelist.setCustomer(isCustomer);			
			whitelist.setContent(num);
			whitelist.setComment(comment);
			whitelist.setCreatetime(currentTime);
			List<ContentWhitelist> nums = whitelistMapper.selectList(new EntityWrapper<ContentWhitelist>()
					.eq("ssid", ssid).eq("content", whitelist.getContent())
					.eq("country", country));   
			if (nums != null && !nums.isEmpty()) {
				continue;
			}
			wns.add(whitelist);			
		}
		/*if(!idList.isEmpty()){
			whitelistMapper.deleteBatchIds(idList);
		}*/
		this.insertOrUpdateBatch(wns,500);
		refreshWhitelistToFile(ssid);		
		return true;
	}

	public void refreshWhitelistToFile(int ssid) {
		List<ContentWhitelist> list = whitelistMapper.selectList(new EntityWrapper<ContentWhitelist>().eq("ssid", ssid));
		try {
			String fileName = ssid+"_content_whitelist.cfg";
			String src = uploadRoutingSourceDir+"/"+fileName;
			File wl = new File(src);
			List<String> numbers = new ArrayList();
			for(ContentWhitelist whitelist: list){
				StringBuilder builder = new StringBuilder();
				builder.append(whitelist.getCountry()).append(":").append(whitelist.getContent());
				numbers.add(builder.toString());
			}
			FileUtils.writeLines(wl, numbers);
			uploadWhitelistFileToGatewayServer(src, fileName);
			String currentTime = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(System.currentTimeMillis(), "yyyy-MM-dd_HH:mm:ss", "GMT+8");			
			String dst = uploadRoutingSourceDir+"/"+fileName+"."+currentTime;
			File destFile = new File(dst);
			FileUtils.moveFile(wl, destFile);
		} catch (Exception e) {
			log.error("upload content whitelist file to gateway server failed", e);
		}
	}
	
	public void refreshWhitelistToFileForUpload(int ssid, String country, List<ContentWhitelist> bls) {
		List<ContentWhitelist> list = whitelistMapper.selectList(new EntityWrapper<ContentWhitelist>().eq("ssid", ssid).ne("country", country));
		try {
			String fileName = ssid+"_content_whitelist.cfg";
			String src = uploadRoutingSourceDir+"/"+fileName;
			File wl = new File(src);
			List<String> numbers = new ArrayList();
			if(list == null){
				list = new ArrayList<>();
			}
			list.addAll(bls);
			for(ContentWhitelist whitelist: list){
				StringBuilder builder = new StringBuilder();
				builder.append(whitelist.getCountry()).append(":").append(whitelist.getContent());
				numbers.add(builder.toString());
			}
			FileUtils.writeLines(wl, numbers);
			uploadWhitelistFileToGatewayServer(src, fileName);
			String currentTime = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(System.currentTimeMillis(), "yyyy-MM-dd_HH:mm:ss", "GMT+8");			
			String dst = uploadRoutingSourceDir+"/"+fileName+"."+currentTime;
			File destFile = new File(dst);
			FileUtils.moveFile(wl, destFile);
		} catch (Exception e) {
			log.error("upload content whitelist file to gateway server failed", e);
		}
	}

	@Override
	public boolean delWhitelist(JSONObject request) {
		int id = request.getInteger("id");
		ContentWhitelist record = whitelistMapper.selectById(id);
		if(record!=null){
			whitelistMapper.deleteById(id); 
			refreshWhitelistToFile(record.getSsid());
		}		
		return true;
	}
	
	private void uploadWhitelistFileToGatewayServer(String src, String fileName)
			throws Exception {
		String dst = uploadRoutingDstDir+"/"+fileName;
		String[] uploadDstHosts = uploadRoutingHosts.split(",");
		String[] uploadDstPorts = uploadRoutingPorts.split(",");
		String[] uploadDstPwds = uploadRoutingPasswords.split(",");
		ChannelSftp sftp = null;
		try {
			SFTPInfo sftpInfo = new SFTPInfo(uploadDstHosts[0], "root", uploadDstPwds[0], 22, 60000, null, null);
	        sftp = SFTPUtil.connect(sftpInfo); 
	        SFTPUtil.upload(src, dst, sftp);
	        String host = null;
	        String port = null;
	        String pwd = null;
	        if (uploadDstHosts.length>1) {
				host = uploadDstHosts[1];
				if (uploadDstPorts.length>1) {
					port = uploadDstPorts[1];
				} else {
					port = uploadDstPorts[0];
				}
				if (uploadDstPwds.length>1) {
					pwd = uploadDstPwds[1];
				} else {
					pwd = uploadDstPwds[0];
				}
				SFTPInfo sftpInfo1 = new SFTPInfo(host, "root", pwd, 22, 60000, null, null);
		        sftp = SFTPUtil.connect(sftpInfo1); 
		        SFTPUtil.upload(src, dst, sftp);
			}
		
		} catch (Exception e) {
			throw e;
		}finally{
			sftp.disconnect();
		}				
	}

	@Override
	public boolean batchInsert(List<ContentWhitelist> bls) {
		this.insertBatch(bls, 1000);
		return true;
	}

	@Override
	public boolean updateWhitelist(JSONObject request) {
		// TODO Auto-generated method stub
		return false;
	}

}
