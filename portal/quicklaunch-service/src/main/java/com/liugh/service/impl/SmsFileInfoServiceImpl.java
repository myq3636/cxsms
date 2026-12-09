package com.liugh.service.impl;

import java.text.ParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.liugh.base.Constant;
import com.liugh.base.DailyReport;
import com.liugh.base.OperatorReportResponse;
import com.liugh.base.ProvinceReportWithOPResponse;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.GroupStatusCode;
import com.liugh.entity.SmsCdrInfo;
import com.liugh.entity.SmsFileInfo;
import com.liugh.mapper.SmsFileInfoMapper;
import com.liugh.service.IAdminInfoService;
import com.liugh.service.ICdrService;
import com.liugh.service.ISmsFileInfoService;
import com.liugh.service.entity.GmmsMessage;
import com.liugh.service.util.ThirdPartyLoginHelper;
import com.liugh.util.QuotaManagerUtil;
import com.liugh.util.SmsSendUtil;
import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.plugins.Page;
import com.baomidou.mybatisplus.service.impl.ServiceImpl;

import org.apache.commons.codec.language.bm.Lang;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import scala.language;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author liugh123
 * @since 2019-06-01
 */
@Service
public class SmsFileInfoServiceImpl extends ServiceImpl<SmsFileInfoMapper, SmsFileInfo> implements ISmsFileInfoService {

	@Autowired
	private SmsFileInfoMapper mapper;
	
	@Autowired
    ICdrService cdrService;
	
	@Autowired
    IAdminInfoService adminService;
	@Value("${billing.cdr.url}")
	private String billingCdrUrl;
	
	@Override
	public Integer queryMaxBatchNumber(int ssid) {
		// TODO Auto-generated method stub
		return mapper.queryMaxBatch(ssid);
	}

	@Override
	public Page<SmsFileInfo> queryList(Page<SmsFileInfo> page,int ssid) {
		int randomVal = (int)(Math.random()*10000);
		Page<SmsFileInfo> pages = selectPage(page, new EntityWrapper<SmsFileInfo>().eq("ssid", ssid).addFilter("{0}={1}", randomVal, randomVal).orderBy("start_time", false));
		if (pages ==null) {
			return null;
		}
		List<SmsFileInfo> infos = pages.getRecords();
		if (infos ==null) {
			return null;
		}
		for (SmsFileInfo smsFileInfo : infos) {
			String content = smsFileInfo.getContent();
			String charset = SmsSendUtil.isUnicode(content)? GmmsMessage.AIC_CS_UCS2:GmmsMessage.AIC_CS_ASCII;
			int msgCount = SmsSendUtil.calculateContentSize(content, charset);
			smsFileInfo.setFileLines(msgCount*smsFileInfo.getFileLines());
			long startTime = smsFileInfo.getStartTime();
			if (smsFileInfo.getScheduleDeliveryTime()>0) {
				startTime = smsFileInfo.getScheduleDeliveryTime();
			}
			String startDateTime = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(startTime, "yyyy-MM-dd HH:mm:ss", "GMT+8");
			smsFileInfo.setStartDateTime(startDateTime);
			long endTime = smsFileInfo.getEndTime();
			if (endTime>0) {
				String endDateTime = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(endTime, "yyyy-MM-dd HH:mm:ss", "GMT+8");
				smsFileInfo.setEndDateTime(endDateTime);
			}
			
		}
		
		/**for (SmsFileInfo smsFileInfo : infos) {
			if (smsFileInfo.getInSuccessCount() == 0 && smsFileInfo.getInFailedCount() == 0) {
				List<GroupStatusCode> statusCodes = cdrService.groupByStatus(""+smsFileInfo.getStartTime(), ""+smsFileInfo.getEndTime(), ssid, smsFileInfo.getBatch());
				if (statusCodes !=null) {
					int successCount = 0;
					int failedCount = 0;
					for (GroupStatusCode groupStatusCode : statusCodes) {
						switch (groupStatusCode.getStatusCode()) {
							case "10000":
								successCount = Integer.parseInt(""+groupStatusCode.getCount());
								break;
							case "10001":
								break;
							default:
								failedCount = failedCount + Integer.parseInt(""+groupStatusCode.getCount());
								break;
						}
					}
					smsFileInfo.setInSuccessCount(successCount);
					smsFileInfo.setInFailedCount(failedCount);
					updateById(smsFileInfo);
				}				
			}
		}**/
		return pages;
	}

	@Override
	public Long querySubmitCounts(int ssid) {
		String currentDay = QuotaManagerUtil.getCurrentDayString("GMT+8", "yyyyMMdd");
		long startTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(currentDay, "yyyyMMdd", "GMT+8");
		long endTime = startTime+24*60*60*1000;
		/**try {
			String nextDay = QuotaManagerUtil.getNextDayString("GMT+8", "yyyyMMdd",currentDay);				
			endTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(nextDay, "yyyyMMdd", "GMT+8");
		} catch (Exception e) {
			// TODO: handle exception
		}**/				
		return mapper.queryDaySubmitCounts(ssid, startTime, endTime);
	}

	@Override
	public int existTable(String tableName) {
		// TODO Auto-generated method stub
		return mapper.existTable(tableName);
	}

	@Override
	public int dropTable(String tableName) {
		// TODO Auto-generated method stub
		return mapper.dropTable(tableName);
	}

	@Override
	public int createNewTable(String tableName) {
		// TODO Auto-generated method stub
		return mapper.createNewTable(tableName);
	}

	@Override
	public int insertCdr(String tableName, SmsFileInfo cdr) {
		// TODO Auto-generated method stub
		return mapper.insertCdr(tableName, cdr);
	}

	@Override
	public int updateFileInfo(SmsFileInfo cdr) {
		// TODO Auto-generated method stub
		return mapper.updateFileInfo(cdr);
	}

	@Override
	public Page<DailyReport> queryDailyReport(Page<SmsFileInfo> page,
			String effectiveStartTime, int order, String effectiveEndTime,
			AdminInfo admin) {
		List<SmsFileInfo> smsFileInfos = null;
		Page<DailyReport> result = null;
		long unitStartTime = 0L;
		if (StringUtils.isBlank(effectiveStartTime)) {
			String currentDay = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(System.currentTimeMillis(), "yyyy-MM-dd", "GMT+8");
			unitStartTime  = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(currentDay, "yyyy-MM-dd", "GMT+8");
		}else{
			unitStartTime  = Long.parseLong(effectiveStartTime)-8*60*60*1000;
		}
		
		long unitEndTime = 0L;
		if (StringUtils.isBlank(effectiveEndTime)) {
			unitEndTime  = System.currentTimeMillis();
		}else{
			unitEndTime  = Long.parseLong(effectiveEndTime)+16*60*50*1000;
		} 
		
		String endDate = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(unitEndTime, "yyyy-MM-dd", "GMT+8");
		String nextDate ="";
		try {
			nextDate = QuotaManagerUtil.getNextDayString("GMT+8", "yyyy-MM-dd", endDate);
		} catch (ParseException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}
		long endTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(nextDate, "yyyy-MM-dd", "GMT+8");
		
		//如果是gateway cdr account，需要查询billing接口的cdr信息。
		if (admin.getRemainCount()==0) {
			return ThirdPartyLoginHelper.queryCdrSummary(admin, billingCdrUrl, unitStartTime, unitEndTime);
		}
		List<DailyReport> list = new ArrayList<DailyReport>();
		if(admin.getRole() == Constant.RoleType.ADMIN){
			smsFileInfos = this.selectList(new EntityWrapper<SmsFileInfo>().between("start_time", unitStartTime, unitEndTime).orderBy("start_time", false));
			List<AdminInfo> users = adminService.selectList(new EntityWrapper<AdminInfo>().eq("source", 1));
			if (users != null && !users.isEmpty()) {
				for (AdminInfo user : users) {
					Page<DailyReport> dailyPage = ThirdPartyLoginHelper.queryCdrSummary(user, billingCdrUrl, unitStartTime, unitEndTime);
					if (dailyPage!=null && dailyPage.getRecords()!=null 
							&& !dailyPage.getRecords().isEmpty()) {
						List<DailyReport> reports = dailyPage.getRecords();
						for (DailyReport dailyReport : reports) {
							if (dailyReport!=null && dailyReport.getFileLines()>0) {
								dailyReport.setCustomerName(user.getUsername());
								list.add(dailyReport);
							}
							
						}
					}
				}
			}
		}else {
			smsFileInfos = this.selectList(new EntityWrapper<SmsFileInfo>().eq("ssid", admin.getSsid()).between("start_time", unitStartTime, unitEndTime).orderBy("start_time", false));
		}
		if (smsFileInfos == null) {
			return result;
		}		
		
		Map<String, DailyReport> fileMap = new HashMap<String, DailyReport>();
		for (long i = unitStartTime; i < endTime; i=i+24*60*60*1000) {
			String curDate = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(i, "yyyy-MM-dd", "GMT+8");
			for (SmsFileInfo file: smsFileInfos) {
				if (file.getStartTime()>i && file.getStartTime()< i+24*60*60*1000) {
					String key = curDate+"_"+file.getSsid();
					DailyReport dailyReport = fileMap.get(key);
					if (dailyReport == null) {
						dailyReport = new DailyReport();
						fileMap.put(key, dailyReport);
					}
					dailyReport.setBatchCount(dailyReport.getBatchCount()+1);
					
					dailyReport.setFileLines(dailyReport.getFileLines()+file.getFileLines());
					String textContent = file.getContent();
					String charset = SmsSendUtil.isUnicode(textContent)? GmmsMessage.AIC_CS_UCS2:GmmsMessage.AIC_CS_ASCII;
					int count = SmsSendUtil.calculateContentSize(textContent, charset);
					int billingCount = file.getFileLines()*count;
					dailyReport.setInBillingCount(dailyReport.getFileLines()+billingCount);
					dailyReport.setInFailedCount(dailyReport.getInFailedCount()+file.getInFailedCount());
					dailyReport.setInSendCount(dailyReport.getInSendCount()+file.getInSendCount());
					dailyReport.setInSuccessCount(dailyReport.getInSuccessCount()+file.getInSuccessCount());
					dailyReport.setSsid(file.getSsid());
					dailyReport.setStartTime(curDate);
					if(admin.getRole() == Constant.RoleType.ADMIN){
						AdminInfo user = adminService.selectOne(new EntityWrapper<AdminInfo>().eq("ssid", file.getSsid()));
						dailyReport.setCustomerName(user.getUsername());
					}else {
						dailyReport.setCustomerName(admin.getUsername());
					}
				}
			}
		}
		
		result = new Page<DailyReport>();		
		for (DailyReport report : fileMap.values()) {
			list.add(report);
		}
		result.setRecords(list);
		result.setCurrent(page.getCurrent());
		result.setTotal(list.size());
		result.setSize(list.size());
		return result;
	}

	@Override
	public List<Integer> queryBatchList(String effectiveStartTime,String effectiveEndTime, AdminInfo admin) {
		long unitStartTime = 0L;
		if (StringUtils.isBlank(effectiveStartTime)) {
			String currentDay = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(System.currentTimeMillis(), "yyyy-MM-dd", "GMT+8");
			unitStartTime  = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(currentDay, "yyyy-MM-dd", "GMT+8");
		}else{
			unitStartTime  = Long.parseLong(effectiveStartTime)-8*60*60*1000;
		}
		
		long unitEndTime = 0L;
		if (StringUtils.isBlank(effectiveEndTime)) {
			unitEndTime  = System.currentTimeMillis();
		}else{
			unitEndTime  = Long.parseLong(effectiveEndTime)+16*60*60*1000-100;
		} 
		List<SmsFileInfo> infos = selectList(new EntityWrapper<SmsFileInfo>().eq("ssid", admin.getSsid()).between("start_time", unitStartTime, unitEndTime));
		List<Integer> batchs = new ArrayList<Integer>();
		if (infos!= null) {
			for (SmsFileInfo info : infos) {
				batchs.add(info.getBatch());
			}
		}
		return batchs;
	}

	@Override
	public List<ProvinceReportWithOPResponse> queryprovinceList(int batch,
			String effectiveStartTime, String effectiveEndTime, AdminInfo admin) {
		long unitStartTime = 0L;
		if (StringUtils.isBlank(effectiveStartTime)) {
			String currentDay = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(System.currentTimeMillis(), "yyyy-MM-dd", "GMT+8");
			unitStartTime  = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(currentDay, "yyyy-MM-dd", "GMT+8");
		}else{
			unitStartTime  = Long.parseLong(effectiveStartTime)-8*60*60*1000;
		}
		
		long unitEndTime = 0L;
		if (StringUtils.isBlank(effectiveEndTime)) {
			unitEndTime  = System.currentTimeMillis();
		}else{
			unitEndTime  = Long.parseLong(effectiveEndTime)+16*60*50*1000;
		} 
		List<ProvinceReportWithOPResponse> response= null;
		if (batch>0) {			
			response=ThirdPartyLoginHelper.queryProvinceReportWithBatch(admin, billingCdrUrl, unitStartTime, unitEndTime, batch);
		}else {
			response=ThirdPartyLoginHelper.queryProvinceReport(admin, billingCdrUrl, unitStartTime, unitEndTime);
		}
		
		return response;
	}

	@Override
	public List<OperatorReportResponse> queryOpList(String effectiveStartTime,
			String effectiveEndTime, AdminInfo admin) {
		long unitStartTime = 0L;
		if (StringUtils.isBlank(effectiveStartTime)) {
			String currentDay = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(System.currentTimeMillis(), "yyyy-MM-dd", "GMT+8");
			unitStartTime  = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(currentDay, "yyyy-MM-dd", "GMT+8");
		}else{
			unitStartTime  = Long.parseLong(effectiveStartTime)-8*60*60*1000;
		}
		
		long unitEndTime = 0L;
		if (StringUtils.isBlank(effectiveEndTime)) {
			unitEndTime  = System.currentTimeMillis();
		}else{
			unitEndTime  = Long.parseLong(effectiveEndTime)+16*60*50*1000;
		} 
		List<OperatorReportResponse> response= ThirdPartyLoginHelper.queryOpReport(admin, billingCdrUrl, unitStartTime, unitEndTime);		
		return response;
	}

	@Override
	public int updateSendStatus(SmsFileInfo cdr) {		
		return mapper.updateSendStatus(cdr);
	}
	
}
