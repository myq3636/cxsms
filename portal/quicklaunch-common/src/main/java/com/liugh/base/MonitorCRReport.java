package com.liugh.base;

import java.util.ArrayList;
import java.util.List;

import com.sun.org.apache.bcel.internal.generic.RETURN;

public class MonitorCRReport {
	private List<CRReport> crSubmit;
	
	
	public List<CRReport> getCrSubmit() {
		return crSubmit;
	}


	public void setCrSubmit(List<CRReport> crSubmit) {
		this.crSubmit = crSubmit;
	}


	public MonitorChartReport convertToChartReport(){
		MonitorChartReport chart = new MonitorChartReport();
		List<String> timeList = new ArrayList<String>();
		List<String> inSubmitSuccessRatio = new ArrayList<String>();
		List<String> outSubmitSuccessRatio = new ArrayList<String>();
		List<String> outDRSuccessRatio = new ArrayList<String>();
		List<String> inDRSuccessRatio = new ArrayList<String>();
		List<Integer> totalInSubmitNum = new ArrayList<Integer>();
		List<Integer> totalOutSubmitNum = new ArrayList<Integer>();
		List<Integer> totalINDRNum = new ArrayList<Integer>();
		List<Integer> totalOutDRNum = new ArrayList<Integer>();
		chart.setInDRSuccessRatio(inDRSuccessRatio);
		chart.setOutDRSuccessRatio(outDRSuccessRatio);
		chart.setInSubmitSuccessRatio(inSubmitSuccessRatio);
		chart.setOutSubmitSuccessRatio(outSubmitSuccessRatio);
		chart.setTimeList(timeList);
		chart.setTotalINDRNum(totalINDRNum);
		chart.setTotalInSubmitNum(totalInSubmitNum);
		chart.setTotalOutDRNum(totalOutDRNum);
		chart.setTotalOutSubmitNum(totalOutSubmitNum);
		boolean isTime = false;
		if (crSubmit!=null) {			
			if (timeList.isEmpty()) {
				isTime = true;
			}else {
				isTime = false;
			}
			for (Report report: crSubmit) {
				if (isTime) {
					timeList.add(report.getStartTime());
				}				
				totalInSubmitNum.add(report.getTotalNum());
				String ratio = report.getSuccessRatio();
				if (ratio.contains("%")) {
					ratio = ratio.substring(0, ratio.length()-1);
				}
				inSubmitSuccessRatio.add(ratio);
			}
		}				
		return chart;
	}
	
	   
}
