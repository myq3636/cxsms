package com.liugh.base;

import java.util.List;

public class RouteRecordResponse {

	private int ossid;
    private String prefix;
    private int routingType;
    private List<RouteVendorRatio> vendor;
    
	public int getOssid() {
		return ossid;
	}
	public void setOssid(int ossid) {
		this.ossid = ossid;
	}
	public String getPrefix() {
		return prefix;
	}
	public void setPrefix(String prefix) {
		this.prefix = prefix;
	}
	public List<RouteVendorRatio> getVendor() {
		return vendor;
	}
	public void setVendor(List<RouteVendorRatio> vendor) {
		this.vendor = vendor;
	}
	public int getRoutingType() {
		return routingType;
	}
	public void setRoutingType(int routingType) {
		this.routingType = routingType;
	}
	
    
    
}
