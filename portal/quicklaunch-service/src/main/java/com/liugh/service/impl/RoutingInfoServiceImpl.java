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

import lombok.extern.slf4j.Slf4j;

import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.jcraft.jsch.ChannelSftp;
import com.liugh.base.Constant;
import com.liugh.base.Result;
import com.liugh.base.RouteRecordResponse;
import com.liugh.base.RouteVendorRatio;
import com.liugh.base.RoutingInfoDTO;
import com.liugh.base.RoutingInfoResponse;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.CountryInfo;
import com.liugh.entity.Quotation;
import com.liugh.entity.RoutingInfo;
import com.liugh.entity.UserInfo;
import com.liugh.mapper.CountryInfoMapper;
import com.liugh.mapper.CustomerInfoMapper;
import com.liugh.mapper.RoutingInfoMapper;
import com.liugh.service.IRedisService;
import com.liugh.service.IRoutingInfoService;
import com.liugh.service.entity.Way;
import com.liugh.service.util.CountryInfoDictCacheManager;
import com.liugh.service.util.CustomerSSIDDictCacheManager;
import com.liugh.service.util.ThirdPartyLoginHelper;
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
public class RoutingInfoServiceImpl extends ServiceImpl<RoutingInfoMapper, RoutingInfo> implements IRoutingInfoService {

	@Autowired
	private IRedisService redisService;
	
	@Autowired
	private CountryInfoMapper countryInfoMapper;
	
	@Autowired
	private CustomerInfoMapper customerInfoMapper;
	
	@Autowired
	private RoutingInfoMapper routingInfoMapper;
	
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
			
			String routingKey = ".RoutingRelayInfo";
			String senderRoutingKey = ".SenderRoutingRelayInfo";
			String backRoutingKey = ".BackupRoutingRelayInfo";
			String backSenderRoutingKey = ".BackupSenderRoutingRelayInfo";
			String contentRoutingKey = ".ContentKeywordRoutingRelayInfo";
			String contentReplaceTemplateKey = ".ContentReplaceTemplateInfo";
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
			
			List<RoutingInfo> routingInfosOfCore1 = getAllRoutingInfos(ossid,
					routingKey, senderRoutingKey, contentRoutingKey,
					contentReplaceTemplateKey, core1);
			List<RoutingInfo> routingInfosOfCore2 = getAllRoutingInfos(ossid,
					routingKey, senderRoutingKey, contentRoutingKey,
					contentReplaceTemplateKey, core2);
			/*List<RoutingInfo> routingInfosOfCore3 = getAllRoutingInfos(ossid,
					routingKey, senderRoutingKey, contentRoutingKey,
					contentReplaceTemplateKey, core3);*/
			Collections.sort(routingInfosOfCore1);
			Collections.sort(routingInfosOfCore2);
			//Collections.sort(routingInfosOfCore3);
			
			/*
			 * //2. 获取routinginfo from db List<RoutingInfo> dbRoutings = this.selectList(new
			 * EntityWrapper<RoutingInfo>().where("ossid={0}", ossid)); if (dbRoutings !=
			 * null && !dbRoutings.isEmpty()) { Collections.sort(dbRoutings); }else {
			 * this.insertBatch(routingInfosOfCore1); dbRoutings = this.selectList(new
			 * EntityWrapper<RoutingInfo>().where("ossid={0}", ossid)); if (dbRoutings !=
			 * null) { Collections.sort(dbRoutings); } } //3. 比较routingInfo值。 boolean
			 * isOperation = false; for (int i = 0; i < routingInfosOfCore1.size(); i++) {
			 * RoutingInfo routingInfo1 = routingInfosOfCore1.get(i); if
			 * (routingInfosOfCore2.size()>i) { RoutingInfo routingInfo2 =
			 * routingInfosOfCore2.get(i); if (!routingInfo1.equals(routingInfo2)) {
			 * log.error("core1 and core2 routing info is not same. core1:{}, core2: {}",
			 * routingInfo1, routingInfo2); } }else {
			 * log.error("core1 and core2 routing info is not same. core1:{}, core2 is null"
			 * , routingInfo1); } if (dbRoutings.size()>i) { RoutingInfo routingInfoDB =
			 * dbRoutings.get(i); if (!routingInfo1.equals(routingInfoDB)) { if
			 * (routingInfoDB.getStatus() ==3) { dbRoutings.remove(routingInfoDB);
			 * this.deleteById(routingInfoDB.getId()); isOperation = true; i--; }else {
			 * log.error("core1 and db routing info is not same. core1:{}, db: {}",
			 * routingInfo1, routingInfoDB); dbRoutings.remove(routingInfoDB);
			 * this.deleteById(routingInfoDB.getId()); i--; } }else {
			 * routingInfo1.setId(routingInfoDB.getId()); if (routingInfoDB.getStatus()!=0)
			 * { routingInfoDB.setStatus(0); this.updateById(routingInfoDB); isOperation =
			 * true; } }
			 * 
			 * }else{ //not in db routing this.insert(routingInfo1); RoutingInfo newdbInfo =
			 * (RoutingInfo)this.selectObj(new EntityWrapper<RoutingInfo>()
			 * .where("ossid={0} and rssid={1} and type={2} and " +
			 * "country_code={3} and content_keyword_id={4} " +
			 * "and content_template_id={5} and sender={6}",
			 * routingInfo1.getOssid(),routingInfo1.getRssid(), routingInfo1.getType(),
			 * routingInfo1.getCountryCode(), routingInfo1.getContentKeywordId(),
			 * routingInfo1.getContentTemplateId(), routingInfo1.getSender())); if
			 * (newdbInfo!=null) { routingInfo1.setId(newdbInfo.getId()); } } }
			 * 
			 * //if dbrouting size> corerouting size if
			 * (dbRoutings.size()>routingInfosOfCore1.size()) { for (int i =
			 * routingInfosOfCore1.size(); i < dbRoutings.size(); i++) { if
			 * (dbRoutings.get(i).getStatus() == 0 || dbRoutings.get(i).getStatus() == 3) {
			 * this.deleteById(dbRoutings.get(i).getId()); isOperation = true; } } }
			 * 
			 * if (isOperation) {
			 * SsidLocalCache.routingFlagCache.invalidate(Constant.ROUTING_IS_CHANGING); }
			 */
			if(routingInfosOfCore1.size()!=routingInfosOfCore2.size()) {
				log.error("core1 and core2 routing info is not same. core1:{}, core2: {}",routingInfosOfCore1, routingInfosOfCore2);
			}
			List<RoutingInfoDTO> infos = new ArrayList<RoutingInfoDTO>();
			for (RoutingInfo temp : routingInfosOfCore1) {
				List<String> countryCodes = new ArrayList<String>();
				if (StringUtils.isNotBlank(countrySN)) {
					List<CountryInfo> countryList = countryInfoMapper.selectList(new EntityWrapper<CountryInfo>().where("sn={0}", countrySN));
					if (countryList != null && !countryList.isEmpty()) {
						for (CountryInfo countryInfo : countryList) {
							countryCodes.add(countryInfo.getCountryCode());
						}
					}
				}
				if (!countryCodes.isEmpty()) {
					if (!countryCodes.contains(temp.getCountryCode())) {
						continue;
					}
				}
				RoutingInfoDTO dto = new RoutingInfoDTO();
				String customerName = (String)CustomerSSIDDictCacheManager.getInstance().get(""+temp.getOssid());
				String vendor = (String)CustomerSSIDDictCacheManager.getInstance().get(""+temp.getRssid());
				dto.setContentKeywordId(temp.getContentKeywordId());
				dto.setContentTemplateId(temp.getContentTemplateId());
				dto.setCountryCode(temp.getCountryCode());
				List<CountryInfo> countryList = countryInfoMapper.selectList(new EntityWrapper<CountryInfo>().where("country_code={0}", temp.getCountryCode()));
				if (countryList != null && !countryList.isEmpty()) {
					dto.setCountryName(countryList.get(0).getName());
				}			
				dto.setCustomerName(customerName);
				dto.setId(temp.getId());
				dto.setOssid(temp.getOssid());
				dto.setRatio(temp.getRatio());
				dto.setRssid(temp.getRssid());
				dto.setSender(temp.getSender());
				dto.setType(temp.getType());
				dto.setVendor(vendor);
				infos.add(dto);
			}
			//号码路由合并
			/*
			 * List<RoutingInfoDTO> countryRoutingList = new ArrayList<RoutingInfoDTO>();
			 * List<RoutingInfoDTO> numberRoutingList = new ArrayList<RoutingInfoDTO>();
			 * for(RoutingInfoDTO dto : infos) {
			 * if(StringUtils.isNotBlank(dto.getCountryCode()) &&
			 * (dto.getCountryCode().length()>6)) {
			 * dto.mergeNumberRouting(numberRoutingList); }else {
			 * countryRoutingList.add(dto); } }
			 * countryRoutingList.addAll(numberRoutingList);
			 */
			RoutingInfoResponse response = new RoutingInfoResponse();
			response.setInfos(infos);
			return response;
		} catch (Exception e) {
			log.error("queryRoutingInfos throw exception ", e);
		}
		
		return null;
	}

	private List<RoutingInfo> getAllRoutingInfos(int ossid, String routingKey,
			String senderRoutingKey, String contentRoutingKey,
			String contentReplaceTemplateKey, String core1) throws Exception {
		List<RoutingInfo> routingInfos  = new ArrayList<RoutingInfo>();
		
		List<RoutingInfo> routingInfosOfCore1 = getRoutingInfosFromRedis(ossid, routingKey, core1, Constant.ROUTING);
		
		List<RoutingInfo> senderRoutingInfos1 = getSenderRoutingInfoFromRedis(
				ossid, senderRoutingKey, core1, Constant.SENDERROUTING);
		
		List<RoutingInfo> contentRoutingInfos1 = getContentRoutingInfoFromRedis(
				ossid, contentRoutingKey, core1, Constant.CONTENTKEYWORDROUTING);
		
		routingInfos.addAll(routingInfosOfCore1);
		routingInfos.addAll(senderRoutingInfos1);
		routingInfos.addAll(contentRoutingInfos1);
		
		for(int i =1; i<20; i++) {
			List<RoutingInfo> routingInfosOfCoreTemp = getRoutingInfosFromRedis(ossid, ".BackupRoutingRelayInfo"+i, core1, i*3+Constant.BACKUPROUTING);			
			
			List<RoutingInfo> senderRoutingInfosTemp = getSenderRoutingInfoFromRedis(
					ossid, ".BackupSenderRoutingRelayInfo"+i, core1, i*3+Constant.BACKUPSENDERROUTING);
			
			List<RoutingInfo> contentRoutingInfosTemp = getContentRoutingInfoFromRedis(
					ossid, ".BackupContentKeywordRoutingRelayInfo"+i, core1, i*3+Constant.BACKUPCONTENTKEYWORDROUTING);
		    log.debug("backup routing query result, {},{},{}",routingInfosOfCoreTemp, senderRoutingInfosTemp, contentRoutingInfosTemp);
			routingInfos.addAll(routingInfosOfCoreTemp);
			routingInfos.addAll(senderRoutingInfosTemp);
			routingInfos.addAll(contentRoutingInfosTemp);
		}
		
		List<RoutingInfo> routingInfosOfCoreTemp = getRoutingInfosFromRedis(ossid, ".BackupRoutingRelayInfo", core1, Constant.BACKUPROUTING);
		
		List<RoutingInfo> senderRoutingInfosTemp = getSenderRoutingInfoFromRedis(
				ossid, ".BackupSenderRoutingRelayInfo", core1, Constant.BACKUPSENDERROUTING);
		
		List<RoutingInfo> contentRoutingInfosTemp = getContentRoutingInfoFromRedis(
				ossid, ".BackupContentKeywordRoutingRelayInfo", core1, Constant.BACKUPCONTENTKEYWORDROUTING);
		
		routingInfos.addAll(routingInfosOfCoreTemp);
		routingInfos.addAll(senderRoutingInfosTemp);
		routingInfos.addAll(contentRoutingInfosTemp);
		
        List<RoutingInfo> secondroutingInfosOfCore1 = getRoutingInfosFromRedis(ossid, ".SecRoutingRelayInfo", core1, Constant.SECONDROUTING);
		
		List<RoutingInfo> secondsenderRoutingInfos1 = getSenderRoutingInfoFromRedis(
				ossid, ".SecSenderRoutingRelayInfo", core1, Constant.SECONDSENDERROUTING);
		
		List<RoutingInfo> secondcontentRoutingInfos1 = getContentRoutingInfoFromRedis(
				ossid, ".SecContentKeywordRoutingRelayInfo", core1, Constant.SECONDCONTENTKEYWORDROUTING);
		
		routingInfos.addAll(secondroutingInfosOfCore1);
		routingInfos.addAll(secondsenderRoutingInfos1);
		routingInfos.addAll(secondcontentRoutingInfos1);

		for (RoutingInfo routingInfo : routingInfos) {
			int rssid = routingInfo.getRssid();
			String replaceTemplate = redisService.hget("routingInfo"+core1+contentReplaceTemplateKey+"_"+ossid+":"+rssid, routingInfo.getCountryCode());
			if (StringUtils.isBlank(replaceTemplate)) {
				replaceTemplate = redisService.hget2("routingInfo"+core1+contentReplaceTemplateKey+"_"+ossid+":"+rssid, routingInfo.getCountryCode());
			}
			
		    if (StringUtils.isNotBlank(replaceTemplate)) {
				routingInfo.setContentTemplateId(replaceTemplate);
			}
		}
		return routingInfos;
	}

	private List<RoutingInfo> getContentRoutingInfoFromRedis(int ossid,
			String contentRoutingKey, String core1, int routingType) throws Exception {
		List<Map<String, Object>> contentRoutingOfCore1 = redisService.hmGetAll("routingInfo"+core1+contentRoutingKey+"_"+ossid);			
		List<Map<String, Object>> contentRoutingOfCore2 = redisService.hmGetAll2("routingInfo"+core1+contentRoutingKey+"_"+ossid);			
		List<Map<String, Object>> contentRoutingOfCore = new ArrayList<>();
		contentRoutingOfCore.addAll(contentRoutingOfCore1);
		contentRoutingOfCore.addAll(contentRoutingOfCore2);
		List<RoutingInfo> contentRoutingInfos  = new ArrayList<RoutingInfo>();
		if (contentRoutingOfCore!=null && !contentRoutingOfCore.isEmpty()) {
			for (Map<String, Object> map : contentRoutingOfCore) {
				if (map != null && !map.isEmpty()) {
					for (Map.Entry<String, Object> entry: map.entrySet()) {
						String countryCode = entry.getKey();
						String value = String.valueOf(entry.getValue());
						//"id2:7,8|id1:7"
						String[] keywordRssids = value.split("\\|");
						for (String keywordRssid : keywordRssids) {
							String keywordId = keywordRssid.substring(0, keywordRssid.indexOf(":"));
							String rssidString = keywordRssid.substring(keywordRssid.indexOf(":")+1);
							String[] rssidArray = rssidString.trim().split(",");
							for (int i = 0; i < rssidArray.length; i++) {								
								RoutingInfo info = new RoutingInfo();
								info.setOssid(ossid);
								String[] rssidRatio = rssidArray[i].split(":");
								info.setRssid(Integer.parseInt(rssidRatio[0].trim()));
								if (rssidRatio.length>1) {
									info.setRatio(Integer.parseInt(rssidRatio[1].trim()));
								}else {
									info.setRatio(100);
								}								
								info.setContentKeywordId(keywordId.trim());
								info.setCountryCode(countryCode);
								info.setType(routingType);						
								contentRoutingInfos.add(info);
							}							
						}							
					}
				}
			}
		}
		return contentRoutingInfos;
	}

	private List<RoutingInfo> getSenderRoutingInfoFromRedis(int ossid,
			String senderRoutingKey, String core1, int routingType) throws Exception {
		List<Map<String, Object>> senderRoutingOfCore1 = redisService.hmGetAll("routingInfo"+core1+senderRoutingKey+"_"+ossid);			
		List<Map<String, Object>> senderRoutingOfCore2 = redisService.hmGetAll2("routingInfo"+core1+senderRoutingKey+"_"+ossid);			
		List<Map<String, Object>> senderRoutingOfCore = new ArrayList<>();
		senderRoutingOfCore.addAll(senderRoutingOfCore1);
		senderRoutingOfCore.addAll(senderRoutingOfCore2);
		List<RoutingInfo> senderRoutingInfos  = new ArrayList<RoutingInfo>();
		if (senderRoutingOfCore!=null && !senderRoutingOfCore.isEmpty()) {
			for (Map<String, Object> map : senderRoutingOfCore) {
				if (map != null && !map.isEmpty()) {
					for (Map.Entry<String, Object> entry: map.entrySet()) {
						String senderCountryCode = entry.getKey();
						String value = String.valueOf(entry.getValue());
						String[] senderCountryCodes = senderCountryCode.split("_");
						String[] rssids = value.split(",");
						for (String rssid : rssids) {
							RoutingInfo info = new RoutingInfo();
							info.setOssid(ossid);
							String[] rssidRatio = rssid.split(":");
							info.setRssid(Integer.parseInt(rssidRatio[0].trim()));
							if (rssidRatio.length>1) {
								info.setRatio(Integer.parseInt(rssidRatio[1].trim()));
							}else {
								info.setRatio(100);
							}
							info.setSender(senderCountryCodes[0]);
							info.setCountryCode(senderCountryCodes[1]);
							info.setType(routingType);	
							senderRoutingInfos.add(info);
						}							
					}
				}
			}
		}
		return senderRoutingInfos;
	}

	private List<RoutingInfo> getRoutingInfosFromRedis(int ossid,
			String routingKey, String core1, int routingType) throws Exception{
		List<Map<String, Object>> routingOfCore3 = redisService.hmGetAll("routingInfo"+core1+routingKey+"_"+ossid);
		List<Map<String, Object>> routingOfCore2 = redisService.hmGetAll2("routingInfo"+core1+routingKey+"_"+ossid);
		List<Map<String, Object>> routingOfCore1 = new ArrayList<>();
		routingOfCore1.addAll(routingOfCore2);
		routingOfCore1.addAll(routingOfCore3);
		List<RoutingInfo> routingInfosOfCore1 = new ArrayList<RoutingInfo>();
		if (routingOfCore1!=null && !routingOfCore1.isEmpty()) {
			for (Map<String, Object> map : routingOfCore1) {
				if (map != null && !map.isEmpty()) {
					for (Map.Entry<String, Object> entry: map.entrySet()) {
						String countryCode = entry.getKey();
						String value = String.valueOf(entry.getValue());
						String[] rssids = value.split(",");
						for (String rssid : rssids) {
							RoutingInfo info = new RoutingInfo();
							info.setOssid(ossid);
							String[] rssidRatio = rssid.split(":");
							info.setRssid(Integer.parseInt(rssidRatio[0].trim()));
							if (rssidRatio.length>1) {
								info.setRatio(Integer.parseInt(rssidRatio[1].trim()));
							}else {
								info.setRatio(100);
							}
							info.setCountryCode(countryCode);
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
		
		List<RoutingInfo> dbRoutings = null;	
		if (StringUtils.isBlank(countryCode) && StringUtils.isNotBlank(country)) {
			List<CountryInfo> countryList = countryInfoMapper.selectList(new EntityWrapper<CountryInfo>().where("sn={0}", country));
			if (countryList != null && !countryList.isEmpty()) {
				dbRoutings = new ArrayList<RoutingInfo>();
				for (CountryInfo countryInfo : countryList) {
					if (StringUtils.isNotBlank(countryInfo.getCountryCode())) {
						List<RoutingInfo> temp = this.selectList(new EntityWrapper<RoutingInfo>().where("ossid={0} and country_code={1}", customer, countryInfo.getCountryCode()));			
					    dbRoutings.addAll(temp);
					}
				}				
			}
		}else{
			dbRoutings  = this.selectList(new EntityWrapper<RoutingInfo>().where("ossid={0}", customer));
		}
		Collections.sort(dbRoutings);
		List<RoutingInfoDTO> infos = new ArrayList<RoutingInfoDTO>();
		for (RoutingInfo temp : dbRoutings) {
			RoutingInfoDTO dto = new RoutingInfoDTO();
			String customerName = (String)CustomerSSIDDictCacheManager.getInstance().get(""+temp.getOssid());
			String vendor = (String)CustomerSSIDDictCacheManager.getInstance().get(""+temp.getRssid());
			dto.setContentKeywordId(temp.getContentKeywordId());
			dto.setContentTemplateId(temp.getContentTemplateId());
			dto.setCountryCode(temp.getCountryCode());
			List<CountryInfo> countryList = countryInfoMapper.selectList(new EntityWrapper<CountryInfo>().where("country_code={0}", temp.getCountryCode()));
			if (countryList != null && !countryList.isEmpty()) {
				dto.setCountryName(countryList.get(0).getName());
			}			
			dto.setCustomerName(customerName);
			dto.setId(temp.getId());
			dto.setOssid(temp.getOssid());
			dto.setRatio(temp.getRatio());
			dto.setRssid(temp.getRssid());
			dto.setSender(temp.getSender());
			dto.setType(temp.getType());
			dto.setVendor(vendor);
			infos.add(dto);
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
				int ossid= request.getIntValue("ossid");
				int rssid= request.getIntValue("rssid");
				int id= request.getIntValue("id");
				int ratio= request.getIntValue("ratio");
				int type= request.getIntValue("type");
			    String countryCode = request.getString("countryCode");
			    String sender = request.getString("sender");
			    String customerName = request.getString("customerName");
			    String contentKeywordId = request.getString("contentKeywordid");
			    String contentTemplateId = request.getString("templateid");
			    String customerunit = request.getString("customerunit");
			    String dcunit = request.getString("dcunit");
			    //删除没有生效的路由记录
			    this.delete(new EntityWrapper<RoutingInfo>().where("status!=0"));
			    
			    /*List<RoutingInfo> dbRoutings  = this.selectList(new EntityWrapper<RoutingInfo>().where("ossid={0}", ossid));
			    if (dbRoutings == null || dbRoutings.isEmpty()) {
					dbRoutings =new ArrayList<RoutingInfo>();
				}
			    int status = 1;
			    RoutingInfo info = new RoutingInfo();
			    if (id != 0) {
					//remove current id value from db list
			    	Iterator<RoutingInfo> it = dbRoutings.iterator();
			    	while (it.hasNext()) {
						RoutingInfo routingInfo = (RoutingInfo) it.next();
						if (routingInfo.getId().equals(id)) {
							it.remove();
						}
					}
			    	status =2;
			    	
				}*/
			    int status = 2;
			    RoutingInfo info = new RoutingInfo();
			    RoutingInfo old = null;
			    if (id!=0) {
			    	info.setId(id);
			    	status =1;
			    	old = this.selectById(id);
				}	
			    
			    //处理一个国家有多个国家码的case。
			    CountryInfo countryInfo = countryInfoMapper.selectCountryByCountryCode(countryCode);
			    List<CountryInfo> countryInfos = countryInfoMapper.selectCountryListBySN(countryInfo.getSn());
			    if (countryInfos!=null && countryInfos.size()>1) {
					for (CountryInfo countryInfo2 : countryInfos) {	
						RoutingInfo routing = null;
						if (old!=null && old.getId()>0) {
							routing = this.selectOne(new EntityWrapper<RoutingInfo>().
									where("ossid={0} and country_code={1} and type={2} and rssid={3}", ossid, countryInfo2.getCountryCode(), old.getType(), old.getRssid()));							
							routing.setStatus(1);
						}
						if (routing == null) {
							routing = new RoutingInfo();
							routing.setStatus(2);
						}
						routing.setContentKeywordId(contentKeywordId);
						routing.setContentTemplateId(contentTemplateId);
						routing.setCountryCode(countryInfo2.getCountryCode());
						routing.setOssid(ossid);
						routing.setRatio(ratio);
						routing.setRssid(rssid);
						routing.setSender(sender);
						routing.setType(type);							
					    this.insertOrUpdate(routing);
					}
				}else {
					info.setContentKeywordId(contentKeywordId);
				    info.setContentTemplateId(contentTemplateId);
				    info.setCountryCode(countryCode);
				    info.setOssid(ossid);
				    info.setRatio(ratio);
				    info.setRssid(rssid);
				    info.setSender(sender);
				    info.setType(type);	
				    info.setStatus(status);
				    this.insertOrUpdate(info);
				}			    			    				   
			    doWriteRoutingToFile(ossid, customerName);		    
			    SsidLocalCache.routingFlagCache.put(Constant.ROUTING_IS_CHANGING, "true");
			    Double dcprice = Double.valueOf(StringUtils.isNotBlank(dcunit)?dcunit:"0")*100000;
			    Double customerprice = Double.valueOf(StringUtils.isNotBlank(customerunit)?customerunit:"0")*100000;
			    if (dcprice>customerprice) {
					//TODO do dingding alert
			    	StringBuilder content = new StringBuilder();
			    	String vendor = (String)CustomerSSIDDictCacheManager.getInstance().get(""+rssid);
			    	String customer = (String)CustomerSSIDDictCacheManager.getInstance().get(""+ossid);
			    	List<CountryInfo> infos = countryInfoMapper.selectList(new EntityWrapper<CountryInfo>().eq("country_code", countryCode));
			    	String country = "";
			    	if (infos!=null && !infos.isEmpty()) {
						country = infos.get(0).getName();
					}
			    	//content.append("客户"+customer+"通过"+vendor+"路由到"+country+"的成本大于报价，单价成本比例为"+customerunit+":"+dcunit+", 这是测试消息请忽略");
			    	content.append(customer+"--->"+country+"--->"+vendor+", price:cost--->"+customerunit+":"+dcunit);
			    	doSendDingDing(content.toString());
				}
			} catch (Exception e) {
				log.error("edit routing throw exception, ",e);
				return Result.ROUTING_UPLOAD_ERROR;
			} finally {
				SsidLocalCache.routingFlagCache.invalidateAll();
			}			
		    
		    return Result.SUCCESS;
		}
		
	}

	private void doWriteRoutingToFile(int ossid, String customerName) throws Exception {
		String src = uploadRoutingSourceDir+File.separator+customerName+"_routingInfo.cfg";
		File file =new File(src);
		List<String> lines = new ArrayList<String>();
		lines.add("CCBSSID:"+ossid);
		queryRecord(ossid, lines, Constant.SENDERROUTING);
		queryRecord(ossid, lines, Constant.ROUTING);
		queryRecord(ossid, lines, Constant.CONTENTKEYWORDROUTING);		
		FileUtils.writeLines(file, "UTF-8", lines, false);		
		uploadRoutingFile(customerName, src);
			
	}

	private void queryRecord(int ossid, List<String> lines, int type) {
		List<Map<String, String>> countryCodes = routingInfoMapper.groupByCountryCode(ossid, type);
		List<String> cc = new ArrayList<String>();
		if (countryCodes!=null && !countryCodes.isEmpty()) {
			for (Map<String, String> map : countryCodes) {
				cc.add(map.get("countryCode"));
			}
		}
		if (cc!=null && !cc.isEmpty()) {
			for (String code : cc) {
				//content
				buildRoutingRecord(ossid, code, type, lines);
				
			}			
		}
	}

	private void buildRoutingRecord(int ossid, String code, int type, List<String> lines) {
		List<RoutingInfo> dbRoutings = this.selectList(new EntityWrapper<RoutingInfo>().where("ossid={0} and type={1} and country_code={2} and status !=3", ossid, type, code));			
		StringBuilder builder = new StringBuilder();
		StringBuilder replaceContentBuilder = new StringBuilder();
		Map<String, String> replaceContentMap = new HashMap<String, String>();
		StringBuilder senderBuilder = new StringBuilder();
		Map<String, Set<String>> senderMap = new HashMap<String, Set<String>>();
		StringBuilder contentKeyBuilder = new StringBuilder();
		Map<String, Set<String>> contentKeyMap = new HashMap<String, Set<String>>();
		StringBuilder relayBuilder = new StringBuilder();
		Set<String> relaySet = new HashSet<String>();
		if (dbRoutings == null || dbRoutings.isEmpty()) {
			return ;
		}
		switch (type) {
		case 3:
			builder.append("A2PRoutingRelay:(");
			break;
		case 2:
			builder.append("A2PContentKeywordRoutingRelay:(");
			break;
		case 1:
			builder.append("A2PSenderRoutingRelay:(");
			break;
		default:
			break;
		}
		for (RoutingInfo routingInfo : dbRoutings) {
			/**more SMPP5_SMS_routingInfo.cfg
			#A2PRoutingRelay:(ReplaceContentByTemplate=tpl_A,PhonePrefix=89,Relay=SMS7_SMS)
			A2PContentKeywordRoutingRelay:(PhonePrefix=89,KeywordId=id1, Relay=SMS7_SMS)
			A2PContentKeywordRoutingRelay:(PhonePrefix=89,KeywordId=id2, Relay=SMS7_SMS)
			A2PSenderRoutingRelay:(PhonePrefix=86,Sender=1234;abc,Relay=SMS11_SMS)
			A2PSenderRoutingRelay:(ReplaceContentByTemplate=tpl_A,PhonePrefix=89,Sender=1234;abc,Relay=SMS7_SMS)
			CCBSSID:5
			**/				
			
			if (StringUtils.isNotBlank(routingInfo.getContentTemplateId())) {
				if (type ==Constant.ROUTING){
					if (replaceContentBuilder.length()==0) {
						replaceContentBuilder.append("ReplaceContentByTemplate="+routingInfo.getContentTemplateId());
					}
				}else {
					String vendor = (String)CustomerSSIDDictCacheManager.getInstance().get(""+routingInfo.getRssid());
					if (routingInfo.getRatio()>0 && routingInfo.getRatio()<100) {
						vendor = vendor+":"+routingInfo.getRatio();
					}
					replaceContentMap.put(vendor, routingInfo.getContentTemplateId());
				}				
			}
			if (StringUtils.isNotBlank(routingInfo.getSender())) {
				Set<String> senderSet = senderMap.get(routingInfo.getSender());
				if (senderSet == null) {
					senderSet = new HashSet<String>();
					senderMap.put(routingInfo.getSender(), senderSet);
				}
				String vendor = (String)CustomerSSIDDictCacheManager.getInstance().get(""+routingInfo.getRssid());
				if (routingInfo.getRatio()>0 && routingInfo.getRatio()<100) {
					vendor = vendor+":"+routingInfo.getRatio();
				}
				senderSet.add(vendor);
			}
			
			if (StringUtils.isNotBlank(routingInfo.getContentKeywordId())) {
				Set<String> senderSet = contentKeyMap.get(routingInfo.getContentKeywordId());
				if (senderSet == null) {
					senderSet = new HashSet<String>();
					contentKeyMap.put(routingInfo.getContentKeywordId(), senderSet);
				}
				String vendor = (String)CustomerSSIDDictCacheManager.getInstance().get(""+routingInfo.getRssid());
				if (routingInfo.getRatio()>0 && routingInfo.getRatio()<100) {
					vendor = vendor+":"+routingInfo.getRatio();
				}
				senderSet.add(vendor);				
			}
			
			String vendor = (String)CustomerSSIDDictCacheManager.getInstance().get(""+routingInfo.getRssid());
			//do test ratio<100 case
			if (routingInfo.getRatio()>0 && routingInfo.getRatio()<100) {
				vendor = vendor+":"+routingInfo.getRatio();
			}
			relaySet.add(vendor);						    			    	
		}//end for routing
				
		if (type ==Constant.ROUTING) {
			if (replaceContentBuilder.length()>0) {
				builder.append(replaceContentBuilder).append(",");
			}
			builder.append("PhonePrefix=").append(code).append(",");
			if (senderBuilder.length()>0) {
				builder.append(senderBuilder).append(",");
			}
			
			if (contentKeyBuilder.length()>0) {
				builder.append(contentKeyBuilder).append(",");
			}
			relayBuilder.append("Relay=");
			for (String relay : relaySet) {
				relayBuilder.append(relay).append(",");
			}
			builder.append(relayBuilder.substring(0, relayBuilder.length()-1)).append(")");
			String record = builder.toString();
			if (record.contains("(") && record.contains(")") && record.contains("PhonePrefix")) {
				lines.add(record);
			}else {
				log.warn("create routing record is invaild, routing db countryCode is: {},record is:{}", code, record);
			}
		}else {			
			if (senderMap!= null && !senderMap.isEmpty()) {
				for (Map.Entry<String, Set<String>> entry: senderMap.entrySet()) {
					String sender = entry.getKey();
					StringBuilder temp = new StringBuilder();
					StringBuilder tempSenderBuilder = new StringBuilder();
					StringBuilder tempRelayBuilder = new StringBuilder();
					temp.append("A2PSenderRoutingRelay:(");
					tempSenderBuilder.append("Sender="+sender);
					tempRelayBuilder.append("Relay=");
					Set<String> vendors = entry.getValue();
					StringBuilder vendorBuilder = new StringBuilder();
					StringBuilder replaceContentTempBuilder = new StringBuilder();
					for (String relay : vendors) {
						vendorBuilder.append(relay).append(",");
						String replaceContent = replaceContentMap.get(relay);
						if (StringUtils.isNotBlank(replaceContent)) {
							replaceContentTempBuilder.append("ReplaceContentByTemplate="+replaceContent);
						}						
					}
					tempRelayBuilder.append(vendorBuilder);
					
					if (replaceContentTempBuilder.length()>0) {
						temp.append(replaceContentTempBuilder).append(",");
					}
					temp.append("PhonePrefix=").append(code).append(",");
					if (tempSenderBuilder.length()>0) {
						temp.append(tempSenderBuilder).append(",");
					}
					temp.append(tempRelayBuilder.substring(0, tempRelayBuilder.length()-1)).append(")");
					String record = temp.toString();
					if (record.contains("(") && record.contains(")") && record.contains("PhonePrefix")) {
						lines.add(record);
					}else {
						log.warn("create routing record is invaild, routing db countryCode is: {},record is:{}", code, record);
					}
				    
				}
				return;
			}
			
			if (contentKeyMap!= null && !contentKeyMap.isEmpty()) {
				for (Map.Entry<String, Set<String>> entry: contentKeyMap.entrySet()) {
					String KeywordId = entry.getKey();
					StringBuilder temp = new StringBuilder();
					StringBuilder tempContentBuilder = new StringBuilder();
					StringBuilder tempRelayBuilder = new StringBuilder();
					temp.append("A2PContentKeywordRoutingRelay:(");
					tempContentBuilder.append("KeywordId="+KeywordId);
					tempRelayBuilder.append("Relay=");
					StringBuilder tempRelay = new StringBuilder();
					Set<String> vendors = entry.getValue();
					StringBuilder replaceContentTempBuilder = new StringBuilder();
					for (String relay : vendors) {
						tempRelay.append(relay).append(",");
						String replaceContent = replaceContentMap.get(relay);
						if (StringUtils.isNotBlank(replaceContent)) {
							replaceContentTempBuilder.append("ReplaceContentByTemplate="+replaceContent);
						}						
					}
					tempRelayBuilder.append(tempRelay);
					if (replaceContentTempBuilder.length()>0) {
						temp.append(replaceContentTempBuilder).append(",");
					}
					temp.append("PhonePrefix=").append(code).append(",");
					
					if (tempContentBuilder.length()>0) {
						temp.append(tempContentBuilder).append(",");
					}
					temp.append(tempRelayBuilder.substring(0, tempRelayBuilder.length()-1)).append(")");
					String record = temp.toString();
					if (record.contains("(") && record.contains(")") && record.contains("PhonePrefix")) {
						lines.add(record);
					}else {
						log.warn("create routing record is invaild, routing db countryCode is: {},record is:{}", code, record);
					}
				    
				}
				return;
			}
			
			
		}
		
		
		return;
	}

	private void uploadRoutingFile(String customerName, String src)
			throws Exception {
		String dst = uploadRoutingDstDir+"/"+customerName+"_routingInfo.cfg";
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
	
	
	private void uploadWhitelistFile(String customerName, String src)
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
			    //删除没有生效的路由记录
			    this.delete(new EntityWrapper<RoutingInfo>().where("status!=0"));
			    RoutingInfo info = this.selectById(id);
			    //删除同一个国家多个国家码的记录。
			    CountryInfo countryInfo = countryInfoMapper.selectCountryByCountryCode(info.getCountryCode());
			    List<CountryInfo> countryInfos = countryInfoMapper.selectCountryListBySN(countryInfo.getSn());
			    if (countryInfos!=null && countryInfos.size()>1) {
					for (CountryInfo countryInfo2 : countryInfos) {							
						RoutingInfo routing = this.selectOne(new EntityWrapper<RoutingInfo>().
									where("ossid={0} and country_code={1} and type={2} and rssid={3}", info.getOssid(), countryInfo2.getCountryCode(), info.getType(),info.getRssid()));							
							routing.setStatus(3);
					    this.insertOrUpdate(routing);
					}
				}else {
					info.setStatus(3);
				    this.insertOrUpdate(info);	
				}			    
			    String customerName = (String)CustomerSSIDDictCacheManager.getInstance().get(""+info.getOssid());	
			    doWriteRoutingToFile(info.getOssid(), customerName);		    			    
			} catch (Exception e) {
				log.error("edit routing throw exception, ",e);
				return Result.ROUTING_UPLOAD_ERROR;
			} finally {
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
    	List<RoutingInfo> dbRoutings = this.selectList(new EntityWrapper<RoutingInfo>().where("ossid={0} and status !=3", ssid));					
		if (dbRoutings!=null) {
			Collections.sort(dbRoutings);
		}
		Map<String, List<RouteVendorRatio>> map = new HashMap<>();
		for (RoutingInfo dbRouting : dbRoutings) {	
			int type = dbRouting.getType();
			int ossid = dbRouting.getOssid();
			String cc = dbRouting.getCountryCode();
			String sender = dbRouting.getSender();
			String keywordId =dbRouting.getContentKeywordId();
			String templateId = dbRouting.getContentTemplateId();
			List<RouteVendorRatio> routeVendor = map.get(ossid+"_"+type+"_"+cc+"_"+sender+"_"+keywordId+"_"+templateId);
			if(routeVendor == null) {
				routeVendor = new ArrayList<>();
				map.put(ossid+"_"+type+"_"+cc+"_"+sender+"_"+keywordId+"_"+templateId, routeVendor);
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
		
	}
	
	
	
	
}
