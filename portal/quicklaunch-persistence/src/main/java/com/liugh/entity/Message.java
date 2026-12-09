package com.liugh.entity;

import java.io.Serializable;

import com.baomidou.mybatisplus.annotations.TableField;
import com.baomidou.mybatisplus.annotations.TableId;
import com.baomidou.mybatisplus.annotations.TableName;
import com.baomidou.mybatisplus.enums.IdType;
import com.baomidou.mybatisplus.activerecord.Model;
import java.io.Serializable;

/**
 * <p>
 * 
 * </p>
 *
 * @author liugh123
 * @since 2019-01-18
 */
@TableName("message")
public class Message extends Model<Message> {

    private static final long serialVersionUID = 1L;
    
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    /**
     * 1: 系统消息，2: 普通消息
     */
    @TableField("message_type")
    private Integer messageType;
    @TableField("message_text")
    private String messageText;
    /**
     * 1: yes，0: no
     */
    @TableField("is_historical_message")
    private Integer isHistoricalMessage;
    @TableField("message_version")
    private String messageVersion;
    /**
     * -1: all
     */
    @TableField("message_receiver")
    private String messageReceiver;
    @TableField("effective_start_time")
    private Long effectiveStartTime;
    @TableField("effective_end_time")
    private Long effectiveEndTime;
    @TableField("blacklist_user_id")
    private String blacklistUserId;
    @TableField("blacklist_group_id")
    private String blacklistGroupId;


    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Integer getMessageType() {
        return messageType;
    }

    public void setMessageType(Integer messageType) {
        this.messageType = messageType;
    }

    public String getMessageText() {
        return messageText;
    }

    public void setMessageText(String messageText) {
        this.messageText = messageText;
    }

    public Integer getIsHistoricalMessage() {
        return isHistoricalMessage;
    }

    public void setIsHistoricalMessage(Integer isHistoricalMessage) {
        this.isHistoricalMessage = isHistoricalMessage;
    }

    public String getMessageVersion() {
        return messageVersion;
    }

    public void setMessageVersion(String messageVersion) {
        this.messageVersion = messageVersion;
    }

    public String getMessageReceiver() {
        return messageReceiver;
    }

    public void setMessageReceiver(String messageReceiver) {
        this.messageReceiver = messageReceiver;
    }

    public Long getEffectiveStartTime() {
        return effectiveStartTime;
    }

    public void setEffectiveStartTime(Long effectiveStartTime) {
        this.effectiveStartTime = effectiveStartTime;
    }

    public Long getEffectiveEndTime() {
        return effectiveEndTime;
    }

    public void setEffectiveEndTime(Long effectiveEndTime) {
        this.effectiveEndTime = effectiveEndTime;
    }

    public String getBlacklistUserId() {
        return blacklistUserId;
    }

    public void setBlacklistUserId(String blacklistUserId) {
        this.blacklistUserId = blacklistUserId;
    }

    public String getBlacklistGroupId() {
        return blacklistGroupId;
    }

    public void setBlacklistGroupId(String blacklistGroupId) {
        this.blacklistGroupId = blacklistGroupId;
    }

    @Override
    protected Serializable pkVal() {
        return this.id;
    }

    @Override
    public String toString() {
        return "Message{" +
        "id=" + id +
        ", messageType=" + messageType +
        ", messageText=" + messageText +
        ", isHistoricalMessage=" + isHistoricalMessage +
        ", messageVersion=" + messageVersion +
        ", messageReceiver=" + messageReceiver +
        ", effectiveStartTime=" + effectiveStartTime +
        ", effectiveEndTime=" + effectiveEndTime +
        ", blacklistUserId=" + blacklistUserId +
        ", blacklistGroupId=" + blacklistGroupId +
        "}";
    }
}
