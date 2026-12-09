package com.liugh.entity;

import java.io.Serializable;
import java.util.List;

import com.baomidou.mybatisplus.enums.IdType;
import com.baomidou.mybatisplus.annotations.TableId;
import com.baomidou.mybatisplus.annotations.TableField;
import com.baomidou.mybatisplus.activerecord.Model;
import com.baomidou.mybatisplus.annotations.TableName;
import java.io.Serializable;

/**
 * <p>
 * 用户表
 * </p>
 *
 * @author liugh123
 * @since 2018-12-26
 */
@TableName("user_info")
public class UserInfo extends Model<UserInfo> implements Comparable<UserInfo> {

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
     * mac地址支持多个，已；分割
     */
    @TableField("mac_info")
    private String macInfo;
    /**
     * 创建时间
     */
    @TableField("effective_start_time")
    private Long effectiveStartTime;
    
    @TableField(exist = false)
    private List<AppInfo> appInfos;
    @TableField(exist = false)
    private String zoomPwd;
    @TableField("zoom_count")
    private Long zoomCount;   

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

    public String getMacInfo() {
        return macInfo;
    }

    public void setMacInfo(String macInfo) {
        this.macInfo = macInfo;
    }

    public Long getEffectiveStartTime() {
        return effectiveStartTime;
    }

    public void setEffectiveStartTime(Long effectiveStartTime) {
        this.effectiveStartTime = effectiveStartTime;
    }

    public List<AppInfo> getAppInfos() {
		return appInfos;
	}

	public void setAppInfos(List<AppInfo> appInfos) {
		this.appInfos = appInfos;
	}

	@Override
    protected Serializable pkVal() {
        return this.id;
    }
	
	

    public String getZoomPwd() {
		return zoomPwd;
	}

	public void setZoomPwd(String zoomPwd) {
		this.zoomPwd = zoomPwd;
	}

	public Long getZoomCount() {
		return zoomCount;
	}

	public void setZoomCount(Long zoomCount) {
		this.zoomCount = zoomCount;
	}

    @Override
    public String toString() {
        return "UserInfo{" +
        "id=" + id +
        ", username=" + username +
        ", password=" + password +
        ", macInfo=" + macInfo +
        ", zoomCount=" + zoomCount +
        ", effectiveStartTime=" + effectiveStartTime +
        "}";
    }

	@Override
	public int compareTo(UserInfo o) {
		if (this.zoomCount == null ) {
			if (o.getZoomCount() == null) {
				return 0;
			}else {
				return -1;
			}
		}
		if (o.getZoomCount() == null) {
			return 1;
		}
		if (this.zoomCount-o.getZoomCount()>0) {
			return -1;
		}else if (this.zoomCount-o.getZoomCount()<0) {
			return 1;
		}
		return 0;
	}
}
