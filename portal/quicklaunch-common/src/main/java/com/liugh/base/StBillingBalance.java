package com.liugh.base;


public class StBillingBalance implements Comparable{
	private String date;
	private String balance;
	private String updateTime;
	public String getDate() {
		return date;
	}
	public void setDate(String date) {
		this.date = date;
	}
	
	public String getBalance() {
		return balance;
	}
	public void setBalance(String balance) {
		this.balance = balance;
	}
	
	
	
	public String getUpdateTime() {
		return updateTime;
	}
	public void setUpdateTime(String updateTime) {
		this.updateTime = updateTime;
	}
	@Override
	public int compareTo(Object o) {
		StBillingBalance sBalance = (StBillingBalance)o;
		return this.date.compareTo(sBalance.getDate());
	}
	
	
	
}
