package com.liugh.job;

import java.io.File;
import java.sql.Date;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.plugins.Page;
import com.google.common.cache.Cache;
import com.jcraft.jsch.ChannelSftp;
import com.liugh.base.Constant;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.Cdr;
import com.liugh.entity.CountryInfo;
import com.liugh.entity.CustomerConfig;
import com.liugh.entity.CustomerInfo;
import com.liugh.entity.SenderWhitelist;
import com.liugh.entity.SmsCdrInfo;
import com.liugh.entity.SmsFileInfo;
import com.liugh.mapper.CountryInfoMapper;
import com.liugh.mapper.CustomerInfoMapper;
import com.liugh.service.IAdminInfoService;
import com.liugh.service.ICdrService;
import com.liugh.service.ICustomerConfigService;
import com.liugh.service.ICustomerInfoService;
import com.liugh.service.IMessageService;
import com.liugh.service.ISmsCdrInfoService;
import com.liugh.service.ISmsFileInfoService;
import com.liugh.service.util.CountryInfoDictCacheManager;
import com.liugh.service.util.CustomerSSIDDictCacheManager;
import com.liugh.service.util.ThirdPartyLoginHelper;
import com.liugh.util.QuotaManagerUtil;
import com.liugh.util.SFTPInfo;
import com.liugh.util.SFTPUtil;
import com.liugh.util.SsidLocalCache;

import lombok.extern.slf4j.Slf4j;

@Component
@Slf4j
public class GetRecipientBlacklistTask {

	private static final String timezone = "GMT+8";
	
	@Value("${upload.routing.hosts}")
	private String uploadRoutingHosts;
	@Value("${upload.routing.ports}")
	private String uploadRoutingPorts;
	@Value("${upload.routing.passwords}")
	private String uploadRoutingPasswords;
	@Value("${upload.recipient.source.dir:/usr/local/king/sms/recipient/upload}")
	private String uploadRoutingSourceDir;
	
	@Value("${upload.recipient.dst.dir:/usr/local/a2p/conf/recipientactiondir/}")
	private String uploadRoutingDstDir;
	
	@Value("${backend.monitor.url:http://47.243.8.143:5000/api/v1}")
	private String backendMonitorUrl;
	
	@Value("${twillio.recipient.blacklist.ssids:190}")
	private String twillioRecipientAccountSsids;

    @Scheduled(cron="0 8 5 * * ?")
    private void process(){
    	
    	//load customer list and country list
        try {
			List<String> recipientList = ThirdPartyLoginHelper.queryTwillioBlackList(backendMonitorUrl);
			if (recipientList!=null && !recipientList.isEmpty()) {
				String ssids = twillioRecipientAccountSsids;
				if(StringUtils.isNotBlank(ssids)){
					String ssidArr[] = ssids.split(",");
					for(int i=0; i<ssidArr.length; i++){
						refreshWhitelistToFileForUpload(Integer.parseInt(ssidArr[i].trim()), recipientList);
					}
				}
			}
			
		} catch (Exception e) {
			log.error("get recipient black list task error", e);
		} 	
    	
    }

	
    /**
     * @Description: long类型生成没有符号的日期格式
     *
     * @param lo 日期毫秒数
     * @return String yyyyMMddHHmmss
     */
    public static String getLongToDate(long lo){
        Date de = new Date(lo);
        SimpleDateFormat sd = new SimpleDateFormat("yyyyMM");
        return sd.format(de);
    }
    
    private void refreshWhitelistToFileForUpload(int ssid, List<String> st) {
		try {
			String fileName = ssid+"_recipient_blacklist.cfg";
			String src = uploadRoutingSourceDir+"/"+fileName;
			File wl = new File(src);		
			FileUtils.writeLines(wl, st);
			uploadWhitelistFileToGatewayServer(src, fileName);
			String currentTime = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(System.currentTimeMillis(), "yyyy-MM-dd_HH:mm:ss", "GMT+8");			
			String dst = uploadRoutingSourceDir+"/"+fileName+"."+currentTime;
			File destFile = new File(dst);
			FileUtils.moveFile(wl, destFile);
		} catch (Exception e) {
			log.error("upload recipient blacklist file to gateway server failed", e);
		}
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

}
