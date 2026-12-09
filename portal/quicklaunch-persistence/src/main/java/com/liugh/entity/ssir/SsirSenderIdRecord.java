package com.liugh.entity.ssir;

/**
 * SMS Sender ID Registry - Endpoint 3 响应 DTO
 * GET /senderid-list/{format}
 * 全量已注册 Sender ID 列表（白名单来源）
 */
public class SsirSenderIdRecord {

    /**
     * 注册的 Sender ID 文本，最长 11 位
     * 对应 JSON 字段: "SenderID"
     */
    private String senderID;

    public String getSenderID() {
        return senderID;
    }

    public void setSenderID(String senderID) {
        this.senderID = senderID;
    }

    @Override
    public String toString() {
        return "SsirSenderIdRecord{senderID='" + senderID + "'}";
    }
}
