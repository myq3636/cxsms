package com.liugh.entity;

import java.io.Serializable;

import com.baomidou.mybatisplus.annotations.TableField;
import com.baomidou.mybatisplus.annotations.TableId;
import com.baomidou.mybatisplus.activerecord.Model;
import com.baomidou.mybatisplus.annotations.TableName;
import com.baomidou.mybatisplus.enums.IdType;

import java.io.Serializable;

/**
 * <p>
 * 
 * </p>
 *
 * @author liugh123
 * @since 2019-06-01
 */
@TableName("sms_file_info")
public class SmsFileInfo extends Model<SmsFileInfo> {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Integer id;
    /**
     * 上传文件
     */
    private String filename;
    @TableField("start_time")
    private Long startTime;
    @TableField("end_time")
    private Long endTime;
    private int batch;
    private int ssid;
    @TableField("file_lines")
    private int fileLines;
    @TableField("in_success_count")
    private int inSuccessCount;
    @TableField("in_failed_count")
    private int inFailedCount;
    @TableField("in_send_count")
    private int inSendCount;
    private String content;
    
    @TableField(exist = false)
    private String startDateTime;
    
    @TableField(exist = false)
    private String endDateTime;
    
    private int send; //0=未发送， 1=已发送， 2=正在发送,3=发送完成
    private String msisdn;
    private String sender;
    @TableField("schedule_delivery_time")
    private long scheduleDeliveryTime;
    private String consume;
    
    private String rssid;
    
    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public String getFilename() {
        return filename;
    }

    public void setFilename(String filename) {
        this.filename = filename;
    }

    public Long getStartTime() {
        return startTime;
    }

    public void setStartTime(Long startTime) {
        this.startTime = startTime;
    }

    public Long getEndTime() {
        return endTime;
    }

    public void setEndTime(Long endTime) {
        this.endTime = endTime;
    }

    
    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }
    
    

    public int getBatch() {
		return batch;
	}

	public void setBatch(int batch) {
		this.batch = batch;
	}

	public int getSsid() {
		return ssid;
	}

	public void setSsid(int ssid) {
		this.ssid = ssid;
	}

	public int getFileLines() {
		return fileLines;
	}

	public void setFileLines(int fileLines) {
		this.fileLines = fileLines;
	}

	public int getInSuccessCount() {
		return inSuccessCount;
	}

	public void setInSuccessCount(int inSuccessCount) {
		this.inSuccessCount = inSuccessCount;
	}

	public int getInFailedCount() {
		return inFailedCount;
	}

	public void setInFailedCount(int inFailedCount) {
		this.inFailedCount = inFailedCount;
	}

	@Override
    protected Serializable pkVal() {
        return this.batch;
    }
		
    public int getSend() {
		return send;
	}

	public void setSend(int send) {
		this.send = send;
	}

	public String getMsisdn() {
		return msisdn;
	}

	public void setMsisdn(String msisdn) {
		this.msisdn = msisdn;
	}

	public String getSender() {
		return sender;
	}

	public void setSender(String sender) {
		this.sender = sender;
	}
	

	public long getScheduleDeliveryTime() {
		return scheduleDeliveryTime;
	}

	public void setScheduleDeliveryTime(long scheduleDeliveryTime) {
		this.scheduleDeliveryTime = scheduleDeliveryTime;
	}
		
	public int getInSendCount() {
		return inSendCount;
	}

	public void setInSendCount(int inSendCount) {
		this.inSendCount = inSendCount;
	}	

	public String getConsume() {
		return consume;
	}

	public void setConsume(String consume) {
		this.consume = consume;
	}
	
	

	public String getStartDateTime() {
		return startDateTime;
	}

	public void setStartDateTime(String startDateTime) {
		this.startDateTime = startDateTime;
	}

	public String getEndDateTime() {
		return endDateTime;
	}

	public void setEndDateTime(String endDateTime) {
		this.endDateTime = endDateTime;
	}	

	public String getRssid() {
		return rssid;
	}

	public void setRssid(String rssid) {
		this.rssid = rssid;
	}

	@Override
	public String toString() {
		return "SmsFileInfo [id=" + id + ", filename=" + filename
				+ ", startTime=" + startTime + ", endTime=" + endTime
				+ ", batch=" + batch + ", ssid=" + ssid + ", fileLines="
				+ fileLines + ", inSuccessCount=" + inSuccessCount
				+ ", inFailedCount=" + inFailedCount + ", inSendCount="
				+ inSendCount + ", content=" + content + ", startDateTime="
				+ startDateTime + ", endDateTime=" + endDateTime + ", send="
				+ send + ", msisdn=" + msisdn + ", sender=" + sender
				+ ", scheduleDeliveryTime=" + scheduleDeliveryTime
				+ ", consume=" + consume + ", rssid=" + rssid + "]";
	}

	
}
