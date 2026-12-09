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
import com.liugh.entity.CountryInfo;
import com.liugh.entity.CustomerInfo;
import com.liugh.entity.Quotation;
import com.liugh.entity.SenderBlacklist;
import com.liugh.entity.UnitPriceRouting;
import com.liugh.mapper.CountryInfoMapper;
import com.liugh.mapper.CustomerInfoMapper;
import com.liugh.mapper.QuotationMapper;
import com.liugh.mapper.SenderBlacklistMapper;
import com.liugh.mapper.UnitPriceRoutingMapper;
import com.liugh.service.IQuotationService;
import com.liugh.service.ISenderBlacklistService;
import com.liugh.service.ISenderWhitelistService;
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
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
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
public class SenderBlacklistServiceImpl extends ServiceImpl<SenderBlacklistMapper, SenderBlacklist> implements ISenderBlacklistService {
	
	@Autowired
	private SenderBlacklistMapper blacklistMapper;
	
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
	@Value("${upload.sender.source.dir:/usr/local/king/sms/sender/upload}")
	private String uploadRoutingSourceDir;
	
	@Value("${upload.sender.dst.dir:/usr/local/a2p/conf/senderactiondir/}")
	private String uploadRoutingDstDir;
	
	
	
	public List<SenderBlacklist> findList(JSONObject request) {			
		String sender = request.getString("sender");
		List<SenderBlacklist> list = null;
		EntityWrapper<SenderBlacklist> wrapper = new EntityWrapper<SenderBlacklist>();
		EntityWrapper<SenderBlacklist> defalutWrapper = new EntityWrapper<SenderBlacklist>();
		if(StringUtils.isNotBlank(sender)){			
			wrapper.eq("sender", sender);
			defalutWrapper.eq("sender", sender);
		}
		
		String ssid = request.getString("customer");
		if(StringUtils.isNotBlank(ssid)){
			wrapper.eq("ssid", Integer.parseInt(ssid));
		}
		String country = request.getString("country");
		if(StringUtils.isNotBlank(country)){			
			wrapper.eq("country", country);
			defalutWrapper.eq("country", country);
		}
		list = blacklistMapper.selectList(wrapper);
		if(list!=null && !list.isEmpty()){
			return list;
		}
		defalutWrapper.eq("ssid", -1);
		list = blacklistMapper.selectList(defalutWrapper);
		return list;
	}		

	@Override
	public boolean insertBlacklist(AdminInfo admin, MultipartFile file, String sender, int ssid, String country, String comment) throws Exception{
		log.info("admin {} insert sender blacklist file {} or msisdn {}", admin.getUsername(), file.getName(), sender);
		
		if (StringUtils.isBlank(sender) && file.isEmpty()) {
			throw new BusinessException("sender和sender文件不能同时为空");
		}
		
		if (StringUtils.isNotBlank(sender) && !file.isEmpty()) {
			throw new BusinessException("sender和sender文件不能同时有值");
		}
		
		if (StringUtils.isNotBlank(sender) && sender.contains(",")) {
			throw new BusinessException("号码必须以;分割");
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
			if (sender !=null) {
				String[] msisdns = sender.split(";");
				for(int i =0; i<msisdns.length; i++){
					if(StringUtils.isNotBlank(msisdns[i])){						
	            		numList.add(msisdns[i].trim());
	            	}					
	            }	            
			}
		}
		List<SenderBlacklist> wns = new ArrayList<>();
		String currentTime = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(System.currentTimeMillis(), "yyyy-MM-dd HH:mm", "GMT+8");
		for(String num : numList){
			SenderBlacklist whitelist = new SenderBlacklist();	
			whitelist.setCountry(country);			
			whitelist.setSsid(ssid);
			whitelist.setCustomer(isCustomer);			
			whitelist.setSender(num);
			whitelist.setComment(comment);
			whitelist.setCreatetime(currentTime);
			List<SenderBlacklist> nums = blacklistMapper.selectList(new EntityWrapper<SenderBlacklist>()
					.eq("ssid", ssid).eq("sender", whitelist.getSender())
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
		refreshBlacklistToFile(ssid);		
		return true;
	}

	public void refreshBlacklistToFile(int ssid) {
		List<SenderBlacklist> list = blacklistMapper.selectList(new EntityWrapper<SenderBlacklist>().eq("ssid", ssid));
		try {
			String fileName = ssid+"_sender_blacklist.cfg";
			String src = uploadRoutingSourceDir+"/"+fileName;
			File wl = new File(src);
			List<String> numbers = new ArrayList();
			for(SenderBlacklist whitelist: list){
				StringBuilder builder = new StringBuilder();
				builder.append(whitelist.getCountry()).append(":").append(whitelist.getSender());
				numbers.add(builder.toString());
			}
			FileUtils.writeLines(wl, numbers);
			uploadWhitelistFileToGatewayServer(src, fileName);
			String currentTime = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(System.currentTimeMillis(), "yyyy-MM-dd_HH:mm:ss", "GMT+8");			
			String dst = uploadRoutingSourceDir+"/"+fileName+"."+currentTime;
			File destFile = new File(dst);
			FileUtils.moveFile(wl, destFile);
		} catch (Exception e) {
			log.error("upload sender whitelist file to gateway server failed", e);
		}
	}
	
	public void refreshBlacklistToFileForUpload(int ssid, String country, List<SenderBlacklist> bls) {
		List<SenderBlacklist> list = blacklistMapper.selectList(new EntityWrapper<SenderBlacklist>().eq("ssid", ssid).ne("country", country));
		try {
			String fileName = ssid+"_sender_blacklist.cfg";
			String src = uploadRoutingSourceDir+"/"+fileName;
			File wl = new File(src);
			List<String> numbers = new ArrayList();
			if(list == null){
				list = new ArrayList<>();
			}
			list.addAll(bls);
			for(SenderBlacklist whitelist: list){
				StringBuilder builder = new StringBuilder();
				builder.append(whitelist.getCountry()).append(":").append(whitelist.getSender());
				numbers.add(builder.toString());
			}
			FileUtils.writeLines(wl, numbers);
			uploadWhitelistFileToGatewayServer(src, fileName);
			String currentTime = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(System.currentTimeMillis(), "yyyy-MM-dd_HH:mm:ss", "GMT+8");			
			String dst = uploadRoutingSourceDir+"/"+fileName+"."+currentTime;
			File destFile = new File(dst);
			FileUtils.moveFile(wl, destFile);
		} catch (Exception e) {
			log.error("upload sender whitelist file to gateway server failed", e);
		}
	}

	@Override
	public boolean delBlacklist(JSONObject request) {
		int id = request.getInteger("id");
		SenderBlacklist record = blacklistMapper.selectById(id);
		if(record!=null){
			blacklistMapper.deleteById(id); 
			refreshBlacklistToFile(record.getSsid());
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
	public boolean batchInsert(List<SenderBlacklist> bls) {
		this.insertBatch(bls, 1000);
		return true;
	}

	@Override
	public boolean updateBlacklist(JSONObject request) {
		// TODO Auto-generated method stub
		return false;
	}

}
