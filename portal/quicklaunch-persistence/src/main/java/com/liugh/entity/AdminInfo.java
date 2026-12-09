package com.liugh.entity;

import java.io.Serializable;
import java.util.Comparator;

import com.baomidou.mybatisplus.enums.IdType;
import com.baomidou.mybatisplus.annotations.TableId;
import com.baomidou.mybatisplus.annotations.TableField;
import com.baomidou.mybatisplus.activerecord.Model;
import com.baomidou.mybatisplus.annotations.TableName;
import com.liugh.base.BusinessException;

import java.io.Serializable;

import org.apache.commons.io.FileUtils;

/**
 * <p>
 * 用户表
 * </p>
 *
 * @author liugh123
 * @since 2019-01-04
 */
@TableName("admin_info")
public class AdminInfo extends Model<AdminInfo> implements Comparable<AdminInfo> {

    private static final long serialVersionUID = 1L;

    /**
     * 用户主键
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    /**
     * 登录名
     */
    private String username;
    /**
     * 密码
     */
    // never in a JSON answer (it was in the admin list, the login answer, the user lists), docs/Portal安全与性能改造说明.md S4
    @com.alibaba.fastjson.annotation.JSONField(serialize = false)
    private String password;
    /**
     * 昵称
     */
    private String nickname;
    /**
     * 头像图片压缩编码
     */
    private String imgBase64;
    /**
     * 个人描述
     */
    private String descrption;
    /**
     * 手机号
     */
    @TableField("phone_number")
    private String phoneNumber;
    /**
     * 0:未确认，1:已确认
     */
    private Integer status;
    /**
     * 0:普通管理员 , 1:超级管理员
     */
    private Integer role;
    
    private Integer ssid;
    @TableField("customer_name")
    private String customerName;
    
    private String credit;
    @TableField("remain_count")
    private Long remainCount;
    /**
     * 0=portal, 1=gateway
     */
    private int source;


    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getNickname() {
        return nickname;
    }

    public void setNickname(String nickname) {
        this.nickname = nickname;
    }

    public String getImgBase64() {
        return imgBase64;
    }

    public void setImgBase64(String imgBase64) {
        this.imgBase64 = imgBase64;
    }

    public String getDescrption() {
        return descrption;
    }

    public void setDescrption(String descrption) {
        this.descrption = descrption;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }

    public void setPhoneNumber(String phoneNumber) {
        this.phoneNumber = phoneNumber;
    }

    public Integer getStatus() {
        return status;
    }

    public void setStatus(Integer status) {
        this.status = status;
    }

    public Integer getRole() {
        return role;
    }

    public void setRole(Integer role) {
        this.role = role;
    }   
    
    public Integer getSsid() {
		return ssid;
	}

	public void setSsid(Integer ssid) {
		this.ssid = ssid;
	}

	public String getCustomerName() {
		return customerName;
	}

	public void setCustomerName(String customerName) {
		this.customerName = customerName;
	}

	
	
	public String getCredit() {
		return credit;
	}

	public void setCredit(String credit) {
		
		this.credit = credit;
				
	}

	public void deductCredit(float prepaid) {
		
	}
	
	
	public Long getRemainCount() {
		return remainCount;
	}

	public void setRemainCount(Long remainCount) {
		this.remainCount = remainCount;
	}

	@Override
    protected Serializable pkVal() {
        return this.id;
    }
	

    public int getSource() {
		return source;
	}

	public void setSource(int source) {
		this.source = source;
	}

	@Override
    public String toString() {
        return "AdminInfo{" +
        "id=" + id +
        ", username=" + username +
        ", password=" + password +
        ", nickname=" + nickname +
        ", imgBase64=" + imgBase64 +
        ", descrption=" + descrption +
        ", phoneNumber=" + phoneNumber +
        ", status=" + status +
        ", role=" + role +
        "}";
    }

	@Override
	public int compareTo(AdminInfo o) {
		int cp = this.username.compareTo(o.getUsername());
		if(cp == 0) {
			cp = this.descrption.compareTo(o.getDescrption());
		}
		return cp;
	}
}
