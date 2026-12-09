package com.liugh.entity;

import java.io.Serializable;

import com.baomidou.mybatisplus.activerecord.Model;

public class GroupCdrType extends Model<GroupCdrType>{

	private String cdrType;
	private Long count;
	public String getCdrType() {
		return cdrType;
	}
	public void setCdrType(String cdrType) {
		this.cdrType = cdrType;
	}
	public Long getCount() {
		return count;
	}
	public void setCount(Long count) {
		this.count = count;
	}
	@Override
	protected Serializable pkVal() {
		// TODO Auto-generated method stub
		return this.count;
	}
	
	
	
	
}
