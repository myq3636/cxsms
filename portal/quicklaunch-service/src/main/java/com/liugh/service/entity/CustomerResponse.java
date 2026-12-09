package com.liugh.service.entity;

import java.util.List;

import com.liugh.entity.CustomerInfo;

public class CustomerResponse {
	private List<CustomerInfo> customer;
	private List<CustomerInfo> dc;
	public List<CustomerInfo> getCustomer() {
		return customer;
	}
	public void setCustomer(List<CustomerInfo> customer) {
		this.customer = customer;
	}
	public List<CustomerInfo> getDc() {
		return dc;
	}
	public void setDc(List<CustomerInfo> dc) {
		this.dc = dc;
	}
	

}
