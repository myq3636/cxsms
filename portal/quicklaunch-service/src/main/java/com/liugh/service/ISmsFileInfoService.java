package com.liugh.service;

import java.util.List;

import com.liugh.base.DailyReport;
import com.liugh.base.OperatorReportResponse;
import com.liugh.base.ProvinceReportWithOPResponse;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.SmsCdrInfo;
import com.liugh.entity.SmsFileInfo;
import com.baomidou.mybatisplus.plugins.Page;
import com.baomidou.mybatisplus.service.IService;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author liugh123
 * @since 2019-06-01
 */
public interface ISmsFileInfoService extends IService<SmsFileInfo> {

	public Integer queryMaxBatchNumber(int ssid);
	
	public Long querySubmitCounts(int ssid);
	
	public Page<SmsFileInfo> queryList(Page<SmsFileInfo> page,int ssid);
	
	public Page<DailyReport> queryDailyReport(Page<SmsFileInfo> page,String effectiveStartTime,
            int order, String effectiveEndTime, AdminInfo admin);
	
	public List<Integer> queryBatchList(String effectiveStartTime,String effectiveEndTime, AdminInfo admin);
	
	public List<OperatorReportResponse> queryOpList(String effectiveStartTime,String effectiveEndTime, AdminInfo admin);
	
	public List<ProvinceReportWithOPResponse> queryprovinceList(int batch, String effectiveStartTime,String effectiveEndTime, AdminInfo admin);
	
	public int insertCdr(String tableName, SmsFileInfo cdr);
	public int updateFileInfo(SmsFileInfo cdr);
	public int updateSendStatus(SmsFileInfo cdr);
	public int createNewTable(String tableName);
	public int dropTable(String tableName);
	public int existTable(String tableName);
}
