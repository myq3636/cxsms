package com.liugh.entity;

import java.io.Serializable;

import com.baomidou.mybatisplus.annotations.TableField;
import com.baomidou.mybatisplus.annotations.TableId;
import com.baomidou.mybatisplus.activerecord.Model;
import com.baomidou.mybatisplus.annotations.TableName;
import com.baomidou.mybatisplus.enums.IdType;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * <p>
 * 
 * </p>
 *
 * @author liugh123
 * @since 2019-04-30
 */
@TableName("jx_operator_info")
public class JXOperatorInfo extends Model<JXOperatorInfo> implements Comparable{

    private static final long serialVersionUID = 1L;
    @TableId(value = "id", type = IdType.AUTO)
    private Integer id;
    @TableField("country_code")
    private String countryCode;
    @TableField("country_name")
    private String countryName;
    //shortname cn, uk
    private String sn;
    private String csn;
    private String cname;
    private String mccmnc;
    @TableField("operator_name")
    private String operatorName;
    @TableField("operator_short_name")
    private String operatorShortName;    


    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    @Override
    protected Serializable pkVal() {
        return this.id;
    }

	

	public String getCountryCode() {
		return countryCode;
	}

	public void setCountryCode(String countryCode) {
		this.countryCode = countryCode;
	}

	
	public String getSn() {
		return sn;
	}

	public void setSn(String sn) {
		this.sn = sn;
	}

	public String getCsn() {
		return csn;
	}

	public void setCsn(String csn) {
		this.csn = csn;
	}

	public String getCname() {
		return cname;
	}

	public void setCname(String cname) {
		this.cname = cname;
	}

	@Override
	public int compareTo(Object o) {
		JXOperatorInfo other = (JXOperatorInfo)o;
		if (this!=null && other!=null && this.mccmnc!=null && other.getMccmnc()!=null) {
			return this.mccmnc.compareToIgnoreCase(other.getMccmnc());
		}
		return -1;
	}
    
	@Override
	public boolean equals(Object obj) {
		JXOperatorInfo other = (JXOperatorInfo)obj;
		if(other == null || this == null) {
			return false;
		}
	    return this.id.equals(other.getId());		
	}
	
	@Override
	public int hashCode() {
		// TODO Auto-generated method stub
		return Objects.hashCode(id);
	}
	
	public String getCountryName() {
		return countryName;
	}

	public void setCountryName(String countryName) {
		this.countryName = countryName;
	}

	public String getMccmnc() {
		return mccmnc;
	}

	public void setMccmnc(String mccmnc) {
		this.mccmnc = mccmnc;
	}

	public String getOperatorName() {
		return operatorName;
	}

	public void setOperatorName(String operatorName) {
		this.operatorName = operatorName;
	}		

	public String getOperatorShortName() {
		return operatorShortName;
	}

	public void setOperatorShortName(String operatorShortName) {
		this.operatorShortName = operatorShortName;
	}	

	public static void main(String[] args) {
		List<String> o = new ArrayList<String>();
		o.add("CTGJXPMO-V");
		o.add("abddferea");
		o.add("123adfa");
		o.add("dfdfafdare");
		Collections.sort(o);
		System.out.println(o); 
	}
    
}
