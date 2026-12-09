package com.liugh.entity;

import java.io.Serializable;

import com.baomidou.mybatisplus.annotations.TableField;
import com.baomidou.mybatisplus.annotations.TableId;
import com.baomidou.mybatisplus.activerecord.Model;
import com.baomidou.mybatisplus.annotations.TableName;
import com.baomidou.mybatisplus.enums.IdType;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * <p>
 * 
 * </p>
 *
 * @author liugh123
 * @since 2019-04-30
 */
@TableName("simulator_configure")
public class SimulatorConfigure extends Model<SimulatorConfigure> {

    private static final long serialVersionUID = 1L;
    @TableId(value = "id", type = IdType.AUTO)
    private Integer id;
    private String status;
    @TableField("customer_name")
    private String customerName;
    @TableField("text_content")
    private String textContent;
    private String sender;
    @TableField("daily_msg_count")
    private int dailyMsgCount;
    @TableField("daily_msg_random")
    private int dailyMsgRandom;
    @TableField("daily_peak_count")
    private int dailyPeakCount;
    @TableField("daily_squared_count")
    private int dailySquaredCount;
    @TableField("daily_peak_time")
    private int dailyPeakTime;
    @TableField("daily_squared_count2")
    private int dailySquaredCount2;
    @TableField("daily_peak_time2")
    private int dailyPeakTime2;
    private int rate;
    private int ssid;
    @TableField("recipient_address")
    private String recipientAddress;
    
    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    @Override
    protected Serializable pkVal() {
        return this.id;
    }

	public String getStatus() {
		return status;
	}

	public void setStatus(String status) {
		this.status = status;
	}

	public String getCustomerName() {
		return customerName;
	}

	public void setCustomerName(String customerName) {
		this.customerName = customerName;
	}

	public String getTextContent() {
		return textContent;
	}

	public void setTextContent(String textContent) {
		this.textContent = textContent;
	}

	public String getSender() {
		return sender;
	}

	public void setSender(String sender) {
		this.sender = sender;
	}

	public int getDailyMsgCount() {
		return dailyMsgCount;
	}

	public void setDailyMsgCount(int dailyMsgCount) {
		this.dailyMsgCount = dailyMsgCount;
	}

	public int getDailyMsgRandom() {
		return dailyMsgRandom;
	}

	public void setDailyMsgRandom(int dailyMsgRandom) {
		this.dailyMsgRandom = dailyMsgRandom;
	}

	public int getDailyPeakCount() {
		return dailyPeakCount;
	}

	public void setDailyPeakCount(int dailyPeakCount) {
		this.dailyPeakCount = dailyPeakCount;
	}

	public int getDailySquaredCount() {
		return dailySquaredCount;
	}

	public void setDailySquaredCount(int dailySquaredCount) {
		this.dailySquaredCount = dailySquaredCount;
	}

	public int getDailyPeakTime() {
		return dailyPeakTime;
	}

	public void setDailyPeakTime(int dailyPeakTime) {
		this.dailyPeakTime = dailyPeakTime;
	}

	public int getRate() {
		return rate;
	}

	public void setRate(int rate) {
		this.rate = rate;
	}

	public int getSsid() {
		return ssid;
	}

	public void setSsid(int ssid) {
		this.ssid = ssid;
	}

	public int getDailySquaredCount2() {
		return dailySquaredCount2;
	}

	public void setDailySquaredCount2(int dailySquaredCount2) {
		this.dailySquaredCount2 = dailySquaredCount2;
	}

	public int getDailyPeakTime2() {
		return dailyPeakTime2;
	}

	public void setDailyPeakTime2(int dailyPeakTime2) {
		this.dailyPeakTime2 = dailyPeakTime2;
	}

	public String getRecipientAddress() {
		return recipientAddress;
	}

	public void setRecipientAddress(String recipientAddress) {
		this.recipientAddress = recipientAddress;
	}	

	
    
}
