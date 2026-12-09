package com.liugh.entity;

import java.io.Serializable;

import com.baomidou.mybatisplus.annotations.TableField;
import com.baomidou.mybatisplus.annotations.TableId;
import com.baomidou.mybatisplus.activerecord.Model;
import com.baomidou.mybatisplus.annotations.TableName;
import com.baomidou.mybatisplus.enums.IdType;


/**
 * <p>
 * 
 * </p>
 *
 * @author liugh123
 * @since 2019-06-03
 */
@TableName("senderwhitelist")
public class SenderWhitelist extends Model<SenderWhitelist> {

    private static final long serialVersionUID = 1L;
    
    @TableId(value = "id", type = IdType.AUTO)
    private Integer id;
    private String sender;
    //-1:default customer; -2:default vendor
    private int ssid;
    //wl:whitelist;rp:replace
    private String action;
    private String country;
    private String rpsender;
    //0:customer;1:vendor
    private int customer;
    
    private String createtime;
    private String comment;
    //-1:pa rp sender record for sg. other should be 0
    private int rpssid;
    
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

	public String getSender() {
		return sender;
	}

	public void setSender(String sender) {
		this.sender = sender;
	}

	public int getSsid() {
		return ssid;
	}

	public void setSsid(int ssid) {
		this.ssid = ssid;
	}

	public String getAction() {
		return action;
	}

	public void setAction(String action) {
		this.action = action;
	}

	public String getCountry() {
		return country;
	}

	public void setCountry(String country) {
		this.country = country;
	}

	public String getRpsender() {
		return rpsender;
	}

	public void setRpsender(String rpsender) {
		this.rpsender = rpsender;
	}

	public int getCustomer() {
		return customer;
	}

	public void setCustomer(int customer) {
		this.customer = customer;
	}

	public String getCreatetime() {
		return createtime;
	}

	public void setCreatetime(String createtime) {
		this.createtime = createtime;
	}

	public String getComment() {
		return comment;
	}

	public void setComment(String comment) {
		this.comment = comment;
	}

	public int getRpssid() {
		return rpssid;
	}

	public void setRpssid(int rpssid) {
		this.rpssid = rpssid;
	}	
	
	
	    
}
