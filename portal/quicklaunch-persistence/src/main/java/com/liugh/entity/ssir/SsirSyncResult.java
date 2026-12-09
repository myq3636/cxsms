package com.liugh.entity.ssir;

/**
 * SSIR 同步执行结果 DTO
 * 用于记录每次同步操作的统计数据和状态
 */
public class SsirSyncResult {

    /** 白名单新增条数 */
    private int whitelistAdded;

    /** 白名单删除条数（已注销的 Sender ID）*/
    private int whitelistDeleted;

    /** 黑名单新增条数（auto-blacklist 模式下） */
    private int blacklistAdded;

    /** 黑名单删除条数 */
    private int blacklistDeleted;

    /** OPA 授权白名单新增条数 */
    private int opaWhitelistAdded;

    /** 同步是否成功 */
    private boolean success;

    /** 失败原因（success=false 时有值） */
    private String errorMsg;

    /** 同步执行时间，格式 yyyy-MM-dd HH:mm:ss */
    private String syncTime;

    /** 本次从 API 获取的 Sender ID 总数 */
    private int totalFetched;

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

    public int getBlacklistAdded() {
        return blacklistAdded;
    }

    public void setBlacklistAdded(int blacklistAdded) {
        this.blacklistAdded = blacklistAdded;
    }

    public int getBlacklistDeleted() {
        return blacklistDeleted;
    }

    public void setBlacklistDeleted(int blacklistDeleted) {
        this.blacklistDeleted = blacklistDeleted;
    }

    public int getOpaWhitelistAdded() {
        return opaWhitelistAdded;
    }

    public void setOpaWhitelistAdded(int opaWhitelistAdded) {
        this.opaWhitelistAdded = opaWhitelistAdded;
    }

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public String getErrorMsg() {
        return errorMsg;
    }

    public void setErrorMsg(String errorMsg) {
        this.errorMsg = errorMsg;
    }

    public String getSyncTime() {
        return syncTime;
    }

    public void setSyncTime(String syncTime) {
        this.syncTime = syncTime;
    }

    public int getTotalFetched() {
        return totalFetched;
    }

    public void setTotalFetched(int totalFetched) {
        this.totalFetched = totalFetched;
    }

    @Override
    public String toString() {
        return "SsirSyncResult{success=" + success
                + ", whitelistAdded=" + whitelistAdded
                + ", whitelistDeleted=" + whitelistDeleted
                + ", opaWhitelistAdded=" + opaWhitelistAdded
                + ", blacklistAdded=" + blacklistAdded
                + ", totalFetched=" + totalFetched
                + ", syncTime='" + syncTime + "'"
                + (success ? "" : ", errorMsg='" + errorMsg + "'")
                + "}";
    }
}
