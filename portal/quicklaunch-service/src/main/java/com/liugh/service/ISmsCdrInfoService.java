package com.liugh.service;

import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.multipart.MultipartFile;

import com.liugh.base.EnumberDTO;
import com.liugh.base.MonitorCRReportResponse;
import com.liugh.base.MonitorCountryReport;
import com.liugh.base.MonitorDuplicateNumResponse;
import com.liugh.base.MonitorLatencyDistributeResponse;
import com.liugh.base.MonitorLatencyReport;
import com.liugh.base.MonitorReport;
import com.liugh.base.MonitorRequest;
import com.liugh.base.MonitorSecondLatencyDistributeResponse;
import com.liugh.base.MonitorTopSenderDetailRequest;
import com.liugh.base.MonitorTopSenderDetailResponse;
import com.liugh.base.MonitorTopSenders;
import com.liugh.base.PeerVolumeResponse;
import com.liugh.base.SMSLogging;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.Cdr;
import com.liugh.entity.SmsCdrInfo;
import com.liugh.service.util.ThirdPartyLoginHelper;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.plugins.Page;
import com.baomidou.mybatisplus.service.IService;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author liugh123
 * @since 2019-06-24
 */
public interface ISmsCdrInfoService extends IService<SmsCdrInfo> {

	public Integer queryMaxLine(String filename);
	
	public List<Map<String, Object>> groupByCdrStatus(String filename);
	
	public Page<SmsCdrInfo> selectPageByConditionUser(Page<SmsCdrInfo> page, Integer statusCode, String effectiveStartTime,
            int order, String effectiveEndTime, AdminInfo admin, int batch);
	
	public Page<SmsCdrInfo> selectPageBySsid(Page<SmsCdrInfo> page, Integer statusCode, String effectiveStartTime,
            int order, String effectiveEndTime, int ssid);
	
	public int insertCdr(String tableName, SmsCdrInfo cdr);
	public int createNewTable(String tableName);
	public int dropTable(String tableName);
	public int existTable(String tableName);
	
	public int updateDRStatus(String msisdn, String inmsgid, int status);
	
	public String excel(AdminInfo admin, int statusCode, String startTime, String endTime, int order, int batch)
			throws Exception;
	
	public MonitorReport querySubmitSummaryForMonitor(MonitorRequest request, String host);
	public MonitorReport queryCurrentOutSubmitSummaryForMonitor(MonitorRequest request, String host);
	public MonitorReport querySystemCdrSummaryForMonitor(MonitorRequest request, String host);
	public MonitorTopSenders queryTop20SendersForMonitor(MonitorRequest request, String host);
	public List<MonitorTopSenderDetailResponse> queryTopSenderDetailsForMonitor(MonitorTopSenderDetailRequest request, String host);
	public MonitorReport queryCurrentInDRSummaryForMonitor(MonitorRequest request, String host);
	public MonitorLatencyDistributeResponse queryLatencyDistributeForMonitor(MonitorRequest request, String host);
	public MonitorSecondLatencyDistributeResponse querySecondLatencyDistributeForMonitor(MonitorRequest request, String host);
	public MonitorDuplicateNumResponse queryMonitorDuplicateNumForMonitor(MonitorRequest request, String host);
	public MonitorReport queryDRSummaryForMonitor(MonitorRequest request, String host);
	public MonitorCRReportResponse queryCRSummaryForMonitor(MonitorRequest request, String host);
	public MonitorCRReportResponse queryHalfHourCRSummaryForMonitor(MonitorRequest request, String host);
	public MonitorCRReportResponse queryHourCRSummaryForMonitor(MonitorRequest request, String host);
	public List<MonitorCountryReport> queryCountrySummaryForMonitor(MonitorRequest request, String host);
	public List<PeerVolumeResponse> queryPeervolumnsumForMonitor(MonitorRequest request, String host);
	public MonitorLatencyReport queryLatencyForMonitor(MonitorRequest request, String host);
	public Page<SMSLogging> querySMSLogging(AdminInfo admin, JSONObject requestJson);
	public Page<SMSLogging> querySMSCustomerLogging(AdminInfo admin, JSONObject requestJson);
	public String downloadSMSCustomerLogging(AdminInfo admin, JSONObject requestJson);
	public EnumberDTO queryEnum(AdminInfo admin, String number);
	public List<EnumberDTO> enumQuery(AdminInfo admin, String number, String method, MultipartFile file) throws Exception;
	public List<EnumberDTO> phoneVerify(AdminInfo admin, String number, MultipartFile file) throws Exception;
	public MonitorReport querySystemLoggingCdrSummaryForMonitor(
			MonitorRequest request, String host);
	public String receiveMsgFromGW(JSONObject msg);
}
