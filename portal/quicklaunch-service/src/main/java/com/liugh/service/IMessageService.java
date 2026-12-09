package com.liugh.service;

import java.util.List;

import javax.servlet.http.HttpServletRequest;

import org.springframework.web.multipart.MultipartFile;

import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.service.IService;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.Message;
import com.liugh.entity.UserInfo;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author liugh123
 * @since 2019-01-02
 */
public interface IMessageService extends IService<Message> {

	void addBlacklist(JSONObject requestJson, UserInfo user);

	public List<Message> queryNonHistoricalSystemMessage(JSONObject requestJson);
	
	public List<Message> queryNonHistoricalCommonMessage(JSONObject requestJson);
	
	public List<Message> queryHistoricalSystemMessage(JSONObject requestJson);
	
	public List<Message> queryHistoricalCommonMessage(JSONObject requestJson);

	List<Message> queryMessageList();

	void createMessage(JSONObject requestJson);
	boolean sendMessage(AdminInfo admin, MultipartFile file, String content, String sender, 
			String msisdn, String dateTime, String rssid) throws Exception;
	boolean sendMessageForPostpay(AdminInfo admin, MultipartFile file, String content, 
			String sender, String msisdn, String dateTime, String rssid) throws Exception;
	boolean sendMessageForPostpayWithContentFile(AdminInfo admin, MultipartFile file, String content, 
			String sender, String msisdn, String dateTime, String rssid) throws Exception;

	void deleteMessage(JSONObject requestJson);
	
	void deleteExpiredMsgTask() throws Exception;
	
	public String uploadMsisdnFile(AdminInfo admin,MultipartFile file, HttpServletRequest request);
	public boolean querySendStatus(AdminInfo admin);
}
