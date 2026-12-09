package com.liugh.entity.ssir;

/**
 * SMS Sender ID Registry - Endpoint 2 响应 DTO
 * GET /pa-list/{format}
 * 所有已注册 PA/MSP 组织名单
 */
public class SsirPaListRecord {

    /**
     * ERAU 编号，如 "ERAU0001"
     * 对应 JSON 字段: "ErauRef"
     */
    private String erauRef;

    /**
     * PA/MSP 组织名，最长 100 位
     * 对应 JSON 字段: "PamspOrgName"
     */
    private String pamspOrgName;

    public String getErauRef() {
        return erauRef;
    }

    public void setErauRef(String erauRef) {
        this.erauRef = erauRef;
    }

    public String getPamspOrgName() {
        return pamspOrgName;
    }

    public void setPamspOrgName(String pamspOrgName) {
        this.pamspOrgName = pamspOrgName;
    }

    @Override
    public String toString() {
        return "SsirPaListRecord{erauRef='" + erauRef + "', pamspOrgName='" + pamspOrgName + "'}";
    }
}
