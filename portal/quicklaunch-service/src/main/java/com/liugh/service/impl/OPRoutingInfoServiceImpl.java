package com.liugh.service.impl;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import lombok.extern.slf4j.Slf4j;

import com.google.common.collect.HashBasedTable;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.collect.Table.Cell;
import com.jcraft.jsch.ChannelSftp;
import com.liugh.base.BusinessException;
import com.liugh.base.Constant;
import com.liugh.base.Result;
import com.liugh.base.RouteRecordResponse;
import com.liugh.base.RouteVendorRatio;
import com.liugh.base.RoutingInfoDTO;
import com.liugh.base.RoutingInfoResponse;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.CountryInfo;
import com.liugh.entity.JXOperatorInfo;
import com.liugh.entity.OPRoutingInfo;
import com.liugh.entity.Quotation;
import com.liugh.entity.RoutingInfo;
import com.liugh.entity.UserInfo;
import com.liugh.entity.WhitelistNum;
import com.liugh.mapper.CountryInfoMapper;
import com.liugh.mapper.CustomerInfoMapper;
import com.liugh.mapper.OPRoutingInfoMapper;
import com.liugh.mapper.RoutingInfoMapper;
import com.liugh.service.IOPRoutingInfoService;
import com.liugh.service.IRedisService;
import com.liugh.service.IRoutingInfoService;
import com.liugh.service.entity.Way;
import com.liugh.service.util.CountryInfoDictCacheManager;
import com.liugh.service.util.CustomerSSIDDictCacheManager;
import com.liugh.service.util.ThirdPartyLoginHelper;
import com.liugh.util.ComUtil;
import com.liugh.util.HttpUtil;
import com.liugh.util.SFTPException;
import com.liugh.util.SFTPInfo;
import com.liugh.util.SFTPUtil;
import com.liugh.util.SocketClient;
import com.liugh.util.SsidLocalCache;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.annotations.TableField;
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
 * @since 2020-04-10
 */
@Service
@Slf4j
public class OPRoutingInfoServiceImpl extends ServiceImpl<OPRoutingInfoMapper, OPRoutingInfo> implements IOPRoutingInfoService {

	@Autowired
	private IRedisService redisService;
	
	@Autowired
	private CountryInfoMapper countryInfoMapper;
	
	@Autowired
	private CustomerInfoMapper customerInfoMapper;
	
	@Autowired
	private OPRoutingInfoMapper routingInfoMapper;
	@Value("${sms.file.path}")
	private String filePath;
	
	private Object sync = new Object();
	
	@Value("${upload.routing.hosts}")
	private String uploadRoutingHosts;
	@Value("${upload.routing.ports}")
	private String uploadRoutingPorts;
	@Value("${upload.routing.passwords}")
	private String uploadRoutingPasswords;
	@Value("${upload.routing.source.dir}")
	private String uploadRoutingSourceDir;
	@Value("${upload.routing.dst.dir}")
	private String uploadRoutingDstDir;
	@Value("${reload.routing.hosts:172.24.52.245}")
	private String reloadRoutingHosts;
	
	@Value("${dingding.notice.url}")
	private String dingdingURl;
	
	
	@Override
	public RoutingInfoResponse queryRoutingInfos(int ossid, String countrySN) {
		try {
			
			String routingKey = ".OPRoutingRelayInfo";
			String senderRoutingKey = ".OPSenderRoutingRelayInfo";
			String backRoutingKey = ".OPBackupRoutingRelayInfo";
			String backSenderRoutingKey = ".OPBackupSenderRoutingRelayInfo";
			String contentRoutingKey = ".OPContentKeywordRoutingRelayInfo";
			String contentReplaceTemplateKey = ".OPContentReplaceTemplateInfo";
			String core1 = "CoreEngine1";
			String core2 = "CoreEngine2";
			String core3 = "CoreEngine3";
			//List<Map<String, Object>> routingOfCore2 = redisService.hmGetAll(core2+routingKey+"_"+ossid);
			//List<Map<String, Object>> routingOfCore3 = redisService.hmGetAll(core3+routingKey+"_"+ossid);
			//<ossid,<prefix, rssid>
			//<ossid,<sender_prefix, rssid>>
			/**
			 *     more SMPP5_SMS_routingInfo.cfg
						#A2PRoutingRelay:(ReplaceContentByTemplate=tpl_A,PhonePrefix=89,Relay=SMS7_SMS)
						A2PContentKeywordRoutingRelay:(PhonePrefix=89,KeywordId=id1, Relay=SMS7_SMS)
						A2PContentKeywordRoutingRelay:(PhonePrefix=89,KeywordId=id2, Relay=SMS7_SMS)
						A2PSenderRoutingRelay:(PhonePrefix=86,Sender=1234;abc,Relay=SMS11_SMS)
						A2PSenderRoutingRelay:(ReplaceContentByTemplate=tpl_A,PhonePrefix=89,Sender=1234;abc,Relay=SMS7_SMS)
						CCBSSID:5
			 * 172.24.52.245:8386> hgetall CoreEngine1.ContentKeywordRoutingRelayInfo_5
									1) "89"
									2) "id2:7|id1:7"
				172.24.52.245:8386> hgetall CoreEngine1.RoutingRelayInfo_9
									1) "all"
									2) "7,8"
									3) "234"
									4) "7"	
				172.24.52.245:8386> hgetall CoreEngine1.SenderRoutingRelayInfo_5
									1) "abc_89"
									2) "7"
									3) "1234_89"
									4) "7"
									5) "1234_86"
									6) "11"
									7) "abc_86"
									8) "11"		
				172.24.52.245:8386> hgetall CoreEngine1.ContentReplaceTemplateInfo_5:7
									1) "89"
									2) "tpl_A"
														
																

			 */
			//1. 获取routinginfo from redis
			
			List<OPRoutingInfo> routingInfosOfCore1 = getAllRoutingInfos(ossid,
					routingKey, senderRoutingKey, contentRoutingKey,
					contentReplaceTemplateKey, core1);
			List<OPRoutingInfo> routingInfosOfCore2 = getAllRoutingInfos(ossid,
					routingKey, senderRoutingKey, contentRoutingKey,
					contentReplaceTemplateKey, core2);
			/*List<RoutingInfo> routingInfosOfCore3 = getAllRoutingInfos(ossid,
					routingKey, senderRoutingKey, contentRoutingKey,
					contentReplaceTemplateKey, core3);*/
			Collections.sort(routingInfosOfCore1);
			Collections.sort(routingInfosOfCore2);
			//Collections.sort(routingInfosOfCore3);
			
			//2. 获取routinginfo from db
			List<OPRoutingInfo> dbRoutings  = this.selectList(new EntityWrapper<OPRoutingInfo>().where("ossid={0} and type!=0", ossid));
			if (dbRoutings != null && !dbRoutings.isEmpty()) {
				Collections.sort(dbRoutings);
			}else {
				this.insertBatch(routingInfosOfCore1);
				dbRoutings  = this.selectList(new EntityWrapper<OPRoutingInfo>().where("ossid={0} and type!=0", ossid));
				if (dbRoutings != null) {
					Collections.sort(dbRoutings);
				}
			}
			List<OPRoutingInfo> showOPList = new ArrayList<>();
			showOPList.addAll(dbRoutings);
			//3. 比较routingInfo值。
			boolean isOperation = false;
			for (int i = 0; i < routingInfosOfCore1.size(); i++) {				
				OPRoutingInfo routingInfo1 = routingInfosOfCore1.get(i);
				if (!routingInfosOfCore2.remove(routingInfo1)) {
					log.error("core1 and core2 routing info is not same. core1:{}, core2:{}", routingInfo1, routingInfosOfCore2);
				}
				if (!dbRoutings.remove(routingInfo1)) {	
					routingInfo1.setStatus(4);
					showOPList.add(routingInfo1);
					log.error("core1 and db routing info is not same. core1:{}, db: {}", routingInfo1, dbRoutings);															
				}				
			}
			
			//4.add not effective dbrouting 
			if (dbRoutings.size()>0) {
				for (int i = 0; i < dbRoutings.size(); i++) {
					OPRoutingInfo abnormalRoutingInfo = dbRoutings.get(i);
					if (abnormalRoutingInfo.getStatus() == 0) {
						//this.deleteById(dbRoutings.get(i).getId());
						abnormalRoutingInfo.setStatus(5);	
						showOPList.add(abnormalRoutingInfo);
					}else {
						routingInfosOfCore1.add(dbRoutings.get(i));
					}					
				}
			}						
			List<RoutingInfoDTO> infos = new ArrayList<RoutingInfoDTO>();
			for (OPRoutingInfo temp : showOPList) {
				List<String> countryCodes = new ArrayList<String>();
				if (StringUtils.isNotBlank(countrySN)) {
					List<CountryInfo> countryList = countryInfoMapper.selectList(new EntityWrapper<CountryInfo>().where("sn={0}", countrySN));
					if (countryList != null && !countryList.isEmpty()) {
						for (CountryInfo countryInfo : countryList) {
							countryCodes.add(countryInfo.getCountryCode());
						}
					}
				}				
				RoutingInfoDTO dto = new RoutingInfoDTO();
				String customerName = (String)CustomerSSIDDictCacheManager.getInstance().get(""+temp.getOssid());
				String vendor = (String)CustomerSSIDDictCacheManager.getInstance().get(""+temp.getRssid());
				dto.setContentKeywordId(temp.getContentKeywordId());
				if(!temp.getType().equals(Constant.NUMBERROUTING)) {
					dto.setCountryCode(String.valueOf(temp.getOpId()/10000));
				}
				
				List<CountryInfo> countryList = countryInfoMapper.selectList(new EntityWrapper<CountryInfo>().where("country_code={0}", String.valueOf(temp.getOpId()/10000)));
				if (countryList != null && !countryList.isEmpty()) {
					dto.setCountryName(countryList.get(0).getName());
				}
				//TODO
				dto.setOpId(temp.getOpId()>=0?temp.getOpId()%10000:-2);
				JXOperatorInfo jxop = (JXOperatorInfo)CountryInfoDictCacheManager.getInstance().get("opid_"+dto.getOpId());
				if(jxop!=null) {
					String name = jxop.getOperatorShortName();
					if(StringUtils.isBlank(name)) {
						name = jxop.getOperatorName();
					}
					dto.setOperatorName(name);
					dto.setCountryName(jxop.getCname());
					dto.setCountryCode(jxop.getCountryCode());
				}
				if(temp.getOpId()%10000 == 0) {
					dto.setOperatorName("所有运营商");
				}
				if(temp.getOpId() == -2) {
					dto.setOperatorName("所有国家所有运营商");
				}
				if (!countryCodes.isEmpty()) {
					if (!countryCodes.contains(dto.getCountryCode())) {
						continue;
					}
				}
				dto.setPriority(temp.getPriority());
				dto.setCustomerName(customerName);
				dto.setId(temp.getId());
				dto.setOssid(temp.getOssid());
				dto.setRatio(temp.getRatio());
				dto.setRssid(temp.getRssid());
				dto.setSender(temp.getSender());
				dto.setType(temp.getType());
				dto.setVendor(vendor);
				dto.setEffect(temp.getStatus());
				infos.add(dto);
			}
			//号码路由合并
			List<RoutingInfoDTO> countryRoutingList = new ArrayList<RoutingInfoDTO>();
			List<RoutingInfoDTO> numberRoutingList = new ArrayList<RoutingInfoDTO>();
			for(RoutingInfoDTO dto : infos) {
				if(StringUtils.isNotBlank(dto.getCountryCode()) && (dto.getCountryCode().length()>6) 
						&& dto.getEffect()!=0) {
					dto.mergeNumberRouting(numberRoutingList);
				}else {
					countryRoutingList.add(dto);
				}
			}
			countryRoutingList.addAll(numberRoutingList);
			Collections.sort(countryRoutingList);
			RoutingInfoResponse response = new RoutingInfoResponse();
			response.setInfos(countryRoutingList);
			return response;
		} catch (Exception e) {
			log.error("queryRoutingInfos throw exception ", e);
		}		
		return null;
	}
	
	@Override
	public RoutingInfoResponse queryNumberRoutingInfos(int ossid, String countrySN) {
		try {
			
			String routingKey = ".OPRoutingRelayInfo";
			String senderRoutingKey = ".OPSenderRoutingRelayInfo";
			String backRoutingKey = ".OPBackupRoutingRelayInfo";
			String backSenderRoutingKey = ".OPBackupSenderRoutingRelayInfo";
			String contentRoutingKey = ".OPContentKeywordRoutingRelayInfo";
			String contentReplaceTemplateKey = ".OPContentReplaceTemplateInfo";
			String core1 = "CoreEngine1";
			String core2 = "CoreEngine2";
			String core3 = "CoreEngine3";
			//List<Map<String, Object>> routingOfCore2 = redisService.hmGetAll(core2+routingKey+"_"+ossid);
			//List<Map<String, Object>> routingOfCore3 = redisService.hmGetAll(core3+routingKey+"_"+ossid);
			//<ossid,<prefix, rssid>
			//<ossid,<sender_prefix, rssid>>
			/**
			 *     more SMPP5_SMS_routingInfo.cfg
						#A2PRoutingRelay:(ReplaceContentByTemplate=tpl_A,PhonePrefix=89,Relay=SMS7_SMS)
						A2PContentKeywordRoutingRelay:(PhonePrefix=89,KeywordId=id1, Relay=SMS7_SMS)
						A2PContentKeywordRoutingRelay:(PhonePrefix=89,KeywordId=id2, Relay=SMS7_SMS)
						A2PSenderRoutingRelay:(PhonePrefix=86,Sender=1234;abc,Relay=SMS11_SMS)
						A2PSenderRoutingRelay:(ReplaceContentByTemplate=tpl_A,PhonePrefix=89,Sender=1234;abc,Relay=SMS7_SMS)
						CCBSSID:5
			 * 172.24.52.245:8386> hgetall CoreEngine1.ContentKeywordRoutingRelayInfo_5
									1) "89"
									2) "id2:7|id1:7"
				172.24.52.245:8386> hgetall CoreEngine1.RoutingRelayInfo_9
									1) "all"
									2) "7,8"
									3) "234"
									4) "7"	
				172.24.52.245:8386> hgetall CoreEngine1.SenderRoutingRelayInfo_5
									1) "abc_89"
									2) "7"
									3) "1234_89"
									4) "7"
									5) "1234_86"
									6) "11"
									7) "abc_86"
									8) "11"		
				172.24.52.245:8386> hgetall CoreEngine1.ContentReplaceTemplateInfo_5:7
									1) "89"
									2) "tpl_A"
														
																

			 */
			//1. 获取routinginfo from redis
			
			List<OPRoutingInfo> routingInfosOfCore1 = getNumberRoutingInfos(ossid,
					routingKey, senderRoutingKey, contentRoutingKey,
					contentReplaceTemplateKey, core1);
			List<OPRoutingInfo> routingInfosOfCore2 = getNumberRoutingInfos(ossid,
					routingKey, senderRoutingKey, contentRoutingKey,
					contentReplaceTemplateKey, core2);			
			Collections.sort(routingInfosOfCore1);
			Collections.sort(routingInfosOfCore2);
			
			//2. 获取routinginfo from db
			List<OPRoutingInfo> dbRoutings  = this.selectList(new EntityWrapper<OPRoutingInfo>().where("ossid={0} and type=0", ossid));
			if (dbRoutings != null && !dbRoutings.isEmpty()) {
				Collections.sort(dbRoutings);
			}else {
				this.insertBatch(routingInfosOfCore1);
				dbRoutings  = this.selectList(new EntityWrapper<OPRoutingInfo>().where("ossid={0} and type=0", ossid));
				if (dbRoutings != null) {
					Collections.sort(dbRoutings);
				}
			}
			List<OPRoutingInfo> showOPList = new ArrayList<>();	
			for(OPRoutingInfo info : dbRoutings) {
				OPRoutingInfo showInfo  = new OPRoutingInfo();
				showInfo.setId(info.getId());
				showInfo.setCountryCode(info.getCountryCode());
				showInfo.setOssid(info.getOssid());
				showInfo.setRssid(info.getRssid());
				showInfo.setStatus(info.getStatus());
				showInfo.setType(info.getType());				
				showOPList.add(showInfo);
			}			
			//3. 比较routingInfo值。
			boolean isOperation = false;
			for (int i = 0; i < routingInfosOfCore1.size(); i++) {
				OPRoutingInfo routingInfo1 = routingInfosOfCore1.get(i);
				log.info("redis routing info: {}", routingInfo1);
				if (!routingInfosOfCore2.remove(routingInfo1)) {
					log.error("core1 and core2 routing info is not same. core1:{}, core2:{}", routingInfo1, routingInfosOfCore2);
				}
				boolean isdbContain = false;
				for(int t = 0; t < dbRoutings.size(); t++) {
					OPRoutingInfo dbrouting = dbRoutings.get(t);
					if(dbrouting.containNumberRouting(routingInfo1)) {
						String num = dbrouting.getCountryCode().replace(routingInfo1.getCountryCode()+";", "");
						log.info("db compare routing info: {}",num);
						if(num.equalsIgnoreCase(dbrouting.getCountryCode())) {
							num = dbrouting.getCountryCode().replace(routingInfo1.getCountryCode(), "");
						}
						dbrouting.setCountryCode(num);
						isdbContain = true;
						break;
					}					
				}
				if(!isdbContain) {
					routingInfo1.setStatus(4);
					showOPList.add(routingInfo1);
					log.error("core1 and db routing info is not same. core1:{}, db: {}", routingInfo1, dbRoutings);															
				}				
			}
			
			//4.add not effective dbrouting 
			for (int i = 0; i < dbRoutings.size(); i++) {
				OPRoutingInfo abnormalRoutingInfo = dbRoutings.get(i);
				log.info("not effective dbrouting {}", abnormalRoutingInfo);
				if (!StringUtils.isBlank(abnormalRoutingInfo.getCountryCode())) {
					for(OPRoutingInfo showInfo : showOPList) {
						if(showInfo.getId() == abnormalRoutingInfo.getId()) {
							if(showInfo.getStatus() == 0) {
								showInfo.setStatus(5);
							}
							
						}
					}
				}				
				/*
				 * if (!StringUtils.isBlank(abnormalRoutingInfo.getCountryCode())) {
				 * //this.deleteById(dbRoutings.get(i).getId());
				 * abnormalRoutingInfo.setStatus(5); showOPList.add(abnormalRoutingInfo); }
				 */					
			}						
			List<RoutingInfoDTO> infos = new ArrayList<RoutingInfoDTO>();
			for (OPRoutingInfo temp : showOPList) {	
				log.info("temp info: {}", temp);
				RoutingInfoDTO dto = new RoutingInfoDTO();
				String customerName = (String)CustomerSSIDDictCacheManager.getInstance().get(""+temp.getOssid());
				String vendor = (String)CustomerSSIDDictCacheManager.getInstance().get(""+temp.getRssid());								
				dto.setCustomerName(customerName);
				dto.setId(temp.getId());
				dto.setOssid(temp.getOssid());
				dto.setRatio(temp.getRatio());
				dto.setRssid(temp.getRssid());
				dto.setSender(temp.getSender());
				dto.setType(temp.getType());
				dto.setVendor(vendor);
				dto.setEffect(temp.getStatus());
				dto.setCountryCode(temp.getCountryCode());
				infos.add(dto);
			}			
			Collections.sort(infos);
			RoutingInfoResponse response = new RoutingInfoResponse();
			response.setInfos(infos);
			return response;
		} catch (Exception e) {
			log.error("queryNumberRoutingInfos throw exception ", e);
		}		
		return null;
	}

	private List<OPRoutingInfo> getAllRoutingInfos(int ossid, String routingKey,
			String senderRoutingKey, String contentRoutingKey,
			String contentReplaceTemplateKey, String core1) throws Exception {
		List<OPRoutingInfo> routingInfos  = new ArrayList<OPRoutingInfo>();
		
		List<OPRoutingInfo> routingInfosOfCore1 = getRoutingInfosFromRedis(ossid, routingKey, core1, Constant.ROUTING);
		
		List<OPRoutingInfo> senderRoutingInfos1 = getSenderRoutingInfoFromRedis(
				ossid, senderRoutingKey, core1, Constant.SENDERROUTING);
		
		List<OPRoutingInfo> contentRoutingInfos1 = getContentRoutingInfoFromRedis(
				ossid, contentRoutingKey, core1, Constant.CONTENTKEYWORDROUTING);
		
		routingInfos.addAll(routingInfosOfCore1);
		routingInfos.addAll(senderRoutingInfos1);
		routingInfos.addAll(contentRoutingInfos1);
		
		for(int i =1; i<20; i++) {			
			List<OPRoutingInfo> routingInfosOfCoreTemp = getRoutingInfosFromRedis(ossid, ".OPBackupRoutingRelayInfo"+i, core1, i*3+Constant.BACKUPOPROUTING);			
			
			List<OPRoutingInfo> senderRoutingInfosTemp = getSenderRoutingInfoFromRedis(
					ossid, ".OPBackupSenderRoutingRelayInfo"+i, core1, i*3+Constant.BACKUPOPSENDERROUTING);
			
			List<OPRoutingInfo> contentRoutingInfosTemp = getContentRoutingInfoFromRedis(
					ossid, ".OPBackupContentKeywordRoutingRelayInfo"+i, core1, i*3+Constant.BACKUPOPCONTENTKEYWORDROUTING);
		    log.debug("backup op routing query result, {},{},{}",routingInfosOfCoreTemp, senderRoutingInfosTemp, contentRoutingInfosTemp);
			routingInfos.addAll(routingInfosOfCoreTemp);
			routingInfos.addAll(senderRoutingInfosTemp);
			routingInfos.addAll(contentRoutingInfosTemp);
		}
		
		List<OPRoutingInfo> routingInfosOfCoreTemp = getRoutingInfosFromRedis(ossid, ".OPBackupRoutingRelayInfo", core1, Constant.BACKUPOPROUTING);
		
		List<OPRoutingInfo> senderRoutingInfosTemp = getSenderRoutingInfoFromRedis(
				ossid, ".OPBackupSenderRoutingRelayInfo", core1, Constant.BACKUPOPSENDERROUTING);
		
		List<OPRoutingInfo> contentRoutingInfosTemp = getContentRoutingInfoFromRedis(
				ossid, ".OPBackupContentKeywordRoutingRelayInfo", core1, Constant.BACKUPOPCONTENTKEYWORDROUTING);
		
		routingInfos.addAll(routingInfosOfCoreTemp);
		routingInfos.addAll(senderRoutingInfosTemp);
		routingInfos.addAll(contentRoutingInfosTemp);
		//OP 路由没有二次路由，所以不去获取二次路由
		/*
		 * routingInfosOfCoreTemp = getRoutingInfosFromRedis(ossid,
		 * ".SecRoutingRelayInfo", core1, Constant.SECONDOPROUTING);
		 * 
		 * senderRoutingInfosTemp = getSenderRoutingInfoFromRedis( ossid,
		 * ".SecSenderRoutingRelayInfo", core1, Constant.SECONDOPSENDERROUTING);
		 * 
		 * contentRoutingInfosTemp = getContentRoutingInfoFromRedis( ossid,
		 * ".SecContentKeywordRoutingRelayInfo", core1,
		 * Constant.SECONDOPCONTENTKEYWORDROUTING);
		 * 
		 * routingInfos.addAll(routingInfosOfCoreTemp);
		 * routingInfos.addAll(senderRoutingInfosTemp);
		 * routingInfos.addAll(contentRoutingInfosTemp);
		 */
		return routingInfos;
	}
	
	private List<OPRoutingInfo> getNumberRoutingInfos(int ossid, String routingKey,
			String senderRoutingKey, String contentRoutingKey,
			String contentReplaceTemplateKey, String core1) throws Exception {
		List<OPRoutingInfo> routingInfos  = new ArrayList<OPRoutingInfo>();		
		List<OPRoutingInfo> routingInfosOfNumCore1 = getRoutingInfosFromRedis(ossid, ".NumberRoutingRelayInfo", core1, Constant.NUMBERROUTING);		
		routingInfos.addAll(routingInfosOfNumCore1);						
		return routingInfos;
	}

	private List<OPRoutingInfo> getContentRoutingInfoFromRedis(int ossid,
			String contentRoutingKey, String core1, int routingType) throws Exception {
		List<Map<String, Object>> contentRoutingOfCore1 = redisService.hmGetAll("routingInfo"+core1+contentRoutingKey+"_"+ossid);			
		List<Map<String, Object>> contentRoutingOfCore2 = redisService.hmGetAll2("routingInfo"+core1+contentRoutingKey+"_"+ossid);			
		List<Map<String, Object>> contentRoutingOfCore = new ArrayList<>();
		contentRoutingOfCore.addAll(contentRoutingOfCore1);
		contentRoutingOfCore.addAll(contentRoutingOfCore2);
		List<OPRoutingInfo> contentRoutingInfos  = new ArrayList<OPRoutingInfo>();
		if (contentRoutingOfCore!=null && !contentRoutingOfCore.isEmpty()) {
			for (Map<String, Object> map : contentRoutingOfCore) {
				if (map != null && !map.isEmpty()) {
					for (Map.Entry<String, Object> entry: map.entrySet()) {
						String countryCode = entry.getKey();
						String value = String.valueOf(entry.getValue());
						//"id2:7,8|id1:7"
						String[] countryCodes = countryCode.split("_");
						String[] rssidArray = value.trim().split(",");
						for (int i = 0; i < rssidArray.length; i++) {								
							OPRoutingInfo info = new OPRoutingInfo();
							info.setOssid(ossid);
							String[] rssidRatio = rssidArray[i].split(":");
							info.setRssid(Integer.parseInt(rssidRatio[0].trim()));
							if (rssidRatio.length>1) {
								info.setRatio(Integer.parseInt(rssidRatio[1].trim()));
							}else {
								info.setRatio(100);
							}								
							info.setContentKeywordId(countryCodes[1]);
							info.setOpId(Integer.parseInt(countryCodes[0]));
							info.setPriority(Integer.parseInt(countryCodes[2]));							
							info.setType(routingType);						
							contentRoutingInfos.add(info);
						}							
					}
				}
			}
		}
		return contentRoutingInfos;
	}

	private List<OPRoutingInfo> getSenderRoutingInfoFromRedis(int ossid,
			String senderRoutingKey, String core1, int routingType) throws Exception {
		List<Map<String, Object>> senderRoutingOfCore1 = redisService.hmGetAll("routingInfo"+core1+senderRoutingKey+"_"+ossid);			
		List<Map<String, Object>> senderRoutingOfCore2 = redisService.hmGetAll2("routingInfo"+core1+senderRoutingKey+"_"+ossid);			
		List<Map<String, Object>> senderRoutingOfCore = new ArrayList<>();
		senderRoutingOfCore.addAll(senderRoutingOfCore1);
		senderRoutingOfCore.addAll(senderRoutingOfCore2);
		List<OPRoutingInfo> senderRoutingInfos  = new ArrayList<OPRoutingInfo>();
		if (senderRoutingOfCore!=null && !senderRoutingOfCore.isEmpty()) {
			for (Map<String, Object> map : senderRoutingOfCore) {
				if (map != null && !map.isEmpty()) {
					for (Map.Entry<String, Object> entry: map.entrySet()) {
						String senderCountryCode = entry.getKey();
						String value = String.valueOf(entry.getValue());
						String[] senderCountryCodes = senderCountryCode.split("_");
						String[] rssids = value.split(",");
						for (String rssid : rssids) {
							OPRoutingInfo info = new OPRoutingInfo();
							info.setOssid(ossid);
							String[] rssidRatio = rssid.split(":");
							info.setRssid(Integer.parseInt(rssidRatio[0].trim()));
							if (rssidRatio.length>1) {
								info.setRatio(Integer.parseInt(rssidRatio[1].trim()));
							}else {
								info.setRatio(100);
							}
							info.setOpId(Integer.parseInt(senderCountryCodes[0]));
							info.setPriority(Integer.parseInt(senderCountryCodes[2]));
							info.setSender(senderCountryCodes[1]);							
							info.setType(routingType);	
							senderRoutingInfos.add(info);
						}							
					}
				}
			}
		}
		return senderRoutingInfos;
	}

	private List<OPRoutingInfo> getRoutingInfosFromRedis(int ossid,
			String routingKey, String core1, int routingType) throws Exception{
		List<Map<String, Object>> routingOfCore2 = redisService.hmGetAll("routingInfo"+core1+routingKey+"_"+ossid);
		List<Map<String, Object>> routingOfCore3 = redisService.hmGetAll2("routingInfo"+core1+routingKey+"_"+ossid);
		List<Map<String, Object>> routingOfCore1 = new ArrayList<>();
		if(routingOfCore2!=null && routingOfCore3!=null && routingOfCore3.size()==routingOfCore2.size()) {
			routingOfCore1.addAll(routingOfCore2);			
		}else {
			routingOfCore1.addAll(routingOfCore2);
			routingOfCore1.addAll(routingOfCore3);
		}
		
		List<OPRoutingInfo> routingInfosOfCore1 = new ArrayList<OPRoutingInfo>();
		if (routingOfCore1!=null && !routingOfCore1.isEmpty()) {
			for (Map<String, Object> map : routingOfCore1) {
				if (map != null && !map.isEmpty()) {
					for (Map.Entry<String, Object> entry: map.entrySet()) {
						String op_priority = entry.getKey();
						String value = String.valueOf(entry.getValue());
						String[] rssids = value.split(",");
						for (String rssid : rssids) {
							OPRoutingInfo info = new OPRoutingInfo();
							info.setOssid(ossid);
							String[] rssidRatio = rssid.split(":");
							info.setRssid(Integer.parseInt(rssidRatio[0].trim()));
							if (rssidRatio.length>1) {
								info.setRatio(Integer.parseInt(rssidRatio[1].trim()));
							}else {
								info.setRatio(100);
							}
							if(0 == routingType) {
								info.setCountryCode(op_priority.split("_")[0]);
							}else {
								int operatorId = Integer.parseInt(op_priority.split("_")[0]);
								info.setOpId(operatorId);
							}
							
							int priority = Integer.parseInt(op_priority.split("_")[1]);
							
							info.setPriority(priority);
							info.setType(routingType);	
							routingInfosOfCore1.add(info);
						}							
					}
				}
			}
		}
		return routingInfosOfCore1;
	}

	@Override
	public RoutingInfoResponse queryRoutingInfosWithCountryCode(String customer,
			String country, String countryCode) {
		
		List<OPRoutingInfo> dbRoutings = null;	
		if (StringUtils.isBlank(countryCode) && StringUtils.isNotBlank(country)) {
			List<CountryInfo> countryList = countryInfoMapper.selectList(new EntityWrapper<CountryInfo>().where("sn={0}", country));
			if (countryList != null && !countryList.isEmpty()) {
				dbRoutings = new ArrayList<OPRoutingInfo>();
				for (CountryInfo countryInfo : countryList) {
					if (StringUtils.isNotBlank(countryInfo.getCountryCode())) {
						List<OPRoutingInfo> temp = this.selectList(new EntityWrapper<OPRoutingInfo>().where("ossid={0} and country_code={1}", customer, countryInfo.getCountryCode()));			
					    dbRoutings.addAll(temp);
					}
				}				
			}
		}else{
			dbRoutings  = this.selectList(new EntityWrapper<OPRoutingInfo>().where("ossid={0}", customer));
		}
		Collections.sort(dbRoutings);
		List<RoutingInfoDTO> infos = new ArrayList<RoutingInfoDTO>();
		for (OPRoutingInfo temp : dbRoutings) {
			RoutingInfoDTO dto = new RoutingInfoDTO();
			String customerName = (String)CustomerSSIDDictCacheManager.getInstance().get(""+temp.getOssid());
			String vendor = (String)CustomerSSIDDictCacheManager.getInstance().get(""+temp.getRssid());
			dto.setContentKeywordId(temp.getContentKeywordId());
			dto.setCountryCode(temp.getCountryCode());
			List<CountryInfo> countryList = countryInfoMapper.selectList(new EntityWrapper<CountryInfo>().where("country_code={0}", temp.getCountryCode()));
			if (countryList != null && !countryList.isEmpty()) {
				dto.setCountryName(countryList.get(0).getName());
			}			
			//TODO
			dto.setOpId(temp.getOpId()>0?temp.getOpId()%10000:-2);
			if(temp.getOpId() == -2) {
				dto.setOperatorName("所有国家所有运营商");
			}
			dto.setPriority(temp.getPriority());
			dto.setCustomerName(customerName);
			dto.setId(temp.getId());
			dto.setOssid(temp.getOssid());
			dto.setRatio(temp.getRatio());
			dto.setRssid(temp.getRssid());
			dto.setSender(temp.getSender());
			dto.setType(temp.getType());
			dto.setVendor(vendor);
			dto.setEffect(temp.getStatus());
		}
		RoutingInfoResponse response = new RoutingInfoResponse();
		response.setInfos(infos);
		return response;
	}

	@Override
	public Result editRouting(AdminInfo admin, JSONObject request)
			{
		synchronized (sync) {			
			if (SsidLocalCache.routingFlagCache.getIfPresent(Constant.ROUTING_IS_CHANGING) != null) {
				log.warn("the routing is changing, so the request should not be execute, request is: {}", request);
				return Result.ROUTING_IS_CHANGING;
			}
			
			try {
				SsidLocalCache.routingFlagCache.put(Constant.ROUTING_IS_CHANGING, "true");
				int ossid= request.getIntValue("ossid");
				int rssid= request.getIntValue("rssid");
				int id= request.getIntValue("id");
				int ratio= request.getIntValue("ratio");
				int type= request.getIntValue("type");
				int opid= request.getIntValue("opId");
			    String countryCode = request.getString("countryCode");
			    String sender = request.getString("sender");
			    String customerName = request.getString("customerName");
			    String contentKeywordId = request.getString("contentKeywordid");
			    String customerunit = request.getString("customerunit");
			    String dcunit = request.getString("dcunit");
			    String number = request.getString("phonenumber");
			    //不能删除没有生效的路由记录
			    //this.delete(new EntityWrapper<OPRoutingInfo>().where("status!=0"));
			    			    
			    int status = 2;
			    OPRoutingInfo old = null;
			    if (id!=0) {
			    	status =1;
			    	old = this.selectById(id);
				}	
			    
			    if (old == null) {
			    	OPRoutingInfo routing = null;
			    	routing = this.selectOne(new EntityWrapper<OPRoutingInfo>().
							where("ossid={0} and country_code={1} and type={2} and rssid={3}", ossid, countryCode, old.getType(), old.getRssid()));							
					if(routing != null) {
						routing.setStatus(1);					
						routing.setContentKeywordId(contentKeywordId);
						routing.setCountryCode(countryCode);
						if(type==0 && StringUtils.isNoneBlank(number)) {
							String tempNumber = number.trim().replaceAll(";", "1");
							if(!isInteger(tempNumber)) {
								throw new Exception();
							}else {
								number = number.trim();
								routing.setCountryCode(number);
							}
						}
						routing.setOssid(ossid);
						routing.setRatio(ratio);
						routing.setRssid(rssid);
						routing.setSender(sender);
						routing.setType(type);							
					    this.updateById(routing);
					}			    	
				}else {
					old.setContentKeywordId(contentKeywordId);
					//old.setCountryCode(countryCode);
					if(type==0 && StringUtils.isNoneBlank(number)) {
						String tempNumber = number.trim().replaceAll(";", "1");
						if(!isInteger(tempNumber)) {
							throw new Exception();
						}else {
							number = number.trim();
							old.setCountryCode(number);
						}
					}
					old.setOssid(ossid);
					old.setRatio(ratio);
					old.setRssid(rssid);
					old.setSender(sender);
					old.setType(type);	
					old.setStatus(status);
					if(opid == 0) {
				    	Set<JXOperatorInfo> set = (Set<JXOperatorInfo>)CountryInfoDictCacheManager.getInstance().get("opid_"+countryCode);
				        if(set!=null) {
				        	for(JXOperatorInfo setinfo: set) {
				        		opid = Integer.parseInt(setinfo.getCountryCode())*10000;
				        	}
				        }
				    }else {
				    	JXOperatorInfo jxop = (JXOperatorInfo)CountryInfoDictCacheManager.getInstance().get("opid_"+opid);				
						if(jxop!=null) {
							opid = Integer.parseInt(jxop.getCountryCode())*10000+opid;
						}
				    }
					old.setOpId(opid);
				    this.updateById(old);
				}			    			    				   			    
			} catch (Exception e) {
				log.error("edit routing throw exception, ",e);
				return Result.ROUTING_UPLOAD_ERROR;
			}finally {
				SsidLocalCache.routingFlagCache.invalidateAll();
			}			
		    
		    return Result.SUCCESS;
		}
		
	}
	
	@Override
	public Result addRouting(AdminInfo admin, JSONObject request)
			{
		synchronized (sync) {			
			if (SsidLocalCache.routingFlagCache.getIfPresent(Constant.ROUTING_IS_CHANGING) != null) {
				log.warn("the routing is changing, so the request should not be execute, request is: {}", request);
				return Result.ROUTING_IS_CHANGING;
			}
			
			try {
				SsidLocalCache.routingFlagCache.put(Constant.ROUTING_IS_CHANGING, "true");
				int ossid= request.getIntValue("customer");
				int rssid= request.getIntValue("dc");
				int ratio= request.getIntValue("ratio");
				int type= request.getIntValue("routingType");
				int opid= request.getIntValue("opId");
				int priority= request.getIntValue("priority");
			    String countryCode = request.getString("country");
			    String sender = request.getString("sender");
			    String contentKeywordId = request.getString("contentKeywordid");
			    String number = request.getString("phonenumber");
			    if(ossid==0 ||rssid==0 || ratio == 0 ||type == 0) {
			    	log.error("add parameter failed, {}", ossid, rssid, ratio, type);
					return Result.ROUTING_UPLOAD_ERROR;
			    }
			    int status = 2;
			    OPRoutingInfo info = new OPRoutingInfo();			    
				info.setContentKeywordId(contentKeywordId);
				//info.setCountryCode(countryCode);
				if(type==0 && StringUtils.isNoneBlank(number)) {
					String tempNumber = number.trim().replaceAll(";", "1");
					if(!isInteger(tempNumber)) {
						throw new Exception();
					}else {
						number = number.trim();
						info.setCountryCode(number);
					}
				}			    
			    info.setOssid(ossid);
			    info.setRatio(ratio);
			    info.setRssid(rssid);
			    info.setSender(sender);
			    info.setType(type);	
			    info.setStatus(status);
			    if(opid == 0) {
			    	Set<JXOperatorInfo> set = (Set<JXOperatorInfo>)CountryInfoDictCacheManager.getInstance().get("opInfo_"+countryCode);
			        if(set!=null) {
			        	for(JXOperatorInfo setinfo: set) {
			        		opid = Integer.parseInt(setinfo.getCountryCode())*10000;
			        	}
			        }
			    }else {
			    	JXOperatorInfo jxop = (JXOperatorInfo)CountryInfoDictCacheManager.getInstance().get("opid_"+opid);				
					if(jxop!=null) {
						opid = Integer.parseInt(jxop.getCountryCode())*10000+opid;
					}
			    }			   
			    info.setOpId(opid);
			    info.setPriority(priority);
			    this.insertOrUpdate(info);							    			    				   		    			    			    
			} catch (Exception e) {
				log.error("add routing throw exception, ",e);
				return Result.ROUTING_UPLOAD_ERROR;
			}finally {
				SsidLocalCache.routingFlagCache.invalidateAll();
			}			
		    
		    return Result.SUCCESS;
		}
		
	}
	
	@Override
	public Result insertNumRouting(AdminInfo admin, MultipartFile file, String msisdn, int customer, int dc ) {
		if (SsidLocalCache.routingFlagCache.getIfPresent(Constant.ROUTING_IS_CHANGING) != null) {
			log.warn("the routing is changing, so the request should not be execute, request is: {}", admin);
			return Result.ROUTING_IS_CHANGING;
		}
		log.info("admin {} insert insertNumRouting file {} or msisdn {}", admin.getUsername(), file.getName(), msisdn);
		try {
			if (StringUtils.isBlank(msisdn) && file.isEmpty()) {
				throw new BusinessException("号码和号码文件不能同时为空");
			}
			
			if (StringUtils.isNotBlank(msisdn) && !file.isEmpty()) {
				throw new BusinessException("号码和号码文件不能同时有值");
			}
			
			if (StringUtils.isNotBlank(msisdn) && msisdn.contains(",")) {
				throw new BusinessException("号码必须以;分割");
			}
			String prefix="";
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
		            		return Result.ROUTING_UPLOAD_ERROR;
		            	}
		            	prefix = num.substring(0,2);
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
			            		return Result.ROUTING_UPLOAD_ERROR;
			            	}
			            	prefix = recipient.substring(0,2);
							numList.add(recipient);
						}					
		            }	            
				}
			}
			prefix = prefix+"%";
			List<OPRoutingInfo> dbRoutings  = this.selectList(new EntityWrapper<OPRoutingInfo>().where("ossid={0} and type=0 and rssid={1} and country_code like '"+prefix+"'", customer, dc));
			StringBuilder numbd = new StringBuilder();
			for(String num : numList){
				boolean iscontain = false;
				if(dbRoutings!=null && !dbRoutings.isEmpty()) {
					for(OPRoutingInfo info: dbRoutings) {
						if(info.getCountryCode().contains(num)) {
							iscontain = true;
							break;
						}
					}
				}
				if(!iscontain) {
					numbd.append(num).append(";");					
				}
			}
			
			if(dbRoutings!=null && !dbRoutings.isEmpty()) {
				OPRoutingInfo dbRouting = dbRoutings.get(0);
				dbRouting.setCountryCode(numbd.toString()+dbRouting.getCountryCode());
				dbRouting.setStatus(2);
				this.insertOrUpdate(dbRouting);
			}else {
				OPRoutingInfo dbRouting = new OPRoutingInfo();
				dbRouting.setCountryCode(numbd.substring(0, numbd.length()-1));
				dbRouting.setOssid(customer);
				dbRouting.setRssid(dc);
				dbRouting.setPriority(1);
				dbRouting.setType(0);
				dbRouting.setRatio(100);
				dbRouting.setStatus(2);
				this.insertOrUpdate(dbRouting);
			}						
		} catch (Exception e) {
			log.error("add routing throw exception, ",e);
			return Result.ROUTING_UPLOAD_ERROR;
		}finally {
			SsidLocalCache.routingFlagCache.invalidateAll();
		}			
	    
	    return Result.SUCCESS;	
		
	}
	
	@Override
	public Result editNumRouting(AdminInfo admin, JSONObject request){
		synchronized (sync) {			
			if (SsidLocalCache.routingFlagCache.getIfPresent(Constant.ROUTING_IS_CHANGING) != null) {
				log.warn("the routing is changing, so the request should not be execute, request is: {}", request);
				return Result.ROUTING_IS_CHANGING;
			}
			
			try {
				SsidLocalCache.routingFlagCache.put(Constant.ROUTING_IS_CHANGING, "true");
				int ossid= request.getIntValue("ossid");
				int rssid= request.getIntValue("rssid");
				int id= request.getIntValue("id");
				
			    
			    int status = 2;
			    OPRoutingInfo old = null;
			    if (id!=0) {
			    	status =1;
			    	old = this.selectById(id);
				}else {
					return Result.ROUTING_UPLOAD_ERROR;
				}	
			    
			    if (old == null) {
			    	return Result.ROUTING_UPLOAD_ERROR;		    	
				}else {					
					old.setOssid(ossid);					
					old.setRssid(rssid);					
					old.setStatus(status);					
				    this.updateById(old);
				}			    			    				   			    
			} catch (Exception e) {
				log.error("edit num routing throw exception, ",e);
				return Result.ROUTING_UPLOAD_ERROR;
			}finally {
				SsidLocalCache.routingFlagCache.invalidateAll();
			}			
		    
		    return Result.SUCCESS;
		}		
	}
	
	@Override
	public Result deleteNumRouting(AdminInfo admin, String number, int ossid)
	{
		synchronized (sync) {			
			if (SsidLocalCache.routingFlagCache.getIfPresent(Constant.ROUTING_IS_CHANGING) != null) {
				log.warn("the routing is changing, so the request should not be execute, request is: {}", ossid);
				return Result.ROUTING_IS_CHANGING;
			}
			try {
				SsidLocalCache.routingFlagCache.put(Constant.ROUTING_IS_CHANGING, "true");	
				String msisdn = "%"+number+"%";
				List<OPRoutingInfo> olds = this.selectList(new EntityWrapper<OPRoutingInfo>().
						where("ossid={0} and country_code like '"+msisdn+"' ", ossid));
				if(olds!=null) {
					for(OPRoutingInfo old : olds) {
						old.setStatus(1);
						String cc = old.getCountryCode();
						String c1 = cc.replace(";"+number, "");
						if(c1.equalsIgnoreCase(cc)) {
							c1 = cc.replace(number+";", "");
							if(c1.equalsIgnoreCase(cc)) {
								c1 = cc.replace(number, "");
							}							
						}
						old.setCountryCode(c1);
						this.updateById(old);
					}
					
				}		    			    
			} catch (Exception e) {
				log.error("edit routing throw exception, ",e);
				return Result.ROUTING_UPLOAD_ERROR;
			}finally {
				SsidLocalCache.routingFlagCache.invalidateAll();
			}			
		    
		    return Result.SUCCESS;
		}
	}

	private void doWriteRoutingToFile(int ossid, String customerName) throws Exception {
		String src = uploadRoutingSourceDir+File.separator+customerName+"_OP_routingInfo.cfg";
		File file =new File(src);
		List<String> lines = new ArrayList<String>();
		lines.add("CCBSSID:"+ossid);
		queryRecord(ossid, lines);			
		FileUtils.writeLines(file, "UTF-8", lines, false);		
		uploadRoutingFile(customerName, src);
		routingInfoMapper.delete(new EntityWrapper<OPRoutingInfo>().eq("ossid", ossid).eq("status", 3).ne("type", 0));
		routingInfoMapper.updateStatus(ossid);
	}

	private void queryRecord(int ossid, List<String> lines) {		
		buildRoutingRecord(ossid, lines);				
	}

	private void buildRoutingRecord(int ossid, List<String> lines) {
		List<OPRoutingInfo> dbRoutings = this.selectList(new EntityWrapper<OPRoutingInfo>().where("ossid={0} and type!=0 and status!=3", ossid));					
		if (dbRoutings == null || dbRoutings.isEmpty()) {
			return ;
		}
		Collections.sort(dbRoutings);		
		//<ossid, opid, <keyword, priority, rssids>>
		HashBasedTable<String,Integer,HashBasedTable<String,Integer,String>> customeropRoutingTable= HashBasedTable.create();
		for(OPRoutingInfo opRouting: dbRoutings) {
			Integer outputOpId = opRouting.getOpId();
			HashBasedTable<String,Integer,String> tableValue = customeropRoutingTable.get(opRouting.getType()+"_"+opRouting.getOssid(), outputOpId);
			if(tableValue == null) {
				tableValue = HashBasedTable.create();
				customeropRoutingTable.put(opRouting.getType()+"_"+opRouting.getOssid(), outputOpId, tableValue);
			}
			if(opRouting.getType() == 0) {
				String routingValue = tableValue.get(opRouting.getCountryCode(), opRouting.getPriority());
				if(StringUtils.isNoneBlank(routingValue)) {
					tableValue.put(opRouting.getCountryCode(), opRouting.getPriority(), routingValue+","+opRouting.getRssid()+":"+opRouting.getRatio());
				}else {
					if(opRouting.getRatio()<100) {
						tableValue.put(opRouting.getCountryCode(), opRouting.getPriority(), opRouting.getRssid()+":"+opRouting.getRatio());
					}else {
						tableValue.put(opRouting.getCountryCode(), opRouting.getPriority(), ""+opRouting.getRssid());
					}					
				}
			}
			switch (opRouting.getType()%3) {			
			case 2:
				String routingValue = tableValue.get(opRouting.getContentKeywordId(), opRouting.getPriority());
				if(StringUtils.isNoneBlank(routingValue)) {
					tableValue.put(opRouting.getContentKeywordId(), opRouting.getPriority(), routingValue+","+opRouting.getRssid()+":"+opRouting.getRatio());
				}else {
					if(opRouting.getRatio()<100) {
						tableValue.put(opRouting.getContentKeywordId(), opRouting.getPriority(), opRouting.getRssid()+":"+opRouting.getRatio());
					}else {
						tableValue.put(opRouting.getContentKeywordId(), opRouting.getPriority(), ""+opRouting.getRssid());
					}
					
				}				
				break;
			case 1:
				routingValue = tableValue.get(opRouting.getSender(), opRouting.getPriority());
				if(StringUtils.isNoneBlank(routingValue)) {
					tableValue.put(opRouting.getSender(), opRouting.getPriority(), routingValue+","+opRouting.getRssid()+":"+opRouting.getRatio());
				}else {
					if(opRouting.getRatio()<100) {
						tableValue.put(opRouting.getSender(), opRouting.getPriority(), opRouting.getRssid()+":"+opRouting.getRatio());
					}else {
						tableValue.put(opRouting.getSender(), opRouting.getPriority(), ""+opRouting.getRssid());
					}
					
				}		
				break;
			case 0:
				routingValue = tableValue.get(""+opRouting.getOpId(), opRouting.getPriority());
				if(StringUtils.isNoneBlank(routingValue)) {
					tableValue.put(""+opRouting.getOpId(), opRouting.getPriority(), routingValue+","+opRouting.getRssid()+":"+opRouting.getRatio());
				}else {
					if(opRouting.getRatio()<100) {
						tableValue.put(""+opRouting.getOpId(), opRouting.getPriority(), opRouting.getRssid()+":"+opRouting.getRatio());
					}else {
						tableValue.put(""+opRouting.getOpId(), opRouting.getPriority(), ""+opRouting.getRssid());
					}
					
				}
				break;
			default:
				break;
			}
			
		}
		for (Cell<String,Integer,HashBasedTable<String,Integer,String>> cell : customeropRoutingTable.cellSet()) {
			/**more SMPP5_SMS_routingInfo.cfg
			#A2POPSenderRoutingRelay:(Opid=910000,Sender=123456,Priority=30,Relay=20)
			#A2PNumberRoutingRelay:(Number=919276061567;919276061565;919276061562,Priority=10,Relay=89)
			#A2POPRoutingRelay:(Opid=910000,Priority=30,Relay=89)
			#A2POPRoutingRelay:(Opid=-2,Priority=30,Relay=28)
			A2POPRoutingRelay:(Opid=910246,Priority=10,Relay=5:80,30:20)
			A2POPBackupRoutingRelay:(Opid=910246,Priority=30,Relay=5:80,30:120)
			A2POPBackupRoutingRelay:(Opid=810000,Priority=30,Relay=28)
			#A2POPBackupRoutingRelay:(Opid=-2,Priority=90,Relay=89)
			#A2POPBackupSenderRoutingRelay:(Opid=-2,Sender=123456;345678,Priority=30,Relay=28)
			A2POPBackupSenderRoutingRelay:(Opid=910246,Sender=123456;345678,Priority=30,Relay=30)
			#A2POPBackupSenderRoutingRelay:(Opid=910000,Sender=123456;345678,Priority=10,Relay=89)
			#A2POPBackupSenderRoutingRelay:(Opid=-2,Sender=123456;345678,Priority=10,Relay=28)
			#A2POPSenderRoutingRelay:(Opid=910245,Sender=123456,Priority=5,Relay=5:50,30:50)
			#A2POPContentKeywordRoutingRelay:(Opid=-2,KeywordId=id6,Priority=30,Relay=30)
			A2POPContentKeywordRoutingRelay:(Opid=910000,KeywordId=id2,Priority=30,Relay=20)
			#A2POPBackupContentKeywordRoutingRelay:(Opid=910245,KeywordId=id6,Priority=2,Relay=5:50,30:50)
			A2POPBackupContentKeywordRoutingRelay2:(Opid=10245,KeywordId=id6,Priority=10,Relay=89)
			A2POPBackupContentKeywordRoutingRelay:(Opid=910245,KeywordId=id6,Priority=2,Relay=30:50)
			**/				
			String rowKey = cell.getRowKey();
			int opId = cell.getColumnKey();
			
			HashBasedTable<String,Integer,String> routingCell = cell.getValue();
			for(Cell<String,Integer,String> cellValue : routingCell.cellSet()) {
				StringBuilder builder = new StringBuilder();
				String valueRowKey = cellValue.getRowKey();
				int pority = cellValue.getColumnKey();
				String routingRssid = cellValue.getValue();
				String[]array = rowKey.split("_");					
				switch (array[0]) {
				case "0":
					builder.append("A2PNumberRoutingRelay:(");
					builder.append("Number="+valueRowKey).append(",");
					break;
				case "1":
					builder.append("A2POPSenderRoutingRelay:(");
					builder.append("Opid="+opId).append(",");
					builder.append("Sender="+valueRowKey).append(",");
					break;
				case "2":
					builder.append("A2POPContentKeywordRoutingRelay:(");
					builder.append("Opid="+opId).append(",");
					builder.append("KeywordId="+valueRowKey).append(",");
					break;
				case "3":
					builder.append("A2POPRoutingRelay:(");
					builder.append("Opid="+opId).append(",");
					break;
				case "4":
					builder.append("A2POPBackupSenderRoutingRelay:(");
					builder.append("Opid="+opId).append(",");
					builder.append("Sender="+valueRowKey).append(",");
					break;
				case "5":
					builder.append("A2POPBackupContentKeywordRoutingRelay:(");
					builder.append("Opid="+opId).append(",");
					builder.append("KeywordId="+valueRowKey).append(",");
					break;
				case "6":
					builder.append("A2POPBackupRoutingRelay:(");
					builder.append("Opid="+opId).append(",");
					break;
				case "7":
					builder.append("A2POPBackupSenderRoutingRelay1:(");
					builder.append("Opid="+opId).append(",");
					builder.append("Sender="+valueRowKey).append(",");
					break;
				case "8":
					builder.append("A2POPBackupContentKeywordRoutingRelay1:(");
					builder.append("Opid="+opId).append(",");
					builder.append("KeywordId="+valueRowKey).append(",");
					break;
				case "9":
					builder.append("A2POPBackupRoutingRelay1:(");
					builder.append("Opid="+opId).append(",");
					break;
				case "10":
					builder.append("A2POPBackupSenderRoutingRelay2:(");
					builder.append("Opid="+opId).append(",");
					builder.append("Sender="+valueRowKey).append(",");
					break;
				case "11":
					builder.append("A2POPBackupContentKeywordRoutingRelay2:(");
					builder.append("Opid="+opId).append(",");
					builder.append("KeywordId="+valueRowKey).append(",");
					break;
				case "12":
					builder.append("A2POPBackupRoutingRelay2:(");
					builder.append("Opid="+opId).append(",");
					break;
				case "13":
					builder.append("A2POPBackupSenderRoutingRelay3:(");
					builder.append("Opid="+opId).append(",");
					builder.append("Sender="+valueRowKey).append(",");
					break;
				case "14":
					builder.append("A2POPBackupContentKeywordRoutingRelay3:(");
					builder.append("Opid="+opId).append(",");
					builder.append("KeywordId="+valueRowKey).append(",");
					break;
				case "15":
					builder.append("A2POPBackupRoutingRelay3:(");
					builder.append("Opid="+opId).append(",");
					break;
				case "16":
					builder.append("A2POPBackupSenderRoutingRelay4:(");
					builder.append("Opid="+opId).append(",");
					builder.append("Sender="+valueRowKey).append(",");
					break;
				case "17":
					builder.append("A2POPBackupContentKeywordRoutingRelay4:(");
					builder.append("Opid="+opId).append(",");
					builder.append("KeywordId="+valueRowKey).append(",");
					break;
				case "18":
					builder.append("A2POPBackupRoutingRelay4:(");
					builder.append("Opid="+opId).append(",");
					break;
				case "19":
					builder.append("A2POPBackupSenderRoutingRelay5:(");
					builder.append("Opid="+opId).append(",");
					builder.append("Sender="+valueRowKey).append(",");
					break;
				case "20":
					builder.append("A2POPBackupContentKeywordRoutingRelay5:(");
					builder.append("Opid="+opId).append(",");
					builder.append("KeywordId="+valueRowKey).append(",");
					break;
				case "21":
					builder.append("A2POPBackupRoutingRelay5:(");
					builder.append("Opid="+opId).append(",");
					break;
				case "22":
					builder.append("A2PSecSenderRoutingRelay:(");
					builder.append("Opid="+opId).append(",");
					builder.append("Sender="+valueRowKey).append(",");
					break;
				case "23":
					builder.append("A2PSecContentKeywordRoutingRelay:(");
					builder.append("Opid="+opId).append(",");
					builder.append("KeywordId="+valueRowKey).append(",");
					break;
				case "24":
					builder.append("A2PSecRoutingRelay:(");
					builder.append("Opid="+opId).append(",");
					break;
				default:
					break;
				}
				builder.append("Priority="+pority).append(",");
				builder.append("Relay="+routingRssid).append(")");
				String record = builder.toString();
				if (record.contains("(") && record.contains(")")) {
					lines.add(record);
				}else {
					log.warn("create routing record is invaild, routing db ossid is: {},record is:{}", ossid, record);
				}
			}
		}
		return;
	}

	private void uploadRoutingFile(String customerName, String src)
			throws Exception {
		String dst = uploadRoutingDstDir+"/"+customerName+"_OP_routingInfo.cfg";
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
		
		String[] reloadDstHosts = reloadRoutingHosts.split(",");
		for(int i =0; i<reloadDstHosts.length; i++) {
			ThirdPartyLoginHelper.reloadRoute(reloadDstHosts[i]);
		}
		
	}
	
	
	

	@Override
	public Result deleteRouting(AdminInfo admin, JSONObject request)
	{
		synchronized (sync) {			
			if (SsidLocalCache.routingFlagCache.getIfPresent(Constant.ROUTING_IS_CHANGING) != null) {
				log.warn("the routing is changing, so the request should not be execute, request is: {}", request);
				return Result.ROUTING_IS_CHANGING;
			}
			try {
				SsidLocalCache.routingFlagCache.put(Constant.ROUTING_IS_CHANGING, "true");
				int id= request.getIntValue("id");
				String number = request.getString("countryCode");
				int ossid= request.getIntValue("customer");
				OPRoutingInfo old = null;
				if(id>0) {					
					old = this.selectById(id);		
				}else {
					old = this.selectOne(new EntityWrapper<OPRoutingInfo>().
							where("ossid={0} and country_code={1} ", ossid, number));
				}
				if(old!=null) {
					old.setStatus(3);
					this.updateById(old);
				}		    			    
			} catch (Exception e) {
				log.error("edit routing throw exception, ",e);
				return Result.ROUTING_UPLOAD_ERROR;
			}finally {
				SsidLocalCache.routingFlagCache.invalidateAll();
			}			
		    
		    return Result.SUCCESS;
		}
	}
	
	
	/**
     * 组装请求报文
     * @param content
     * @return
     */
    private static String buildReqStr(String content, boolean isAtAll, List<String> mobileList) {
        //消息内容
        Map<String, String> contentMap = Maps.newHashMap();
        contentMap.put("content", content);

        //通知人
        Map<String, Object> atMap = Maps.newHashMap();
        //1.是否通知所有人
        atMap.put("isAtAll", isAtAll);
        //2.通知具体人的手机号码列表
        atMap.put("atMobiles", mobileList);

        Map<String, Object> reqMap = Maps.newHashMap();
        reqMap.put("msgtype", "text");
        reqMap.put("text", contentMap);
        reqMap.put("at", atMap);

        return JSON.toJSONString(reqMap);
    }
    
    @Override
	public List<RouteRecordResponse> findRoutingRecords(Integer ssid) {
    	List<OPRoutingInfo> dbRoutings = this.selectList(new EntityWrapper<OPRoutingInfo>().where("ossid={0} and status !=3", ssid));					
		if (dbRoutings!=null) {
			Collections.sort(dbRoutings);
		}
		Map<String, List<RouteVendorRatio>> map = new HashMap<>();
		for (OPRoutingInfo dbRouting : dbRoutings) {	
			int type = dbRouting.getType();
			int ossid = dbRouting.getOssid();
			String cc = dbRouting.getCountryCode();
			String sender = dbRouting.getSender();
			String keywordId =dbRouting.getContentKeywordId();
			List<RouteVendorRatio> routeVendor = map.get(ossid+"_"+type+"_"+cc+"_"+sender+"_"+keywordId);
			if(routeVendor == null) {
				routeVendor = new ArrayList<>();
				map.put(ossid+"_"+type+"_"+cc+"_"+sender+"_"+keywordId, routeVendor);
			}			
			RouteVendorRatio vendorRatio = new RouteVendorRatio();
			vendorRatio.setRatio(dbRouting.getRatio());
			vendorRatio.setSsid(dbRouting.getRssid());
			routeVendor.add(vendorRatio);
		}
		List<RouteRecordResponse> responses = new ArrayList<>();
		for (Map.Entry<String, List<RouteVendorRatio>> entry: map.entrySet()) {
			String prefix = entry.getKey();
			List<RouteVendorRatio> value = entry.getValue();
			RouteRecordResponse response = new RouteRecordResponse();
			String[] prefixList = prefix.split("_");
			response.setOssid(Integer.parseInt(prefixList[0]));
			response.setRoutingType(Integer.parseInt(prefixList[1]));
			response.setPrefix(prefixList[2]);
			response.setVendor(value);
			responses.add(response);
		}						
		return responses;
	}
    
    @Override
	public Result activeRouting(AdminInfo admin, JSONObject request) {
    	if (SsidLocalCache.routingFlagCache.getIfPresent(Constant.ROUTING_IS_CHANGING) != null) {
			log.warn("the routing is changing, so the request should not be execute, request is: {}", request);
			return Result.ROUTING_IS_CHANGING;
		}
    	SsidLocalCache.routingFlagCache.put(Constant.ROUTING_IS_CHANGING, "true");
    	try {    		
    		int ossid= request.getIntValue("customer");
    		String customerName = (String)CustomerSSIDDictCacheManager.getInstance().get(""+ossid);
    		doWriteRoutingToFile(ossid, customerName);
		} catch (Exception e) {
			log.error("active routing throw exception", e);
		}finally {
			SsidLocalCache.routingFlagCache.invalidateAll();
		}
    	return Result.SUCCESS;
	}
    
    @Override
	public Result activeNumRouting(AdminInfo admin, JSONObject request) {
    	if (SsidLocalCache.routingFlagCache.getIfPresent(Constant.ROUTING_IS_CHANGING) != null) {
			log.warn("the routing is changing, so the request should not be execute, request is: {}", request);
			return Result.ROUTING_IS_CHANGING;
		}
    	SsidLocalCache.routingFlagCache.put(Constant.ROUTING_IS_CHANGING, "true");
    	try {    		
    		int ossid= request.getIntValue("customer");
    		String customerName = (String)CustomerSSIDDictCacheManager.getInstance().get(""+ossid);
    		doWriteNumRoutingToFile(ossid, customerName);
		} catch (Exception e) {
			log.error("active routing throw exception", e);
		}finally {
			SsidLocalCache.routingFlagCache.invalidateAll();
		}
    	return Result.SUCCESS;
	}
    
    private void doWriteNumRoutingToFile(int ossid, String customerName) throws Exception {
		String src = uploadRoutingSourceDir+File.separator+customerName+"_num_routingInfo.cfg";
		File file =new File(src);
		List<String> lines = new ArrayList<String>();
		lines.add("CCBSSID:"+ossid);
		queryNumRecord(ossid, lines);			
		FileUtils.writeLines(file, "UTF-8", lines, false);		
		uploadNumRoutingFile(customerName, src);
		routingInfoMapper.delete(new EntityWrapper<OPRoutingInfo>().eq("ossid", ossid).eq("status", 3).eq("type", 0));
		routingInfoMapper.updateStatus(ossid);
	}
    
    private void queryNumRecord(int ossid, List<String> lines) {		
		buildNumRoutingRecord(ossid, lines);				
	}

	private void buildNumRoutingRecord(int ossid, List<String> lines) {
		List<OPRoutingInfo> dbRoutings = this.selectList(new EntityWrapper<OPRoutingInfo>().where("ossid={0} and type=0 and status!=3", ossid));					
		if (dbRoutings == null || dbRoutings.isEmpty()) {
			return ;
		}
		Collections.sort(dbRoutings);		
		//<ossid, opid, <keyword, priority, rssids>>
		HashBasedTable<String,Integer,HashBasedTable<String,Integer,String>> customeropRoutingTable= HashBasedTable.create();
		for(OPRoutingInfo opRouting: dbRoutings) {
			Integer outputOpId = opRouting.getOpId();
			HashBasedTable<String,Integer,String> tableValue = customeropRoutingTable.get(opRouting.getType()+"_"+opRouting.getOssid(), outputOpId);
			if(tableValue == null) {
				tableValue = HashBasedTable.create();
				customeropRoutingTable.put(opRouting.getType()+"_"+opRouting.getOssid(), outputOpId, tableValue);
			}
			if(opRouting.getType() == 0) {
				String routingValue = tableValue.get(opRouting.getCountryCode(), opRouting.getPriority());
				if(StringUtils.isNoneBlank(routingValue)) {
					tableValue.put(opRouting.getCountryCode(), opRouting.getPriority(), routingValue+","+opRouting.getRssid()+":"+opRouting.getRatio());
				}else {
					if(opRouting.getRatio()<100) {
						tableValue.put(opRouting.getCountryCode(), opRouting.getPriority(), opRouting.getRssid()+":"+opRouting.getRatio());
					}else {
						tableValue.put(opRouting.getCountryCode(), opRouting.getPriority(), ""+opRouting.getRssid());
					}					
				}
			}						
		}
		for (Cell<String,Integer,HashBasedTable<String,Integer,String>> cell : customeropRoutingTable.cellSet()) {
			/**more SMPP5_SMS_routingInfo.cfg
			#A2POPSenderRoutingRelay:(Opid=910000,Sender=123456,Priority=30,Relay=20)
			#A2PNumberRoutingRelay:(Number=919276061567;919276061565;919276061562,Priority=10,Relay=89)
			#A2POPRoutingRelay:(Opid=910000,Priority=30,Relay=89)
			#A2POPRoutingRelay:(Opid=-2,Priority=30,Relay=28)
			A2POPRoutingRelay:(Opid=910246,Priority=10,Relay=5:80,30:20)
			A2POPBackupRoutingRelay:(Opid=910246,Priority=30,Relay=5:80,30:120)
			A2POPBackupRoutingRelay:(Opid=810000,Priority=30,Relay=28)
			#A2POPBackupRoutingRelay:(Opid=-2,Priority=90,Relay=89)
			#A2POPBackupSenderRoutingRelay:(Opid=-2,Sender=123456;345678,Priority=30,Relay=28)
			A2POPBackupSenderRoutingRelay:(Opid=910246,Sender=123456;345678,Priority=30,Relay=30)
			#A2POPBackupSenderRoutingRelay:(Opid=910000,Sender=123456;345678,Priority=10,Relay=89)
			#A2POPBackupSenderRoutingRelay:(Opid=-2,Sender=123456;345678,Priority=10,Relay=28)
			#A2POPSenderRoutingRelay:(Opid=910245,Sender=123456,Priority=5,Relay=5:50,30:50)
			#A2POPContentKeywordRoutingRelay:(Opid=-2,KeywordId=id6,Priority=30,Relay=30)
			A2POPContentKeywordRoutingRelay:(Opid=910000,KeywordId=id2,Priority=30,Relay=20)
			#A2POPBackupContentKeywordRoutingRelay:(Opid=910245,KeywordId=id6,Priority=2,Relay=5:50,30:50)
			A2POPBackupContentKeywordRoutingRelay2:(Opid=10245,KeywordId=id6,Priority=10,Relay=89)
			A2POPBackupContentKeywordRoutingRelay:(Opid=910245,KeywordId=id6,Priority=2,Relay=30:50)
			**/				
			String rowKey = cell.getRowKey();
			int opId = cell.getColumnKey();
			
			HashBasedTable<String,Integer,String> routingCell = cell.getValue();
			for(Cell<String,Integer,String> cellValue : routingCell.cellSet()) {
				StringBuilder builder = new StringBuilder();
				String valueRowKey = cellValue.getRowKey();
				int pority = cellValue.getColumnKey();
				String routingRssid = cellValue.getValue();
				String[]array = rowKey.split("_");					
				switch (array[0]) {
				case "0":
					builder.append("A2PNumberRoutingRelay:(");
					builder.append("Number="+valueRowKey).append(",");
					break;				
				default:
					break;
				}
				builder.append("Priority="+pority).append(",");
				builder.append("Relay="+routingRssid).append(")");
				String record = builder.toString();
				if (record.contains("(") && record.contains(")")) {
					lines.add(record);
				}else {
					log.warn("create routing record is invaild, routing db ossid is: {},record is:{}", ossid, record);
				}
			}
		}
		return;
	}
	
	private void uploadNumRoutingFile(String customerName, String src)
			throws Exception {
		String dst = uploadRoutingDstDir+"/"+customerName+"_num_routingInfo.cfg";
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
		
		String[] reloadDstHosts = reloadRoutingHosts.split(",");
		for(int i =0; i<reloadDstHosts.length; i++) {
			ThirdPartyLoginHelper.reloadRoute(reloadDstHosts[i]);
		}
	}
    
    public static boolean isInteger(String str) {
		Pattern pattern = Pattern.compile("^[-\\+]?[\\d]*$");
		return pattern.matcher(str).matches();
	}
	
    
    
    private void doSendDingDing (String content) {
    	List<String> mobileList = Lists.newArrayList();
        //组装请求内容
        String reqStr = buildReqStr(content, true, mobileList);
        //推送消息（http请求）
        String result = HttpUtil.postJson(dingdingURl, reqStr);
        log.info("send dingding message, the response is:{}", result);
	}
	
	public static void main(String[] args) {
		/*
		 * //钉钉机器人地址（配置机器人的webhook） String dingUrl =
		 * "https://oapi.dingtalk.com/robot/send?access_token=<access_token>";
		 * 
		 * //是否通知所有人 boolean isAtAll = false; //通知具体人的手机号码列表 List<String> mobileList =
		 * Lists.newArrayList();
		 * 
		 * mobileList.add("18201109958"); //钉钉机器人消息内容 String content =
		 * "king test, please ignore this"; //组装请求内容 String reqStr =
		 * buildReqStr(content, isAtAll, mobileList);
		 * 
		 * //推送消息（http请求） String result = HttpUtil.postJson(dingUrl, reqStr);
		 * System.out.println("result == " + result);
		 */
		
		RoutingInfoDTO dto  = new RoutingInfoDTO();
		dto.setType(1);
		dto.setOssid(12);
		dto.setRssid(13);
		//dto.setRatio(50);
		dto.setCountryCode("678882828");
		RoutingInfoDTO dto1  = new RoutingInfoDTO();
		dto1.setType(1);
		dto1.setOssid(12);
		dto1.setRssid(13);
		//dto1.setRatio(50);
		dto1.setCountryCode("678882829");
		List<RoutingInfoDTO> list = new ArrayList<>();
		//list.add(dto1);
		if(StringUtils.isNotBlank(dto.getCountryCode()) && (dto.getCountryCode().length()>6)) {
			dto.mergeNumberRouting(list);
		}
		if(StringUtils.isNotBlank(dto1.getCountryCode()) && (dto1.getCountryCode().length()>6)) {
			dto1.mergeNumberRouting(list);
		}
		System.out.println(list);
		
		List<RoutingInfoDTO> list1 = new ArrayList<>();
		list1.add(dto);
		list1.add(dto1);
		List<RoutingInfoDTO> list2 = new ArrayList<>(list1);
		dto.setCountryCode("1");
		for(RoutingInfoDTO to1 : list2 ) {
			System.out.println(to1);
		}
	}

	
	
	
	
}
