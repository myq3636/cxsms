package com.liugh.entity;

import java.io.Serializable;
import java.util.Date;

import com.baomidou.mybatisplus.activerecord.Model;
import com.baomidou.mybatisplus.annotations.TableField;
import com.baomidou.mybatisplus.annotations.TableId;
import com.baomidou.mybatisplus.annotations.TableName;
import com.baomidou.mybatisplus.enums.IdType;

/** 新版路由的一次发布（docs/Portal新版路由页面设计.md 4.2、6.3） */
@TableName("routing_publish")
public class RoutingPublish extends Model<RoutingPublish> {

    private static final long serialVersionUID = 1L;

    @TableId(value="id",type=IdType.AUTO)
    private Integer id;
    /** 网关：customer_info.site；只有一套网关时为空（docs/Portal路由页面多网关设计.md） */
    private String gateway;
    @TableField("file_name")
    private String fileName;
    private Integer ossid;
    /** 这次发布的完整文件 */
    @TableField("file_text")
    private String fileText;
    @TableField("file_md5")
    private String fileMd5;
    /** 发布前网关在用的内容（规范化后） */
    @TableField("base_md5")
    private String baseMd5;
    /** running / ok / failed / timeout */
    private String result;
    /** 每个 Core 的加载结果、失败原因 */
    private String detail;
    @TableField("published_by")
    private String publishedBy;
    @TableField("published_at")
    private Date publishedAt;

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public String getGateway() {
        return gateway;
    }

    public void setGateway(String gateway) {
        this.gateway = gateway;
    }

    public String getFileName() {
        return fileName;
    }

    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public Integer getOssid() {
        return ossid;
    }

    public void setOssid(Integer ossid) {
        this.ossid = ossid;
    }

    public String getFileText() {
        return fileText;
    }

    public void setFileText(String fileText) {
        this.fileText = fileText;
    }

    public String getFileMd5() {
        return fileMd5;
    }

    public void setFileMd5(String fileMd5) {
        this.fileMd5 = fileMd5;
    }

    public String getBaseMd5() {
        return baseMd5;
    }

    public void setBaseMd5(String baseMd5) {
        this.baseMd5 = baseMd5;
    }

    public String getResult() {
        return result;
    }

    public void setResult(String result) {
        this.result = result;
    }

    public String getDetail() {
        return detail;
    }

    public void setDetail(String detail) {
        this.detail = detail;
    }

    public String getPublishedBy() {
        return publishedBy;
    }

    public void setPublishedBy(String publishedBy) {
        this.publishedBy = publishedBy;
    }

    public Date getPublishedAt() {
        return publishedAt;
    }

    public void setPublishedAt(Date publishedAt) {
        this.publishedAt = publishedAt;
    }

    @Override
    protected Serializable pkVal() {
        return this.id;
    }

}
