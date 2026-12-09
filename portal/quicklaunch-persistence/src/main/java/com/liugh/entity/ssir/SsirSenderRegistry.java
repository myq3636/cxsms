package com.liugh.entity.ssir;

import java.io.Serializable;

import com.baomidou.mybatisplus.activerecord.Model;
import com.baomidou.mybatisplus.annotations.TableField;
import com.baomidou.mybatisplus.annotations.TableId;
import com.baomidou.mybatisplus.annotations.TableName;
import com.baomidou.mybatisplus.enums.IdType;

/**
 * SSIR Sender 注册列表实体
 * 存储 Endpoint 3 (senderid-list) + Endpoint 1 (opa-auth-list) 合并数据
 */
@TableName("ssir_sender_registry")
public class SsirSenderRegistry extends Model<SsirSenderRegistry> {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Integer id;

    /** Sender ID 文本(最长11位) */
    @TableField("sender_id")
    private String senderId;

    /** SIDR注册编号(如SIDR-00001)，来自 Endpoint 1 */
    @TableField("sidr_id")
    private String sidrId;

    /** Sender ID Owner组织名，来自 Endpoint 1 */
    @TableField("sido_name")
    private String sidoName;

    /** 授权第三方列表(逗号分隔)，来自 Endpoint 1 */
    @TableField("third_parties")
    private String thirdParties;

    /** 数据来源: SENDERID_LIST / OPA_AUTH */
    private String source;

    /** 合规状态: REGISTERED / DEREGISTERED / UNKNOWN */
    @TableField("compliance_status")
    private String complianceStatus;

    /** 最后同步时间 */
    @TableField("sync_time")
    private String syncTime;

    /** 首次入库时间 */
    @TableField("create_time")
    private String createTime;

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

    public String getSenderId() {
        return senderId;
    }

    public void setSenderId(String senderId) {
        this.senderId = senderId;
    }

    public String getSidrId() {
        return sidrId;
    }

    public void setSidrId(String sidrId) {
        this.sidrId = sidrId;
    }

    public String getSidoName() {
        return sidoName;
    }

    public void setSidoName(String sidoName) {
        this.sidoName = sidoName;
    }

    public String getThirdParties() {
        return thirdParties;
    }

    public void setThirdParties(String thirdParties) {
        this.thirdParties = thirdParties;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public String getComplianceStatus() {
        return complianceStatus;
    }

    public void setComplianceStatus(String complianceStatus) {
        this.complianceStatus = complianceStatus;
    }

    public String getSyncTime() {
        return syncTime;
    }

    public void setSyncTime(String syncTime) {
        this.syncTime = syncTime;
    }

    public String getCreateTime() {
        return createTime;
    }

    public void setCreateTime(String createTime) {
        this.createTime = createTime;
    }
}
