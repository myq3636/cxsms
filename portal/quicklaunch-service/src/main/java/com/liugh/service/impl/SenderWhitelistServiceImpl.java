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

import com.liugh.entity.ssir.SsirOpaAuthRecord;
import com.liugh.entity.ssir.SsirPaList;
import com.liugh.entity.ssir.SsirPaListRecord;
import com.liugh.entity.ssir.SsirSenderIdRecord;
import com.liugh.entity.ssir.SsirSenderRegistry;
import com.liugh.entity.ssir.SsirSyncLog;
import com.liugh.entity.ssir.SsirSyncResult;

import lombok.extern.slf4j.Slf4j;

import com.jcraft.jsch.ChannelSftp;
import com.liugh.base.BusinessException;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.CountryInfo;
import com.liugh.entity.CustomerInfo;
import com.liugh.entity.Quotation;
import com.liugh.entity.SenderBlacklist;
import com.liugh.entity.SenderWhiteFilelist;
import com.liugh.entity.SenderWhitelist;
import com.liugh.entity.UnitPriceRouting;
import com.liugh.entity.WhitelistNum;
import com.liugh.mapper.CountryInfoMapper;
import com.liugh.mapper.CustomerInfoMapper;
import com.liugh.mapper.QuotationMapper;
import com.liugh.mapper.SenderBlacklistMapper;
import com.liugh.mapper.SenderWhiteFilelistMapper;
import com.liugh.mapper.SenderWhitelistMapper;
import com.liugh.mapper.SsirPaListMapper;
import com.liugh.mapper.SsirSenderRegistryMapper;
import com.liugh.mapper.SsirSyncLogMapper;
import com.liugh.mapper.UnitPriceRoutingMapper;
import com.liugh.mapper.WhitelistMapper;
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
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.service.impl.ServiceImpl;
import com.google.common.collect.Maps;

import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.poi.ss.usermodel.CellType;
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
public class SenderWhitelistServiceImpl extends ServiceImpl<SenderWhitelistMapper, SenderWhitelist> implements ISenderWhitelistService {
	
	@Autowired
	private SenderWhitelistMapper whitelistMapper;
	@Autowired
	private SenderWhiteFilelistMapper whitelistFileMapper;
	@Autowired
	private SenderBlacklistMapper blacklistMapper;
	
	@Autowired
	private ISenderBlacklistService blacklistService;
	
	@Autowired
	private CustomerInfoMapper customerInfoMapper;
	
	@Autowired
	private CountryInfoMapper countryInfoMapper;

	@Autowired
	private SsirSyncLogMapper syncLogMapper;
	@Autowired
	private SsirSenderRegistryMapper senderRegistryMapper;
	@Autowired
	private SsirPaListMapper paListMapper;
	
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
	
	@Value("${upload.whitelist.billing.url:http://47.243.8.143:5000/api/v1/senderid/senderidimport}")
	private String uploadWhitelistToBillingURL;

	// ---- SSIR API 配置 ----
	@Value("${ssir.api.base-url:https://api-senderid.comreg.ie}")
	private String ssirApiBaseUrl;

	@Value("${ssir.api.token:}")
	private String ssirApiToken;

	@Value("${ssir.api.country:353}")
	private String ssirApiCountry;

	/**
	 * OPA 的 ssid；-999 表示非 OPA 角色，跳过 Endpoint1 调用
	 */
	@Value("${ssir.api.opa-ssid:-999}")
	private int ssirApiOpaSsid;

	/**
	 * 是否将未注册 Sender 自动加入黑名单（默认关闭）
	 */
	@Value("${ssir.api.auto-blacklist:false}")
	private boolean ssirAutoBlacklist;

	@Value("${dingding.notice.url:}")
	private String dingdingUrl;
	
	@Value("${pa.default.rp.country:353}")
	private String padefaultrpcountry;

	public List<SenderWhitelist> findList(JSONObject request) {			
		String sender = request.getString("sender");
		List<SenderWhitelist> list = null;
		EntityWrapper<SenderWhitelist> wrapper = new EntityWrapper<SenderWhitelist>();
		if(StringUtils.isNotBlank(sender)){			
			wrapper.eq("sender", sender);
		}
		
		String ssid = request.getString("customer");
		if(StringUtils.isNotBlank(ssid)){
			wrapper.eq("ssid", Integer.parseInt(ssid));
		}
		String country = request.getString("country");
		if(StringUtils.isNotBlank(country)){			
			wrapper.eq("country", country);
		}
		String action = request.getString("action");
		if(StringUtils.isNotBlank(action)){
			if("white".equalsIgnoreCase(action)){
				action = "wl";
			}else if("black".equalsIgnoreCase(action)){
				action = "bl";
			}else if("replace".equalsIgnoreCase(action)){
				action = "rp";
			}
			wrapper.eq("action", action);
			
		}
		list = whitelistMapper.selectList(wrapper);
		return list;
	}		

	@Override
	public boolean insertWhitelist(AdminInfo admin, MultipartFile file, String sender, int ssid, String action, String country, String comment, String pa) throws Exception{
		log.info("admin {} insert sender whitelist file {} or msisdn {}", admin.getUsername(), file.getName(), sender);
		
		if (StringUtils.isBlank(sender) && file.isEmpty()) {
			throw new BusinessException("sender和sender文件不能同时为空");
		}
		
		if (StringUtils.isNotBlank(sender) && !file.isEmpty()) {
			throw new BusinessException("sender和sender文件不能同时有值");
		}
		
		if (StringUtils.isNotBlank(sender) && sender.contains(",")) {
			throw new BusinessException("号码必须以;分割");
		}
		
		if(StringUtils.isBlank(action) ) {
			throw new BusinessException("action不能为空");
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
		
		if(isCustomer == 1 && "rp".equalsIgnoreCase(action)){
			throw new BusinessException("通道侧不支持替换功能");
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
	            //String consume = checkFile(outFile, records, admin, content);
	            File uploadFile = new File(filePath +"/upload/"+com.liugh.util.FileUtil.safeFileName(file.getOriginalFilename())+"."+System.currentTimeMillis());
	            FileUtils.copyFile(outFile, uploadFile);
	            FileUtils.deleteQuietly(outFile);
	            try {
	                //创建工作簿对象
	                XSSFWorkbook xssfWorkbook = new XSSFWorkbook(file.getInputStream());	    
                    XSSFSheet sheet = xssfWorkbook.getSheetAt(0);
                    //获取最后一行的num，即总行数。此处从0开始
                    int maxRow = sheet.getLastRowNum();
                    //过滤掉第一行
                    for (int row = 0; row <= maxRow; row++) {
                        //获取最后单元格num，即总单元格数 ***注意：此处从1开始计数***
                    	sheet.getRow(row).getCell(0).setCellType(CellType.STRING);                   	
                    	String e0 = sheet.getRow(row).getCell(0).getStringCellValue();                    	
                    	if(StringUtils.isNotBlank(e0)){                    		
    	            		if(action.equalsIgnoreCase("rp")){
    	            			sheet.getRow(row).getCell(1).setCellType(CellType.STRING);
    	            			String e1 = sheet.getRow(row).getCell(1).getStringCellValue();
    	            			if(StringUtils.isBlank(e1)){
    	            				throw new BusinessException("文件内容格式不正确:"+row);
    	            			}
    	            			numList.add(e0+":"+e1);
    	            		}else if(action.equalsIgnoreCase("wl")){
    	            			int count = sheet.getRow(row).getPhysicalNumberOfCells();
    	            			if(count>1){
    	            				throw new BusinessException("文件内容格式不正确:"+row);
    	            			}
    	            			numList.add(e0);
    	            		}
    	            		
    	            	}	
                        	                        
                    }
	                
	            } catch (Exception e) {
	            	e.printStackTrace();
	            	throw new BusinessException("read file "+com.liugh.util.FileUtil.safeFileName(file.getOriginalFilename())+"failed");
	            }	            	       	            
	        }			
		}else {
			if (sender !=null) {
				String[] msisdns = sender.split(";");
				for(int i =0; i<msisdns.length; i++){
					if(StringUtils.isNotBlank(msisdns[i])){
						if(action.equalsIgnoreCase("rp")){
	            			if(msisdns[i].indexOf(":") == -1){
	            				throw new BusinessException("文件内容格式不正确:"+msisdns[i]);
	            			}
	            		}else if(action.equalsIgnoreCase("wl")){
	            			if(msisdns[i].indexOf(":") > -1){
	            				throw new BusinessException("文件内容格式不正确:"+msisdns[i]);
	            			}
	            		}
	            		numList.add(msisdns[i].trim());
	            	}					
	            }	            
			}
		}
		List<SenderWhitelist> wns = new ArrayList<>();
		String currentTime = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(System.currentTimeMillis(), "yyyy-MM-dd HH:mm", "GMT+8");		
		for(String num : numList){
			SenderWhitelist whitelist = new SenderWhitelist();	
			whitelist.setAction(action);
			whitelist.setCountry(country);			
			whitelist.setSsid(ssid);
			if("PA".equalsIgnoreCase(pa) && action.equalsIgnoreCase("rp")) {
				whitelist.setRpssid(-1);
			}
			whitelist.setCustomer(isCustomer);
			if(num.indexOf(":")>-1){
				whitelist.setSender(num.split(":")[0]);
				whitelist.setRpsender(num.split(":")[1]);
			}else{
				whitelist.setSender(num);
			}
			whitelist.setCreatetime(currentTime);
			whitelist.setComment(comment);
			List<SenderWhitelist> nums = whitelistMapper.selectList(new EntityWrapper<SenderWhitelist>()
					.eq("ssid", ssid).eq("sender", whitelist.getSender())
					.eq("country", country).eq("action", action));   
			if (nums != null && !nums.isEmpty()) {
				for(SenderWhitelist wn: nums){
					wn.setRpsender(whitelist.getRpsender());
					wn.setComment(wn.getComment()+";"+comment);
					wns.add(wn);					
				}
				continue;
			}
			wns.add(whitelist);			
		}
		/*if(!idList.isEmpty()){
			whitelistMapper.deleteBatchIds(idList);
		}*/
		this.insertOrUpdateBatch(wns, 1000);	
		if("PA".equalsIgnoreCase(pa) && action.equalsIgnoreCase("rp") && "65".equalsIgnoreCase(country)) {
			refreshWhitelistToFileForUpload(-1, country, null);
		}else {
			refreshWhitelistToFile(ssid);
		}		
		return true;
	}

	private void refreshWhitelistToFile(int ssid) {
		List<SenderWhitelist> list = whitelistMapper.selectList(new EntityWrapper<SenderWhitelist>().eq("ssid", ssid));
		try {
			String fileName = ssid+"_sender_whitelist.cfg";
			String src = uploadRoutingSourceDir+"/"+fileName;
			File wl = new File(src);
			List<String> numbers = new ArrayList();
			for(SenderWhitelist whitelist: list){
				StringBuilder builder = new StringBuilder();
				builder.append(whitelist.getCountry()).append(":").append(whitelist.getAction())
				       .append(":").append(whitelist.getSender());
				if(StringUtils.isNotBlank(whitelist.getRpsender())){
					builder.append(":").append(whitelist.getRpsender());
				}else{
					builder.append(":").append(whitelist.getSender());
				}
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
	
	private void refreshWhitelistToFileForUpload(int ssid, String country, List<SenderWhitelist> st) {
		List<SenderWhitelist> list = whitelistMapper.selectList(new EntityWrapper<SenderWhitelist>().eq("ssid", ssid));
		List<SenderWhitelist> rplist = whitelistMapper.selectList(new EntityWrapper<SenderWhitelist>().eq("rpssid", ssid));
		try {
			String fileName = ssid+"_sender_whitelist.cfg";
			String src = uploadRoutingSourceDir+"/"+fileName;
			File wl = new File(src);
			List<String> numbers = new ArrayList();
			if(list == null){
				list = new ArrayList<>();
			}
			if(st!=null && !st.isEmpty()) {
				list.addAll(st);
			}			
			if(rplist!=null && !rplist.isEmpty()) {
				list.addAll(rplist);
			}
			for(SenderWhitelist whitelist: list){
				StringBuilder builder = new StringBuilder();
				builder.append(whitelist.getCountry()).append(":").append(whitelist.getAction())
				       .append(":").append(whitelist.getSender());
				if(StringUtils.isNotBlank(whitelist.getRpsender())){
					builder.append(":").append(whitelist.getRpsender());
				}else{
					builder.append(":").append(whitelist.getSender());
				}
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
	public boolean updateWhitelist(JSONObject request) {
		// TODO Auto-generated method stub
		return false;
	}

	@Override
	public boolean delWhitelist(JSONObject request) {
		int id = request.getInteger("id");
		SenderWhitelist record = whitelistMapper.selectById(id);
		if(record!=null){
			whitelistMapper.deleteById(id); 			
			if(record.getRpssid() == -1 && "65".equalsIgnoreCase(record.getCountry())) {
				refreshWhitelistToFileForUpload(-1, record.getCountry(), null);
			}else {
				refreshWhitelistToFile(record.getSsid());
			}
		}		
		return true;
	}

	@Override
	public boolean uploadWhitelistFile(AdminInfo admin, MultipartFile file, String country) throws Exception{
        log.info("admin {} upload sender whitelist file {} ", admin.getUsername(), com.liugh.util.FileUtil.safeFileName(file.getOriginalFilename()));
		
		if (file.isEmpty()) {
			throw new BusinessException("sender文件不能为空");
		}
		
		if(StringUtils.isBlank(country) ) {
			throw new BusinessException("country不能为空");
		}
		
		//1. send file to billing server
		//ThirdPartyLoginHelper.sendWhitelistFileToBilling(uploadWhitelistToBillingURL, file, country);
		
		Set<String> whiteList = new HashSet();
		Set<String> blackList = new HashSet();
		String currentTime = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(System.currentTimeMillis(), "yyyy-MM-dd HH:mm:ss", "GMT+8");	
		if (!file.isEmpty()) {
			File folder = new File(filePath);
			if (!folder.exists()){
				folder.mkdirs();
			}
			String packagePath = filePath +"/upload/"+com.liugh.util.FileUtil.safeFileName(file.getOriginalFilename())+".tmp";
			if(!ComUtil.isNull(file) && !ComUtil.isEmpty(file)) {
	            File outFile = new File(packagePath);
	            //拷贝文件到输出文件对象
	            try {
	                //创建工作簿对象
	                XSSFWorkbook xssfWorkbook = new XSSFWorkbook(file.getInputStream());
	                //获取工作簿下sheet的个数
	                int sheetNum = xssfWorkbook.getNumberOfSheets();
	                log.info("该excel文件中总共有："+sheetNum+"个sheet");
	                //遍历工作簿中的所有数据
	                //for(int i = 0;i<sheetNum;i++) {
	                	//读取第i个工作表
	                	//log.info("读取第"+(i+1)+"个sheet");
	                    XSSFSheet sheet = xssfWorkbook.getSheetAt(0);
	                    //获取最后一行的num，即总行数。此处从0开始
	                    int maxRow = sheet.getLastRowNum();
	                    //过滤掉第一行
	                    for (int row = 1; row <= maxRow; row++) {
	                        //获取最后单元格num，即总单元格数 ***注意：此处从1开始计数***
	                    	sheet.getRow(row).getCell(3).setCellType(CellType.STRING);
	                    	if(StringUtils.isNoneBlank(sheet.getRow(row).getCell(3).getStringCellValue())){
	                    		whiteList.add(sheet.getRow(row).getCell(3).getStringCellValue());
	                    	}else{
	                    		break;
	                    	}
	                        	                        
	                    }
	                    //获取blacklist sheet
	                    sheet = xssfWorkbook.getSheetAt(1);
	                    //获取最后一行的num，即总行数。此处从0开始
	                    maxRow = sheet.getLastRowNum();
	                    //过滤掉第一行
	                    for (int row = 1; row <= maxRow; row++) {
	                        //获取最后单元格num，即总单元格数 ***注意：此处从1开始计数***
	                    	sheet.getRow(row).getCell(3).setCellType(CellType.STRING);
	                    	if(StringUtils.isNoneBlank(sheet.getRow(row).getCell(3).getStringCellValue())){
	                    		blackList.add(sheet.getRow(row).getCell(3).getStringCellValue());
	                    	}else{
	                    		break;
	                    	}
	                        	                        
	                    }
	                //}
	                
	            } catch (Exception e) {
	            	e.printStackTrace();
	            	throw new BusinessException("read file "+com.liugh.util.FileUtil.safeFileName(file.getOriginalFilename())+"failed");
	            }
	            FileUtils.copyInputStreamToFile(file.getInputStream(), outFile);
	            File uploadFile = new File(filePath +"/upload/"+System.currentTimeMillis()+"_"+com.liugh.util.FileUtil.safeFileName(file.getOriginalFilename()));
	            
	            FileUtils.copyFile(outFile, uploadFile);
	            SenderWhiteFilelist senderFile = new SenderWhiteFilelist();
	            senderFile.setCountry(country);
	            senderFile.setFilename(com.liugh.util.FileUtil.safeFileName(file.getOriginalFilename()));
	            senderFile.setCreatetime(currentTime);
	            senderFile.setUploader(admin.getUsername());
	            whitelistFileMapper.insert(senderFile);
	          //1. send file to billing server
	            CountryInfo countryInfo = countryInfoMapper.selectCountryByCountryCode(country);
	            String sn = "";
	            if(countryInfo!=null && countryInfo.getSn()!=null){
	            	sn = countryInfo.getSn();
	            }
	            //TODO
	    		ThirdPartyLoginHelper.sendWhitelistFileToBilling(uploadWhitelistToBillingURL, uploadFile, sn);
	            FileUtils.deleteQuietly(outFile);            
	        }			
		}
		//remove blacklist sender which in whitelist
		Set<String> blackListCP = new HashSet();
		for(String bl: blackList) {
			if(StringUtils.isBlank(bl)){
				continue;
			}
			String blackSender = bl.trim();
			boolean inWhitelist = false;
			for(String wl: whiteList) {
				if(StringUtils.isBlank(wl)){
					continue;
				}
				String whiteSender = wl.trim();
				if(blackSender.startsWith(whiteSender) && blackSender.contains(whiteSender)
						&& blackSender.trim().equals(whiteSender)){
					inWhitelist = true;
					break;
				}
			}
			if(!inWhitelist){
				blackListCP.add(bl);
			}
		}
		
		
		List<SenderWhitelist> wns = new ArrayList<>();
						
		for(String num : whiteList){
			SenderWhitelist whitelist = new SenderWhitelist();	
			whitelist.setAction("wl");
			whitelist.setCountry(country);			
			whitelist.setSsid(-1);			
			whitelist.setSender(num);
			whitelist.setCreatetime(currentTime);
			wns.add(whitelist);			
		}
		SenderWhitelist whitelist = new SenderWhitelist();	
		/*
		 * whitelist.setAction("rp"); whitelist.setCountry(country);
		 * whitelist.setSsid(-1); whitelist.setSender("all");
		 * whitelist.setRpsender("Likely-SCAM"); whitelist.setCreatetime(currentTime);
		 */
		whitelist.setAction("wl");
		whitelist.setCountry(country);			
		whitelist.setSsid(-1);			
		whitelist.setSender("Likely-SCAM");
		whitelist.setRpsender("Likely-SCAM");
		whitelist.setCreatetime(currentTime);
		wns.add(whitelist);	
		if(!wns.isEmpty()){
			whitelistMapper.delete(new EntityWrapper<SenderWhitelist>().eq("ssid", -1).eq("country", country));
		}
		
		List<SenderBlacklist> bls = new ArrayList<>();
		for(String num : blackListCP){
			SenderBlacklist bl = new SenderBlacklist();	
			bl.setCountry(country);			
			bl.setSsid(-1);			
			bl.setSender(num);
			bl.setCreatetime(currentTime);
			bls.add(bl);			
		}
		if(!blackList.isEmpty()){
			blacklistMapper.delete(new EntityWrapper<SenderBlacklist>().eq("ssid", -1).eq("country", country));
		}
		this.insertBatch(wns, 1000);
		blacklistService.batchInsert(bls);
		blacklistService.refreshBlacklistToFileForUpload(-1, country, bls);
		refreshWhitelistToFileForUpload(-1, country, null);		
		return true;
	}
	
	@Override
	public String exportWhitelistFile(Integer ssid) {
		// TODO Auto-generated method stub
		return null;
	}

	@Override
	public boolean batchInsert(List<QuotationRequest> quotations) {
		// TODO Auto-generated method stub
		return false;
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
	public List<SenderWhiteFilelist> findFileList(JSONObject request) {
		List<SenderWhiteFilelist> list = whitelistFileMapper.selectList(new EntityWrapper<SenderWhiteFilelist>());
		return list;
	}

	// ================================================================
	//   SSIR (SMS Sender ID Registry) 同步实现
	// ================================================================

	@Override
	public SsirSyncResult triggerSsirSync() throws Exception {
		return triggerSsirSync("AUTO", null);
	}

	@Override
	public SsirSyncResult triggerSsirSync(String triggerType, String triggerUser) throws Exception {
		long startMs = System.currentTimeMillis();
		SsirSyncResult result = null;
		boolean dingdingSent = false;
		try {
			result = syncFromSsirApi(ssirApiCountry, ssirApiOpaSsid);
			// syncFromSsirApi 可能 return result(success=false) 而不 throw
			// 例如: token未配置、API返回空列表 → 也需要发钉钉告警
			if (result != null && !result.isSuccess()) {
				try {
					doSendSsirDingDing("[SSIR同步失败] 时间:" + result.getSyncTime()
							+ " 原因:" + result.getErrorMsg());
					dingdingSent = true;
				} catch (Exception de) {
					log.error("SSIR dingding alert failed", de);
				}
			}
			return result;
		} catch (Exception e) {
			// syncFromSsirApi 内部 catch 后 throw 的场景 (Step 3-7 DB/SFTP 异常)
			if (result == null) {
				result = new SsirSyncResult();
				result.setSuccess(false);
				result.setErrorMsg(e.getMessage());
				result.setSyncTime(QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(
						System.currentTimeMillis(), "yyyy-MM-dd HH:mm:ss", "GMT+8"));
			}
			if (!dingdingSent) {
				try {
					doSendSsirDingDing("[SSIR同步异常] 时间:" + result.getSyncTime()
							+ " 原因:" + result.getErrorMsg());
					dingdingSent = true;
				} catch (Exception de) {
					log.error("SSIR dingding alert failed", de);
				}
			}
			throw e;
		} finally {
			long durationMs = System.currentTimeMillis() - startMs;
			// 记录同步日志（无论成功失败都记录）
			try {
				saveSsirSyncLog(result, triggerType, triggerUser, durationMs, dingdingSent);
			} catch (Exception le) {
				log.error("Failed to save SSIR sync log", le);
			}
			// 成功时持久化 sender/PA 注册列表
			if (result != null && result.isSuccess()) {
				try {
					saveSenderRegistryFromApi(result.getSyncTime());
				} catch (Exception re) {
					log.error("Failed to save SSIR sender registry", re);
				}
				try {
					savePaListFromApi(result.getSyncTime());
				} catch (Exception pe) {
					log.error("Failed to save SSIR PA list", pe);
				}
			}
		}
	}

	@Override
	public SsirSyncResult syncFromSsirApi(String country, int opaSsid) throws Exception {
		SsirSyncResult result = new SsirSyncResult();
		String currentTime = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(
				System.currentTimeMillis(), "yyyy-MM-dd HH:mm:ss", "GMT+8");
		result.setSyncTime(currentTime);

		if (org.apache.commons.lang3.StringUtils.isBlank(ssirApiToken)) {
			result.setSuccess(false);
			result.setErrorMsg("ssir.api.token is not configured");
			log.error("SSIR sync aborted: ssir.api.token is blank");
			return result;
		}

		try {
			// ---- Step 1: 拉取 Endpoint 3 —— 全量注册 Sender ID ----
			List<SsirSenderIdRecord> registeredList =
					ThirdPartyLoginHelper.querySsirSenderIdList(ssirApiBaseUrl, ssirApiToken);
			log.info("SSIR sync: fetched {} senderIDs from endpoint3 (senderid-list)",
					registeredList.size());
			result.setTotalFetched(registeredList.size());

			// 空列表保护：防止 API 故障导致误删所有白名单
			if (registeredList.isEmpty()) {
				result.setSuccess(false);
				result.setErrorMsg("SSIR API returned empty senderid-list; sync aborted to protect existing data");
				log.error("SSIR sync aborted: empty senderid-list returned");
				return result;
			}

			// ---- Step 2: 读取数据库现有白名单（country + ssid=-1 + action=wl）----
			List<SenderWhitelist> existingWl = whitelistMapper.selectList(
					new EntityWrapper<SenderWhitelist>()
							.eq("country", country)
							.eq("ssid", -1)
							.eq("action", "wl"));

			Set<String> existingSenders = new HashSet<>();
			for (SenderWhitelist w : existingWl) {
				if (w.getSender() != null) {
					existingSenders.add(w.getSender());
				}
			}

			// 新下载的 senderID 集合
			Set<String> newSenders = new HashSet<>();
			for (SsirSenderIdRecord r : registeredList) {
				if (org.apache.commons.lang3.StringUtils.isNotBlank(r.getSenderID())) {
					newSenders.add(r.getSenderID().trim());
				}
			}

			// 差异计算
			Set<String> toAdd = new HashSet<>(newSenders);
			toAdd.removeAll(existingSenders);

			Set<String> toDelete = new HashSet<>(existingSenders);
			toDelete.removeAll(newSenders);

			log.info("SSIR sync diff: toAdd={}, toDelete={}", toAdd.size(), toDelete.size());

			// ---- Step 3: 批量插入新增白名单 ----
			List<SenderWhitelist> wlToInsert = new ArrayList<>();
			for (String sender : toAdd) {
				SenderWhitelist wl = new SenderWhitelist();
				wl.setAction("wl");
				wl.setCountry(country);
				wl.setSsid(-1);
				wl.setCustomer(0);
				wl.setSender(sender);
				wl.setCreatetime(currentTime);
				wl.setComment("SSIR auto-sync " + currentTime);
				wlToInsert.add(wl);
			}
			if (!wlToInsert.isEmpty()) {
				this.insertBatch(wlToInsert, 500);
				log.info("SSIR sync: inserted {} whitelist records", wlToInsert.size());
			}
			result.setWhitelistAdded(wlToInsert.size());

			// ---- Step 4: 删除已注销 Sender（精确匹配删除，避免误删其他 ssid 数据）----
			if (!toDelete.isEmpty()) {
				for (String sender : toDelete) {
					whitelistMapper.delete(new EntityWrapper<SenderWhitelist>()
							.eq("country", country)
							.eq("ssid", -1)
							.eq("action", "wl")
							.eq("sender", sender));
				}
				log.info("SSIR sync: deleted {} expired whitelist records", toDelete.size());
			}
			result.setWhitelistDeleted(toDelete.size());
			
			//插入rp 
			if(padefaultrpcountry.contains(country)) {
				SenderWhitelist whitelist = this.selectOne(new EntityWrapper<SenderWhitelist>()
						.eq("country", country)
						.eq("ssid", -1)
						.eq("action", "rp"));
				  if(whitelist == null) {
					  whitelist = new SenderWhitelist();
					  whitelist.setAction("rp"); whitelist.setCountry(country);
					  whitelist.setSsid(-1); whitelist.setSender("all");
					  whitelist.setRpsender("Likely Scam"); whitelist.setCreatetime(currentTime);
					  this.insert(whitelist);
				  }
			}
			

			// ---- Step 5: OPA 授权白名单同步（仅当配置了 opa-ssid 时执行）----
			/*
			 * if (opaSsid != -999) { List<SsirOpaAuthRecord> opaAuthList =
			 * ThirdPartyLoginHelper.querySsirOpaAuthList(ssirApiBaseUrl, ssirApiToken);
			 * log.info("SSIR sync: fetched {} OPA auth records from endpoint1",
			 * opaAuthList.size());
			 * 
			 * if (!opaAuthList.isEmpty()) { List<SenderWhitelist> existingOpaWl =
			 * whitelistMapper.selectList( new EntityWrapper<SenderWhitelist>()
			 * .eq("country", country) .eq("ssid", opaSsid) .eq("action", "wl"));
			 * Set<String> existingOpaSenders = new HashSet<>(); for (SenderWhitelist w :
			 * existingOpaWl) { if (w.getSender() != null)
			 * existingOpaSenders.add(w.getSender()); }
			 * 
			 * List<SenderWhitelist> opaToInsert = new ArrayList<>(); for (SsirOpaAuthRecord
			 * r : opaAuthList) { if (!existingOpaSenders.contains(r.getSenderID())) {
			 * SenderWhitelist wl = new SenderWhitelist(); wl.setAction("wl");
			 * wl.setCountry(country); wl.setSsid(opaSsid); wl.setCustomer(0);
			 * wl.setSender(r.getSenderID()); wl.setCreatetime(currentTime); String comment
			 * = "OPA:" + r.getSidoName() + " SIDR:" + r.getSidrId();
			 * wl.setComment(comment); opaToInsert.add(wl); } } if (!opaToInsert.isEmpty())
			 * { this.insertBatch(opaToInsert, 500);
			 * log.info("SSIR sync: inserted {} OPA whitelist records", opaToInsert.size());
			 * } result.setOpaWhitelistAdded(opaToInsert.size()); } }
			 */

			// ---- Step 6: 可选 —— 未注册 Sender 加入黑名单 ----
			if (ssirAutoBlacklist) {
				log.warn("SSIR auto-blacklist is enabled but not implemented; skipped");
			}

			// ---- Step 7: 刷新 cfg 文件并上传到网关 ----
			refreshWhitelistToFileForUpload(-1, country, null);
			log.info("SSIR sync: whitelist cfg file refreshed and uploaded");

			result.setSuccess(true);
			log.info("SSIR sync completed: {}", result);

		} catch (Exception e) {
			result.setSuccess(false);
			result.setErrorMsg(e.getMessage());
			log.error("SSIR sync failed", e);
			throw e;
		}
		return result;
	}

	// ================================================================
	//   SSIR 增强：同步日志、钉钉告警、Sender/PA 持久化
	// ================================================================

	/** 保存同步日志到 ssir_sync_log 表 */
	private void saveSsirSyncLog(SsirSyncResult result, String triggerType,
			String triggerUser, long durationMs, boolean dingdingSent) {
		if (result == null) return;
		SsirSyncLog logEntity = new SsirSyncLog();
		logEntity.setSyncTime(result.getSyncTime());
		logEntity.setTriggerType(triggerType);
		logEntity.setTriggerUser(triggerUser);
		logEntity.setSuccess(result.isSuccess());
		logEntity.setTotalFetched(result.getTotalFetched());
		logEntity.setWhitelistAdded(result.getWhitelistAdded());
		logEntity.setWhitelistDeleted(result.getWhitelistDeleted());
		logEntity.setOpaWhitelistAdded(result.getOpaWhitelistAdded());
		logEntity.setBlacklistAdded(result.getBlacklistAdded());
		logEntity.setErrorMsg(result.getErrorMsg());
		logEntity.setDurationMs(durationMs);
		logEntity.setDingdingSent(dingdingSent);
		syncLogMapper.insert(logEntity);
		log.info("SSIR sync log saved: success={}, duration={}ms", result.isSuccess(), durationMs);
	}

	/** 持久化 Sender 注册列表（全量替换 ssir_sender_registry 表） */
	private void saveSenderRegistryFromApi(String syncTime) {
		// 拉取 Endpoint 3
		List<SsirSenderIdRecord> senderList =
				ThirdPartyLoginHelper.querySsirSenderIdList(ssirApiBaseUrl, ssirApiToken);
		// 拉取 Endpoint 1
		List<SsirOpaAuthRecord> opaList = new ArrayList<>();
		if (ssirApiOpaSsid != -999) {
			opaList = ThirdPartyLoginHelper.querySsirOpaAuthList(ssirApiBaseUrl, ssirApiToken);
		}

		// 空列表保护：API 内部吞掉异常会返回空 List，此时不能清空现有数据
		if (senderList.isEmpty() && opaList.isEmpty()) {
			log.warn("saveSenderRegistryFromApi: both senderList and opaList are empty, skip to protect existing data");
			return;
		}

		// 全量替换
		senderRegistryMapper.delete(new EntityWrapper<SsirSenderRegistry>());

		List<SsirSenderRegistry> batch = new ArrayList<>();
		for (SsirSenderIdRecord r : senderList) {
			if (org.apache.commons.lang3.StringUtils.isBlank(r.getSenderID())) continue;
			SsirSenderRegistry reg = new SsirSenderRegistry();
			reg.setSenderId(r.getSenderID().trim());
			reg.setSource("SENDERID_LIST");
			reg.setComplianceStatus("REGISTERED");
			reg.setSyncTime(syncTime);
			reg.setCreateTime(syncTime);
			batch.add(reg);
		}
		for (SsirOpaAuthRecord r : opaList) {
			if (org.apache.commons.lang3.StringUtils.isBlank(r.getSenderID())) continue;
			SsirSenderRegistry reg = new SsirSenderRegistry();
			reg.setSenderId(r.getSenderID().trim());
			reg.setSidrId(r.getSidrId());
			reg.setSidoName(r.getSidoName());
			if (r.getThirdParties() != null && !r.getThirdParties().isEmpty()) {
				reg.setThirdParties(String.join(",", r.getThirdParties()));
			}
			reg.setSource("OPA_AUTH");
			reg.setComplianceStatus("REGISTERED");
			reg.setSyncTime(syncTime);
			reg.setCreateTime(syncTime);
			batch.add(reg);
		}

		for (SsirSenderRegistry reg : batch) {
			senderRegistryMapper.insert(reg);
		}
		log.info("SSIR sender registry saved: {} records", batch.size());
	}

	/** 持久化 PA/MSP 列表（全量替换 ssir_pa_list 表） */
	private void savePaListFromApi(String syncTime) {
		List<SsirPaListRecord> paList =
				ThirdPartyLoginHelper.querySsirPaList(ssirApiBaseUrl, ssirApiToken);

		// 空列表保护：API 内部吞掉异常会返回空 List，此时不能清空现有数据
		if (paList.isEmpty()) {
			log.warn("savePaListFromApi: paList is empty, skip to protect existing data");
			return;
		}

		paListMapper.delete(new EntityWrapper<SsirPaList>());
		for (SsirPaListRecord r : paList) {
			SsirPaList pa = new SsirPaList();
			pa.setErauRef(r.getErauRef());
			pa.setPamspOrgName(r.getPamspOrgName());
			pa.setSyncTime(syncTime);
			pa.setCreateTime(syncTime);
			paListMapper.insert(pa);
		}
		log.info("SSIR PA list saved: {} records", paList.size());
	}

	/** 钉钉告警 — 参考 OPRoutingInfoServiceImpl.doSendDingDing */
	private void doSendSsirDingDing(String content) {
		if (org.apache.commons.lang3.StringUtils.isBlank(dingdingUrl)) {
			log.warn("dingding.notice.url not configured, skip SSIR alert");
			return;
		}
		List<String> mobileList = new ArrayList<>();
		Map<String, String> contentMap = Maps.newHashMap();
		contentMap.put("content", content);
		Map<String, Object> atMap = Maps.newHashMap();
		atMap.put("isAtAll", true);
		atMap.put("atMobiles", mobileList);
		Map<String, Object> reqMap = Maps.newHashMap();
		reqMap.put("msgtype", "text");
		reqMap.put("text", contentMap);
		reqMap.put("at", atMap);
		String reqStr = JSON.toJSONString(reqMap);
		String result = com.liugh.util.HttpUtil.postJson(dingdingUrl, reqStr);
		log.info("SSIR dingding alert sent, response: {}", result);
	}

	// ================================================================
	//   SSIR 查询接口实现
	// ================================================================

	@Override
	public List<SsirSyncLog> findSyncLogList() {
		return syncLogMapper.selectList(
				new EntityWrapper<SsirSyncLog>().orderBy("id", false));
	}

	@Override
	public List<SsirSenderRegistry> findSenderRegistryList(JSONObject request) {
		EntityWrapper<SsirSenderRegistry> wrapper = new EntityWrapper<>();
		if (request != null) {
			String senderId = request.getString("senderId");
			if (org.apache.commons.lang3.StringUtils.isNotBlank(senderId)) {
				wrapper.like("sender_id", senderId);
			}
			String sidoName = request.getString("sidoName");
			if (org.apache.commons.lang3.StringUtils.isNotBlank(sidoName)) {
				wrapper.like("sido_name", sidoName);
			}
			String status = request.getString("complianceStatus");
			if (org.apache.commons.lang3.StringUtils.isNotBlank(status)) {
				wrapper.eq("compliance_status", status);
			}
		}
		return senderRegistryMapper.selectList(wrapper);
	}

	@Override
	public List<SsirPaList> findPaList() {
		return paListMapper.selectList(new EntityWrapper<SsirPaList>());
	}
}
