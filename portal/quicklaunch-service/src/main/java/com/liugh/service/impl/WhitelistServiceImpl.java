package com.liugh.service.impl;

import java.io.File;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import lombok.extern.slf4j.Slf4j;

import com.jcraft.jsch.ChannelSftp;
import com.liugh.base.BusinessException;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.CountryInfo;
import com.liugh.entity.CustomerInfo;
import com.liugh.entity.Quotation;
import com.liugh.entity.UnitPriceRouting;
import com.liugh.entity.WhitelistNum;
import com.liugh.mapper.CountryInfoMapper;
import com.liugh.mapper.CustomerInfoMapper;
import com.liugh.mapper.QuotationMapper;
import com.liugh.mapper.UnitPriceRoutingMapper;
import com.liugh.mapper.WhitelistMapper;
import com.liugh.service.IQuotationService;
import com.liugh.service.IWhitelistService;
import com.liugh.service.entity.QuotationRequest;
import com.liugh.service.entity.UnitPriceRequest;
import com.liugh.service.entity.UnitPriceResponse;
import com.liugh.service.entity.Way;
import com.liugh.service.util.CustomerSSIDDictCacheManager;
import com.liugh.service.util.ThirdPartyLoginHelper;
import com.liugh.util.ComUtil;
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
public class WhitelistServiceImpl extends ServiceImpl<WhitelistMapper, WhitelistNum> implements IWhitelistService {
	
	@Autowired
	private WhitelistMapper whitelistMapper;
	
	@Autowired
	private UnitPriceRoutingMapper unitPriceRoutingMapper;
	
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
	@Value("${upload.whitelist.source.dir:/usr/local/king/sms/upload}")
	private String uploadRoutingSourceDir;
	
	@Value("${upload.whitelist.dst.dir:/usr/local/a2p/conf}")
	private String uploadRoutingDstDir;
	
	
	public List<WhitelistNum> findList(JSONObject request) {			
		String number = request.getString("number");
		List<WhitelistNum> list = null;
		if(StringUtils.isNotBlank(number)){
			list = whitelistMapper.selectList(new EntityWrapper<WhitelistNum>().eq("number", number));
		}else{
			list = whitelistMapper.selectList(new EntityWrapper<WhitelistNum>());
		}
		return list;
	}		

	@Override
	public boolean insertWhitelist(AdminInfo admin, MultipartFile file, String msisdn, String customer) throws Exception{
		log.info("admin {} insert whitelist file {} or msisdn {}", admin.getUsername(), file.getName(), msisdn);
		
		if (StringUtils.isBlank(msisdn) && file.isEmpty()) {
			throw new BusinessException("号码和号码文件不能同时为空");
		}
		
		if (StringUtils.isNotBlank(msisdn) && !file.isEmpty()) {
			throw new BusinessException("号码和号码文件不能同时有值");
		}
		
		if (StringUtils.isNotBlank(msisdn) && msisdn.contains(",")) {
			throw new BusinessException("号码必须以;分割");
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
	            	num = num.trim();
	            	if(!isInteger(num)) {
	            		return false;
	            	}
	            	numList.add(num);
	            }	            
	        }
			
		}else {
			if (msisdn !=null) {
				String[] msisdns = msisdn.split(";");
				for(int i =0; i<msisdns.length; i++){
					String recipient = msisdns[i].trim();
					if(StringUtils.isNotBlank(recipient)){						
		            	if(!isInteger(recipient)) {
		            		return false;
		            	}
						numList.add(recipient);
					}					
	            }	            
			}
		}
		List<WhitelistNum> wns = new ArrayList<>();
		for(String num : numList){
			WhitelistNum whitelist = new WhitelistNum();	
			whitelist.setCustomer(customer);
			whitelist.setNumber(num);
			List<WhitelistNum> nums = whitelistMapper.selectList(new EntityWrapper<WhitelistNum>().eq("number", num));   
			if (nums != null && !nums.isEmpty()) {
				for(WhitelistNum wn: nums){
					wn.setCustomer(wn.getCustomer()+";"+customer);
					wns.add(wn);
					/*idList.add(wn.getId());
					whitelist.setCustomer(wn.getCustomer()+";"+customer);*/
				}
				continue;
			}
			wns.add(whitelist);			
		}
		/*if(!idList.isEmpty()){
			whitelistMapper.deleteBatchIds(idList);
		}*/
		this.insertOrUpdateBatch(wns);
		refreshWhitelistToFile();		
		return true;
	}
	
	public static boolean isInteger(String str) {
		Pattern pattern = Pattern.compile("^[-\\+]?[\\d]*$");
		return pattern.matcher(str).matches();
	}

	private void refreshWhitelistToFile() {
		List<WhitelistNum> list = whitelistMapper.selectList(new EntityWrapper<WhitelistNum>());
		try {
			String src = uploadRoutingSourceDir+"/whitelist.cfg";
			File wl = new File(src);
			List<String> numbers = new ArrayList();
			for(WhitelistNum whitelist: list){
				numbers.add(whitelist.getNumber());
			}
			FileUtils.writeLines(wl, numbers);
			uploadWhitelistFileToGatewayServer(src);
		} catch (Exception e) {
			log.error("upload whitelist file to gateway server failed", e);
		}
	}

	@Override
	public boolean updateWhitelist(JSONObject request) {
		// TODO Auto-generated method stub
		return false;
	}

	@Override
	public boolean delWhitelist(JSONObject request) {
		String number = request.getString("number");
		whitelistMapper.delete(new EntityWrapper<WhitelistNum>().eq("number", number));  
		refreshWhitelistToFile();
		return true;
	}

	@Override
	public boolean uploadWhitelistFile(File file, String fileType) {
		// TODO Auto-generated method stub
		return false;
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
	
	private void uploadWhitelistFileToGatewayServer(String src)
			throws Exception {
		String dst = uploadRoutingDstDir+"/whitelist.cfg";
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
	
	public static void main(String[] args) {
		String a="134566";
		System.out.println(isInteger(a));
	}
	
}
