package com.liugh.base;


public class TopSenders implements Comparable{
	private String senders;
	private int primaryVolume;
	private int slaveVolume;
	private int index;
	public String getSenders() {
		return senders;
	}
	public void setSenders(String senders) {
		this.senders = senders;
	}
	
	public int getPrimaryVolume() {
		return primaryVolume;
	}
	public void setPrimaryVolume(int primaryVolume) {
		this.primaryVolume = primaryVolume;
	}
	public int getSlaveVolume() {
		return slaveVolume;
	}
	public void setSlaveVolume(int slaveVolume) {
		this.slaveVolume = slaveVolume;
	}
	public int getIndex() {
		return index;
	}
	public void setIndex(int index) {
		this.index = index;
	}
	
	@Override
	public int compareTo(Object o) {
		TopSenders other = (TopSenders)o;
		if (this!=null && other!=null && this.index!= 0) {
			return other.index-this.index;
		}
		return 0;
	}
	

	
	
	
}
