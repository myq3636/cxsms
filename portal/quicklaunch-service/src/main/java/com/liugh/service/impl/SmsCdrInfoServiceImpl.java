package com.liugh.service.impl;

import java.io.File;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.activation.FileDataSource;

import lombok.extern.slf4j.Slf4j;

import com.liugh.base.BusinessException;
import com.liugh.base.Constant;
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
import com.liugh.base.SMSLoggingField;
import com.liugh.base.SMSLoggingRequestVo;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.Cdr;
import com.liugh.entity.SmsCdrInfo;
import com.liugh.entity.SmsFileInfo;
import com.liugh.entity.UserInfo;
import com.liugh.mapper.SmsCdrInfoMapper;
import com.liugh.service.IAdminInfoService;
import com.liugh.service.ISmsCdrInfoService;
import com.liugh.service.util.CountryInfoDictCacheManager;
import com.liugh.service.util.CustomerSSIDDictCacheManager;
import com.liugh.service.util.MessageIdGenerator;
import com.liugh.service.util.ThirdPartyLoginHelper;
import com.liugh.util.ComUtil;
import com.liugh.util.DateTimeUtil;
import com.liugh.util.ExcelUtil;
import com.liugh.util.QuotaManagerUtil;
import com.liugh.util.SsidLocalCache;
import com.liugh.util.StringUtil;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.plugins.Page;
import com.baomidou.mybatisplus.service.impl.ServiceImpl;

import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import scala.inline;
import scala.collection.generic.BitOperations.Int;

/**
 * <p>
 * 服务实现类
 * </p>
 *
 * @author liugh123
 * @since 2019-06-24
 */
@Service
@Slf4j
public class SmsCdrInfoServiceImpl extends
		ServiceImpl<SmsCdrInfoMapper, SmsCdrInfo> implements ISmsCdrInfoService {

	@Autowired
	private SmsCdrInfoMapper smsCdrInfoMapper;

	@Value("${excel.head}")
	private String header;

	@Value("${excel.path}")
	private String downloadExcelPath;
	
	@Value("${billing.cdr.url}")
	private String billingCdrUrl;
	
	@Value("${logging.cdr.url}")
	private String loggingCdrUrl;
	
	@Value("${sms.file.path}")
	private String filePath;
	
	@Value("${enum.query.host:http://22.11}")
	private String enumHost;
	
	@Autowired
	private IAdminInfoService adminInfoService;
	
	@Autowired
	private RedisService redisService;

	@Override
	public Integer queryMaxLine(String filename) {

		return smsCdrInfoMapper.queryMaxLine(filename);
	}

	@Override
	public List<Map<String, Object>> groupByCdrStatus(String filename) {

		return smsCdrInfoMapper.groupByCdrStatus(filename);
	}

	@Override
	public Page<SmsCdrInfo> selectPageByConditionUser(Page<SmsCdrInfo> page,
			Integer statusCode, String effectiveStartTime, int order,
			String effectiveEndTime, AdminInfo admin, int batch) {
		long unitStartTime = 0L;
		if (StringUtils.isBlank(effectiveStartTime)) {
			String currentDay = QuotaManagerUtil
					.getFormatTimeFromMsWithTimeZone(
							System.currentTimeMillis(), "yyyy-MM-dd", "GMT+8");
			unitStartTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(
					currentDay, "yyyy-MM-dd", "GMT+8");
		} else {
			unitStartTime = Long.parseLong(effectiveStartTime) - 8 * 60 * 60
					* 1000;
		}

		long unitEndTime = 0L;
		if (StringUtils.isBlank(effectiveEndTime)) {
			unitEndTime = System.currentTimeMillis();
		} else {
			unitEndTime = Long.parseLong(effectiveEndTime) + 16 * 60 * 59
					* 1000;
		}
		if (1 == admin.getSource()) {
			Page<SmsCdrInfo> pageFromBilling = ThirdPartyLoginHelper.queryCdrDetail(admin, loggingCdrUrl, unitStartTime, unitEndTime, page.getSize(), page.getCurrent());
		   
			if (pageFromBilling!=null && pageFromBilling.getRecords()!=null) {
				page.setRecords(pageFromBilling.getRecords());
				page.setTotal(pageFromBilling.getTotal());
			}
			return page;
		}
		List<SmsCdrInfo> cdrList = smsCdrInfoMapper.selectPageByConditionCdr(
				page, statusCode, unitStartTime + "", order, unitEndTime + "",
				admin.getSsid(), batch);
		return page.setRecords(cdrList);
	}

	@Override
	public int existTable(String tableName) {
		// TODO Auto-generated method stub
		return smsCdrInfoMapper.existTable(tableName);
	}

	@Override
	public int dropTable(String tableName) {
		// TODO Auto-generated method stub
		return smsCdrInfoMapper.dropTable(tableName);
	}

	@Override
	public int createNewTable(String tableName) {
		// TODO Auto-generated method stub
		return smsCdrInfoMapper.createNewTable(tableName);
	}

	@Override
	public int insertCdr(String tableName, SmsCdrInfo cdr) {
		// TODO Auto-generated method stub
		return smsCdrInfoMapper.insertCdr(tableName, cdr);
	}

	@Override
	public Page<SmsCdrInfo> selectPageBySsid(Page<SmsCdrInfo> page,
			Integer statusCode, String effectiveStartTime, int order,
			String effectiveEndTime, int ssid) {
		String unitStartTime = "0";
		if (StringUtils.isBlank(effectiveStartTime)) {
			String currentDay = QuotaManagerUtil
					.getFormatTimeFromMsWithTimeZone(
							System.currentTimeMillis(), "yyyy-MM-dd", "GMT+8");
			unitStartTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(
					currentDay, "yyyy-MM-dd", "GMT+8") + "";
		} else {
			unitStartTime = effectiveStartTime;
		}

		String unitEndTime = "0";
		if (StringUtils.isBlank(effectiveEndTime)) {
			unitEndTime = System.currentTimeMillis() + "";
		} else {
			unitEndTime = effectiveEndTime;
		}
		List<SmsCdrInfo> cdrList = smsCdrInfoMapper.selectPageByConditionCdr(
				page, statusCode, unitStartTime, order, unitEndTime, ssid, 0);
		return page.setRecords(cdrList);
	}

	public String excel(AdminInfo admin, int statusCode, String startTime,
			String endTime, int order, int batch) throws Exception {
		long unitStartTime = 0L;
		if (StringUtils.isBlank(startTime)) {
			String currentDay = QuotaManagerUtil
					.getFormatTimeFromMsWithTimeZone(
							System.currentTimeMillis(), "yyyy-MM-dd", "GMT+8");
			unitStartTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(
					currentDay, "yyyy-MM-dd", "GMT+8");
		} else {
			unitStartTime = Long.parseLong(startTime) - 8 * 60 * 60 * 1000;
		}

		long unitEndTime = 0L;
		if (StringUtils.isBlank(endTime)) {
			unitEndTime = System.currentTimeMillis();
		} else {
			unitEndTime = Long.parseLong(endTime) + 16 * 60 * 60 * 1000;
		}
		String filename = "cdrlist_" + System.currentTimeMillis() + ".csv";
		if (StringUtils.isNotBlank(header)) {
			String[] headers = header.split(Constant.COMMA_SEPARATOR);
			String[] names = new String[headers.length];
			String[] fields = new String[headers.length];
			for (int i = 0; i < headers.length; i++) {
				names[i] = headers[i].split(":")[0];
				fields[i] = headers[i].split(":")[1];
			}
			File dir = new File(downloadExcelPath + "/" + admin.getSsid() + "/");
			if (!dir.exists()) {
				dir.mkdir();
			}
			File file = new File(dir + "/" + filename);
			StringBuilder nameBuilder = new StringBuilder();
			for (int i = 0; i < names.length; i++) {
				nameBuilder.append(names[i]).append(",");
			}
			
			if (nameBuilder.length() > 1) {
				FileUtils.writeStringToFile(file,
						nameBuilder.substring(0, nameBuilder.length() - 1),
						"utf8", true);
				FileUtils.writeStringToFile(file,
						"\n",
						"utf8", true);
			}
			Page<SmsCdrInfo> page = new Page<SmsCdrInfo>(1, 10000);
			List<SmsCdrInfo> cdrList = smsCdrInfoMapper
					.selectPageByConditionCdr(page,
							statusCode, unitStartTime + "", order, unitEndTime
									+ "", admin.getSsid(), batch);
			List<String> cdrStrings = convertFromCdr(0, cdrList, fields);
			if (cdrStrings !=null) {
				FileUtils.writeLines(file, cdrStrings, true);
			}
			
			int total = page.getTotal();
			log.info("page total: {}", total);
			if (total/10000>1) {
				//TODO
				//int pagesize = total/100+(total%100>0?1:0);
				int pagesize = total/10000+(total%10000>0?1:0);
				log.info("page size {}",pagesize);
				for (int i = 2; i < pagesize+1; i++) {
					Page<SmsCdrInfo> pageCdrs=new Page<SmsCdrInfo>(i, 10000);
					List<SmsCdrInfo> pageList = smsCdrInfoMapper
							.selectPageByConditionCdr(pageCdrs,
									statusCode, unitStartTime + "", order, unitEndTime
											+ "", admin.getSsid(), batch);
					log.info("page number {}, total: {}",i,  pageList.size());
					List<String> cdrTemp = convertFromCdr(i*10000, pageList, fields);
					if (cdrTemp !=null) {
						FileUtils.writeLines(file, cdrTemp, true);
					}
				}
			}
			return filename;
		}		

		return null;
	}

	private List<String> convertFromCdr(int index, List<SmsCdrInfo> cdrList,
			String[] fields) {
		if (cdrList == null || cdrList.isEmpty()) {
			return null;
		}

		List<String> list = new ArrayList<String>();
		int j = index;
		try {
			for (SmsCdrInfo cdr : cdrList) {
				StringBuilder cdrString = new StringBuilder();
				j++;
				for (int k = 0; k < fields.length; k++) {
					Class clazz = cdr.getClass();
					String fieldName = fields[k];
					if (fieldName.equalsIgnoreCase("ID")) {
						cdrString.append(j).append(",");
					} else if (fieldName.equalsIgnoreCase("timemark")) {
						String getMethod = "get"
								+ fieldName.substring(0, 1).toUpperCase()
								+ fieldName.substring(1, fieldName.length());
						Date value = (Date) clazz.getMethod(getMethod).invoke(
								cdr);
						String formatDate = DateTimeUtil
								.formatDateTimetoString(value,
										DateTimeUtil.FMT_yyyyMMddHHmmss,
										Locale.CHINA);
						cdrString.append(formatDate).append(",");
					} else {
						String getMethod = "get"
								+ fieldName.substring(0, 1).toUpperCase()
								+ fieldName.substring(1, fieldName.length());
						Object value = clazz.getMethod(getMethod).invoke(cdr);
						cdrString.append(value).append(",");
					}

				}
				list.add(cdrString.substring(0, cdrString.length() - 1));
			}
			return list;
		} catch (Exception e) {
			return null;
		}

	}

	public String excelBackup(AdminInfo admin, int statusCode,
			String startTime, String endTime, int order) throws Exception {
		long unitStartTime = 0L;
		if (StringUtils.isBlank(startTime)) {
			String currentDay = QuotaManagerUtil
					.getFormatTimeFromMsWithTimeZone(
							System.currentTimeMillis(), "yyyy-MM-dd", "GMT+8");
			unitStartTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(
					currentDay, "yyyy-MM-dd", "GMT+8");
		} else {
			unitStartTime = Long.parseLong(startTime) - 8 * 60 * 60 * 1000;
		}

		long unitEndTime = 0L;
		if (StringUtils.isBlank(endTime)) {
			unitEndTime = System.currentTimeMillis();
		} else {
			unitEndTime = Long.parseLong(endTime) + 16 * 60 * 60 * 1000;
		}
		String filename = "cdrlist_" + System.currentTimeMillis() + ".xlsx";
		List<SmsCdrInfo> cdrList = smsCdrInfoMapper.selectAllByConditionCdr(
				statusCode, unitStartTime + "", order, unitEndTime + "",
				admin.getSsid());
		if (StringUtils.isNotBlank(header)) {
			String[] headers = header.split(Constant.COMMA_SEPARATOR);
			String[] names = new String[headers.length];
			String[] fields = new String[headers.length];
			for (int i = 0; i < headers.length; i++) {
				names[i] = headers[i].split(":")[0];
				fields[i] = headers[i].split(":")[1];
			}
			int total = cdrList.size();
			int page = 1;
			if (total > 500000) {
				page = total / 500000 + total % 500000 == 0 ? 0 : 1;
			}
			List<String[]> headList = new ArrayList<String[]>();
			List<Object> userList = new ArrayList<Object>();

			List<String> titles = new ArrayList<String>();
			for (int i = 0; i < page; i++) {
				List<LinkedHashMap<String, Object>> list1 = new ArrayList<LinkedHashMap<String, Object>>();
				String title1 = "消息列表" + i;
				titles.add(title1);
				headList.add(names);
				int start = i * 500000;
				int end = (i + 1) * 500000 > cdrList.size() ? cdrList.size()
						: ((i + 1) * 500000);
				for (int j = start; j < end; j++) {
					LinkedHashMap<String, Object> hashmap = new LinkedHashMap<String, Object>();
					SmsCdrInfo info = cdrList.get(j);
					for (int k = 0; k < fields.length; k++) {
						Class clazz = info.getClass();
						String fieldName = fields[k];
						if (fieldName.equalsIgnoreCase("ID")) {
							hashmap.put(fieldName, j);
						} else if (fieldName.equalsIgnoreCase("timemark")) {
							String getMethod = "get"
									+ fieldName.substring(0, 1).toUpperCase()
									+ fieldName
											.substring(1, fieldName.length());
							Date value = (Date) clazz.getMethod(getMethod)
									.invoke(info);
							String formatDate = DateTimeUtil
									.formatDateTimetoString(value,
											DateTimeUtil.FMT_yyyyMMddHHmmss,
											Locale.CHINA);
							hashmap.put(fieldName, formatDate);
						} else {
							String getMethod = "get"
									+ fieldName.substring(0, 1).toUpperCase()
									+ fieldName
											.substring(1, fieldName.length());
							Object value = clazz.getMethod(getMethod).invoke(
									info);
							hashmap.put(fieldName, value);
						}

					}
					list1.add(hashmap);
				}
				userList.add(list1);
			}

			File dir = new File(downloadExcelPath + "/" + admin.getSsid() + "/");
			if (!dir.exists()) {
				dir.mkdir();
			}
			ExcelUtil.mapOutToExcel(downloadExcelPath + "/" + admin.getSsid()
					+ "/" + filename, titles, headList, userList);
			return filename;
		}

		return null;
	}

	@Override
	public int updateDRStatus(String msisdn, String inmsgid, int status) {
        if(status==2){
            smsCdrInfoMapper.updateDRStatus(status, inmsgid, msisdn);
        }else{
            smsCdrInfoMapper.updateDRStatus(3, inmsgid, msisdn);
        }

		return 0;
	}

	@Override
	public MonitorReport querySubmitSummaryForMonitor(MonitorRequest request,
			String host) {
		return ThirdPartyLoginHelper.querySubmitSummaryForMonitor(request, host);		
	}

	@Override
	public MonitorReport queryDRSummaryForMonitor(MonitorRequest request,
			String host) {		
		return ThirdPartyLoginHelper.queryDRSummaryForMonitor(request, host);
	}

	@Override
	public List<MonitorCountryReport> queryCountrySummaryForMonitor(
			MonitorRequest request, String host) {		
		return ThirdPartyLoginHelper.queryCountrySummaryForMonitor(request, host);
	}

	@Override
	public MonitorLatencyReport queryLatencyForMonitor(MonitorRequest request,
			String host) {		
		return ThirdPartyLoginHelper.queryLatencyForMonitor(request, host);
	}

	@Override
	public Page<SMSLogging> querySMSLogging(AdminInfo admin,
			JSONObject requestJson) {
		// TODO Auto-generated method stub			
		SMSLoggingRequestVo requestVo = new SMSLoggingRequestVo();
		String latency1 = requestJson.getString("latency1");
		String latency2 = requestJson.getString("latency2");
		String delayTime = (StringUtils.isNotBlank(latency1)?latency1:"-1")+
		                   ":"+(StringUtils.isNotBlank(latency2)?latency2:"-1");
		requestVo.setSubmitDelayTime(delayTime);
		String drlatency1 = requestJson.getString("drlatency1");
		String drlatency2 = requestJson.getString("drlatency2");
		String drdelayTime = (StringUtils.isNotBlank(drlatency1)?drlatency1:"-1")+
		                   ":"+(StringUtils.isNotBlank(drlatency2)?drlatency2:"-1");
		requestVo.setDrDelayTime(drdelayTime);
		//add indr delayTime
		String indrlatency1 = requestJson.getString("indrlatency1");
		String indrlatency2 = requestJson.getString("indrlatency2");
		String indrdelayTime = (StringUtils.isNotBlank(indrlatency1)?indrlatency1:"-1")+
		                   ":"+(StringUtils.isNotBlank(indrlatency2)?indrlatency2:"-1");
		requestVo.setIndrDelayTime(indrdelayTime);
		
		
		String endTimeDate = requestJson.getString("endTime");
		long endTime = 0L;
		if (StringUtils.isBlank(endTimeDate)) {
			endTime = System.currentTimeMillis()/1000;
		}else {
			endTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(endTimeDate, "yyyy-MM-dd HH:mm:ss", "GMT+8")/1000;
		}
		requestVo.setEndTime(endTime);
		
		String startTimeDate = requestJson.getString("startTime");
		long startTime = 0L;
		if (StringUtils.isBlank(startTimeDate)) {
			startTime = (System.currentTimeMillis()/1000-24*60*60);
		}else {
			startTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(startTimeDate, "yyyy-MM-dd HH:mm:ss", "GMT+8")/1000;
		}
		requestVo.setStartTime(startTime);
		requestVo.setInMessage(StringUtils.isNotBlank(requestJson.getString("inMessage"))?requestJson.getString("inMessage"):"0");
		requestVo.setMsgid(StringUtils.isNotBlank(requestJson.getString("msgid"))?requestJson.getString("msgid"):"0");
		requestVo.setOssid(StringUtils.isNotBlank(requestJson.getString("customer"))?Integer.parseInt(requestJson.getString("customer")):0);		
		requestVo.setRssid(StringUtils.isNotBlank(requestJson.getString("dc"))?Integer.parseInt(requestJson.getString("dc")):0);		
		requestVo.setOutMessage(StringUtils.isNotBlank(requestJson.getString("outMessage"))?requestJson.getString("outMessage"):"0");
		requestVo.setPageIndex(requestJson.getIntValue("pageIndex"));
		requestVo.setPageSize(requestJson.getIntValue("pageSize"));
		requestVo.setRecipient(StringUtils.isNotBlank(requestJson.getString("reciptAddress"))?requestJson.getString("reciptAddress"):"0");
		requestVo.setSender(StringUtils.isNotBlank(requestJson.getString("senderAddress"))?requestJson.getString("senderAddress"):"0");
		requestVo.setStatus(StringUtils.isNotBlank(requestJson.getString("status"))?requestJson.getString("status"):"0");
		requestVo.setToCountry(StringUtils.isNotBlank(requestJson.getString("country"))?requestJson.getString("country"):"0");
		requestVo.setToOperator(StringUtils.isNotBlank(requestJson.getString("operator"))?requestJson.getString("operator"):"0");
		requestVo.setOutSubmitStatusCode(StringUtils.isNotBlank(requestJson.getString("OutSubmitCode"))?Integer.parseInt(requestJson.getString("OutSubmitCode")):-2);
		requestVo.setOutDRStatusCode(StringUtils.isNotBlank(requestJson.getString("OutDRCode"))?Integer.parseInt(requestJson.getString("OutDRCode")):-2);
		/*Page<SMSLogging> pages = new Page<SMSLogging>();
		pages.setTotal(1000);
		pages.setCurrent(1);
		pages.setSize(10);
		List<SMSLogging> list = new ArrayList<SMSLogging>();
		for (int i = 0; i < 15; i++) {
			SMSLogging sms =new SMSLogging();
			sms.setActionCode(1);
			sms.setCDRTime(122222L);
			sms.setInMsgID("1234");
			sms.setGmmsMsgType("IN_SUBMIT");
			sms.setContentType("UTF_8");
			sms.setTextcontent("你好测试消息"+i);
			sms.setCurrentA2p(i);
			sms.setId(i);
			sms.setMessageSize(i);
			sms.setPriority(""+i);
			SMSLoggingField field = new SMSLoggingField();
			field.setField("inmsgid");
			field.setValue("12345");
			
			SMSLoggingField outmsgid = new SMSLoggingField();
			outmsgid.setField("outmsgid");
			outmsgid.setValue("123456");
			
			SMSLoggingField vendor = new SMSLoggingField();
			vendor.setField("vendor");
			vendor.setValue("CMTelCom");
			SMSLoggingField country = new SMSLoggingField();
			country.setField("country");
			country.setValue("Chinese");
			SMSLoggingField operator = new SMSLoggingField();
			operator.setField("operator");
			operator.setValue("china unicom");
			SMSLoggingField charset = new SMSLoggingField();
			charset.setField("charset");
			charset.setValue("unicode");
			SMSLoggingField msgsize = new SMSLoggingField();
			msgsize.setField("msgsize");
			msgsize.setValue("123");
			SMSLoggingField insubmit_time = new SMSLoggingField();
			insubmit_time.setField("insubmit_time");
			insubmit_time.setValue(""+sms.getInsubmitTime());
			
			List<SMSLoggingField> fields =new ArrayList<SMSLoggingField>();
			fields.add(insubmit_time);
			fields.add(msgsize);
			fields.add(charset);
			fields.add(operator);
			fields.add(vendor);
			fields.add(field);
			fields.add(country);
			fields.add(outmsgid);
			sms.setSmsLoggingFields(fields);
			list.add(sms);
		}
		
		pages.setRecords(list);
		*/
		Page<SMSLogging> pages = ThirdPartyLoginHelper.querySMSLogging(requestVo, loggingCdrUrl);
		return pages;
	}
	
	public Page<SMSLogging> querySMSCustomerLogging(AdminInfo admin,
			JSONObject requestJson) {
		// TODO Auto-generated method stub			
		SMSLoggingRequestVo requestVo = new SMSLoggingRequestVo();
		String latency1 = requestJson.getString("latency1");
		String latency2 = requestJson.getString("latency2");
		String delayTime = (StringUtils.isNotBlank(latency1)?latency1:"-1")+
		                   ":"+(StringUtils.isNotBlank(latency2)?latency2:"-1");
		requestVo.setSubmitDelayTime(delayTime);
		String drlatency1 = requestJson.getString("drlatency1");
		String drlatency2 = requestJson.getString("drlatency2");
		String drdelayTime = (StringUtils.isNotBlank(drlatency1)?drlatency1:"-1")+
		                   ":"+(StringUtils.isNotBlank(drlatency2)?drlatency2:"-1");
		requestVo.setDrDelayTime(drdelayTime);
		String endTimeDate = requestJson.getString("endTime");
		long endTime = 0L;
		if (StringUtils.isBlank(endTimeDate)) {
			endTime = System.currentTimeMillis()/1000;
		}else {
			endTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(endTimeDate, "yyyy-MM-dd HH:mm:ss", "GMT+8")/1000;
		}
		requestVo.setEndTime(endTime);
		
		String startTimeDate = requestJson.getString("startTime");
		long startTime = 0L;
		if (StringUtils.isBlank(startTimeDate)) {
			startTime = (System.currentTimeMillis()/1000-24*60*60);
		}else {
			startTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(startTimeDate, "yyyy-MM-dd HH:mm:ss", "GMT+8")/1000;
		}
		requestVo.setStartTime(startTime);
		requestVo.setInMessage(StringUtils.isNotBlank(requestJson.getString("inMessage"))?requestJson.getString("inMessage"):"0");
		requestVo.setMsgid(StringUtils.isNotBlank(requestJson.getString("msgid"))?requestJson.getString("msgid"):"0");
		requestVo.setOssid(admin.getSsid());		
		requestVo.setRssid(StringUtils.isNotBlank(requestJson.getString("dc"))?Integer.parseInt(requestJson.getString("dc")):0);		
		requestVo.setOutMessage(StringUtils.isNotBlank(requestJson.getString("outMessage"))?requestJson.getString("outMessage"):"0");
		requestVo.setPageIndex(requestJson.getIntValue("pageIndex"));
		requestVo.setPageSize(requestJson.getIntValue("pageSize"));
		requestVo.setRecipient(StringUtils.isNotBlank(requestJson.getString("reciptAddress"))?requestJson.getString("reciptAddress"):"0");
		requestVo.setSender(StringUtils.isNotBlank(requestJson.getString("senderAddress"))?requestJson.getString("senderAddress"):"0");
		requestVo.setStatus(StringUtils.isNotBlank(requestJson.getString("status"))?requestJson.getString("status"):"0");
		requestVo.setToCountry(StringUtils.isNotBlank(requestJson.getString("country"))?requestJson.getString("country"):"0");
		requestVo.setToOperator(StringUtils.isNotBlank(requestJson.getString("operator"))?requestJson.getString("operator"):"0");
		
		
		Page<SMSLogging> pages = ThirdPartyLoginHelper.querySMSCustomerLogging(requestVo, loggingCdrUrl);
		return pages;
	}
	
	public String downloadSMSCustomerLogging(AdminInfo admin,
			JSONObject requestJson) {
		// TODO Auto-generated method stub			
		SMSLoggingRequestVo requestVo = new SMSLoggingRequestVo();
		String latency1 = requestJson.getString("latency1");
		String latency2 = requestJson.getString("latency2");
		String delayTime = (StringUtils.isNotBlank(latency1)?latency1:"-1")+
		                   ":"+(StringUtils.isNotBlank(latency2)?latency2:"-1");
		requestVo.setSubmitDelayTime(delayTime);
		String drlatency1 = requestJson.getString("drlatency1");
		String drlatency2 = requestJson.getString("drlatency2");
		String drdelayTime = (StringUtils.isNotBlank(drlatency1)?drlatency1:"-1")+
		                   ":"+(StringUtils.isNotBlank(drlatency2)?drlatency2:"-1");
		requestVo.setDrDelayTime(drdelayTime);
		String endTimeDate = requestJson.getString("endTime");
		long endTime = 0L;
		if (StringUtils.isBlank(endTimeDate)) {
			endTime = System.currentTimeMillis()/1000;
		}else {
			endTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(endTimeDate, "yyyy-MM-dd HH:mm:ss", "GMT+8")/1000;
		}
		requestVo.setEndTime(endTime);
		
		String startTimeDate = requestJson.getString("startTime");
		long startTime = 0L;
		if (StringUtils.isBlank(startTimeDate)) {
			startTime = (System.currentTimeMillis()/1000-24*60*60);
		}else {
			startTime = QuotaManagerUtil.getMsFromFormatTimeWithTimeZone(startTimeDate, "yyyy-MM-dd HH:mm:ss", "GMT+8")/1000;
		}
		requestVo.setStartTime(startTime);
		requestVo.setInMessage(StringUtils.isNotBlank(requestJson.getString("inMessage"))?requestJson.getString("inMessage"):"0");
		requestVo.setMsgid(StringUtils.isNotBlank(requestJson.getString("msgid"))?requestJson.getString("msgid"):"0");
		requestVo.setOssid(admin.getSsid());		
		requestVo.setRssid(StringUtils.isNotBlank(requestJson.getString("dc"))?Integer.parseInt(requestJson.getString("dc")):0);		
		requestVo.setOutMessage(StringUtils.isNotBlank(requestJson.getString("outMessage"))?requestJson.getString("outMessage"):"0");
		requestVo.setPageIndex(requestJson.getIntValue("pageIndex"));
		requestVo.setPageSize(requestJson.getIntValue("pageSize"));
		requestVo.setRecipient(StringUtils.isNotBlank(requestJson.getString("reciptAddress"))?requestJson.getString("reciptAddress"):"0");
		requestVo.setSender(StringUtils.isNotBlank(requestJson.getString("senderAddress"))?requestJson.getString("senderAddress"):"0");
		requestVo.setStatus(StringUtils.isNotBlank(requestJson.getString("status"))?requestJson.getString("status"):"0");
		requestVo.setToCountry(StringUtils.isNotBlank(requestJson.getString("country"))?requestJson.getString("country"):"0");
		requestVo.setToOperator(StringUtils.isNotBlank(requestJson.getString("operator"))?requestJson.getString("operator"):"0");
		
		
		String fileName = ThirdPartyLoginHelper.downloadSMSCustomerLogging(requestVo, loggingCdrUrl);
		return fileName;
	}

	@Override
	public EnumberDTO queryEnum(AdminInfo admin, String number) {
		return ThirdPartyLoginHelper.enumquery(number, billingCdrUrl);
	}

	@Override
	public MonitorLatencyDistributeResponse queryLatencyDistributeForMonitor(
			MonitorRequest request, String host) {		
		return ThirdPartyLoginHelper.queryLatencyDistributeForMonitor(request, host);
	}
	
	@Override
	public MonitorSecondLatencyDistributeResponse querySecondLatencyDistributeForMonitor(
			MonitorRequest request, String host) {		
		return ThirdPartyLoginHelper.querySecondLatencyDistributeForMonitor(request, host);
	}

	@Override
	public MonitorDuplicateNumResponse queryMonitorDuplicateNumForMonitor(
			MonitorRequest request, String host) {
		return ThirdPartyLoginHelper.queryDuplicateNumForMonitor(request, host);
	}

	@Override
	public MonitorReport queryCurrentOutSubmitSummaryForMonitor(
			MonitorRequest request, String host) {
		return ThirdPartyLoginHelper.queryCurrentSubmitSummaryForMonitor(request, host);
	}

	@Override
	public MonitorReport queryCurrentInDRSummaryForMonitor(
			MonitorRequest request, String host) {
		return ThirdPartyLoginHelper.queryCurrentInDRSummaryForMonitor(request, host);
	}

	@Override
	public MonitorReport querySystemCdrSummaryForMonitor(
			MonitorRequest request, String host) {		
		return ThirdPartyLoginHelper.querySystemCdrSummaryForMonitor(request, host);
	}
	
	
	@Override
	public MonitorReport querySystemLoggingCdrSummaryForMonitor(
			MonitorRequest request, String host) {		
		return ThirdPartyLoginHelper.querySystemLoggingCdrSummaryForMonitor(request, host);
	}
	
	@Override
	public List<PeerVolumeResponse> queryPeervolumnsumForMonitor(
			MonitorRequest request, String host) {
		return ThirdPartyLoginHelper.queryPeervolumnsumForMonitor(request, host);		
	}
		

	@Override
	public MonitorTopSenders queryTop20SendersForMonitor(
			MonitorRequest request, String host) {
		// TODO Auto-generated method stub
		return ThirdPartyLoginHelper.queryTop20SenderForMonitor(request, host);
	}

	@Override
	public List<MonitorTopSenderDetailResponse> queryTopSenderDetailsForMonitor(
			MonitorTopSenderDetailRequest request, String host) {
		// TODO Auto-generated method stub
		return ThirdPartyLoginHelper.queryTopSenderDetail(request, host);
	}
	
	@Override
	public List<EnumberDTO> enumQuery(AdminInfo admin, String msisdn, String method,
			MultipartFile file) throws Exception{
        int ssid = admin.getSsid();				
				
		
		if (StringUtils.isBlank(msisdn) && file.isEmpty()) {
			throw new BusinessException("查询号码和查询号码文件不能同时为空");
		}
		
		if (StringUtils.isNotBlank(msisdn) && !file.isEmpty()) {
			throw new BusinessException("查询号码和查询号码文件不能同时有值");
		}
		
		if (StringUtils.isNotBlank(msisdn) && msisdn.contains(",")) {
			throw new BusinessException("查询号码必须以;分割");
		}
		StringBuilder number = new StringBuilder();
		if (!file.isEmpty()) {
			File folder = new File(filePath);
			if (!folder.exists()){
				folder.mkdirs();
			}
			String packagePath = filePath +"/upload/"+com.liugh.util.FileUtil.safeFileName(file.getOriginalFilename())+".tmp";
			if(!ComUtil.isNull(file) && !ComUtil.isEmpty(file)) {
	            File outFile = new File(packagePath);
	            //拷贝文件到输出文件对象
	            FileUtils.copyInputStreamToFile(file.getInputStream(), outFile);
	            List<String> records = FileUtils.readLines(outFile, "UTF-8");
	            //String consume = checkFile(outFile, records, admin, content);
	            File uploadFile = new File(filePath +"/upload/"+com.liugh.util.FileUtil.safeFileName(file.getOriginalFilename())+"."+System.currentTimeMillis());
	            FileUtils.copyFile(outFile, uploadFile);
	            FileUtils.deleteQuietly(outFile);
	            
	            for(String num : records){
	            	number.append(num).append(",");
	            }	            
	        }
			
		}else {
			if (msisdn !=null) {
				String[] msisdns = msisdn.split(";");
				for(int i =0; i<msisdns.length; i++){
	            	number.append(msisdns[i]).append(",");
	            }	            
			}
		}
		String nm = "";
        if(number.length()>0){
        	nm = number.substring(0, number.length()-1);
        }
        List<EnumberDTO> enumberDtos = null;
        if("1".equalsIgnoreCase(method)){
        	enumberDtos = ThirdPartyLoginHelper.realEnumquery(nm, enumHost);
        }else{
        	enumberDtos = ThirdPartyLoginHelper.localEnumquery(nm, enumHost);
        }
        return enumberDtos;
		
	}
	
	@Override
	public List<EnumberDTO> phoneVerify(AdminInfo admin, String msisdn, 
			MultipartFile file) throws Exception{
        int ssid = admin.getSsid();				
				
		
		if (StringUtils.isBlank(msisdn) && file.isEmpty()) {
			throw new BusinessException("查询号码和查询号码文件不能同时为空");
		}
		
		if (StringUtils.isNotBlank(msisdn) && !file.isEmpty()) {
			throw new BusinessException("查询号码和查询号码文件不能同时有值");
		}
		
		if (StringUtils.isNotBlank(msisdn) && msisdn.contains(",")) {
			throw new BusinessException("查询号码必须以;分割");
		}
		StringBuilder number = new StringBuilder();
		if (!file.isEmpty()) {
			File folder = new File(filePath);
			if (!folder.exists()){
				folder.mkdirs();
			}
			String packagePath = filePath +"/upload/"+com.liugh.util.FileUtil.safeFileName(file.getOriginalFilename())+".tmp";
			if(!ComUtil.isNull(file) && !ComUtil.isEmpty(file)) {
	            File outFile = new File(packagePath);
	            //拷贝文件到输出文件对象
	            FileUtils.copyInputStreamToFile(file.getInputStream(), outFile);
	            List<String> records = FileUtils.readLines(outFile, "UTF-8");
	            //String consume = checkFile(outFile, records, admin, content);
	            File uploadFile = new File(filePath +"/upload/"+com.liugh.util.FileUtil.safeFileName(file.getOriginalFilename())+"."+System.currentTimeMillis());
	            FileUtils.copyFile(outFile, uploadFile);
	            FileUtils.deleteQuietly(outFile);
	            
	            for(String num : records){
	            	number.append(num).append(",");
	            }	            
	        }
			
		}else {
			if (msisdn !=null) {
				String[] msisdns = msisdn.split(";");
				for(int i =0; i<msisdns.length; i++){
	            	number.append(msisdns[i]).append(",");
	            }	            
			}
		}
		String nm = "";
        if(number.length()>0){
        	nm = number.substring(0, number.length()-1);
        }
        List<EnumberDTO> enumberDtos = ThirdPartyLoginHelper.phoneverify(nm, enumHost);        
        return enumberDtos;
		
	}

	@Override
	public String receiveMsgFromGW(JSONObject requestJson) {
		try {
			String called = requestJson.getString("Recipient");
			if (!called.startsWith("+")) {
				called = "+"+called;
			}
			String token = requestJson.getString("Token");
			AdminInfo adminInfo = adminInfoService.selectOne(new EntityWrapper<AdminInfo>().eq("token", token));
			if (adminInfo == null) {
				log.error("can not found the ocustomer info, the sms:{}", requestJson);
				return "";
			}						
			redisService.incrementForHash("StMsgCount", "IN:"+adminInfo.getSsid());	
			String outmsgId = MessageIdGenerator.generateDecID(3);
			return outmsgId;
		} catch (Exception e) {
			log.error("receiveMsgFromGW throw error, the sms:{}", requestJson, e);
		}
		return "";
	}
	
	@Override
	public MonitorCRReportResponse queryCRSummaryForMonitor(MonitorRequest request,
			String host) {		
		return ThirdPartyLoginHelper.queryCRSummaryForMonitor(request, host+"/backendapi/crsum");
	}

	@Override
	public MonitorCRReportResponse queryHalfHourCRSummaryForMonitor(MonitorRequest request, String host) {
		// TODO Auto-generated method stub
		return ThirdPartyLoginHelper.queryCRSummaryForMonitor(request, host+"/backendapi/halfhourcrsum");
	}

	@Override
	public MonitorCRReportResponse queryHourCRSummaryForMonitor(MonitorRequest request, String host) {
		// TODO Auto-generated method stub
		return ThirdPartyLoginHelper.queryCRSummaryForMonitor(request, host+"/backendapi/onehourcrsum");
	}
}
