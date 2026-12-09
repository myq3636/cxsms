package com.liugh.service.impl;

import java.io.File;
import java.io.IOException;
import java.lang.invoke.MethodHandles;
import java.math.BigDecimal;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Random;

import javax.annotation.PostConstruct;

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.LineIterator;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;


















import org.springframework.web.multipart.MultipartFile;

import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.plugins.Page;
import com.google.common.util.concurrent.RateLimiter;
import com.google.i18n.phonenumbers.PhoneNumberToCarrierMapper;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import com.google.i18n.phonenumbers.Phonenumber.PhoneNumber;
import com.liugh.base.BusinessException;
import com.liugh.base.Constant;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.Cdr;
import com.liugh.entity.CustomerConfig;
import com.liugh.entity.SmsCdrInfo;
import com.liugh.entity.SmsFileInfo;
import com.liugh.service.IAdminInfoService;
import com.liugh.service.ICdrService;
import com.liugh.service.ICreditService;
import com.liugh.service.IMessageService;
import com.liugh.service.ISimulatorConfigService;
import com.liugh.service.ISmsCdrInfoService;
import com.liugh.service.ISmsFileInfoService;
import com.liugh.service.entity.GmmsMessage;
import com.liugh.service.entity.SimulatorConfigureDTO;
import com.liugh.service.util.AdminInfoSSIDDictCacheManager;
import com.liugh.service.util.CustomerSSIDDictCacheManager;
import com.liugh.service.util.MessageIdGenerator;
import com.liugh.service.util.SSIDSiteDictCacheManager;
import com.liugh.service.util.XmlGeneratorUtil;
import com.liugh.util.DateTimeUtil;
import com.liugh.util.HttpUtil;
import com.liugh.util.PhoneNumberGeo;
import com.liugh.util.PhoneNumberInfo;
import com.liugh.util.QuotaManagerUtil;
import com.liugh.util.SmsSendUtil;
import com.liugh.util.SsidLocalCache;

@Component
public class AsyncService {
	
	private final static Logger logger = LoggerFactory.getLogger(MethodHandles.lookup().lookupClass());
	@Value("${smsgw.http.url}")
    private String smsgwURL;
	private String[] smsgwURLs;
	@Value("${smsgw.http.json.url: http://localhost:80/Gmms/CommonJson/MTRequest}")
    private String smsgwJSONURL;
	private String[] smsgwJSONURLs;
	private volatile int urlCounter;
	private static final String SUCCESS = "OK";
	@Autowired
	private IMessageService messageService;
	
	@Autowired
	private ISmsCdrInfoService smsCdrInfoService;
	
	@Autowired
	private ISmsFileInfoService smsFileInfoService;
	
	@Autowired
	private IAdminInfoService adminInfoServiceImpl;
	
	@Autowired
	private ICreditService creditServiceImpl;
	
	@Autowired
	ICdrService cdrService;
	
	@Value("${sms.file.path}")
	private String filePath;
	
	@Value("${sms.customer.token.suffix}")
	private String token;
	
	@Value("${sms.customer.rate}")
	private String rate;
	
	@Value("${sms.total.rate}")
	private String totalRate;
	
	private RateLimiter  rateLimiter = null;
	private PhoneNumberGeo phoneNumberGeo;
	@Autowired
	private ISimulatorConfigService simulatorConfigService;
	
	@PostConstruct
	public void init() {
		phoneNumberGeo = new PhoneNumberGeo();
		rateLimiter = RateLimiter.create(Double.parseDouble(totalRate));
		smsgwURLs = smsgwURL.split(";");
		smsgwJSONURLs = smsgwJSONURL.split(";");
	}
		
	public String sendMessage(SmsFileInfo smsFileInfo,String record, int line) throws Exception {		
		String response = null;
		try {
			String[] params = record.split(",");
			String content = smsFileInfo.getContent();
			String sender = smsFileInfo.getSender();
			String textContent = content;
			if (params.length>1) {
				for (int i = 1; i < params.length; i++) {
					textContent = textContent.replaceFirst("#replace#", params[i]);
				}
			}
			
			SmsCdrInfo cdr = new SmsCdrInfo();
			// check msisdn location
			if (params[0].startsWith("86")) {
				PhoneNumberInfo info = null;
				try {
					info = phoneNumberGeo.lookup(params[0].substring(2));
				} catch (Exception e) {
					logger.error("phoneNumber lookup error, ", e);
				}				
				if (info!=null) {
					cdr.setCity(info.getCity());
					cdr.setProvince(info.getProvince());
					cdr.setMobileType(info.getPhoneType());
					//check rejectProvince feature
					CustomerConfig config = (CustomerConfig)SsidLocalCache.cache.getIfPresent(Constant.CUSTOMER_CONFIG_CACHE_PREFIX+smsFileInfo.getSsid());
					if (config !=null && config.getRejectProvinces()!=null && config.getRejectProvinces().contains(info.getProvince())) {
						cdr.setBatch(smsFileInfo.getBatch());			
						cdr.setContent(textContent);						
						cdr.setFileLine(line);
						cdr.setFilename(smsFileInfo.getFilename());
						cdr.setMsgId("");
						cdr.setMsisdn(params[0]);			
						cdr.setSsid(smsFileInfo.getSsid());
						cdr.setStatus(Constant.CDRStatus.DELVERYFAILED);
						cdr.setTimemark(DateTimeUtil.getSystemDate("yyyy-MM-dd HH:mm:ss"));
						//save cdr info
						smsCdrInfoService.insert(cdr);
						logger.info("the message doesn't need to send, so filter, msisdn is:{}, batch is:{}, ssid is:{}",params[0], smsFileInfo.getBatch(), smsFileInfo.getSsid());
						return response;
					}
				}
				
			}	
			
			// send message
			response = doSendSMS(textContent, sender, params[0], smsFileInfo.getBatch(), smsFileInfo.getSsid(), smsFileInfo.getFileLines(), smsFileInfo.getRssid());
			// check response
			int success = response.endsWith(SUCCESS)? 0:1;
			String msgId = "";
			if (response.endsWith(SUCCESS)) {
				msgId = response.split(":")[0];
			}else{
				//String charset = SmsSendUtil.isUnicode(content)? GmmsMessage.AIC_CS_UCS2:GmmsMessage.AIC_CS_ASCII;
				//int msgCount = SmsSendUtil.calculateContentSize(content, charset);
				//addCredit(smsFileInfo.getSsid(), params[0], msgCount);
				logger.info("the message send to a2p failed, response is: {}, msisdn is:{}, batch is:{}, ssid is:{}",response, params[0], smsFileInfo.getBatch(), smsFileInfo.getSsid());
			}
					
			cdr.setBatch(smsFileInfo.getBatch());			
			cdr.setContent(textContent);
			
			cdr.setFileLine(line);
			cdr.setFilename(smsFileInfo.getFilename());
			cdr.setMsgId(msgId);
			cdr.setMsisdn(params[0]);			
			cdr.setSsid(smsFileInfo.getSsid());
			cdr.setStatus(success);
			cdr.setTimemark(DateTimeUtil.getSystemDate("yyyy-MM-dd HH:mm:ss"));
			//save cdr info
			smsCdrInfoService.insert(cdr);
		} catch (Exception e) {
			logger.error("send message failed with file method, the fileName is"+smsFileInfo+"; the line:"+line, e);
		}finally{
			
		}				
		return response;		
	}
	
	@Async("sendMsgExecutor")
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public void sendMessage(SmsFileInfo smsFileInfo, AdminInfo admin, String content, String sender, String msisdn) {
		try {
			String[] msisdns =msisdn.split(";");
			int count = 1;
			for (String recipient : msisdns) {
				SmsCdrInfo cdr = new SmsCdrInfo();
				if (recipient.startsWith("86")) {
					PhoneNumberInfo info = phoneNumberGeo.lookup(recipient.substring(2));
					if (info!=null) {
						cdr.setCity(info.getCity());
						cdr.setProvince(info.getProvince());
						cdr.setMobileType(info.getPhoneType());
						//check rejectProvince feature
						CustomerConfig config = (CustomerConfig)SsidLocalCache.cache.getIfPresent(Constant.CUSTOMER_CONFIG_CACHE_PREFIX+smsFileInfo.getSsid());
						if (config !=null && config.getRejectProvinces()!=null && config.getRejectProvinces().contains(info.getProvince())) {
							
							cdr.setBatch(smsFileInfo.getBatch());			
							cdr.setContent(content);				
							cdr.setFileLine(count);
							cdr.setFilename(smsFileInfo.getFilename());
							cdr.setMsgId("");
							cdr.setMsisdn(recipient);			
							cdr.setSsid(smsFileInfo.getSsid());
							cdr.setStatus(Constant.CDRStatus.DELVERYFAILED);

							//String currentDay = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(System.currentTimeMillis(), "yyyy-MM-dd", "GMT+8");
							
							cdr.setTimemark(DateTimeUtil.getSystemDate("yyyy-MM-dd HH:mm:ss"));
							smsCdrInfoService.insert(cdr);
							logger.info("the message doesn't need to send, so filter, msisdn is:{}, batch is:{}, ssid is:{}",recipient, smsFileInfo.getBatch(), smsFileInfo.getSsid());
							
							count++;
							continue;					
						}
					}					
				}
				String response = doSendSMS(content, sender, recipient, smsFileInfo.getBatch(), admin.getSsid(), smsFileInfo.getFileLines(), smsFileInfo.getRssid());
				
				int success = response.endsWith(SUCCESS)? 0:1;
				String msgId = "";
				if (response.endsWith(SUCCESS)) {
					msgId = response.split(":")[0];
				}else {
					//add credit.
					//String charset = SmsSendUtil.isUnicode(content)? GmmsMessage.AIC_CS_UCS2:GmmsMessage.AIC_CS_ASCII;
					//int msgCount = SmsSendUtil.calculateContentSize(content, charset);
					//addCredit(admin.getSsid(), recipient, msgCount);
					logger.info("the message send to a2p failed, response is: {}, msisdn is:{}, batch is:{}, ssid is:{}",response, msisdn, smsFileInfo.getBatch(), smsFileInfo.getSsid());					
				}
							
				cdr.setBatch(smsFileInfo.getBatch());			
				cdr.setContent(content);				
				cdr.setFileLine(count);
				cdr.setFilename(smsFileInfo.getFilename());
				cdr.setMsgId(msgId);
				cdr.setMsisdn(msisdn);			
				cdr.setSsid(smsFileInfo.getSsid());
				cdr.setStatus(success);

				//String currentDay = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(System.currentTimeMillis(), "yyyy-MM-dd", "GMT+8");
				
				cdr.setTimemark(DateTimeUtil.getSystemDate("yyyy-MM-dd HH:mm:ss"));
				smsCdrInfoService.insert(cdr);
				count++;
			}			
		} catch (Exception e) {
			logger.error("send message failed with msisdn method", e);
		}finally{
			try {
				smsFileInfo.setEndTime(System.currentTimeMillis()+1000*60);
				smsFileInfo.setSend(1);
				smsFileInfoService.updateById(smsFileInfo);
			} catch (Exception e2) {
				logger.error("put sms file info to db error", e2);
			}								
		}				
		return;		
	}
	
	@Async("sendMsgExecutor")
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public void sendMessage2(SmsFileInfo smsFileInfo, AdminInfo admin, List<String> contents, String sender, String msisdn) {
		try {		
			int count = 1;
			for (String content : contents) {
				SmsCdrInfo cdr = new SmsCdrInfo();
				String response = doSendSMS(content, sender, msisdn, smsFileInfo.getBatch(), admin.getSsid(), smsFileInfo.getFileLines(), smsFileInfo.getRssid());
				
				int success = response.endsWith(SUCCESS)? 0:1;
				String msgId = "";
				if (response.endsWith(SUCCESS)) {
					msgId = response.split(":")[0];
				}else {
					//add credit.
					//String charset = SmsSendUtil.isUnicode(content)? GmmsMessage.AIC_CS_UCS2:GmmsMessage.AIC_CS_ASCII;
					//int msgCount = SmsSendUtil.calculateContentSize(content, charset);
					//addCredit(admin.getSsid(), recipient, msgCount);
					logger.info("the message send to a2p failed, response is: {}, msisdn is:{}, batch is:{}, ssid is:{}",response, msisdn, smsFileInfo.getBatch(), smsFileInfo.getSsid());					
				}
							
				cdr.setBatch(smsFileInfo.getBatch());			
				cdr.setContent(content);				
				cdr.setFileLine(count);
				cdr.setFilename(smsFileInfo.getFilename());
				cdr.setMsgId(msgId);
				cdr.setMsisdn(msisdn);			
				cdr.setSsid(smsFileInfo.getSsid());
				cdr.setStatus(success);

				//String currentDay = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(System.currentTimeMillis(), "yyyy-MM-dd", "GMT+8");
				
				cdr.setTimemark(DateTimeUtil.getSystemDate("yyyy-MM-dd HH:mm:ss"));
				smsCdrInfoService.insert(cdr);
				count++;
			}			
		} catch (Exception e) {
			logger.error("send message failed with msisdn method", e);
		}finally{
			try {
				smsFileInfo.setEndTime(System.currentTimeMillis()+1000*60);
				smsFileInfo.setSend(1);
				smsFileInfoService.updateById(smsFileInfo);
			} catch (Exception e2) {
				logger.error("put sms file info to db error", e2);
			}								
		}				
		return;		
	}

	private String doSendSMS(String content, String sender, String recipient, int batch, int ssid, int counts, String rssid) {
		String response = null;
		try {
			String charset = SmsSendUtil.isUnicode(content)? GmmsMessage.AIC_CS_UCS2:GmmsMessage.AIC_CS_ASCII;
			GmmsMessage message = new GmmsMessage();
			message.setContentType(charset);
			message.setRecipientAddress(recipient);
			message.setSenderAddress(sender);
			message.setTextContent(content);
			message.setRssid(rssid);
			AdminInfo admin = (AdminInfo)AdminInfoSSIDDictCacheManager.getInstance().get(ssid);
			String customerToken = ssid+token;
			if(admin!=null && StringUtils.isNoneBlank(admin.getImgBase64())){
				customerToken = admin.getImgBase64();
			}
			String xml = XmlGeneratorUtil.createXml(customerToken, message, batch ,counts);	
			int length = smsgwURLs.length;
			if (length>1) {
				int urlIndex = (urlCounter)%length;
				response = HttpUtil.post(smsgwURLs[urlIndex], xml);
				if (urlCounter++>1000000001) {
					urlCounter = 0;
				}
			}else {
				String[] urls = smsgwURL.split("\\|");
				if(StringUtils.isBlank(rssid)) {
					String phone = admin.getPhoneNumber();
					if(StringUtils.isBlank(phone)) {
						String[]urlsite = urls[0].split("&");
						response = HttpUtil.post(urlsite[1], xml);
					}else {
						String[]urlsite = urls[1].split("&");
						response = HttpUtil.post(urlsite[1], xml);
					}
				}else {
					SSIDSiteDictCacheManager<String, String> ssidSiteDictCacheManager = SSIDSiteDictCacheManager.getInstance();
					String site = ssidSiteDictCacheManager.get(rssid);					
					if(urls!=null && urls.length>1) {
						for(int i =0; i<urls.length; i++) {
							String[]urlsite = urls[i].split("&");
							if(urlsite!=null && urlsite.length>1) {
								if(urlsite[0].equalsIgnoreCase(site)) {
									response = HttpUtil.post(urlsite[1], xml);
									break;
								}
							}
						}
					}else {
						response = HttpUtil.post(smsgwURL, xml);
					}
				}								
			}
			
			logger.info("send sms finished, msisdn: "+recipient+", response: "+response+", batch: "+batch+", msgid="+message.getOutMsgID());
		} catch (Exception e) {
			logger.error("do send sms error, msisdn: "+recipient+", batch: "+batch, e);
		}
		
		return response;
	}
	
	private String doSimulatorSendSMS(String content, String sender, String recipient, int batch, int ssid, int counts) {
		String response = null;
		try {
			String charset = SmsSendUtil.isUnicode(content)? GmmsMessage.AIC_CS_UCS2:GmmsMessage.AIC_CS_ASCII;
			GmmsMessage message = new GmmsMessage();
			message.setContentType(charset);
			message.setRecipientAddress(recipient);
			message.setSenderAddress(sender);
			message.setTextContent(content);
			AdminInfo admin = (AdminInfo)AdminInfoSSIDDictCacheManager.getInstance().get(ssid);
			String customerToken = ssid+token;
			if(admin!=null && StringUtils.isNoneBlank(admin.getImgBase64())){
				customerToken = admin.getImgBase64();
			}
			String json = XmlGeneratorUtil.createJson(customerToken, message, batch ,counts);	
			int length = smsgwURLs.length;
			if (length>1) {
				int urlIndex = (urlCounter)%length;
				response = HttpUtil.postJson(smsgwJSONURLs[urlIndex], json);
				if (urlCounter++>1000000001) {
					urlCounter = 0;
				}
			}else {
				//response = HttpUtil.post(smsgwURL, xml);
				response = HttpUtil.postJson(smsgwJSONURL, json);
			}
			
			logger.info("send sms finished, msisdn: "+recipient+", response: "+response+", batch: "+batch+", msgid="+message.getOutMsgID());
		} catch (Exception e) {
			logger.error("do send sms error, msisdn: "+recipient+", batch: "+batch, e);
		}
		
		return response;
	}
	
	@Async("sendMsgExecutor")
	public void sendSMSWithFile(SmsFileInfo smsInfo) {		
		logger.info("start to send the message in file:"+smsInfo);				
		try {
			int line=0;
			int sentLine=0;
			String filename = smsInfo.getFilename();
			if (smsInfo.getSend()==Constant.NOT_SENT) {
				smsInfo.setEndTime(System.currentTimeMillis()+1000*60);
				smsInfo.setSend(2);
				smsFileInfoService.updateById(smsInfo);
			}else {
				logger.info("query max line:"+smsCdrInfoService.queryMaxLine(filename)+", smsFilename: "+smsInfo.getFilename());
				sentLine = smsCdrInfoService.queryMaxLine(filename)==null? 0:smsCdrInfoService.queryMaxLine(filename);
			}			
			File file = new File(filePath+"/upload/"+filename);
			final LineIterator it = FileUtils.lineIterator(file, StandardCharsets.UTF_8.name());
			try {
				boolean isStart = true;
				CustomerConfig config = (CustomerConfig)SsidLocalCache.cache.getIfPresent(Constant.CUSTOMER_CONFIG_CACHE_PREFIX+smsInfo.getSsid());
				int speed = Integer.parseInt(rate);
				if (config!=null && config.getRate()!=null && config.getRate()>0) {
					speed = config.getRate();
				}
				int totalNumber = speed;
				while (it.hasNext()) {
					if (isStart && totalNumber>0) {
						//消费掉第一次积攒的令牌总数。
						totalNumber--;
						continue;
					}
					line++;
					final String record = it.nextLine();
					//已经发送过的就不在发送了。
					if (sentLine<line) {
						//循环，等待发送
						boolean isThrottle = true;
						while (isThrottle) {
							if (rateLimiter.tryAcquire()) {						
								sendMessage(smsInfo, record, line);									
								Thread.sleep(1000/speed);
								isThrottle = false;
							}else {
								//logger.info("get rate failed "+System.currentTimeMillis());								
								Thread.sleep(1000/Integer.parseInt(totalRate+""));
							}							
						}												
					}										
				}
				saveFileInfo(smsInfo, file);	
			} catch (Exception e) {
				logger.error("send file message error , file:"+smsInfo, e);
			} finally {
			    it.close();
			}
			File backFile = new File(filePath+"/backend/"+smsInfo.getFilename());
			FileUtils.moveFile(file, backFile);
		} catch (Exception e) {
			logger.error("handler sms file error, file:"+smsInfo, e);
		}			
					
	}

	private void saveFileInfo(SmsFileInfo smsInfo, File file)
			throws IOException {
		try {
			smsInfo.setEndTime(System.currentTimeMillis()+1000*60);
			smsInfo.setSend(1);
			smsFileInfoService.updateSendStatus(smsInfo);			
			SsidLocalCache.fileSendingMap.remove(Constant.FILE_SENDING_CACHE_PREFIX+smsInfo.getSsid());
			SsidLocalCache.fileSendingMap.remove(smsInfo.getFilename());
		} catch (Exception e2) {
			logger.error("put sms file info to db error", e2);
		}	
	}
	
	private void backupCdr(SmsCdrInfo cdr){
		smsCdrInfoService.insert(cdr);
	}
	
	
	private void addCredit(int ssid, String recipit, int msgCount){
		AdminInfo admin = adminInfoServiceImpl.selectOne(new EntityWrapper<AdminInfo>().where("ssid={0}", ssid));
		String credit = admin.getCredit();		
		BigDecimal bcredit = new BigDecimal(credit);
		String unitPrice = getUnitPrice(ssid, recipit);
		BigDecimal bunit = new BigDecimal(unitPrice);	
		BigDecimal count = new BigDecimal(msgCount);
		BigDecimal balance = bcredit.add(count.multiply(bunit));	
		//deduct
		admin.setCredit(""+balance);
		adminInfoServiceImpl.updateById(admin);
	}
	
	private String getUnitPrice(int ssid, String recipit){
		Map<Integer, List<Map<String, String>>> ssidMap = (Map<Integer, List<Map<String, String>>>)SsidLocalCache.cache.asMap().get("unitPrice");
		if (ssidMap!=null) {
			List<Map<String, String>> countryCodeOrderList = ssidMap.get(ssid);
			if (countryCodeOrderList != null) {
				for (int i = countryCodeOrderList.size()-1; i > 0; i--) {
					for (Entry<String,String> entity: countryCodeOrderList.get(i).entrySet()) {
						if (recipit.startsWith(entity.getKey())) {							
							return entity.getValue();							
						}
					}					
				}
			}
		}
		return null;
	}
	
	@Async("cdrStatusExecutor")
	public void updateFileSMSCdrStatusLatest2Hours(SmsFileInfo smsFileInfo) {
		try {
			long effectiveEndTime = System.currentTimeMillis();
			long effectiveStartTime = effectiveEndTime-2*60*60*1000;
			//long effectiveStartTime = 0;
			int pageCount =100;
	    	Page<SmsCdrInfo> cdrs = smsCdrInfoService.selectPageBySsid(new Page<SmsCdrInfo>(1, pageCount), 0, effectiveStartTime+"", -1, effectiveEndTime+"", smsFileInfo.getSsid());
	    	if (cdrs == null || cdrs.getRecords()==null ||cdrs.getRecords().size() ==0) {
	    		SsidLocalCache.cache.asMap().remove(Constant.CDR_STATISTICS_CACHE_PREFIX+smsFileInfo.getFilename());
	    		doUpdateCdrStatus(smsFileInfo, null);
	    		return;
			}
	    	doUpdateCdrStatus(smsFileInfo, cdrs.getRecords());
	    	if (cdrs.getPages()>1) {
				for (int i = 2; i < cdrs.getPages()+1; i++) {
					Page<SmsCdrInfo> historyCdrs = smsCdrInfoService.selectPageBySsid(new Page<SmsCdrInfo>(i, pageCount), 0, effectiveStartTime+"", -1, effectiveEndTime+"", smsFileInfo.getSsid());
					if (historyCdrs == null || historyCdrs.getRecords()==null ||historyCdrs.getRecords().size() ==0) {
						SsidLocalCache.cache.asMap().remove(Constant.CDR_STATISTICS_CACHE_PREFIX+smsFileInfo.getFilename());
						doUpdateCdrStatus(smsFileInfo, null);
						return;
					}
					doUpdateCdrStatus(smsFileInfo, historyCdrs.getRecords());
				}
			}
		} catch (Exception e) {
			// TODO: handle exception
		}				
		SsidLocalCache.cache.asMap().remove(Constant.CDR_STATISTICS_CACHE_PREFIX+smsFileInfo.getFilename());
	}
	
	@Async("cdrStatusExecutor")
	public void updateFileSMSCdrStatusLatest3Hour(SmsFileInfo smsFileInfo) {
		try {
			long effectiveEndTime = System.currentTimeMillis()-2*60*60*1000;
			long effectiveStartTime = effectiveEndTime-3*60*60*1000;
			int pageCount =100;
	    	Page<SmsCdrInfo> cdrs = smsCdrInfoService.selectPageBySsid(new Page<SmsCdrInfo>(1, pageCount), 0, effectiveStartTime+"", -1, effectiveEndTime+"", smsFileInfo.getSsid());
	    	if (cdrs == null || cdrs.getRecords()==null ||cdrs.getRecords().size() ==0) {
	    		SsidLocalCache.cache.asMap().remove(Constant.CDR_STATISTICS_CACHE_PREFIX_3_HOUE+smsFileInfo.getFilename());
	    		doUpdateCdrStatus(smsFileInfo, null);
	    		return;
			}
	    	doUpdateCdrStatus(smsFileInfo, cdrs.getRecords());
	    	if (cdrs.getPages()>1) {
				for (int i = 2; i < cdrs.getPages()+1; i++) {
					Page<SmsCdrInfo> historyCdrs = smsCdrInfoService.selectPageBySsid(new Page<SmsCdrInfo>(i, pageCount), 0, effectiveStartTime+"", -1, effectiveEndTime+"", smsFileInfo.getSsid());
					if (historyCdrs == null || historyCdrs.getRecords()==null ||historyCdrs.getRecords().size() ==0) {
						SsidLocalCache.cache.asMap().remove(Constant.CDR_STATISTICS_CACHE_PREFIX_3_HOUE+smsFileInfo.getFilename());
						doUpdateCdrStatus(smsFileInfo, null);
						return;
					}
					doUpdateCdrStatus(smsFileInfo, historyCdrs.getRecords());
				}
			}
		} catch (Exception e) {
			// TODO: handle exception
		}				
		SsidLocalCache.cache.asMap().remove(Constant.CDR_STATISTICS_CACHE_PREFIX_3_HOUE+smsFileInfo.getFilename());
	}
	
	@Async("cdrStatusExecutor")
	public void updateFileSMSCdrStatusLatest1Day(SmsFileInfo smsFileInfo) {
		try {
			long effectiveEndTime = System.currentTimeMillis()-3*60*60*1000;
			long effectiveStartTime = effectiveEndTime-24*60*60*1000;
			int pageCount =100;
	    	Page<SmsCdrInfo> cdrs = smsCdrInfoService.selectPageBySsid(new Page<SmsCdrInfo>(1, pageCount), 0, effectiveStartTime+"", -1, effectiveEndTime+"", smsFileInfo.getSsid());
	    	if (cdrs == null || cdrs.getRecords()==null ||cdrs.getRecords().size() ==0) {
	    		SsidLocalCache.cache.asMap().remove(Constant.CDR_STATISTICS_CACHE_PREFIX_1_DAY+smsFileInfo.getFilename());
	    		doUpdateCdrStatus(smsFileInfo, null);
	    		return;
			}
	    	doUpdateCdrStatus(smsFileInfo, cdrs.getRecords());
	    	if (cdrs.getPages()>1) {
				for (int i = 2; i < cdrs.getPages()+1; i++) {
					Page<SmsCdrInfo> historyCdrs = smsCdrInfoService.selectPageBySsid(new Page<SmsCdrInfo>(i, pageCount), 0, effectiveStartTime+"", -1, effectiveEndTime+"", smsFileInfo.getSsid());
					if (historyCdrs == null || historyCdrs.getRecords()==null ||historyCdrs.getRecords().size() ==0) {
						SsidLocalCache.cache.asMap().remove(Constant.CDR_STATISTICS_CACHE_PREFIX_1_DAY+smsFileInfo.getFilename());
						doUpdateCdrStatus(smsFileInfo, null);
						return;
					}
					doUpdateCdrStatus(smsFileInfo, historyCdrs.getRecords());
				}
			}
		} catch (Exception e) {
			// TODO: handle exception
		}				
		SsidLocalCache.cache.asMap().remove(Constant.CDR_STATISTICS_CACHE_PREFIX_1_DAY+smsFileInfo.getFilename());
	}

	private void doUpdateCdrStatus(SmsFileInfo smsFileInfo,
			List<SmsCdrInfo> cdrInfos) {
		if (cdrInfos!=null && !cdrInfos.isEmpty()) {
			// the CDRs of the page in two queries (was two full scans of cdr a line), docs/Portal安全与性能改造说明.md P1
			List<String> ids = new ArrayList<String>();
			for (SmsCdrInfo smsCdrInfo : cdrInfos) {
				ids.add(smsCdrInfo.getMsgId());
			}
			Map<String, Cdr> submits = cdrService.findByInMsgIds("OUT_SUBMIT", ids);
			Map<String, Cdr> reports = cdrService.findByInMsgIds("OUT_DELI_REP", ids);
			for (SmsCdrInfo smsCdrInfo : cdrInfos) {
				Cdr submit = submits.get(smsCdrInfo.getMsgId());
				if (submit == null || submit.getId()<0) {
					continue;
				}
				if (!"0".equalsIgnoreCase(submit.getStatusCode())) {
					smsCdrInfo.setStatus(Constant.CDRStatus.DELVERYFAILED);
					smsCdrInfoService.updateById(smsCdrInfo);
					continue;
				}
				Cdr cdr = reports.get(smsCdrInfo.getMsgId());
			    if (cdr == null || cdr.getId() <0) {
					continue;
				}
			    if (Constant.MESSAGE_STATUS_SUCCESS.equalsIgnoreCase(cdr.getStatusCode())) {
					smsCdrInfo.setStatus(Constant.CDRStatus.SUCCESS);	
				}else{
					smsCdrInfo.setStatus(Constant.CDRStatus.DELVERYFAILED);				
				}		    
			    smsCdrInfoService.updateById(smsCdrInfo);
			}
		}		
		updateSMSFileInfoStatus(smsFileInfo);
	}
	
	private void updateSMSFileInfoStatus(SmsFileInfo smsFileInfo) {
		List<Map<String, Object>> statusList = smsCdrInfoService.groupByCdrStatus(smsFileInfo.getFilename());
		if (statusList == null || statusList.isEmpty()) {
			return;
		}
		int fail = 0;
		int success = 0;
		int deliveryFail = 0;
		int sent = 0;
		for (Map<String, Object> statusMap: statusList) {
			int status = (int)statusMap.get("status");			
			switch (status) {
			case Constant.CDRStatus.FAILED:
				fail = ((Long)statusMap.get("count")).intValue();
				break;
			case Constant.CDRStatus.SUCCESS:
				success = ((Long)statusMap.get("count")).intValue();
				break;
			case Constant.CDRStatus.DELVERYFAILED:
				deliveryFail = ((Long)statusMap.get("count")).intValue();
				break;
			case Constant.CDRStatus.SENT:
				sent = ((Long)statusMap.get("count")).intValue();
				break;
			default:
				break;
			}
		}
		smsFileInfo.setInSendCount(sent+success+deliveryFail);
		smsFileInfo.setInSuccessCount(success);
		smsFileInfo.setInFailedCount(deliveryFail);
		int allCount = fail+success+deliveryFail;
		if (smsFileInfo.getFileLines() == allCount) {
			smsFileInfo.setSend(Constant.FINISH);
			smsFileInfoService.updateById(smsFileInfo);
		}else{
			//as can't update send field, so set 0. 
			smsFileInfoService.updateFileInfo(smsFileInfo);
		}
		
	}
	
	
	public String simulatorSendMessage(String textContent, String senderRequest, int count) throws Exception {		
		String response = null;
		try {	
			String content = textContent;
			String sender = senderRequest;
			if(StringUtils.isBlank(textContent)){
				content = SimulatorConfigureDTO.textContent;
			}
			if(StringUtils.isBlank(senderRequest)){
				sender = SimulatorConfigureDTO.sender;
			}
			content = createContent(content);
			String recipit = getRecipit();
			// send message
			response = doSimulatorSendSMS(content, sender, recipit, 1, SimulatorConfigureDTO.ssid, count);			
			logger.info("message send to a2p response is: {}, msisdn is:{}, ssid is:{}",response, recipit, SimulatorConfigureDTO.ssid);
			
		} catch (Exception e) {
			logger.error("simulatorSendMessage send message failed", e);
		}				
		return response;		
	}
	
	public String createContent(String content) {
				
		//add random value
		String text = "";
		if(content.contains(";")){
			String[] contents = content.split(";");
			int random = (int)(Math.random()*contents.length);
			text = contents[random];
		}else{
			text = content;
		}
		
		text = getRandomValue(text);
		
		//add replace short code logic
		String code = MessageIdGenerator.generateCodeID();
		
		String replaceCode = replaceShortCode(code, text);
		if(!code.equalsIgnoreCase(replaceCode) && text.indexOf("$srdm$")>-1){
			text = text.substring(0, text.indexOf("$srdm$"));
		}
		//logger.info("text after srandom:{}", text);
		
		String response = text.replaceAll("\\$shortcode\\$", replaceCode);		
		//logger.info("text end create:{}", text);
		return response;
		
	}
	
	public String getRecipit() {
		String recipient = null;
		try {
			Map<Integer, String> cc = SimulatorConfigureDTO.CCMap;
			int index = (int)(Math.random()*cc.size());
			String addr = cc.get(index);
			logger.info("recipient address before:{}", addr);
			recipient = simulatorConfigService.replacePrefix(addr, addr, "62222");	
			logger.info("recipit address is :{}", recipient);
			PhoneNumberUtil phoneNumberUtil = PhoneNumberUtil.getInstance();			
			PhoneNumber phoneNum = phoneNumberUtil.parse(recipient, getCountrySN(recipient));
			PhoneNumberToCarrierMapper carrierMapper = PhoneNumberToCarrierMapper.getInstance();
			String op = carrierMapper.getNameForNumber(phoneNum, Locale.ENGLISH);			 
			while(!phoneNumberUtil.isValidNumber(phoneNum) || op == null){
				recipient = simulatorConfigService.replacePrefix(addr, addr, "62222");				
				phoneNum = phoneNumberUtil.parse(recipient, getCountrySN(recipient));
				logger.info("recipit address is retry:{}", recipient);
				Thread.sleep(1);
			}
		} catch (Exception e) {
			logger.error("get recipient failed", e);
		}
		
		return recipient;
		
	}
	
	public String getCountrySN(String number){
		if(number.startsWith("212")){
			return "MA";
		}else if(number.startsWith("968")){
			return "OM";
		}else if(number.startsWith("974")){
			return "QA";
		}else if(number.startsWith("965")){
			return "KW";
		}else if(number.startsWith("62")){
			return "ID";
		}else if(number.startsWith("63")){
			return "PH";
		}else if(number.startsWith("84")){
			return "VN";
		}else if(number.startsWith("7")){
			return "RU";
		}else if(number.startsWith("977")){
			return "NP";
		}else if(number.startsWith("996")){
			return "KG";
		}else {
			return "KW";
		}				
	}
	
	public String getRandomValue(String text){	
		try {
			if(!text.contains("$rdm$")){
				return text;
			}
			Pattern p = Pattern.compile("\\$rdm\\$");
		    Matcher m = p.matcher(text);
		    List<Integer> indexs  = new ArrayList<Integer>();
		    while (m.find()) {
		        indexs.add(m.start());
		    }

		    List<String> replace = new ArrayList<>();
		    for(int i = 0; i<indexs.size()-1; i=i+2){
		    	String numbers = text.substring(indexs.get(i)+5, indexs.get(i+1));
		    	int len = 1;
		    	String [] lens = numbers.split(",");
		    	if(lens.length>1){
		    		len = Integer.parseInt(lens[1].trim());
		    	}
		    	int start = Integer.parseInt((lens[0].split("-"))[0].trim());
		    	int end = Integer.parseInt((lens[0].split("-"))[1].trim());
		    	StringBuilder builder = new StringBuilder();
		    	for(int t = 0; t<len; t++){
		    		builder.append((char)((int)(Math.random()*(end-start)+start)));
		    	}
		    	replace.add(builder.toString());
		    	builder.trimToSize();
		    }
		    List<String> remainText = new ArrayList<>();
		    remainText.add(text.substring(0, indexs.get(0)));
		    for(int i = 1; i<indexs.size()-1; i=i+2){
		    	remainText.add(text.substring(indexs.get(i)+5, indexs.get(i+1)));
		    }
		    remainText.add(text.substring(indexs.get(indexs.size()-1)+5));
		    StringBuilder value = new StringBuilder();
		    for(int i = 0; i<remainText.size(); i++){
		    	value.append(remainText.get(i));
		    	if(i<replace.size()){
		    		value.append(replace.get(i));
		    	}
		    }
		    return value.toString();
		} catch (Exception e) {
			logger.error("replace random value failed, {}", text, e);
			return text;
		}
		
	}
	
	private String replaceShortCode(String code, String text){
		try {
			Pattern p = Pattern.compile("\\$srdm\\$");
		    Matcher m = p.matcher(text);
		    List<Integer> indexs  = new ArrayList<Integer>();
		    while (m.find()) {
		        indexs.add(m.start());
		    }
		    if(indexs.size()<2){
		    	return code;
		    }
		    StringBuilder builder = new StringBuilder();
		    for(int i = 0; i<indexs.size()-1; i=i+2){
		    	String numbers = text.substring(indexs.get(i)+6, indexs.get(i+1));
		    	int len = 1;
		    	String [] lens = numbers.split(",");
		    	if(lens.length>1){
		    		len = Integer.parseInt(lens[1].trim());
		    	}
		    	int start = Integer.parseInt((lens[0].split("-"))[0].trim());
		    	int end = Integer.parseInt((lens[0].split("-"))[1].trim());	    	
		    	for(int t = 0; t<len; t++){
		    		builder.append((char)((int)(Math.random()*(end-start)+start)));
		    	}	    	
		    }
		    
		    StringBuilder value = new StringBuilder();
		    
		    for(int i = 0; i<code.length(); i++){
		    	value.append(code.charAt(i));
		    	if(i<builder.length()){
		    		value.append(builder.charAt(i));
		    	}else{
		    		value.append(builder.charAt(builder.length()-1));
		    	}	    	
		    }
		    String firstMergeValue = value.substring(0, value.length()-1);
		    int vLen = firstMergeValue.length();
		    int length = builder.length()-code.length()+2;
		    int start =0;
		    StringBuilder mergeValue = new StringBuilder();
		    for(int i = 0; i < vLen; i++){
		    	mergeValue.append(firstMergeValue.charAt(i));
		    	if(length-start>=0 && i%2==0){
		    		int end = (int)(Math.random()*(length-start));
		    		System.out.println("start:"+start+", end:"+end);
		    		mergeValue.append(builder.subSequence(start, start+end));
			    	start = end;
			    	length = length -start;
		    	}	    	
		    } 		    
			return mergeValue.toString();
		} catch (Exception e) {
			logger.error("replace shortcode value failed, {}", text, e);
			return code;
		}
		
	}
	
	public static void main(String[] args) {
		try {
			PhoneNumberUtil phoneNumberUtil = PhoneNumberUtil.getInstance();
			int t=0;
			for(int i=10000000; i<99999999; i++) {
				Random random = new Random();
				int randomNum = 10000000+random.nextInt(79999999);
				String reci = "88016"+randomNum;
				PhoneNumber phoneNum = phoneNumberUtil.parse(reci, "BD");
				PhoneNumberToCarrierMapper carrierMapper = PhoneNumberToCarrierMapper.getInstance();
				String op = carrierMapper.getNameForNumber(phoneNum, Locale.ENGLISH);
				if(phoneNumberUtil.isValidNumber(phoneNum)&&op!=null) {
					System.out.println(reci);
					t++;
					if(t>100) {
						break;
					}
				}
			}
			 //PhoneNumber phoneNum = phoneNumberUtil.parse("8801623456873", "BD");
			 //System.out.println(phoneNumberUtil.isValidNumber(phoneNum));
			
			String a = "abc|def&drdd&dd";
			String[] s = a.split("&");
			for(int i = 0 ; i<s.length; i++) {
				System.out.println(s[i]);
			}
		} catch (Exception e) {
			// TODO: handle exception
		}
		 
	}
}
