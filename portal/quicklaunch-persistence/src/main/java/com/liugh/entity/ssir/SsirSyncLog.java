package com.liugh.entity.ssir;

import java.io.Serializable;

import com.baomidou.mybatisplus.activerecord.Model;
import com.baomidou.mybatisplus.annotations.TableField;
import com.baomidou.mybatisplus.annotations.TableId;
import com.baomidou.mybatisplus.annotations.TableName;
import com.baomidou.mybatisplus.enums.IdType;

/**
 * SSIR 同步日志实体
 * 记录每次 ComReg SSIR API 同步的结果（成功/失败、统计数据、耗时等）
 */
@TableName("ssir_sync_log")
public class SsirSyncLog extends Model<SsirSyncLog> {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Integer id;

    /** 同步时间 yyyy-MM-dd HH:mm:ss */
    @TableField("sync_time")
    private String syncTime;

    /** 触发方式: AUTO / MANUAL */
    @TableField("trigger_type")
    private String triggerType;

    /** 手动触发的用户名(AUTO时为null) */
    @TableField("trigger_user")
    private String triggerUser;

    /** 1成功 0失败 */
    private boolean success;

    /** API获取的SenderID总数 */
    @TableField("total_fetched")
    private int totalFetched;

    /** 白名单新增数 */
    @TableField("whitelist_added")
    private int whitelistAdded;

    /** 白名单删除数 */
    @TableField("whitelist_deleted")
    private int whitelistDeleted;

    /** OPA授权白名单新增数 */
    @TableField("opa_whitelist_added")
    private int opaWhitelistAdded;

    /** 黑名单新增数 */
    @TableField("blacklist_added")
    private int blacklistAdded;

    /** 失败原因 */
    @TableField("error_msg")
    private String errorMsg;

    /** 同步耗时(毫秒) */
    @TableField("duration_ms")
    private long durationMs;

    /** 是否已发送钉钉告警 */
    @TableField("dingding_sent")
    private boolean dingdingSent;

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

    public String getSyncTime() {
        return syncTime;
    }

    public void setSyncTime(String syncTime) {
        this.syncTime = syncTime;
    }

    public String getTriggerType() {
        return triggerType;
    }

    public void setTriggerType(String triggerType) {
        this.triggerType = triggerType;
    }

    public String getTriggerUser() {
        return triggerUser;
    }

    public void setTriggerUser(String triggerUser) {
        this.triggerUser = triggerUser;
    }

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public int getTotalFetched() {
        return totalFetched;
    }

    public void setTotalFetched(int totalFetched) {
        this.totalFetched = totalFetched;
    }

    public int getWhitelistAdded() {
        return whitelistAdded;
    }

    public void setWhitelistAdded(int whitelistAdded) {
        this.whitelistAdded = whitelistAdded;
    }

    public int getWhitelistDeleted() {
        return whitelistDeleted;
    }

    public void setWhitelistDeleted(int whitelistDeleted) {
        this.whitelistDeleted = whitelistDeleted;
    }

    public int getOpaWhitelistAdded() {
        return opaWhitelistAdded;
    }

    public void setOpaWhitelistAdded(int opaWhitelistAdded) {
        this.opaWhitelistAdded = opaWhitelistAdded;
    }

    public int getBlacklistAdded() {
        return blacklistAdded;
    }

    public void setBlacklistAdded(int blacklistAdded) {
        this.blacklistAdded = blacklistAdded;
    }

    public String getErrorMsg() {
        return errorMsg;
    }

    public void setErrorMsg(String errorMsg) {
        this.errorMsg = errorMsg;
    }

    public long getDurationMs() {
        return durationMs;
    }

    public void setDurationMs(long durationMs) {
        this.durationMs = durationMs;
    }

    public boolean isDingdingSent() {
        return dingdingSent;
    }

    public void setDingdingSent(boolean dingdingSent) {
        this.dingdingSent = dingdingSent;
    }
}
