package com.liugh.service.entity;

import java.io.Serializable;

import com.baomidou.mybatisplus.annotations.TableField;
import com.baomidou.mybatisplus.annotations.TableId;
import com.baomidou.mybatisplus.activerecord.Model;
import com.baomidou.mybatisplus.annotations.TableName;
import com.baomidou.mybatisplus.enums.IdType;
import com.liugh.entity.SmsFileInfo;

import java.io.Serializable;
import java.util.Date;

import org.springframework.beans.BeanUtils;

import lombok.Data;

/**
 * <p>
 * 
 * </p>
 *
 * @author liugh123
 * @since 2019-06-01
 */
@Data
public class SmsFileInfoDTO {

    private static final long serialVersionUID = 1L;

   
    private Integer id;
    /**
     * 上传文件
     */
    private String filename;
    
    private Date startTime;
    
    private Date endTime;
    private int batch;
    private int ssid;
    
    private int fileLines;
    
    private int inSuccessCount;
    
    private int inFailedCount;
    private String content;
    
    private int send;
    private String msisdn;
    private String sender;
    
    public SmsFileInfoDTO convertFor(SmsFileInfo s) {
		SmsFileInfoDTOConvert convert  = new SmsFileInfoDTOConvert();
		return convert.convertFor(s);
	}

    private static class SmsFileInfoDTOConvert implements DTOConvert<SmsFileInfo, SmsFileInfoDTO> {

		@Override
		public SmsFileInfoDTO convertFor(SmsFileInfo s) {
			SmsFileInfoDTO dto  = new SmsFileInfoDTO();
			BeanUtils.copyProperties(s, dto, "startTime","endTime");
			dto.setStartTime(new Date(s.getStartTime()));
			dto.setEndTime(new Date(s.getEndTime()));
			return dto;
		}
        
    }

}
