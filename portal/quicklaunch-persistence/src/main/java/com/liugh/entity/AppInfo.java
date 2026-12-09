package com.liugh.entity;

import java.io.Serializable;

import com.baomidou.mybatisplus.annotations.TableField;
import com.baomidou.mybatisplus.annotations.TableId;
import com.baomidou.mybatisplus.activerecord.Model;
import com.baomidou.mybatisplus.annotations.TableName;
import com.baomidou.mybatisplus.enums.IdType;

import java.io.Serializable;

/**
 * <p>
 * 
 * </p>
 *
 * @author liugh123
 * @since 2018-12-31
 */
@TableName("app_info")
public class AppInfo extends Model<AppInfo> {

    private static final long serialVersionUID = 1L;

    /**
     * 用户主键
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    /**
     * app name
     */
    @TableField("app_name")
    private String appName;
    /**
     * app desc
     */
    @TableField("app_desc")
    private String appDesc;
    /**
     * total click number
     */
    @TableField("total_click_number")
    private Long totalClickNumber;
    @TableField("user_id")
    private Long userId;
    
    @TableField(exist = false)
    private Long appTotalCount;


    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getAppName() {
        return appName;
    }

    public void setAppName(String appName) {
        this.appName = appName;
    }

    public String getAppDesc() {
        return appDesc;
    }

    public void setAppDesc(String appDesc) {
        this.appDesc = appDesc;
    }

    public Long getTotalClickNumber() {
        return totalClickNumber;
    }

    public void setTotalClickNumber(Long totalClickNumber) {
        this.totalClickNumber = totalClickNumber;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    @Override
    protected Serializable pkVal() {
        return this.id;
    }

    public Long getAppTotalCount() {
		return appTotalCount;
	}

	public void setAppTotalCount(Long appTotalCount) {
		this.appTotalCount = appTotalCount;
	}

	@Override
    public String toString() {
        return "AppInfo{" +
        "id=" + id +
        ", appName=" + appName +
        ", appDesc=" + appDesc +
        ", totalClickNumber=" + totalClickNumber +
        ", appTotalCount=" + appTotalCount +
        ", userId=" + userId +
        "}";
    }
}
