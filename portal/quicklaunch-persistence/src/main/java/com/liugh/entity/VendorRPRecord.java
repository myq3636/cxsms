package com.liugh.entity;

import java.io.Serializable;

import com.baomidou.mybatisplus.annotations.TableField;
import com.baomidou.mybatisplus.annotations.TableId;
import com.baomidou.mybatisplus.activerecord.Model;
import com.baomidou.mybatisplus.annotations.TableName;
import com.baomidou.mybatisplus.enums.IdType;


@TableName("vendor_rp_record")
public class VendorRPRecord extends Model<VendorRPRecord> {

    private static final long serialVersionUID = 1L;
    @TableId(value = "id", type = IdType.AUTO)
    private Integer id;
    private String country;
    private String ossid;
    //0=未使用，1=正在使用，2=已失败。
    private String rssid;
    private String rpssid;
    private String createtime;
    private String comment;
    
    @Override
    protected Serializable pkVal() {
        return this.id;
    }
    
	public Integer getId() {
		return id;
	}

	public String getCountry() {
		return country;
	}

	public void setCountry(String country) {
		this.country = country;
	}

	public String getOssid() {
		return ossid;
	}

	public void setOssid(String ossid) {
		this.ossid = ossid;
	}

	public String getRssid() {
		return rssid;
	}

	public void setRssid(String rssid) {
		this.rssid = rssid;
	}

	public String getRpssid() {
		return rpssid;
	}

	public void setRpssid(String rpssid) {
		this.rpssid = rpssid;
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

	@Override
	public String toString() {
		return country + ":" + ossid + ":" + rssid + ":" + rpssid;
	}

	
	    
}
