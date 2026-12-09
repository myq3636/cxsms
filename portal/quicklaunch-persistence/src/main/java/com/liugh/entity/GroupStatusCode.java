package com.liugh.entity;

import java.io.Serializable;

import com.baomidou.mybatisplus.activerecord.Model;

public class GroupStatusCode extends Model<GroupStatusCode>{

	private String statusCode;
	private Long count;
	public String getStatusCode() {
		return statusCode;
	}
	public void setStatusCode(String statusCode) {
		this.statusCode = statusCode;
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
