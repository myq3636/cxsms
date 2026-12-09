package com.liugh.service.impl;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.service.impl.ServiceImpl;
import com.jcraft.jsch.ChannelSftp;
import com.liugh.base.BusinessException;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.VendorRPRecord;
import com.liugh.mapper.VendorRPMapper;
import com.liugh.service.IRedisService;
import com.liugh.service.IVendorRPService;
import com.liugh.service.entity.VendorRPRecordResponse;
import com.liugh.service.util.CustomerSSIDDictCacheManager;
import com.liugh.service.util.ThirdPartyLoginHelper;
import com.liugh.util.QuotaManagerUtil;
import com.liugh.util.SFTPInfo;
import com.liugh.util.SFTPUtil;

import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
public class VendorRPServiceImpl extends ServiceImpl<VendorRPMapper, VendorRPRecord> implements IVendorRPService {
	private static Logger logger = LoggerFactory.getLogger(VendorRPServiceImpl.class);
	@Value("${upload.routing.hosts}")
	private String uploadRoutingHosts;
	@Value("${upload.routing.ports}")
	private String uploadRoutingPorts;
	@Value("${upload.routing.passwords}")
	private String uploadRoutingPasswords;
	@Autowired
	public VendorRPMapper mapper;
	@Value("${upload.sender.source.dir:/usr/local/king/sms/sender/upload}")
	private String uploadRoutingSourceDir;
	@Value("${reload.routing.hosts:172.24.52.245}")
	private String reloadRoutingHosts;
	@Value("${upload.template.dst.dir:/usr/local/a2p/conf/}")
	private String uploadRoutingDstDir;
	@Autowired
	private IRedisService redisService;
	
	@Override
	public List<VendorRPRecordResponse> findList() {
		try {
			List<VendorRPRecord> list = mapper.selectList(new EntityWrapper<VendorRPRecord>());
			List<String> redisRecords = this.getVendorRPRecordFromRedis("systemRoutingReplacement.CoreEngine1");
			if(redisRecords!=null && list!=null) {
				if(redisRecords.size()!=list.size()) {
					logger.info("redis data and db data is not sync");
				}
				for(VendorRPRecord rd: list) {
					String rdString = rd.toString();
					redisRecords.remove(rdString);
				}
			}else if(redisRecords==null && list==null) {
				return null;
			}
			List<VendorRPRecordResponse> rpList = new ArrayList<>();
			if(redisRecords.isEmpty()) {				
				for(VendorRPRecord record: list) {
					VendorRPRecordResponse vr = new VendorRPRecordResponse();
					vr.setCountry(record.getCountry());
					String customerName = (String)CustomerSSIDDictCacheManager.getInstance().get(""+record.getOssid());
					String vendor = (String)CustomerSSIDDictCacheManager.getInstance().get(""+record.getRssid());
					String rpvendor = (String)CustomerSSIDDictCacheManager.getInstance().get(""+record.getRpssid());
					vr.setCustomer(customerName);
					vr.setOssid(record.getOssid());
					if("-1".equalsIgnoreCase(record.getOssid())) {
						vr.setCustomer("all");
					}
					vr.setRcustomer(vendor);
					vr.setRpcustomer(rpvendor);
					vr.setRpssid(record.getRpssid());
					vr.setRssid(record.getRssid());
					vr.setCreateTime(record.getCreatetime());
					vr.setComment(record.getComment());
					vr.setId(record.getId());
					rpList.add(vr);
				}
				return rpList;
			}else if(list!=null && !list.isEmpty()){
				logger.info("redis data and db data is not sync");
				VendorRPRecordResponse vr = new VendorRPRecordResponse();
				vr.setCustomer("数据异常");
				rpList.add(vr);
				return rpList;
			}else {
				VendorRPRecordResponse vr = new VendorRPRecordResponse();
				vr.setCustomer("数据异常");
				rpList.add(vr);
				return rpList;
			}
		} catch (Exception e) {
			logger.error("query vendorrp list throw exception", e);
		}
		
		return null;
	}

	@Override
	public boolean insertVendorRPRecord(AdminInfo admin, String prefix, String ossid, String rssid, String rpssid, String comment)
			throws Exception {
		try {
			if(StringUtils.isBlank(prefix) ) {
				throw new BusinessException("prefix不能为空");
			}
			
			if(StringUtils.isBlank(ossid) ) {
				throw new BusinessException("ossid不能为空");
			}
			if(StringUtils.isBlank(rssid) ) {
				throw new BusinessException("rssid不能为空");
			}
			if(StringUtils.isBlank(rpssid) ) {
				throw new BusinessException("rpssid不能为空");
			}
			if(StringUtils.isBlank(comment) ) {
				throw new BusinessException("comment不能为空");
			}
			VendorRPRecord vendorRP = new VendorRPRecord();			
			vendorRP.setCountry(prefix);
			vendorRP.setOssid(ossid);
			vendorRP.setRpssid(rpssid);
			vendorRP.setRssid(rssid);
			vendorRP.setComment(comment);
			vendorRP.setCreatetime(QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(System.currentTimeMillis(), "yyyy-MM-dd HH:mm:ss", "GMT+8"));
			mapper.insert(vendorRP);
		} catch (Exception e) {
			logger.error("insertVendorRPRecord to gateway server failed", e);
			return false;
		}
		refreshVendorRPToFile();	
		//reload template
		String[] uploadDstHosts = reloadRoutingHosts.split(",");
		for(int i =0; i<uploadDstHosts.length; i++) {
			ThirdPartyLoginHelper.reloadVendorRP(uploadDstHosts[i]);
		}
		return true;
	}

	@Override
	public boolean delVendorRPRecord(int id) throws Exception {
		mapper.deleteById(id);
		refreshVendorRPToFile();	
		//reload template
		String[] uploadDstHosts = reloadRoutingHosts.split(",");
		for(int i =0; i<uploadDstHosts.length; i++) {
			ThirdPartyLoginHelper.reloadVendorRP(uploadDstHosts[i]);
		}
		return true;
	}
	
	private List<String> getVendorRPRecordFromRedis(String vendorKey) throws Exception{
		Set<Object> vendorPRRecordInRedis = redisService.smemberGetAll(vendorKey);
		Set<Object> vendorPRRecordInRedis1 = redisService.smemberGetAll2(vendorKey);
		if(vendorPRRecordInRedis!=null && vendorPRRecordInRedis1!=null &&(vendorPRRecordInRedis.size()!=vendorPRRecordInRedis1.size())) {
			logger.error("vendorPRRecord size is not same in old and new platform.");
		}
		List<String> vendors = new ArrayList<String>();
		if (vendorPRRecordInRedis!=null && !vendorPRRecordInRedis.isEmpty()) {
			for (Object obj : vendorPRRecordInRedis) {				
				vendors.add((String)obj);					
			}
		}
		return vendors;
	}
	
	private void refreshVendorRPToFile() throws Exception{
		List<VendorRPRecord> list = mapper.selectList(new EntityWrapper<VendorRPRecord>());
		try {
			String fileName = "vendorRoutingReplacement.cfg";
			String src = uploadRoutingSourceDir+"/"+fileName;
			File wl = new File(src);
			List<String> numbers = new ArrayList();
			for(VendorRPRecord template: list){
				StringBuilder builder = new StringBuilder();
				builder.append(template.getCountry())
				       .append(":").append(template.getOssid())
				       .append(":").append(template.getRssid())
				       .append(":").append(template.getRpssid());
				numbers.add(builder.toString());
			}
			FileUtils.writeLines(wl, numbers);
			uploadVendorRPToGatewayServer(src, fileName);
			String currentTime = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(System.currentTimeMillis(), "yyyy-MM-dd_HH_mm_ss", "GMT+8");			
			String dst = uploadRoutingSourceDir+"/"+fileName+"."+currentTime;
			File destFile = new File(dst);
			FileUtils.moveFile(wl, destFile);
		} catch (Exception e) {
			logger.error("upload vendor replacement file to gateway server failed", e);
			throw e;
		}
	}
	
	private void uploadVendorRPToGatewayServer(String src, String fileName)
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
