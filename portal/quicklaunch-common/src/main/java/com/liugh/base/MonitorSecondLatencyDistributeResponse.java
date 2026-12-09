package com.liugh.base;

import java.util.List;

public class MonitorSecondLatencyDistributeResponse {
	private List<String> timeList;
	private List<Integer> lessFives;
	private List<Integer> tens;
	private List<Integer> thirtys;
	private List<Integer> sixtys;
	private List<Integer> oversixtys;
	private List<Integer> nodrNum;
	public List<String> getTimeList() {
		return timeList;
	}
	public void setTimeList(List<String> timeList) {
		this.timeList = timeList;
	}
	
	public List<Integer> getNodrNum() {
		return nodrNum;
	}
	public void setNodrNum(List<Integer> nodrNum) {
		this.nodrNum = nodrNum;
	}
	public List<Integer> getLessFives() {
		return lessFives;
	}
	public void setLessFives(List<Integer> lessFives) {
		this.lessFives = lessFives;
	}
	public List<Integer> getTens() {
		return tens;
	}
	public void setTens(List<Integer> tens) {
		this.tens = tens;
	}
	public List<Integer> getThirtys() {
		return thirtys;
	}
	public void setThirtys(List<Integer> thirtys) {
		this.thirtys = thirtys;
	}
	
	public List<Integer> getSixtys() {
		return sixtys;
	}
	public void setSixtys(List<Integer> sixtys) {
		this.sixtys = sixtys;
	}
	
	public List<Integer> getOversixtys() {
		return oversixtys;
	}
	public void setOversixtys(List<Integer> oversixtys) {
		this.oversixtys = oversixtys;
	}

	
	
	
	   
}
