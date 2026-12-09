package com.liugh.entity;

import java.io.Serializable;

import com.baomidou.mybatisplus.annotations.TableField;
import com.baomidou.mybatisplus.annotations.TableId;
import com.baomidou.mybatisplus.activerecord.Model;
import com.baomidou.mybatisplus.annotations.TableName;
import com.baomidou.mybatisplus.enums.IdType;
import com.liugh.base.TexterResult;

import java.io.Serializable;
import java.util.Date;

/**
 * <p>
 * 
 * </p>
 *
 * @author liugh123
 * @since 2019-06-24
 */
@TableName("texter_msg_info")
public class TexterMsgInfo extends Model<TexterMsgInfo> {

    private static final long serialVersionUID = 1L;
    @TableId(value = "id", type = IdType.AUTO)
    private Integer id;   
    /**
     * 0=未过期，1=已过期
     */
    private int expired;
    @TableField("texter_id")
    private String texterId;
    @TableField("request_date")
	private String requestDate;
    @TableField("status_code")
	private int statusCode;
	private String status;
	@TableField("mcc_mnc")
	private String mccMnc;
	@TableField("expiration_date")
	private String expirationDate;
	private String msisdn;
	@TableField("message_key")
	private String messageKey;
	@TableField("preferred_alpha_numeric_sender")
	private String preferredAlphaNumericSender;
	@TableField("preferred_numeric_sender")
	private String preferredNumericSender;
	private String sender;
	private String content;
	@TableField("phone_received_datetime")
	private String phoneReceivedDateTime;
	@TableField("service_center")
	private String serviceCenter;
	@TableField("result_received_datetime")
	private String resultReceivedDateTime;
	@TableField("synced_with_ntp")
	private boolean syncedWithNTP;
	
	private long timemark;
	@TableField("expird_time")
	private long expirdTime;
	
	@TableField("timemark_date")
	private String timemarkDate;
	
	@TableField("expird_time_date")
	private String expirdTimeDate;
	
	@Override
	protected Serializable pkVal() {
		 return this.id;
	}
	public Integer getId() {
		return id;
	}
	public void setId(Integer id) {
		this.id = id;
	}
	public int getExpired() {
		return expired;
	}
	public void setExpired(int expired) {
		this.expired = expired;
	}
	public String getTexterId() {
		return texterId;
	}
	public void setTexterId(String texterId) {
		this.texterId = texterId;
	}
	public String getRequestDate() {
		return requestDate;
	}
	public void setRequestDate(String requestDate) {
		this.requestDate = requestDate;
	}
	public int getStatusCode() {
		return statusCode;
	}
	public void setStatusCode(int statusCode) {
		this.statusCode = statusCode;
	}
	public String getStatus() {
		return status;
	}
	public void setStatus(String status) {
		this.status = status;
	}
	public String getMccMnc() {
		return mccMnc;
	}
	public void setMccMnc(String mccMnc) {
		this.mccMnc = mccMnc;
	}
	public String getExpirationDate() {
		return expirationDate;
	}
	public void setExpirationDate(String expirationDate) {
		this.expirationDate = expirationDate;
	}
	public String getMsisdn() {
		return msisdn;
	}
	public void setMsisdn(String msisdn) {
		this.msisdn = msisdn;
	}
	public String getMessageKey() {
		return messageKey;
	}
	public void setMessageKey(String messageKey) {
		this.messageKey = messageKey;
	}
	public String getPreferredAlphaNumericSender() {
		return preferredAlphaNumericSender;
	}
	public void setPreferredAlphaNumericSender(String preferredAlphaNumericSender) {
		this.preferredAlphaNumericSender = preferredAlphaNumericSender;
	}
	public String getPreferredNumericSender() {
		return preferredNumericSender;
	}
	public void setPreferredNumericSender(String preferredNumericSender) {
		this.preferredNumericSender = preferredNumericSender;
	}
	public String getSender() {
		return sender;
	}
	public void setSender(String sender) {
		this.sender = sender;
	}
	public String getContent() {
		return content;
	}
	public void setContent(String content) {
		this.content = content;
	}
	public String getPhoneReceivedDateTime() {
		return phoneReceivedDateTime;
	}
	public void setPhoneReceivedDateTime(String phoneReceivedDateTime) {
		this.phoneReceivedDateTime = phoneReceivedDateTime;
	}
	public String getServiceCenter() {
		return serviceCenter;
	}
	public void setServiceCenter(String serviceCenter) {
		this.serviceCenter = serviceCenter;
	}
	public String getResultReceivedDateTime() {
		return resultReceivedDateTime;
	}
	public void setResultReceivedDateTime(String resultReceivedDateTime) {
		this.resultReceivedDateTime = resultReceivedDateTime;
	}
	public boolean isSyncedWithNTP() {
		return syncedWithNTP;
	}
	public void setSyncedWithNTP(boolean syncedWithNTP) {
		this.syncedWithNTP = syncedWithNTP;
	}
	public long getTimemark() {
		return timemark;
	}
	public void setTimemark(long timemark) {
		this.timemark = timemark;
	}
	public long getExpirdTime() {
		return expirdTime;
	}
	public void setExpirdTime(long expirdTime) {
		this.expirdTime = expirdTime;
	}
	public String getTimemarkDate() {
		return timemarkDate;
	}
	public void setTimemarkDate(String timemarkDate) {
		this.timemarkDate = timemarkDate;
	}
	public String getExpirdTimeDate() {
		return expirdTimeDate;
	}
	public void setExpirdTimeDate(String expirdTimeDate) {
		this.expirdTimeDate = expirdTimeDate;
	}			

    
}
