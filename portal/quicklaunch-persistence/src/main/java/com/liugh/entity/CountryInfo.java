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
import java.util.Set;

/**
 * <p>
 * 
 * </p>
 *
 * @author liugh123
 * @since 2019-04-30
 */
@TableName("country_info")
public class CountryInfo extends Model<CountryInfo> implements Comparable{

    private static final long serialVersionUID = 1L;
    @TableId(value = "id", type = IdType.AUTO)
    private Integer id;
    @TableField("country_code")
    private String countryCode;
    private String name;
    //shortname cn, uk
    private String sn;
    private String csn;
    private String cname;
    @TableField(exist = false)
    private List<JXOperatorInfo> opList;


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

	public String getName() {
		return name;
	}

	public void setName(String name) {
		this.name = name;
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

	public List<JXOperatorInfo> getOpList() {
		return opList;
	}

	public void setOpList(List<JXOperatorInfo> opList) {
		this.opList = opList;
	}

	@Override
	public int compareTo(Object o) {
		CountryInfo other = (CountryInfo)o;
		if (this!=null && other!=null && this.name!=null && other.name!=null) {
			return this.name.compareToIgnoreCase(other.name);
		}
		return -1;
	}
    
	
	public static void main(String[] args) {
		List<String> o = new ArrayList<String>();
		o.add("CTGJXPMO-V");
		o.add("abddferea");
		o.add("123adfa");
		o.add("dfdfafdare");
		Collections.sort(o);
		System.out.println(o); 
		CountryInfo co = new CountryInfo();
		List<JXOperatorInfo> pp = new ArrayList<>();
		co.setOpList(pp);
		Set<JXOperatorInfo> opSet = null;
		pp.addAll(opSet);
		System.out.println(co);
	}
    
}
