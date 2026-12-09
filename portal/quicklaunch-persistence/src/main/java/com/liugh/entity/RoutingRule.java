package com.liugh.entity;

import java.io.Serializable;
import java.util.Date;
import java.util.List;

import com.baomidou.mybatisplus.activerecord.Model;
import com.baomidou.mybatisplus.annotations.TableField;
import com.baomidou.mybatisplus.annotations.TableId;
import com.baomidou.mybatisplus.annotations.TableName;
import com.baomidou.mybatisplus.enums.IdType;

/** 新版路由规则：文件里的一条规则（docs/Portal新版路由页面设计.md 4.2） */
@TableName("routing_rule")
public class RoutingRule extends Model<RoutingRule> {

    private static final long serialVersionUID = 1L;

    @TableId(value="id",type=IdType.AUTO)
    private Integer id;
    /** 网关：customer_info.site；只有一套网关时为空（docs/Portal路由页面多网关设计.md） */
    private String gateway;
    /** 文件名去掉 _routingInfo.cfg：客户名、{业务类型}_default，或号码文件 {客户}_num */
    @TableField("file_name")
    private String fileName;
    /** 客户 ssid；默认路由文件为 0 */
    private Integer ossid;
    /** sec / number / op / main */
    private String layer;
    /** 0 主路由，1～10 备份 */
    private Integer level;
    /** 前缀 / 运营商 id，; 分隔；号码层为空（号码在 routing_rule_number） */
    @TableField("group_keys")
    private String groupKeys;
    /** 1～100 */
    private Integer priority;
    /** 通道名：V1 | V1:70,V2:30 | V1,V2 */
    private String relay;
    private String sender;
    @TableField("keyword_id")
    private String keywordId;
    @TableField("exclude_sender")
    private String excludeSender;
    @TableField("exclude_keyword_id")
    private String excludeKeywordId;
    @TableField("exclude_phone_prefix")
    private String excludePhonePrefix;
    @TableField("template_id")
    private String templateId;
    /** IsReplaceTemplateBySender：1 只对 Sender 里的发送方替换 */
    @TableField("template_by_sender")
    private Integer templateBySender;
    private String remark;
    /** 0 已发布；1 修改待发布；2 新增待发布；3 删除待发布 */
    private Integer status;
    /** status=1 时修改前（已发布）的内容 JSON */
    private String published;
    @TableField("updated_by")
    private String updatedBy;
    @TableField("updated_at")
    private Date updatedAt;
    /** 号码层的号码（不在本表，routing_rule_number） */
    @TableField(exist = false)
    private List<String> numbers;
    /** 号码层的号码个数（列表用） */
    @TableField(exist = false)
    private Integer numberCount;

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

    public String getLayer() {
        return layer;
    }

    public void setLayer(String layer) {
        this.layer = layer;
    }

    public Integer getLevel() {
        return level;
    }

    public void setLevel(Integer level) {
        this.level = level;
    }

    public String getGroupKeys() {
        return groupKeys;
    }

    public void setGroupKeys(String groupKeys) {
        this.groupKeys = groupKeys;
    }

    public Integer getPriority() {
        return priority;
    }

    public void setPriority(Integer priority) {
        this.priority = priority;
    }

    public String getRelay() {
        return relay;
    }

    public void setRelay(String relay) {
        this.relay = relay;
    }

    public String getSender() {
        return sender;
    }

    public void setSender(String sender) {
        this.sender = sender;
    }

    public String getKeywordId() {
        return keywordId;
    }

    public void setKeywordId(String keywordId) {
        this.keywordId = keywordId;
    }

    public String getExcludeSender() {
        return excludeSender;
    }

    public void setExcludeSender(String excludeSender) {
        this.excludeSender = excludeSender;
    }

    public String getExcludeKeywordId() {
        return excludeKeywordId;
    }

    public void setExcludeKeywordId(String excludeKeywordId) {
        this.excludeKeywordId = excludeKeywordId;
    }

    public String getExcludePhonePrefix() {
        return excludePhonePrefix;
    }

    public void setExcludePhonePrefix(String excludePhonePrefix) {
        this.excludePhonePrefix = excludePhonePrefix;
    }

    public String getTemplateId() {
        return templateId;
    }

    public void setTemplateId(String templateId) {
        this.templateId = templateId;
    }

    public Integer getTemplateBySender() {
        return templateBySender;
    }

    public void setTemplateBySender(Integer templateBySender) {
        this.templateBySender = templateBySender;
    }

    public String getRemark() {
        return remark;
    }

    public void setRemark(String remark) {
        this.remark = remark;
    }

    public Integer getStatus() {
        return status;
    }

    public void setStatus(Integer status) {
        this.status = status;
    }

    public String getPublished() {
        return published;
    }

    public void setPublished(String published) {
        this.published = published;
    }

    public String getUpdatedBy() {
        return updatedBy;
    }

    public void setUpdatedBy(String updatedBy) {
        this.updatedBy = updatedBy;
    }

    public Date getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Date updatedAt) {
        this.updatedAt = updatedAt;
    }

    public List<String> getNumbers() {
        return numbers;
    }

    public void setNumbers(List<String> numbers) {
        this.numbers = numbers;
    }

    public Integer getNumberCount() {
        return numberCount;
    }

    public void setNumberCount(Integer numberCount) {
        this.numberCount = numberCount;
    }

    @Override
    protected Serializable pkVal() {
        return this.id;
    }

    public static final int PUBLISHED = 0, MODIFIED = 1, ADDED = 2, DELETED = 3;

}
