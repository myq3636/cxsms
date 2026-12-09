package com.liugh.service.impl;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.lang.invoke.MethodHandles;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.concurrent.ConcurrentHashMap;

import javax.servlet.http.HttpServletRequest;

import lombok.extern.log4j.Log4j;
import lombok.extern.slf4j.Slf4j;

import org.apache.commons.collections4.ListUtils;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.support.TransactionSynchronizationAdapter;
import org.springframework.web.multipart.MultipartFile;

import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.mapper.Wrapper;
import com.baomidou.mybatisplus.service.impl.ServiceImpl;
import com.google.common.collect.Collections2;
import com.google.common.io.Files;
import com.google.common.primitives.Bytes;
import com.liugh.base.BusinessException;
import com.liugh.base.Constant;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.Message;
import com.liugh.entity.SmsFileInfo;
import com.liugh.entity.UserInfo;
import com.liugh.mapper.MessageMapper;
import com.liugh.service.IAdminInfoService;
import com.liugh.service.IMessageService;
import com.liugh.service.ISmsFileInfoService;
import com.liugh.service.entity.GmmsMessage;
import com.liugh.service.util.XmlGeneratorUtil;
import com.liugh.util.ComUtil;
import com.liugh.util.HttpUtil;
import com.liugh.util.QuotaManagerUtil;
import com.liugh.util.SmsSendUtil;
import com.liugh.util.SsidLocalCache;
import com.liugh.util.StringUtil;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author liugh123
 * @since 2019-01-02
 */
@Service
public class MessageServiceImpl extends ServiceImpl<MessageMapper, Message> implements IMessageService {
	private final static Logger logger = LoggerFactory.getLogger(MethodHandles.lookup().lookupClass());
	@Autowired
	private MessageMapper mapper;
	//public Map<String, Object> isSendMap = new ConcurrentHashMap<String, Object>(256);
	
	@Value("${sms.file.path}")
	private String filePath;
	
	@Value("${sms.file.max.lines:200000}")
	private int maxLines;
	@Value("${sms.daily.max.lines:3000000}")
	private int dailyMaxLines;
	
	@Autowired
	private ISmsFileInfoService smsFileInfoService;
	
	@Autowired
	private IAdminInfoService adminInfoService;
	
	@Autowired
	private AsyncService asyncService;

	@Autowired
	private PostpayDailyQuota postpayDailyQuota;
	public void addBlacklist(JSONObject requestJson, UserInfo user){
		String id = requestJson.getString("messageId");
		Message msg = this.selectOne(new EntityWrapper<Message>().where("id = {0}",id));
		if (!ComUtil.isNull(msg)){
			String blacklistUserIdStr = msg.getBlacklistUserId();
			if (ComUtil.isNull(blacklistUserIdStr)){
				blacklistUserIdStr = "";
			}
			String[] uid = blacklistUserIdStr.split(",");
			List<String> list = Arrays.asList(uid);
			if (!list.contains(String.valueOf(user.getId()))){
				String newBlackStr = "";
				if (ComUtil.isEmpty(blacklistUserIdStr)){
					newBlackStr = String.valueOf(user.getId());
				}else{
					newBlackStr = blacklistUserIdStr + "," + user.getId();
				}
				msg.setBlacklistUserId(newBlackStr);
				this.insertOrUpdate(msg);
			}
		}
	}

	@Override
	public List<Message> queryNonHistoricalSystemMessage(JSONObject requestJson) {
		// String version = requestJson.getString("clientVersion");
		long currentTime = System.currentTimeMillis();
		// type 1: 非历史消息之系统消息
		List<Message> systemList = this.selectList(new EntityWrapper<Message>().where("is_historical_message={0}", 0).and("effective_start_time <={0}", currentTime).and("effective_end_time >{0}", currentTime).and("message_type ={0}", 1));
		if (null == systemList){
			systemList = new ArrayList<Message>();
		}
		
		// check type 3 APP 升级消息,找高于客户端版本的最高版本消息，加到返回列表里
		List<Message> appMsgList = this.selectList(new EntityWrapper<Message>().where("message_type ={0}", 3));
		Message appMsg = null;
		if (null != appMsgList && !appMsgList.isEmpty()){
			String clientVersion = requestJson.getString("clientVersion");
			float clientFloat = Float.parseFloat(clientVersion);
			int clientInt = (int) (clientFloat * 10);
			for (Message msg : appMsgList){
				String msgVersion = msg.getMessageVersion();
				float msgFloat = Float.parseFloat(msgVersion);
				int msgInt = (int) (msgFloat * 10);
				// 过滤低版本的 type3 升级消息
				if (msgInt <= clientInt){
					continue;
				}
				if (null == appMsg){
					appMsg = msg;
				}else{
					String appMsgVersion = appMsg.getMessageVersion();
					float appMsgFloat = Float.parseFloat(appMsgVersion);
					int appMsgInt = (int) (appMsgFloat * 10);
					if (msgInt > appMsgInt){
						appMsg = msg;
					}
				}
			}
		}
		if (null != appMsg){
			// TBD
			appMsg.setMessageType(1);
			systemList.add(appMsg);
		}
		return systemList;
	}
	
	@Override
	public List<Message> queryNonHistoricalCommonMessage(JSONObject requestJson) {
		// String version = requestJson.getString("clientVersion");
		long currentTime = System.currentTimeMillis();
		// type 2: 非历史消息之普通消息
		List<Message> commonList = this.selectList(new EntityWrapper<Message>().where("is_historical_message={0}", 0).and("effective_start_time <={0}", currentTime).and("effective_end_time >{0}", currentTime).and("message_type ={0}", 2));
		if (null == commonList){
			commonList = new ArrayList<Message>();
		}
		return commonList;
	}
	
	@Override
	public List<Message> queryHistoricalSystemMessage(JSONObject requestJson) {
		// String version = requestJson.getString("clientVersion");
		long currentTime = System.currentTimeMillis();
		// type 1: 历史消息之系统消息
		List<Message> systemList = this.selectList(new EntityWrapper<Message>().where("is_historical_message={0}", 1).and("effective_start_time <={0}", currentTime).and("effective_end_time >{0}", currentTime).and("message_type ={0}", 1));
		if (null == systemList){
			systemList = new ArrayList<Message>();
		}
		
		// check type 3 APP 升级消息,找高于客户端版本的最高版本消息，加到返回列表里
		List<Message> appMsgList = this.selectList(new EntityWrapper<Message>().where("message_type ={0}", 3));
		Message appMsg = null;
		if (null != appMsgList && !appMsgList.isEmpty()){
			String clientVersion = requestJson.getString("clientVersion");
			float clientFloat = Float.parseFloat(clientVersion);
			int clientInt = (int) (clientFloat * 10);
			for (Message msg : appMsgList){
				String msgVersion = msg.getMessageVersion();
				float msgFloat = Float.parseFloat(msgVersion);
				int msgInt = (int) (msgFloat * 10);
				// 过滤低版本的 type3 升级消息
				if (msgInt <= clientInt){
					continue;
				}
				if (null == appMsg){
					appMsg = msg;
				}else{
					String appMsgVersion = appMsg.getMessageVersion();
					float appMsgFloat = Float.parseFloat(appMsgVersion);
					int appMsgInt = (int) (appMsgFloat * 10);
					if (msgInt > appMsgInt){
						appMsg = msg;
					}
				}
			}
		}
		if (null != appMsg){
			// TBD
			appMsg.setMessageType(1);
			systemList.add(appMsg);
		}
		return systemList;
	}
	
	@Override
	public List<Message> queryHistoricalCommonMessage(JSONObject requestJson) {
		// String version = requestJson.getString("clientVersion");
		long currentTime = System.currentTimeMillis();
		// type 2: 历史消息之普通消息
		List<Message> commonList = this.selectList(new EntityWrapper<Message>().where("is_historical_message={0}", 1).and("effective_start_time <={0}", currentTime).and("effective_end_time >{0}", currentTime).and("message_type ={0}", 2));
		if (null == commonList){
			commonList = new ArrayList<Message>();
		}
		return commonList;
	}
	
	@Override
	public List<Message> queryMessageList() {
		List<Message> list = this.selectList(new EntityWrapper<Message>());
		return list;
	}
	
	@Override
	public void createMessage(JSONObject requestJson) {
		// {\"messageType\":\"1\", \"messageText\":\"您好\", \"isHistoricalMessage\":\"0\", \"messageVersion\":\"1.0,2.0\", \"messageReceiver\":\"-1\", \"messageEffectiveStartTime\":\"1547091931841\", \"messageEffectiveEndTime\":\"1547091948918\", \"messageBlackList\":\"\", \"messageBlackUserGrouopList\":\"\"}
		String messageType = requestJson.getString("messageType");
		String messageText = requestJson.getString("messageText");
		String isHistoricalMessage = requestJson.getString("isHistoricalMessage");
		String messageVersion = requestJson.getString("messageVersion");
		String messageReceiver = requestJson.getString("messageReceiver");
		String messageEffectiveStartTime = requestJson.getString("messageEffectiveStartTime");
		String messageEffectiveEndTime = requestJson.getString("messageEffectiveEndTime");
		String messageBlackList = requestJson.getString("messageBlackList");
		String messageBlackUserGrouopList = requestJson.getString("messageBlackUserGrouopList");
		
		Message msg = new Message();
		msg.setMessageType(Integer.parseInt(messageType));
		msg.setMessageText(messageText);
		msg.setIsHistoricalMessage(Integer.parseInt(isHistoricalMessage));
		msg.setMessageVersion(messageVersion);
		msg.setMessageReceiver(messageReceiver);
		msg.setEffectiveStartTime(Long.parseLong(messageEffectiveStartTime));
		msg.setEffectiveEndTime(Long.parseLong(messageEffectiveEndTime));
		msg.setBlacklistUserId(messageBlackList);
		msg.setBlacklistGroupId(messageBlackUserGrouopList);
		this.insert(msg);
	}
	
	@Override
	public void deleteMessage(JSONObject requestJson) {
		// {\"messageId\":\"1\"}
		String messageId = requestJson.getString("messageId");
		this.delete(new EntityWrapper<Message>().where("id={0}", messageId));
	}
	
	@Override
	public void deleteExpiredMsgTask() throws Exception{
		mapper.deleteMessageTask(System.currentTimeMillis());
	}

	@Override
	public boolean sendMessage(AdminInfo admin, MultipartFile file, String content, String sender, String msisdn, String dateTime, String rssid) throws Exception {
		int ssid = admin.getSsid();				
		
		if (StringUtils.isBlank(sender)) {
			sender="all";
		}
		
		if (1==admin.getSource()) {
			throw new BusinessException("此用户权限不能通过页面发消息");
		}
		
		if (content == null) {
			throw new BusinessException("发送内容不能为空");
		}
		
		if (StringUtils.isBlank(msisdn) && (file!=null && file.isEmpty())) {
			throw new BusinessException("接收方号码和接收方号码文件不能同时为空");
		}
		
		if (StringUtils.isNotBlank(msisdn) && (file!=null && !file.isEmpty())) {
			throw new BusinessException("接收方号码和接收方号码文件不能同时有值");
		}
		
		if (StringUtils.isNotBlank(msisdn) && msisdn.contains(",")) {
			throw new BusinessException("接收方号码必须以;分割");
		}
		
		SmsFileInfo smsFileInfo = new SmsFileInfo();
		smsFileInfo.setSsid(ssid);
		smsFileInfo.setInFailedCount(0);
        smsFileInfo.setInSuccessCount(0);
        smsFileInfo.setStartTime(System.currentTimeMillis());
        smsFileInfo.setContent(content);
        smsFileInfo.setSender(sender);
        smsFileInfo.setRssid(rssid);
        if (StringUtils.isNotBlank(dateTime)) {
        	Long scheduleTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(dateTime, "yyyy-MM-dd HH:mm:ss", "GMT+8");
            smsFileInfo.setScheduleDeliveryTime(scheduleTime);
		}
        
		if (file!=null && !file.isEmpty()) {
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
	            String consume = checkFile(outFile, records, admin, content);
	            File uploadFile = new File(filePath +"/upload/"+com.liugh.util.FileUtil.safeFileName(file.getOriginalFilename())+"."+System.currentTimeMillis());
	            FileUtils.copyFile(outFile, uploadFile);
	            FileUtils.deleteQuietly(outFile);
	            int batch = queryMaxBatch(ssid);
	            SsidLocalCache.cache.put("batch_"+admin.getSsid(), batch+1);
	            smsFileInfo.setBatch(batch+1);
	            smsFileInfo.setFileLines(records.size());
	            smsFileInfo.setConsume(consume);
	            smsFileInfo.setFilename(uploadFile.getName());	            
	            smsFileInfoService.insert(smsFileInfo);
	        }
			
		}else {
			if (msisdn !=null) {
				String[] msisdns = msisdn.split(";");
				List<String> msisdnList = new ArrayList<String>();
				for (int i = 0; i < msisdns.length; i++) {
					msisdnList.add(msisdns[i]);
				}
				String consume = checkFile(null, msisdnList, admin, content);
				int batch = queryMaxBatch(ssid);
				SsidLocalCache.cache.put("batch_"+admin.getSsid(), batch+1);	
	            smsFileInfo.setBatch(batch+1);
	            smsFileInfo.setFileLines(msisdns.length);
	            smsFileInfo.setConsume(consume);
	            smsFileInfo.setMsisdn(msisdn);
	            smsFileInfoService.insert(smsFileInfo);
	            asyncService.sendMessage(smsFileInfo, admin, content, sender, msisdn);
			}
		}
		return true;
	}
	
	@Override
	public boolean sendMessageForPostpay(AdminInfo admin, MultipartFile file, String content, String sender,
			String msisdn, String dateTime, String rssid) throws Exception {
		return submitPostpay(admin, file, content, sender, msisdn, dateTime, rssid, false);
	}

	@Override
	public boolean sendMessageForPostpayWithContentFile(AdminInfo admin, MultipartFile file, String content,
			String sender, String msisdn, String dateTime, String rssid) throws Exception {
		return submitPostpay(admin, file, content, sender, msisdn, dateTime, rssid, true);
	}

	private boolean submitPostpay(AdminInfo admin, MultipartFile file, String content, String sender,
			String msisdn, String dateTime, String rssid, boolean contentFile) throws Exception {
		boolean hasFile = file != null && !file.isEmpty();
		boolean hasNumbers = StringUtils.isNotBlank(msisdn);
		if (content == null || (contentFile && !hasFile)) {
			throw new BusinessException("发送内容不能为空");
		}
		if (!hasNumbers && (contentFile || !hasFile)) {
			throw new BusinessException("接收方号码不能为空");
		}
		if (!contentFile && hasNumbers && hasFile) {
			throw new BusinessException("接收方号码和接收方号码文件不能同时有值");
		}

		String[] numbers = hasNumbers ? parseRecipients(msisdn) : new String[0];
		SmsFileInfo batch = new SmsFileInfo();
		batch.setSsid(admin.getSsid());
		batch.setSender(StringUtils.isBlank(sender) ? "all" : sender);
		batch.setContent(content);
		batch.setRssid(rssid);
		if (hasNumbers) {
			batch.setMsisdn(String.join(";", numbers));
		}
		if (StringUtils.isNotBlank(dateTime)) {
			batch.setScheduleDeliveryTime(QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(
					dateTime, "yyyy-MM-dd HH:mm:ss", "GMT+8"));
		}

		File upload = hasFile ? createPostpayUpload(file) : null;
		List<String> records;
		try {
			records = hasFile ? FileUtils.readLines(upload, "UTF-8") : Collections.emptyList();
			if (hasFile) {
				validatePostpayFile(records, contentFile);
				batch.setFilename(upload.getName());
			}
		} catch (Exception e) {
			FileUtils.deleteQuietly(upload);
			throw e;
		}
		int lines = hasFile ? records.size() : numbers.length;
		batch.setFileLines(lines);
		batch.setStartTime(System.currentTimeMillis());
		long count = contentFile ? (long) lines * numbers.length : lines;
		try {
			postpayDailyQuota.submit(batch, count, new TransactionSynchronizationAdapter() {
				@Override
				public void afterCommit() {
					SsidLocalCache.cache.put("batch_" + batch.getSsid(), batch.getBatch());
					if (contentFile) {
						asyncService.sendMessage2(batch, admin, records, batch.getSender(), batch.getMsisdn());
					} else if (!hasFile) {
						asyncService.sendMessage(batch, admin, content, batch.getSender(), batch.getMsisdn());
					}
				}

				@Override
				public void afterCompletion(int status) {
					if (status == STATUS_ROLLED_BACK && upload != null) {
						FileUtils.deleteQuietly(upload);
					}
				}
			});
		} catch (CannotCreateTransactionException e) {
			FileUtils.deleteQuietly(upload);
			throw e;
		}
		return true;
	}

	private String[] parseRecipients(String msisdn) throws BusinessException {
		if (msisdn.contains(",")) {
			throw new BusinessException("接收方号码必须以;分割");
		}
		String[] numbers = msisdn.split(";");
		if (numbers.length == 0) {
			throw new BusinessException("接收方号码不能为空");
		}
		for (int i = 0; i < numbers.length; i++) {
			numbers[i] = numbers[i].trim();
			if (numbers[i].isEmpty()) {
				throw new BusinessException("接收方号码不能为空");
			}
		}
		return numbers;
	}

	private File createPostpayUpload(MultipartFile file) throws IOException {
		File folder = new File(filePath, "upload");
		FileUtils.forceMkdir(folder);
		String basename = FilenameUtils.getName(com.liugh.util.FileUtil.safeFileName(file.getOriginalFilename()));
		File upload = File.createTempFile("sms-" + StringUtils.defaultIfBlank(basename, "upload") + ".", ".sms", folder);
		try (InputStream input = file.getInputStream()) {
			FileUtils.copyInputStreamToFile(input, upload);
			return upload;
		} catch (IOException | RuntimeException e) {
			FileUtils.deleteQuietly(upload);
			throw e;
		}
	}

	private void validatePostpayFile(List<String> records, boolean contentFile) throws BusinessException {
		if (records.isEmpty()) {
			throw new BusinessException("文件不能为空");
		}
		if (contentFile && records.size() > 400) {
			throw new BusinessException("文件不能超过400行");
		}
		for (String record : records) {
			if (contentFile) {
				if (StringUtils.isBlank(record)) {
					throw new BusinessException("发送内容不能为空");
				}
			} else {
				String recipient = StringUtils.substringBefore(record, ",");
				if (StringUtils.isBlank(recipient) || recipient.contains(";")) {
					throw new BusinessException("号码文件每行须包含一个接收方号码");
				}
			}
		}
	}

	private String checkFile(File uploadFile, List<String> records, AdminInfo admin, String content) throws IOException,
			BusinessException {
		int ssid = admin.getSsid();
		String consume = null;
		checkFileSize(uploadFile, records, ssid);
		boolean isStartCountryCode = false;
		String countryCode = "";
		String unitPrice = "";
		Map<Integer, List<Map<String, String>>> ssidMap = (Map<Integer, List<Map<String, String>>>)SsidLocalCache.cache.asMap().get("unitPrice");
		if (ssidMap!=null) {
			List<Map<String, String>> countryCodeOrderList = ssidMap.get(ssid);
			if (countryCodeOrderList != null) {
				for (int i = countryCodeOrderList.size()-1; i > 0; i--) {
					for (Entry<String,String> entity: countryCodeOrderList.get(i).entrySet()) {
						if (StringUtils.isNotBlank(records.get(0))&&records.get(0).startsWith(entity.getKey())) {
							isStartCountryCode = true;
							countryCode = entity.getKey();
							unitPrice = entity.getValue();
							break;
						}
					}
					if (isStartCountryCode) {
						break;
					}
				}
			}
		}				
		
		if (!isStartCountryCode) {
			if (uploadFile!=null) {
				FileUtils.deleteQuietly(uploadFile);
			}			
			throw new BusinessException("没有开通相应的路由，请联系管理员开通");
		}
		BigDecimal prepaid = new BigDecimal("0");
		BigDecimal bunit = new BigDecimal(unitPrice);
		for (String record : records) {
			String[] params = record.split(",");			
			if (!params[0].startsWith(countryCode)) {
				if (uploadFile!=null) {
					FileUtils.deleteQuietly(uploadFile);
				}
				throw new BusinessException("同一个文件里面的接收方号码必须为同一个国家");
			}
			String textContent = content;
			if (params.length>1) {
				for (int i = 1; i < params.length; i++) {
					textContent = textContent.replaceFirst("#replace#", params[i]);
				}
			}
			String charset = SmsSendUtil.isUnicode(textContent)? GmmsMessage.AIC_CS_UCS2:GmmsMessage.AIC_CS_ASCII;
			int count = SmsSendUtil.calculateContentSize(textContent, charset);
			if (count ==0) {
				if (uploadFile!=null) {
					FileUtils.deleteQuietly(uploadFile);
				}
				throw new BusinessException("消息内容有异常");
			}
			BigDecimal bCount = new BigDecimal(""+count);			
			prepaid = prepaid.add(bCount.multiply(bunit));
		}
		
		synchronized (admin) {
			//compare credit
			String credit = admin.getCredit();
			
			BigDecimal bcredit = new BigDecimal(credit);
						
			BigDecimal balance = bcredit.subtract(prepaid);
			if (balance.signum()<0) {
				if (uploadFile!=null) {
					FileUtils.deleteQuietly(uploadFile);
				}
				throw new BusinessException("余额不足，请充值后在发送");
			}
			//deduct
			admin.setCredit(""+balance);			
			adminInfoService.updateById(admin);
			consume = String.valueOf(prepaid);
			int batch = queryMaxBatch(ssid)+1;
			logger.info("客户{}已提交，此次提交的批次号：{}，预扣费：{}, 余额：{}",ssid, batch, consume, balance);
		}						
		return consume;
	}

	private void checkFileSize(File uploadFile, List<String> records, int ssid)
			throws BusinessException {
		//1. get file max Length
		Long currentCounts = smsFileInfoService.querySubmitCounts(ssid);
		if (currentCounts!=null && currentCounts>0) {
			if (records.size()>dailyMaxLines-currentCounts) {
				if (uploadFile!=null) {
					FileUtils.deleteQuietly(uploadFile);
				}
				throw new BusinessException("当日提交量不能超过"+dailyMaxLines+"行");
			}
		}
		if (records.size()>maxLines) {
			if (uploadFile!=null) {
				FileUtils.deleteQuietly(uploadFile);
			}
			throw new BusinessException("文件内容长度不能超过"+maxLines+"行");
		}
	}
	
	
	
	
	private int queryMaxBatch(int ssid){
		Integer batch = (Integer)SsidLocalCache.cache.asMap().get("batch_"+ssid);
		if (batch == null) {
			batch = smsFileInfoService.queryMaxBatchNumber(ssid);
			if (batch == null) {
				return 0;
			}
			synchronized (batch){				
	            if(batch >= 9999) {
	            	batch = 0;
	            }
			}
		}		
		return batch;
	}
	
	private void checkBalance(int count, AdminInfo admin)throws Exception{
		if (count> admin.getRemainCount()) {
			throw new BusinessException("余额不足，请充值后在发送");
		}
	}

	@Override
	public String uploadMsisdnFile(AdminInfo admin, MultipartFile file,
			HttpServletRequest request) {
		// TODO Auto-generated method stub
		return null;
	}

	@Override
	public boolean querySendStatus(AdminInfo admin) {
		// TODO Auto-generated method stub
		return false;
	}
	
	
	
}
