package com.liugh.service.entity;


import lombok.Data;

@Data
public class SsidStatusResponse implements Comparable{
    private String statusCode;
    private String direction;
    private String ssid;
    private long count;
    private String rate;
    
    @Override
	public int compareTo(Object o) {
    	SsidStatusResponse other = (SsidStatusResponse)o;
    	if(this!=null && other!=null && this.direction!= null && other.direction !=null){
    		if(this.direction.compareTo(other.getDirection())!=0){
    			return this.direction.compareTo(other.getDirection());
    		}
    	}
		if (this!=null && other!=null && this.ssid!= null && other.ssid !=null) {
			return this.ssid.compareToIgnoreCase(other.getSsid());
		}
		return 0;
	}  
	
}	
