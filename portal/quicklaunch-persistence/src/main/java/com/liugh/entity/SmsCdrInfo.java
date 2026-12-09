package com.liugh.entity;

import java.io.Serializable;

import com.baomidou.mybatisplus.annotations.TableField;
import com.baomidou.mybatisplus.annotations.TableId;
import com.baomidou.mybatisplus.activerecord.Model;
import com.baomidou.mybatisplus.annotations.TableName;
import com.baomidou.mybatisplus.enums.IdType;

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
@TableName("sms_cdr_info")
public class SmsCdrInfo extends Model<SmsCdrInfo> {

    private static final long serialVersionUID = 1L;
    @TableId(value = "id", type = IdType.AUTO)
    private Integer id;
    /**
     * 上传文件
     */
    private String filename;
    private Integer batch;
    private Integer ssid;
    /**
     * 第几行
     */
    @TableField("file_line")
    private Integer fileLine;
    /**
     * 0=已发送，1=失败，2=状态报告成功,3=状态报告失败
     */
    private Integer status;
    private String content;
    private String msisdn;
    @TableField("msg_id")
    private String msgId;
    private String province;
    private String city;
    @TableField("mobile_type")
    private String mobileType;
    
    private Date timemark;

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public String getFilename() {
        return filename;
    }

    public void setFilename(String filename) {
        this.filename = filename;
    }

    public Integer getBatch() {
        return batch;
    }

    public void setBatch(Integer batch) {
        this.batch = batch;
    }

    public Integer getSsid() {
        return ssid;
    }

    public void setSsid(Integer ssid) {
        this.ssid = ssid;
    }

    public Integer getFileLine() {
        return fileLine;
    }

    public void setFileLine(Integer fileLine) {
        this.fileLine = fileLine;
    }

    public Integer getStatus() {
        return status;
    }

    public void setStatus(Integer status) {
        this.status = status;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getMsisdn() {
        return msisdn;
    }

    public void setMsisdn(String msisdn) {
        this.msisdn = msisdn;
    }

    public String getMsgId() {
        return msgId;
    }

    public void setMsgId(String msgId) {
        this.msgId = msgId;
    }

    public String getProvince() {
        return province;
    }

    public void setProvince(String province) {
        this.province = province;
    }

    public String getCity() {
        return city;
    }

    public void setCity(String city) {
        this.city = city;
    }
    
    

    public String getMobileType() {
		return mobileType;
	}

	public void setMobileType(String mobileType) {
		this.mobileType = mobileType;
	}

	@Override
    protected Serializable pkVal() {
        return this.id;
    }
	
	

    public Date getTimemark() {
		return timemark;
	}

	public void setTimemark(Date timemark) {
		this.timemark = timemark;
	}

	@Override
    public String toString() {
        return "SmsCdrInfo{" +
        "id=" + id +
        ", filename=" + filename +
        ", batch=" + batch +
        ", ssid=" + ssid +
        ", fileLine=" + fileLine +
        ", status=" + status +
        ", content=" + content +
        ", msisdn=" + msisdn +
        ", msgId=" + msgId +
        ", province=" + province +
        ", city=" + city +
        "}";
    }
}
