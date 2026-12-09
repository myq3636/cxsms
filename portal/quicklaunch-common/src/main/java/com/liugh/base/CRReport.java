package com.liugh.base;

public class CRReport extends Report {
	private String countrySN;
	private int ossid;
	private int rssid;

	public String getCountrySN() {
		return countrySN;
	}

	public void setCountrySN(String countrySN) {
		this.countrySN = countrySN;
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
	public String toString() {
		return "CRReport [countrySN=" + countrySN + ", ossid=" + ossid + ", rssid=" + rssid + ", toString()="
				+ super.toString() + "]";
	}

	
	
	
}
