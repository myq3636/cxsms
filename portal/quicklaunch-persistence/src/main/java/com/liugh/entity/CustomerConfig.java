package com.liugh.entity;

import java.io.Serializable;

import com.baomidou.mybatisplus.annotations.TableField;
import com.baomidou.mybatisplus.activerecord.Model;
import com.baomidou.mybatisplus.annotations.TableName;
import java.io.Serializable;

/**
 * <p>
 * 
 * </p>
 *
 * @author liugh123
 * @since 2019-07-19
 */
@TableName("customer_config")
public class CustomerConfig extends Model<CustomerConfig> {

    private static final long serialVersionUID = 1L;

    private Integer id;
    private Integer ssid;
    /**
     * 单个文件最大行数
     */
    @TableField("sms_file_max_lines")
    private Integer smsFileMaxLines;
    /**
     * 一天上传最大行数
     */
    @TableField("day_max_lines")
    private Integer dayMaxLines;

    @TableField("rate")
    private Integer rate;
    
    @TableField("success_rate")
    private Integer sucessRate;
    
    @TableField("reject_provinces")
    private String rejectProvinces;

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public Integer getSsid() {
        return ssid;
    }

    public void setSsid(Integer ssid) {
        this.ssid = ssid;
    }

    public Integer getSmsFileMaxLines() {
        return smsFileMaxLines;
    }

    public void setSmsFileMaxLines(Integer smsFileMaxLines) {
        this.smsFileMaxLines = smsFileMaxLines;
    }

    public Integer getDayMaxLines() {
        return dayMaxLines;
    }

    public void setDayMaxLines(Integer dayMaxLines) {
        this.dayMaxLines = dayMaxLines;
    }

    @Override
    protected Serializable pkVal() {
        return this.id;
    }

    public Integer getRate() {
		return rate;
	}

	public void setRate(Integer rate) {
		this.rate = rate;
	}
		

	public Integer getSucessRate() {
		return sucessRate;
	}

	public void setSucessRate(Integer sucessRate) {
		this.sucessRate = sucessRate;
	}
	
	

	public String getRejectProvinces() {
		return rejectProvinces;
	}

	public void setRejectProvinces(String rejectProvinces) {
		this.rejectProvinces = rejectProvinces;
	}

	@Override
    public String toString() {
        return "CustomerConfig{" +
        "id=" + id +
        ", ssid=" + ssid +
        ", smsFileMaxLines=" + smsFileMaxLines +
        ", dayMaxLines=" + dayMaxLines +
        ", rate=" + rate +
        "}";
    }
}
