package com.liugh.base;

import java.util.ArrayList;
import java.util.List;

public class MonitorTopSenders {
	private List<TopSenders> topSenders;
	private List<String> senders;
	private List<Integer> primaryVolume;
	private List<Integer> slaveVolume;
	public List<TopSenders> getTopSenders() {
		return topSenders;
	}
	public void setTopSenders(List<TopSenders> topSenders) {
		this.topSenders = topSenders;
	}
	public List<String> getSenders() {
		return senders;
	}
	public void setSenders(List<String> senders) {
		this.senders = senders;
	}
	public List<Integer> getPrimaryVolume() {
		return primaryVolume;
	}
	public void setPrimaryVolume(List<Integer> primaryVolume) {
		this.primaryVolume = primaryVolume;
	}
	public List<Integer> getSlaveVolume() {
		return slaveVolume;
	}
	public void setSlaveVolume(List<Integer> slaveVolume) {
		this.slaveVolume = slaveVolume;
	}

	public void ConvertToList(){
		senders = new ArrayList<String>();
		primaryVolume = new ArrayList<Integer>();
		slaveVolume = new ArrayList<Integer>();
	     for (int i = 0; i < topSenders.size(); i++) {
				senders.add(topSenders.get(i).getSenders());
				primaryVolume.add(topSenders.get(i).getPrimaryVolume());
				slaveVolume.add(topSenders.get(i).getSlaveVolume());
		}
	}
	 
	
	
}
