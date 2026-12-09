package com.liugh.entity;

import java.io.Serializable;

import com.baomidou.mybatisplus.annotations.TableField;
import com.baomidou.mybatisplus.annotations.TableId;
import com.baomidou.mybatisplus.activerecord.Model;
import com.baomidou.mybatisplus.annotations.TableName;
import com.baomidou.mybatisplus.enums.IdType;

import java.io.Serializable;

/**
 * <p>
 * 
 * </p>
 *
 * @author liugh123
 * @since 2019-06-03
 */
@TableName("unit_price_routing")
public class UnitPriceRouting extends Model<UnitPriceRouting> implements Comparable<UnitPriceRouting>{

    private static final long serialVersionUID = 1L;
    
    @TableId(value = "id", type = IdType.AUTO)
    private Integer id;
    private Integer ssid;
    @TableField("country_code")
    private String countryCode;
    private String sn;
    private String unit;
    private int way=1; //0=in; 1=out


    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public Integer getSsid() {
        return ssid;
    }

    public void setSsid(Integer ssid) {
        this.ssid = ssid;
    }

    public String getCountryCode() {
        return countryCode;
    }

    public void setCountryCode(String countryCode) {
        this.countryCode = countryCode;
    }

    public String getUnit() {
        return unit;
    }

    public void setUnit(String unit) {
        this.unit = unit;
    }    

    public int getWay() {
		return way;
	}

	public void setWay(int way) {
		this.way = way;
	}

	@Override
    protected Serializable pkVal() {
        return this.id;
    }
	
	

    public String getSn() {
		return sn;
	}

	public void setSn(String sn) {
		this.sn = sn;
	}

	@Override
    public String toString() {
        return "UnitPriceRouting{" +
        "id=" + id +
        ", ssid=" + ssid +
        ", sn=" + sn +
        ", countryCode=" + countryCode +
        ", unit=" + unit +
        ", way=" + way +
        "}";
    }

	@Override
	public int compareTo(UnitPriceRouting o) {
		if (unit == null || o.getUnit() == null) {
			return 1;
		}
		if(Double.valueOf(unit)-Double.valueOf(o.getUnit())>0){
			return 1;
		}else {
			return -1;
		}
	}
}
