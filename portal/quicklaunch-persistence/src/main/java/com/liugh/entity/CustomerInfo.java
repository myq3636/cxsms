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
 * @since 2019-04-30
 */
@TableName("customer_info")
public class CustomerInfo extends Model<CustomerInfo> implements Comparable{

    private static final long serialVersionUID = 1L;
    @TableId(value = "id", type = IdType.AUTO)
    private Integer id;
    private String ssid;
    @TableField("customer_name")
    private String customerName;
    private String role;
    private String ename;
    private String cname;
    private int valid;
    private int mo;
    private String site;


    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public String getSsid() {
        return ssid;
    }

    public void setSsid(String ssid) {
        this.ssid = ssid;
    }

    public String getCustomerName() {
        return customerName;
    }

    public void setCustomerName(String customerName) {
        this.customerName = customerName;
    }

    public String getSite() {
        return site;
    }

    public void setSite(String site) {
        this.site = site;
    }

    @Override
    protected Serializable pkVal() {
        return this.id;
    }
    
    

    /**
     * A channel, not a customer: role vendor, or blackhole (the blackhole channels; the gateway routes to them as to any
     * channel). Static, so not a property of the JSON answers. docs/Portal测试环境测试用例.md 第 3 节问题 1
     */
    public static boolean isChannelRole(String role) {
        return "vendor".equalsIgnoreCase(role) || "blackhole".equalsIgnoreCase(role);
    }

    public String getRole() {
		return role;
	}

	public void setRole(String role) {
		this.role = role;
	}

	public String getEname() {
		return ename;
	}

	public void setEname(String ename) {
		this.ename = ename;
	}

	public String getCname() {
		return cname;
	}

	public void setCname(String cname) {
		this.cname = cname;
	}

	
	
	public int getValid() {
		return valid;
	}

	public void setValid(int valid) {
		this.valid = valid;
	}

	public int getMo() {
		return mo;
	}

	public void setMo(int mo) {
		this.mo = mo;
	}
	
	

	@Override
	public String toString() {
		return "CustomerInfo [id=" + id + ", ssid=" + ssid + ", customerName="
				+ customerName + ", role=" + role + ", ename=" + ename
				+ ", cname=" + cname + ", valid=" + valid + ", mo=" + mo + ", site=" + site + "]";
	}

	@Override
	public int compareTo(Object o) {
		CustomerInfo other = (CustomerInfo)o;
		if (this !=null && other !=null && this.customerName!= null && other.customerName!=null) {
			return this.customerName.compareToIgnoreCase(other.getCustomerName());
				
		}
		return -1;
	}
		
	@Override
	public boolean equals(Object obj) {
		CustomerInfo other = (CustomerInfo)obj;
		if (this !=null && other !=null && this.customerName!= null && other.customerName!=null) {
			return this.customerName.equalsIgnoreCase(other.getCustomerName())
					&& this.ssid == other.ssid 
					&& this.role == other.role;
			}
		return false;
		
	}

}
