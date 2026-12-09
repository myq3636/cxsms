package com.liugh.entity.ssir;

import java.util.List;

/**
 * SMS Sender ID Registry - Endpoint 1 响应 DTO
 * GET /opa-auth-list/{format}
 * OPA（Originating Participating Aggregator）被授权的 Sender ID 列表
 */
public class SsirOpaAuthRecord {

    /**
     * SMS Sender ID Registry 唯一标识，如 "SIDR-00001"
     * 对应 JSON 字段: "SidrId"
     */
    private String sidrId;

    /**
     * Sender ID 所有者（SIDO = Sender ID Owner）组织名，最长 100 位
     * 对应 JSON 字段: "SidoName"
     */
    private String sidoName;

    /**
     * Sender ID 文本，最长 11 位
     * 对应 JSON 字段: "SenderID"
     */
    private String senderID;

    /**
     * 授权代表 SIDO 发送的第三方名称列表
     * 对应 JSON 字段: "ThirdParties"
     */
    private List<String> thirdParties;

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

    public String getSenderID() {
        return senderID;
    }

    public void setSenderID(String senderID) {
        this.senderID = senderID;
    }

    public List<String> getThirdParties() {
        return thirdParties;
    }

    public void setThirdParties(List<String> thirdParties) {
        this.thirdParties = thirdParties;
    }

    @Override
    public String toString() {
        return "SsirOpaAuthRecord{sidrId='" + sidrId + "', sidoName='" + sidoName
                + "', senderID='" + senderID + "', thirdParties=" + thirdParties + "}";
    }
}
