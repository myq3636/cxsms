package com.liugh.base;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class PeerVolumeResponse implements Comparable{

	private String customer;
    private String vendor;
    private String sn;
    private String countryName;
    private int ossid;
    private int rssid;
    private int insubmitNum;
	public String getCustomer() {
		return customer;
	}
	public void setCustomer(String customer) {
		this.customer = customer;
	}
	public String getVendor() {
		return vendor;
	}
	public void setVendor(String vendor) {
		this.vendor = vendor;
	}
	public String getSn() {
		return sn;
	}
	public void setSn(String sn) {
		this.sn = sn;
	}
	public String getCountryName() {
		return countryName;
	}
	public void setCountryName(String countryName) {
		this.countryName = countryName;
	}
	public int getInsubmitNum() {
		return insubmitNum;
	}
	public void setInsubmitNum(int insubmitNum) {
		this.insubmitNum = insubmitNum;
	}
	
	
	public int getOssid() {
		return ossid;
	}
	public void setOssid(int ossid) {
		this.ossid = ossid;
	}
	public int getRssid() {
		return rssid;
	}
	public void setRssid(int rssid) {
		this.rssid = rssid;
	}
	@Override
	public int compareTo(Object o) {
		PeerVolumeResponse pv = (PeerVolumeResponse)o;
		int result = this.sn.compareToIgnoreCase(pv.getSn());
		if (result!=0) {
			return result;
		}
		result = this.customer.compareToIgnoreCase(pv.getCustomer());
		if (result!=0) {
			return result;
		}
		result = this.vendor.compareToIgnoreCase(pv.getVendor());
		if (result!=0) {
			return result;
		}
		return this.insubmitNum-pv.getInsubmitNum();
	}
    
	
	@Override
	public String toString() {
		return "PeerVolumeResponse [customer=" + customer + ", vendor="
				+ vendor + ", sn=" + sn + ", countryName=" + countryName
				+ ", ossid=" + ossid + ", rssid=" + rssid + ", insubmitNum="
				+ insubmitNum + "]";
	}
	public static void main(String[] args) {
		List<PeerVolumeResponse> responses = new ArrayList<>();
		PeerVolumeResponse res = new PeerVolumeResponse();
		res.setCountryName("st");
		res.setCustomer("cb");
		res.setSn("TW");
		res.setVendor("222");
		res.setInsubmitNum(100);
		PeerVolumeResponse res1 = new PeerVolumeResponse();
		res1.setCountryName("st1");
		res1.setCustomer("cb");
		res1.setSn("TW1");
		res1.setVendor("222");
		res1.setInsubmitNum(100);
		
		PeerVolumeResponse res2 = new PeerVolumeResponse();
		res2.setCountryName("st1");
		res2.setCustomer("cb");
		res2.setSn("TW3");
		res2.setVendor("222");
		res2.setInsubmitNum(100);
		
		PeerVolumeResponse res3 = new PeerVolumeResponse();
		res3.setCountryName("st1");
		res3.setCustomer("cb");
		res3.setSn("TW");
		res3.setVendor("222");
		res3.setInsubmitNum(100);
		
		PeerVolumeResponse res4 = new PeerVolumeResponse();
		res4.setCountryName("st1");
		res4.setCustomer("cb");
		res4.setSn("TW5");
		res4.setVendor("222");
		res4.setInsubmitNum(100);
		
		responses.add(res);
		responses.add(res1);
		responses.add(res4);
		
		responses.add(res2);
		responses.add(res3);
		Collections.sort(responses);
		System.out.println(responses);
	}
}
