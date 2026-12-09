package com.liugh.entity.ssir;

import java.io.Serializable;

import com.baomidou.mybatisplus.activerecord.Model;
import com.baomidou.mybatisplus.annotations.TableField;
import com.baomidou.mybatisplus.annotations.TableId;
import com.baomidou.mybatisplus.annotations.TableName;
import com.baomidou.mybatisplus.enums.IdType;

/**
 * SSIR PA/MSP 列表实体
 * 存储 Endpoint 2 (pa-list) 数据
 */
@TableName("ssir_pa_list")
public class SsirPaList extends Model<SsirPaList> {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Integer id;

    /** ERAU编号(如ERAU0001) */
    @TableField("erau_ref")
    private String erauRef;

    /** PA/MSP组织名 */
    @TableField("pamsp_org_name")
    private String pamspOrgName;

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
