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
 * @since 2019-01-01
 */
@TableName("version_info")
public class VersionInfo extends Model<VersionInfo> {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    /**
     * version number 10
     */
    private Integer version;
    /**
     * 1.0
     */
    @TableField("version_desc")
    private String versionDesc;
    @TableField("package_url")
    private String packageUrl;
    private String description;
    private String uploader;
    @TableField("uploader_time")
    private String uploaderTime;


    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }

    public String getVersionDesc() {
        return versionDesc;
    }

    public void setVersionDesc(String versionDesc) {
        this.versionDesc = versionDesc;
    }

    public String getPackageUrl() {
        return packageUrl;
    }

    public void setPackageUrl(String packageUrl) {
        this.packageUrl = packageUrl;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getUploader() {
        return uploader;
    }

    public void setUploader(String uploader) {
        this.uploader = uploader;
    }

    public String getUploaderTime() {
        return uploaderTime;
    }

    public void setUploaderTime(String uploaderTime) {
        this.uploaderTime = uploaderTime;
    }

    @Override
    protected Serializable pkVal() {
        return this.id;
    }

    @Override
    public String toString() {
        return "VersionInfo{" +
        "id=" + id +
        ", version=" + version +
        ", versionDesc=" + versionDesc +
        ", packageUrl=" + packageUrl +
        ", description=" + description +
        ", uploader=" + uploader +
        ", uploaderTime=" + uploaderTime +
        "}";
    }
}
