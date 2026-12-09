package com.liugh.mapper;

import org.apache.ibatis.annotations.Param;

import com.liugh.entity.Cdr;
import com.liugh.entity.SmsFileInfo;
import com.baomidou.mybatisplus.mapper.BaseMapper;

/**
 * <p>
 *  Mapper 接口
 * </p>
 *
 * @author liugh123
 * @since 2019-06-01
 */
public interface SmsFileInfoMapper extends BaseMapper<SmsFileInfo> {
	
	public Integer queryMaxBatch(@Param("ssid") int ssid);
	
	//select Count(file_lines) as counts from sms_file_info where ssid=#{ssid} and start_time between #{effectiveStartTime,jdbcType=BIGINT} and #{effectiveEndTime,jdbcType=BIGINT}
	public long queryDaySubmitCounts(@Param("ssid") int ssid, @Param("effectiveStartTime")long startTime, @Param("effectiveEndTime")long endTime);

    int existTable(String tableName);
    
    int dropTable(@Param("tableName")String tableName);
    
    int createNewTable(@Param("tableName")String tableName);
    
    int insertCdr(@Param("tableName")String tableName,@Param("cdr") SmsFileInfo cdr);
    
    int updateFileInfo(@Param("cdr") SmsFileInfo cdr);
    int updateSendStatus(@Param("cdr") SmsFileInfo cdr);
}
