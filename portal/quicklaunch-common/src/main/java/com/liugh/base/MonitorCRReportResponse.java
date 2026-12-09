package com.liugh.base;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;

public class MonitorCRReportResponse {
	private List<String> timeList;
	private List<String> sn;
	private Map<String, List<CRReport>> crSNReportMap;
	private List<Integer> sgTotalNum = new ArrayList();
	private List<Integer> idTotalNum = new ArrayList();
	private List<Integer> thTotalNum = new ArrayList();
	private List<Integer> myTotalNum = new ArrayList();
	private List<Integer> ngTotalNum = new ArrayList();
	private List<Integer> phTotalNum = new ArrayList();
	private List<Integer> vnTotalNum = new ArrayList();
	
	private List<String> sgSuccRatio = new ArrayList();
	private List<String> idSuccRatio = new ArrayList();
	private List<String> thSuccRatio = new ArrayList();
	private List<String> mySuccRatio = new ArrayList();
	private List<String> ngSuccRatio = new ArrayList();
	private List<String> phSuccRatio = new ArrayList();
	private List<String> vnSuccRatio = new ArrayList();
	
	public List<String> getTimeList() {
		return timeList;
	}
	public void setTimeList(List<String> timeList) {
		this.timeList = timeList;
	}
	public List<String> getSn() {
		return sn;
	}
	public void setSn(List<String> sn) {
		this.sn = sn;
	}
	public Map<String, List<CRReport>> getCrSNReportMap() {
		return crSNReportMap;
	}
	public void setCrSNReportMap(Map<String, List<CRReport>> crSNReportMap) {
		this.crSNReportMap = crSNReportMap;
	}
	public List<Integer> getSgTotalNum() {
		return sgTotalNum;
	}
	public void setSgTotalNum(List<Integer> sgTotalNum) {
		this.sgTotalNum = sgTotalNum;
	}
	public List<Integer> getIdTotalNum() {
		return idTotalNum;
	}
	public void setIdTotalNum(List<Integer> idTotalNum) {
		this.idTotalNum = idTotalNum;
	}
	public List<Integer> getThTotalNum() {
		return thTotalNum;
	}
	public void setThTotalNum(List<Integer> thTotalNum) {
		this.thTotalNum = thTotalNum;
	}
	public List<Integer> getMyTotalNum() {
		return myTotalNum;
	}
	public void setMyTotalNum(List<Integer> myTotalNum) {
		this.myTotalNum = myTotalNum;
	}
	public List<Integer> getNgTotalNum() {
		return ngTotalNum;
	}
	public void setNgTotalNum(List<Integer> ngTotalNum) {
		this.ngTotalNum = ngTotalNum;
	}
	public List<String> getSgSuccRatio() {
		return sgSuccRatio;
	}
	public void setSgSuccRatio(List<String> sgSuccRatio) {
		this.sgSuccRatio = sgSuccRatio;
	}
	public List<String> getIdSuccRatio() {
		return idSuccRatio;
	}
	public void setIdSuccRatio(List<String> idSuccRatio) {
		this.idSuccRatio = idSuccRatio;
	}
	public List<String> getThSuccRatio() {
		return thSuccRatio;
	}
	public void setThSuccRatio(List<String> thSuccRatio) {
		this.thSuccRatio = thSuccRatio;
	}
	public List<String> getMySuccRatio() {
		return mySuccRatio;
	}
	public void setMySuccRatio(List<String> mySuccRatio) {
		this.mySuccRatio = mySuccRatio;
	}
	public List<String> getNgSuccRatio() {
		return ngSuccRatio;
	}
	public void setNgSuccRatio(List<String> ngSuccRatio) {
		this.ngSuccRatio = ngSuccRatio;
	}
	
	
	
	public List<Integer> getPhTotalNum() {
		return phTotalNum;
	}
	public void setPhTotalNum(List<Integer> phTotalNum) {
		this.phTotalNum = phTotalNum;
	}
	public List<Integer> getVnTotalNum() {
		return vnTotalNum;
	}
	public void setVnTotalNum(List<Integer> vnTotalNum) {
		this.vnTotalNum = vnTotalNum;
	}
	public List<String> getPhSuccRatio() {
		return phSuccRatio;
	}
	public void setPhSuccRatio(List<String> phSuccRatio) {
		this.phSuccRatio = phSuccRatio;
	}
	public List<String> getVnSuccRatio() {
		return vnSuccRatio;
	}
	public void setVnSuccRatio(List<String> vnSuccRatio) {
		this.vnSuccRatio = vnSuccRatio;
	}
	public void convertToChartReport() {
		
		if(crSNReportMap!=null) {
			for(Map.Entry<String, List<CRReport>> entry: crSNReportMap.entrySet()) {
				String entryKey = entry.getKey();
				List<CRReport> crs = entry.getValue();
				if("SG".equalsIgnoreCase(entryKey)) {
					for(CRReport cr :crs) {
						sgTotalNum.add(cr.getTotalNum());
						String ratio = cr.getSuccessRatio();
						if(StringUtils.isNotBlank(ratio)&&ratio.contains("%")) {
							ratio = ratio.substring(0,ratio.length()-1);
						}
						sgSuccRatio.add(ratio);
					}
				}
				if("TH".equalsIgnoreCase(entryKey)) {
					for(CRReport cr :crs) {
						thTotalNum.add(cr.getTotalNum());
						String ratio = cr.getSuccessRatio();
						if(StringUtils.isNotBlank(ratio)&&ratio.contains("%")) {
							ratio = ratio.substring(0,ratio.length()-1);
						}
						thSuccRatio.add(ratio);
					}
				}
				if("MY".equalsIgnoreCase(entryKey)) {
					for(CRReport cr :crs) {
						myTotalNum.add(cr.getTotalNum());
						String ratio = cr.getSuccessRatio();
						if(StringUtils.isNotBlank(ratio)&&ratio.contains("%")) {
							ratio = ratio.substring(0,ratio.length()-1);
						}
						mySuccRatio.add(ratio);
					}
				}
				if("ID".equalsIgnoreCase(entryKey)) {
					for(CRReport cr :crs) {
						idTotalNum.add(cr.getTotalNum());
						String ratio = cr.getSuccessRatio();
						if(StringUtils.isNotBlank(ratio)&&ratio.contains("%")) {
							ratio = ratio.substring(0,ratio.length()-1);
						}
						idSuccRatio.add(ratio);
					}
				}
				if("NG".equalsIgnoreCase(entryKey)) {
					for(CRReport cr :crs) {
						ngTotalNum.add(cr.getTotalNum());
						String ratio = cr.getSuccessRatio();
						if(StringUtils.isNotBlank(ratio)&&ratio.contains("%")) {
							ratio = ratio.substring(0,ratio.length()-1);
						}
						ngSuccRatio.add(ratio);
					}
				}
				if("PH".equalsIgnoreCase(entryKey)) {
					for(CRReport cr :crs) {
						phTotalNum.add(cr.getTotalNum());
						String ratio = cr.getSuccessRatio();
						if(StringUtils.isNotBlank(ratio)&&ratio.contains("%")) {
							ratio = ratio.substring(0,ratio.length()-1);
						}
						phSuccRatio.add(ratio);
					}
				}
				if("VN".equalsIgnoreCase(entryKey)) {
					for(CRReport cr :crs) {
						vnTotalNum.add(cr.getTotalNum());
						String ratio = cr.getSuccessRatio();
						if(StringUtils.isNotBlank(ratio)&&ratio.contains("%")) {
							ratio = ratio.substring(0,ratio.length()-1);
						}
						vnSuccRatio.add(ratio);
					}
				}
			}
		}
	}
	

	
	
	
	   
}
