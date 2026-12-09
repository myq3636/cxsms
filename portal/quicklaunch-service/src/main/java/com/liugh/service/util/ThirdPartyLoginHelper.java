package com.liugh.service.util;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.plugins.Page;
import com.liugh.base.CRReport;
import com.liugh.base.ChargeData;
import com.liugh.base.ChargeResponse;
import com.liugh.base.Charges;
import com.liugh.base.DailyReport;
import com.liugh.base.EnumberDTO;
import com.liugh.base.EnumberQueryResponse;
import com.liugh.base.LatencyReport;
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
import com.liugh.base.OperatorReportResponse;
import com.liugh.base.PeerVolumeResponse;
import com.liugh.base.ProvinceReportWithOPResponse;
import com.liugh.base.Report;
import com.liugh.base.SMSLogging;
import com.liugh.base.SMSLoggingField;
import com.liugh.base.SMSLoggingRequestVo;
import com.liugh.base.StBillingBalance;
import com.liugh.base.TexterJsonResult;
import com.liugh.base.TexterResponse;
import com.liugh.base.TopSenders;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.CMTemplateContent;
import com.liugh.entity.CountryInfo;
import com.liugh.entity.CustomerInfo;
import com.liugh.entity.JXOperatorInfo;
import com.liugh.entity.SmsCdrInfo;
import com.liugh.entity.UnitPriceRouting;
import com.liugh.model.ThirdPartyUser;
import com.liugh.util.HttpUtil;
import com.liugh.util.QuotaManagerUtil;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.net.telnet.TelnetClient;
import org.apache.http.Consts;
import org.apache.http.HttpEntity;
import org.apache.http.HttpResponse;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.entity.ContentType;
import org.apache.http.entity.StringEntity;
import org.apache.http.entity.mime.HttpMultipartMode;
import org.apache.http.entity.mime.MultipartEntityBuilder;
import org.apache.http.entity.mime.content.FileBody;
import org.apache.http.entity.mime.content.StringBody;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.protocol.HTTP;
import org.apache.http.util.EntityUtils;
import org.apache.tools.ant.util.DateUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.multipart.MultipartFile;

import scala.collection.generic.BitOperations.Int;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.net.SocketException;
import java.net.URLEncoder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 第三方登录辅助类
 *
 * @author liugh
 * @version 2018年7月25日 下午3:44:45
 */
public final class ThirdPartyLoginHelper {

    /** the CM product token of queryCMTemplate (cm.template.token, set at start by ThirdPartySecretsConfig) */
    private static volatile String cmTemplateToken = "";

    public static void setCmTemplateToken(String token) {
        cmTemplateToken = token == null ? "" : token.trim();
    }

    private static Logger logger = LoggerFactory.getLogger(ThirdPartyLoginHelper.class);

    
    public static final int rigster2BillingSystem(String customerName, String email, String host) {
        JSONObject json = null;
        try {           
        	HttpPost httpPost = new HttpPost(host);
        	CloseableHttpClient client = HttpClients.createDefault();
        	JSONObject jsonParam = new JSONObject();  
        	jsonParam.put("customer_name", customerName);
        	jsonParam.put("contact_mail_address", email);
        	jsonParam.put("subscript_service", "smsa2p");
        	StringEntity entity = new StringEntity(jsonParam.toString(),"UTF-8");//解决中文乱码问题    
        	entity.setContentEncoding("UTF-8");    
        	entity.setContentType("application/json");    
        	httpPost.setEntity(entity);
            HttpResponse resp = client.execute(httpPost);
            if(resp.getStatusLine().getStatusCode() == 200) {
                 HttpEntity he = resp.getEntity();
                 String response = EntityUtils.toString(he,"UTF-8");
                 logger.info("register billing system response is:"+response);
                 if (response != null && response.indexOf("ssid") > -1) {
                     json = JSON.parseObject(response);
                     return Integer.parseInt(String.valueOf(json.get("ssid")));
                 } else {
                     return 0;
                 }
            }
        } catch (Exception e) {
            logger.error("", e);
        }        
        return 0;
    }
    
    public static final boolean addQuota(int ssid, String host, String quota) {
        try {           
        	HttpPost httpPost = new HttpPost(host);
        	CloseableHttpClient client = HttpClients.createDefault();
        	JSONObject jsonParam = new JSONObject();  
        	jsonParam.put("ssid", ssid);
        	jsonParam.put("quota", quota);
        	logger.info("addQuota request, ssid:{}, quota:{}",ssid, quota);
        	StringEntity entity = new StringEntity(jsonParam.toString(),"UTF-8");//解决中文乱码问题    
        	entity.setContentEncoding("UTF-8");    
        	entity.setContentType("application/json");    
        	httpPost.setEntity(entity);
            HttpResponse resp = client.execute(httpPost);
            if(resp.getStatusLine().getStatusCode() == 200) {
                 HttpEntity he = resp.getEntity();
                 String response = EntityUtils.toString(he,"UTF-8");
                 logger.info("addQuota response is:"+response);
                 if (response != null && response.indexOf("SUCCESS") > -1) {
                     return true;
                 } else {
                     return false;
                 }
            }
        } catch (Exception e) {
            logger.error("", e);
        }
        return false;
    }
    
    public static final Map<String, Map<String, String>> queryUnitPrice(int ssid, String host) {
        JSONObject json = null;
        //Map<String, Map<String, String>> result = new HashMap<String, List<String>>();
        try {           
            String url = host+"?ssid="+ssid;
             String response = HttpUtil.get(url);
            //TODO
            //String response = "{}";
            //String response ="{\"code\": 0,\"message\": \"SUCCESS\",\"price\": {\"0\": {\"0\": \"0.085\"},\"62\": {\"0\": \"0.028\"}},\"ssid\": \"66\"}";
            // String tokenRes = httpClient(tokenUrl);
            // {"access_token":"2.00AvYzKGWraycB344b3eb242NUbiQB","remind_in":"157679999","expires_in":157679999,"uid":"5659232590"}
            logger.info("queryUnitPrice:"+response);
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                //logger.info("json:"+json);
                if (json.get("price")!=null&&Integer.valueOf(0).equals(json.get("code"))) {
					Map<String, Map<String, String>> priceOfCountryMap = (Map<String, Map<String, String>>)json.get("price");
					return priceOfCountryMap;
				}
            }
        } catch (Exception e) {
            logger.error("queryUnitPrice throw exception", e);
        }
        return null;
    }
    
    public static final String queryCredit(int ssid, String host) {
        JSONObject json = null;
        //Map<String, Map<String, String>> result = new HashMap<String, List<String>>();
        try {           
            String url = host+"/quota/query/left_money?ssid="+ssid;
             String response = HttpUtil.get(url);
             //String response = "{}";
            //String response ="{\"code\": 0,\"message\": \"SUCCESS\",\"price\": {\"0\": {\"0\": \"0.085\"},\"62\": {\"0\": \"0.028\"}},\"ssid\": \"66\"}";
            // String tokenRes = httpClient(tokenUrl);
            // {"access_token":"2.00AvYzKGWraycB344b3eb242NUbiQB","remind_in":"157679999","expires_in":157679999,"uid":"5659232590"}
            logger.info("queryCredit:"+response);
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                //logger.info("json:"+json);
                if (json.get("left_money")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
					return String.valueOf(json.get("left_money"));
				}
            }
        } catch (Exception e) {
            logger.error("queryCredit throw exception", e);
        }
        return null;
    }
    
    public static final List<CMTemplateContent> queryCMTemplate(String host) {
    	JSONArray jsonA = null;
        //Map<String, Map<String, String>> result = new HashMap<String, List<String>>();
        try {  
        	List<CMTemplateContent> list = new ArrayList();
			/*
			 * String tokenURL =
			 * "https://api.cm.com/channels/v1/accounts/<account id>/apisettings/authentication/httpproducttokens";
			 * String tokenResp = HttpUtil.getCMTemplates(tokenURL, null); String token =
			 * ""; logger.info("queryCMTemplate token response:"+tokenResp); if (tokenResp
			 * != null && StringUtils.isNotBlank(tokenResp)) { JSONObject tokenJSON =
			 * JSON.parseObject(tokenResp); Map<String, Object> map =
			 * tokenJSON.getInnerMap(); if(map!=null) { for(Map.Entry<String, Object> entry:
			 * map.entrySet()) { token = entry.getKey(); } } }
			 */
             String response = HttpUtil.getCMTemplates(host, cmTemplateToken);
				/*
				 * //[ { "id": "<id>", "accountId":
				 * "<id>", "facebookNamespaceId":
				 * "743cda26_42e1_4e29_8562_6de8376cbaed", "name": "otp_fr_20240125",
				 * "facebookName": "otp_fr_20240125", "generatedLayout": null, "category":
				 * "Authentication", "enabledLanguages": null, "headerSettings": { "format":
				 * "none", "replacementFields": null, "isGeneratedLayout": true }, "settings": {
				 * "replacementFields": [] }, "languagesStatus": { "total": 1, "active": 1 },
				 * "isActive": true, "isIncomplete": false, "isPending": false,
				 * "isValidationRequested": false, "rejectedOnUtc": null, "cancelledOnUtc":
				 * null, "deletedOnUtc": null, "fulfilledOnUtc": "2024-01-25T01:54:53.5109594",
				 * "createdOnUtc": "2024-01-25T01:54:38.3204261", "entityStatus": "ACTIVE" },
				 */
            logger.info("queryCMTemplate response:"+response);
            if (response != null && StringUtils.isNotBlank(response)) {
            	jsonA = JSON.parseArray(response);
                if(jsonA!=null) {
                	for(int i=0; i<jsonA.size(); i++) {
                		CMTemplateContent cm = new CMTemplateContent();
                		JSONObject json =  jsonA.getJSONObject(i);
                		cm.setFacebookid(json.getString("facebookNamespaceId"));
                		String name = json.getString("name");
                		cm.setName(name);
                		String[]countrys = name.split("_");
                		String tckey ="";
                		if(countrys.length<=2) {
                			continue;
                		}
                		for(int j=0; j<countrys.length-2; j++) {
                			tckey=tckey+countrys[j]+"_";
                		}
                		tckey = tckey.substring(0, tckey.length()-1);
                		cm.setTmkey(tckey);
                		cm.setLanguage(countrys[countrys.length-2]);
                		list.add(cm);
                	}
                }   
            }
            return list;
        } catch (Exception e) {
            logger.error("queryCMTemplate throw exception", e);
        }
        return null;
    }
    
    public static final Page<DailyReport> queryCdrSummary(AdminInfo admin, String host, long starttime, long endtime) {
        JSONObject json = null;
        int ssid = admin.getSsid();
        try {           
        	Page<DailyReport> pages = new Page<DailyReport>();
            String url = host+"/querymsgsummaryinfo?ssid="+ssid+"&starttime="+starttime/1000+"&endtime="+endtime/1000;
            logger.info("queryCdrSummary request:"+url);
            String response = HttpUtil.get(url);
             logger.info("queryCdrSummary response:"+response);
             List<DailyReport> dailyReports = new ArrayList<DailyReport>();
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                if (json.get("data")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
					List<Map<String, Object>> datas = (List<Map<String, Object>>)json.get("data");
					for (Map<String, Object> map : datas) {
						DailyReport report = new DailyReport();
						report.setCustomerName(admin.getUsername());
						report.setFileLines((int)map.get("totalsubmitNumber"));
						report.setInSuccessCount((int)map.get("DeliverysuccessMsgnumber"));
						report.setInFailedCount((int)map.get("DeliveryFailedMsgNumber"));
						report.setStartTime((String)map.get("date"));
						dailyReports.add(report);
					}
				}
            }
            pages.setRecords(dailyReports);
            pages.setTotal(dailyReports.size());
            pages.setSize(dailyReports.size());
            return pages;
        } catch (Exception e) {
            logger.error("queryCdrSummary throw exception", e);
        }
        return null;
    }
    
    public static final List<CustomerInfo> queryCustomerList(String host) {
        JSONObject json = null;
        try {           
        	// http://39.106.43.83:8089/api/v1/customer/?name=0
            String url = host+"/customer/?name=0";
            logger.info("queryCustomerList request:"+url);
            String response = HttpUtil.get(url);
             logger.info("queryCustomerList response:"+response);
             List<CustomerInfo> customers = new ArrayList<CustomerInfo>();
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                if (json.get("data")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
					//[{‘CName:‘客户1”,’EName:” CustomerA”,“CShortName”:”客户1”, “EShortName”:’customer1’,”password”:”123”，”email”:”111@126.com”,”phone”:8613691094055,”CountryId”,39,”role”:”vendor”, ”id”:28},
                	List<Map<String, Object>> datas = (List<Map<String, Object>>)json.get("data");
					for (Map<String, Object> map : datas) {
						CustomerInfo customer = new CustomerInfo();
						customer.setCname(String.valueOf(map.get("CName")));
						customer.setCustomerName(String.valueOf(map.get("customer_shortname_en")).trim());
						customer.setEname(String.valueOf(map.get("customer_shortname_en")));
						customer.setRole(String.valueOf(map.get("role")));
						customer.setSsid(String.valueOf(map.get("ssid")));
						if(map.get("site")!=null) {
							customer.setSite(String.valueOf(map.get("site")));
						}						
						try {
							customer.setMo(Integer.parseInt(String.valueOf(map.get("mo"))));
						} catch (Exception e) {							
						}
						
						try {
							customer.setValid(Integer.parseInt(String.valueOf(map.get("valid"))));
						} catch (Exception e) {
							customer.setValid(1);
						}				
						customers.add(customer);
					}
				}
            }
            
            return customers;
        } catch (Exception e) {
            logger.error("queryCustomerList throw exception", e);
        }
        return null;
    }
    
    public static final List<CountryInfo> queryCountryList(String host) {
        JSONObject json = null;
        try {           
        	// http://39.106.43.83:8089/api/v1/countries/?name=0
            String url = host+"/countries/?name=0";
            logger.info("queryCountryList request:"+url);
            String response = HttpUtil.get(url);
             logger.info("queryCountryList response:"+response);
             List<CountryInfo> countries = new ArrayList<CountryInfo>();
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                if (json.get("data")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
                	List<Map<String, Object>> datas = (List<Map<String, Object>>)json.get("data");
                	//[{‘name:‘China”,’CName:”中华人民共和国”,“CountryCode”:46, “ShortName”:’CN’,”CShortname”:”中国”，”ID”:29}，
                	//{‘name:‘China2”,’CName:”中华人民共和2国”,“CountryCode”:47, “ShortName”:’CN2’,”CShortname”:”中国2”,”ID”:28

					for (Map<String, Object> map : datas) {
						CountryInfo countryInfo = new CountryInfo();
						countryInfo.setCname(String.valueOf(map.get("CName")));
						countryInfo.setName(String.valueOf(map.get("name")));
						countryInfo.setSn(String.valueOf(map.get("ShortName")));
						countryInfo.setCountryCode(String.valueOf(map.get("CountryCode")));
						countryInfo.setCsn(String.valueOf(map.get("CShortname")));
						countries.add(countryInfo);
					}
				}
            }
            
            return countries;
        } catch (Exception e) {
            logger.error("queryCountryList throw exception", e);
        }
        return null;
    }
    
    public static final List<String> queryTwillioBlackList(String host) {
        JSONObject json = null;
        try {           
            String url = host+"/senderid/twillosendidpull";
            logger.info("queryTwillioBlackList request:"+url);
            String response = HttpUtil.get(url);
             logger.info("queryTwillioBlackList response:"+response);
             List<String> list = new ArrayList<String>();
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                if (json.get("data")!=null&&"0".equalsIgnoreCase(String.valueOf(json.get("code")))) {
                	JSONArray datas = json.getJSONArray("data");
					for (Object recipient : datas) {
						list.add(String.valueOf(recipient));
					}
				}
            }
            
            return list;
        } catch (Exception e) {
            logger.error("queryTwillioBlackList throw exception", e);
        }
        return null;
    }
    
    public static final List<UnitPriceRouting> queryPriceList(String host) {
        JSONObject json = null;
        try {           
        	// http://39.106.43.83:8089/api/v1/countries/?name=0
            String url = host+"/price/countryprice?ssid=0&country=0";
            logger.info("queryPriceList request:"+url);
            String response = HttpUtil.get(url);
            //TODO
            //String response = null;
             logger.info("queryPriceList response:"+response);
             List<UnitPriceRouting> list = new ArrayList<UnitPriceRouting>();
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                if (json.get("data")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
                	List<Map<String, Object>> datas = (List<Map<String, Object>>)json.get("data");
                	/*"data": [
                	         {
                	           "price": {
                	             "AU": 0.012,
                	             "BD": 0.062,
                	             "CA": 0.006,
                	             "HK": 0.038,
                	             "ID": 0.024,
                	             "IN": 0.0018,
                	             "IQ": 0.04,
                	             "KH": 0.0185,
                	             "MY": 0.017,
                	             "PH": 0.003,
                	             "PK": 0.035,
                	             "SG": 0.017,
                	             "TH": 0.004,
                	             "US": 0.0038,
                	             "VN": 0.043
                	           },
                	           "ssid": 66
                	         }
                	       ],*/
					for (Map<String, Object> map : datas) {
						int ssid = (int) map.get("ssid");
						Map<String, Object> priceMap = (Map<String, Object>)map.get("price");
						if (priceMap!=null && !priceMap.isEmpty()) {
							for (Map.Entry<String, Object> entry : priceMap.entrySet()) {
								String sn = entry.getKey();
								String price = String.valueOf(entry.getValue());
								UnitPriceRouting priceRouting = new UnitPriceRouting();
								priceRouting.setSsid(ssid);
								priceRouting.setUnit(price);
								priceRouting.setSn(sn);	
								CountryInfoDictCacheManager<String, Object> countryInfoDictCacheManager = CountryInfoDictCacheManager.getInstance();
								String code = (String)countryInfoDictCacheManager.get("cc_"+sn);
								priceRouting.setCountryCode(code);
								list.add(priceRouting);
							}
							
							
						}
					}
				}
            }
            
            return list;
        } catch (Exception e) {
            logger.error("queryPriceList throw exception", e);
        }
        return null;
    }
    
    public static final List<JXOperatorInfo> queryJXOpList(String host) {
        JSONObject json = null;
        try {           
        	// http://39.106.43.83:8089/api/v1/countries/?name=0
            String url = host+"query/operator/queryoperatorattribution?mccmnc=0";
            logger.info("queryJXOpList request:"+url);
            String response = HttpUtil.get(url);
            //TODO
            //String response = null;
             logger.info("queryJXOpList response:"+response);
             List<JXOperatorInfo> list = new ArrayList<JXOperatorInfo>();
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                if (json.get("data")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
                	List<Map<String, Object>> datas = (List<Map<String, Object>>)json.get("data");                	
					for (Map<String, Object> map : datas) {
						int opId = (int) map.get("op_id");
						int countryId = (int) map.get("country_id");
						int countryPrefix = (int) map.get("country_prefix");
						String country = (String) map.get("country");
						String cc = (String) map.get("country_isocode");
						String mccmnc = (String) map.get("mccmnc");
						String operator_name = (String) map.get("operator_name");
						String short_name = (String) map.get("short_name");
						JXOperatorInfo info = new JXOperatorInfo();
						info.setCname(country);
						info.setCountryCode(""+countryPrefix);
						info.setMccmnc(mccmnc);
						info.setSn(cc);
						info.setId(opId);
						info.setOperatorName(operator_name);
						info.setOperatorShortName(short_name);
						list.add(info);
					}
				}
            }
            
            return list;
        } catch (Exception e) {
            logger.error("queryJXOpList throw exception", e);
        }
        return null;
    }
    
    
    public static final MonitorReport querySubmitSummaryForMonitor(MonitorRequest request, String host) {
        JSONObject json = null;
        try {           
        	MonitorReport report = new MonitorReport();
        	///api/v1/traffic/sendvolumn? ossid=<number>&rssid=<number> type=m&starttime=<long>&endtime=<long>
            String url = host+"/traffic/sendvolumn?ossid="+request.getOssid()
            		+"&rssid="+request.getRssid()+"&type="+request.getType()+"&country="+request.getCountry()
            		+"&starttime="+request.getStartTime()/1000+"&endtime="+request.getEndTime()/1000;
            logger.info("querySubmitSummaryForMonitor request:"+url);
            String response = HttpUtil.getForMonitor(url);
             logger.info("querySubmitSummaryForMonitor response:"+response);
             List<Report> inList = new ArrayList<Report>();
             List<Report> outList = new ArrayList<Report>();
             report.setInSubmit(inList);
             report.setOutSubmit(outList);             
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                if (json.get("data")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
					List<Map<String, Object>> datas = (List<Map<String, Object>>)json.get("data");
					for (Map<String, Object> timingData : datas) {
						String timing = String.valueOf(timingData.get("time"));
						Map<String, Object> inSubmit = (Map<String, Object>)timingData.get("inSubmit");
						Map<String, Object> outSubmit = (Map<String, Object>)timingData.get("outSubmit");
						Report inReport  = new Report();
						inReport.setFailNum((int)inSubmit.get("failedMsgNumber"));
						inReport.setStartTime(timing);
						inReport.setSuccessNum((int)inSubmit.get("successfulMsgNumber"));
						inReport.setSuccessRatio(String.valueOf(inSubmit.get("SuccessRatio")));
						inReport.setTotalNum((int)inSubmit.get("totalMsgNumber"));
						inList.add(inReport);
						Report outReport  = new Report();
						outReport.setFailNum((int)outSubmit.get("failedMsgNumber"));
						outReport.setStartTime(timing);
						outReport.setSuccessNum((int)outSubmit.get("successfulMsgNumber"));
						outReport.setSuccessRatio(String.valueOf(outSubmit.get("SuccessRatio")));
						outReport.setTotalNum((int)outSubmit.get("totalMsgNumber"));
						outList.add(outReport);
					}
				}
            }
           return ConvertResponseToOutPut(request, report);
        } catch (Exception e) {
            logger.error("querySubmitSummaryForMonitor throw exception", e);
        }
        return null;
    }
    
    public static final MonitorReport queryCurrentSubmitSummaryForMonitor(MonitorRequest request, String host) {
        JSONObject json = null;
        try {           
        	MonitorReport report = new MonitorReport();
        	//http://8.210.229.3:5000/api/v1/traffic/outsubmitvolumn?ossid=0&type=1m&rssid=0&country=0&starttime=1603601078&endtime=1603773878
            String url = host+"/traffic/outsubmitvolumn?ossid="+request.getOssid()
            		+"&rssid="+request.getRssid()+"&type="+request.getType()+"&country="+request.getCountry()
            		+"&starttime="+request.getStartTime()/1000+"&endtime="+request.getEndTime()/1000;
            logger.info("queryCurrentSubmitSummaryForMonitor request:"+url);
            String response = HttpUtil.getForMonitor(url);
            //String response = "{\"code\":0,\"data\":[{\"time\":202011060919,\"totalMsgNumber\":1},{\"time\":202011060920,\"totalMsgNumber\":13},{\"time\":202011060922,\"totalMsgNumber\":1},{\"time\":202010260918,\"totalMsgNumber\":18},{\"time\":202010260421,\"totalMsgNumber\":29},{\"time\":202010260423,\"totalMsgNumber\":1}],\"message\":\"SUCCESS\",}";                      
             logger.info("queryCurrentSubmitSummaryForMonitor response:"+response);
             List<Report> outList = new ArrayList<Report>();
             report.setOutSubmit(outList);             
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                if (json.get("data")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
					List<Map<String, Object>> datas = (List<Map<String, Object>>)json.get("data");
					for (Map<String, Object> timingData : datas) {
						String timing = String.valueOf(timingData.get("time"));
						Report outReport  = new Report();
						outReport.setStartTime(timing);
						outReport.setTotalNum((int)timingData.get("totalMsgNumber"));
						outList.add(outReport);						
					}
				}
            }
           return ConvertResponseToOutPut(request, report);
        } catch (Exception e) {
            logger.error("queryCurrentSubmitSummaryForMonitor throw exception", e);
        }
        return null;
    }
    
    public static final MonitorReport querySystemCdrSummaryForMonitor(MonitorRequest request, String host) {
        JSONObject json = null;
        try {           
        	MonitorReport report = new MonitorReport();
        	//http://8.210.229.3:5000/api/v1/traffic/daqueuefilevolumn?starttime=1603601078&endtime=1603773878
            String url = host+"/traffic/daqueuefilevolumn?starttime="+request.getStartTime()/1000+"&endtime="+request.getEndTime()/1000;
            logger.info("querySystemCdrSummaryForMonitor request:"+url);
            String response = HttpUtil.getForMonitor(url);
            //String response = "{\"code\":0,\"data\":[{\"cdrFileNumber\":10,\"cdrZipFileNumber\":1,\"time\":202011060920},{\"cdrFileNumber\":2,\"cdrZipFileNumber\":3,\"time\":202011060921}],\"message\":\"SUCCESS\"}";
             logger.info("querySystemCdrSummaryForMonitor response:"+response);
             List<Report> inlist = new ArrayList<Report>();
             report.setInSubmit(inlist);  
             List<Report> outList = new ArrayList<Report>();
             report.setOutSubmit(outList);             
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                if (json.get("data")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
					List<Map<String, Object>> datas = (List<Map<String, Object>>)json.get("data");
					for (Map<String, Object> timingData : datas) {
						String timing = String.valueOf(timingData.get("time"));
						Report outReport  = new Report();
						outReport.setStartTime(timing);
						//   “cdrFileNumber":10, // 表示解压后未出来的CDR文件数
						//   “cdrZipFileNumber":10, //表示为解压CDR压缩包
						outReport.setTotalNum((int)timingData.get("cdrZipFileNumber"));
						outList.add(outReport);	
						Report inReport = new Report();
						inReport.setStartTime(timing);
						inReport.setTotalNum((int)timingData.get("cdrFileNumber"));
						inlist.add(inReport);
					}
				}
            }
           return ConvertResponseToOutPut(request, report);
        } catch (Exception e) {
            logger.error("queryCurrentSubmitSummaryForMonitor throw exception", e);
        }
        return null;
    }
    
    
    public static final MonitorReport querySystemLoggingCdrSummaryForMonitor(MonitorRequest request, String host) {
        JSONObject json = null;
        try {           
        	MonitorReport report = new MonitorReport();
        	//http://8.210.229.3:5000/api/v1/traffic/loggingqueuefilevolumn?starttime=1603601078&endtime=1603773878
            String url = host+"/traffic/loggingqueuefilevolumn?starttime="+request.getStartTime()/1000+"&endtime="+request.getEndTime()/1000;
            logger.info("querySystemCdrSummaryForMonitor request:"+url);
            String response = HttpUtil.getForMonitor(url);
            //String response = "{\"code\":0,\"data\":[{\"cdrFileNumber\":10,\"cdrZipFileNumber\":1,\"time\":202011060920},{\"cdrFileNumber\":2,\"cdrZipFileNumber\":3,\"time\":202011060921}],\"message\":\"SUCCESS\"}";
             logger.info("querySystemCdrSummaryForMonitor response:"+response);
             List<Report> inlist = new ArrayList<Report>();
             report.setInSubmit(inlist);  
             List<Report> outList = new ArrayList<Report>();
             report.setOutSubmit(outList);             
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                if (json.get("data")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
					List<Map<String, Object>> datas = (List<Map<String, Object>>)json.get("data");
					for (Map<String, Object> timingData : datas) {
						String timing = String.valueOf(timingData.get("time"));
						Report outReport  = new Report();
						outReport.setStartTime(timing);
						//   “cdrFileNumber":10, // 表示解压后未出来的CDR文件数
						//   “cdrZipFileNumber":10, //表示为解压CDR压缩包
						outReport.setTotalNum((int)timingData.get("cdrZipFileNumber"));
						outList.add(outReport);	
						Report inReport = new Report();
						inReport.setStartTime(timing);
						inReport.setTotalNum((int)timingData.get("cdrFileNumber"));
						inlist.add(inReport);
					}
				}
            }
           return ConvertResponseToOutPut(request, report);
        } catch (Exception e) {
            logger.error("querySystemLoggingCdrSummaryForMonitor throw exception", e);
        }
        return null;
    }
    
    public static final MonitorReport queryCurrentInDRSummaryForMonitor(MonitorRequest request, String host) {
        JSONObject json = null;
        try {           
        	MonitorReport report = new MonitorReport();
        	//http://8.210.229.3:5000/api/v1/traffic/indrvolumn?ossid=0&type=1m&rssid=0&country=0&starttime=1603601078&endtime=1603773878
            String url = host+"/traffic/indrvolumn?ossid="+request.getOssid()
            		+"&rssid="+request.getRssid()+"&type="+request.getType()+"&country="+request.getCountry()
            		+"&starttime="+request.getStartTime()/1000+"&endtime="+request.getEndTime()/1000;
            logger.info("queryCurrentInDRSummaryForMonitor request:"+url);
            String response = HttpUtil.getForMonitor(url);
            //String response = "{\"code\":0,\"data\":[{\"time\":202011060419,\"totalMsgNumber\":1},{\"time\":202011060420,\"totalMsgNumber\":13},{\"time\":202011060422,\"totalMsgNumber\":1},{\"time\":202010260418,\"totalMsgNumber\":18},{\"time\":202010260421,\"totalMsgNumber\":29},{\"time\":202010260423,\"totalMsgNumber\":1}],\"message\":\"SUCCESS\",}";            
             logger.info("queryCurrentInDRSummaryForMonitor response:"+response);
             List<Report> outList = new ArrayList<Report>();
             report.setInDR(outList);             
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                if (json.get("data")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
					List<Map<String, Object>> datas = (List<Map<String, Object>>)json.get("data");
					for (Map<String, Object> timingData : datas) {
						String timing = String.valueOf(timingData.get("time"));
						Report outReport  = new Report();
						outReport.setStartTime(timing);
						outReport.setTotalNum((int)timingData.get("totalMsgNumber"));
						outList.add(outReport);						
					}
				}
            }
           return ConvertResponseToOutPut(request, report);
        } catch (Exception e) {
            logger.error("queryCurrentInDRSummaryForMonitor throw exception", e);
        }
        return null;
    }
    
    public static final MonitorLatencyDistributeResponse queryLatencyDistributeForMonitor(MonitorRequest request, String host) {
        JSONObject json = null;
        try {                   	
        	
        	///api/v1/traffic/sendvolumn? ossid=<number>&rssid=<number> type=m&starttime=<long>&endtime=<long>
            String url = host+"/traffic/drlatencypercentage?ossid="+request.getOssid()
            		+"&rssid="+request.getRssid()+"&type="+request.getType()+"&country="+request.getCountry()
            		+"&starttime="+request.getStartTime()/1000+"&endtime="+request.getEndTime()/1000;
            logger.info("queryLatencyDistributeForMonitor request:"+url);
            String response = HttpUtil.getForMonitor(url);
            /*String response = "{\"code\":0,\"data\":[{\"less1MNum\":1,\"5MNum\":2,\"NodrNum\":3,\"morethan15MNum\":4,\"time\":\"2020061200\",\"15MNum\":5},"
            		+ "{\"less1MNum\":0,\"5MNum\":10,\"NodrNum\":20,\"morethan15MNum\":40,\"time\":\"2020061201\",\"15MNum\":0},"
            		+ "{\"less1MNum\":0,\"5MNum\":0,\"NodrNum\":20,\"morethan15MNum\":0,\"time\":\"2020061202\",\"15MNum\":110},"
            		+ "{\"less1MNum\":0,\"5MNum\":0,\"NodrNum\":0,\"morethan15MNum\":30,\"date\":\"2020061205\",\"15MNum\":120}],"
            		+ "\"message\":\"SUCCESS\",\"transId\":\"db755aa8-5d4a-4ad8-9a89-385a25b16fc6\"}";*/
             logger.info("queryLatencyDistributeForMonitor response:"+response);    
             MonitorLatencyDistributeResponse report = new MonitorLatencyDistributeResponse();
             List<String> timeList =new ArrayList<String>();
             List<Integer> less15Sec = new ArrayList<Integer>();
             List<Integer> b15a30Sec = new ArrayList<Integer>();
             List<Integer> b30a45Sec = new ArrayList<Integer>();
             List<Integer> less1MNum = new ArrayList<Integer>();
         	List<Integer> b1a5MNum = new ArrayList<Integer>();
         	List<Integer> b5a15MNum = new ArrayList<Integer>();
         	List<Integer> morethan15MNum = new ArrayList<Integer>();
         	List<Integer> nodrNum = new ArrayList<Integer>();
             report.setTimeList(timeList);
             report.setB1a5MNum(b1a5MNum);
             report.setB5a15MNum(b5a15MNum);
             report.setLess1MNum(less1MNum);
             report.setMorethan15MNum(morethan15MNum);
             report.setNodrNum(nodrNum);
             report.setLess15Sec(less15Sec);
             report.setB15a30Sec(b15a30Sec);
             report.setB30a45Sec(b30a45Sec);
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                if (json.get("data")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
					List<Map<String, Object>> datas = (List<Map<String, Object>>)json.get("data");
					for (Map<String, Object> timingData : datas) {
						String timing = String.valueOf(timingData.get("Hourly"));
						timeList.add(timing);
						less15Sec.add((int)timingData.get("fifteens"));
						b15a30Sec.add((int)timingData.get("thirtys"));
						b30a45Sec.add((int)timingData.get("fortyfives"));
						less1MNum.add((int)timingData.get("onem"));
						b1a5MNum.add((int)timingData.get("fivem"));
						b5a15MNum.add((int)timingData.get("fifteenm"));
						morethan15MNum.add((int)timingData.get("overfifteenm"));
						nodrNum.add((int)timingData.get("nodrm"));						
					}
				}
            }
           return ConvertDistributeResponseToOutPut(request, report);
        } catch (Exception e) {
            logger.error("queryLatencyDistributeForMonitor throw exception", e);
        }
        return null;
    }
    
    public static final MonitorSecondLatencyDistributeResponse querySecondLatencyDistributeForMonitor(MonitorRequest request, String host) {
        JSONObject json = null;
        try {                   	
        	
        	///api/v1/traffic/sendvolumn? ossid=<number>&rssid=<number> type=m&starttime=<long>&endtime=<long>
            String url = host+"/traffic/seconddrlatencypercentage?ossid="+request.getOssid()
            		+"&rssid="+request.getRssid()+"&type="+request.getType()+"&country="+request.getCountry()
            		+"&starttime="+request.getStartTime()/1000+"&endtime="+request.getEndTime()/1000;
            logger.info("querySecondLatencyDistributeForMonitor request:"+url);
            String response = HttpUtil.getForMonitor(url);
            /*String response = "{\"code\":0,\"data\":[{\"less1MNum\":1,\"5MNum\":2,\"NodrNum\":3,\"morethan15MNum\":4,\"time\":\"2020061200\",\"15MNum\":5},"
            		+ "{\"less1MNum\":0,\"5MNum\":10,\"NodrNum\":20,\"morethan15MNum\":40,\"time\":\"2020061201\",\"15MNum\":0},"
            		+ "{\"less1MNum\":0,\"5MNum\":0,\"NodrNum\":20,\"morethan15MNum\":0,\"time\":\"2020061202\",\"15MNum\":110},"
            		+ "{\"less1MNum\":0,\"5MNum\":0,\"NodrNum\":0,\"morethan15MNum\":30,\"date\":\"2020061205\",\"15MNum\":120}],"
            		+ "\"message\":\"SUCCESS\",\"transId\":\"db755aa8-5d4a-4ad8-9a89-385a25b16fc6\"}";*/
             logger.info("querySecondLatencyDistributeForMonitor response:"+response);    
             MonitorSecondLatencyDistributeResponse report = new MonitorSecondLatencyDistributeResponse();
             List<String> timeList =new ArrayList<String>();
             List<Integer> lessFives = new ArrayList<Integer>();
         	List<Integer> tens = new ArrayList<Integer>();
         	List<Integer> thirtys = new ArrayList<Integer>();
         	List<Integer> sixtys = new ArrayList<Integer>();
         	List<Integer> oversixtys = new ArrayList<Integer>();
         	List<Integer> nodrNum = new ArrayList<Integer>();
             report.setTimeList(timeList);
             report.setLessFives(lessFives);
             report.setNodrNum(nodrNum);
             report.setOversixtys(oversixtys);
             report.setSixtys(sixtys);
             report.setTens(tens);
             report.setThirtys(thirtys);
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                if (json.get("data")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
					List<Map<String, Object>> datas = (List<Map<String, Object>>)json.get("data");
					for (Map<String, Object> timingData : datas) {
						String timing = String.valueOf(timingData.get("Hourly"));
						timeList.add(timing);
						lessFives.add((int)timingData.get("fives"));
						tens.add((int)timingData.get("tens"));
						thirtys.add((int)timingData.get("thirtys"));
						sixtys.add((int)timingData.get("sixtys"));
						oversixtys.add((int)timingData.get("oversixtys"));
						nodrNum.add((int)timingData.get("nodrm"));						
					}
				}
            }
           return ConvertSecondDistributeResponseToOutPut(request, report);
        } catch (Exception e) {
            logger.error("querySecondLatencyDistributeForMonitor throw exception", e);
        }
        return null;
    }
    
    public static final MonitorDuplicateNumResponse queryDuplicateNumForMonitor(MonitorRequest request, String host) {
        JSONObject json = null;
        try {           
        	MonitorDuplicateNumResponse report = new MonitorDuplicateNumResponse();
        	//request.setStartTime(1593532891000L);
        	///api/v1/traffic/sendvolumn? ossid=<number>&rssid=<number> type=m&starttime=<long>&endtime=<long>
            String url = host+"/query/duplicatenumpercentage?ssid="+request.getOssid()
            		+"&rssid="+request.getRssid()+"&type="+request.getType()+"&country="+request.getCountry()
            		+"&starttime="+request.getStartTime()/1000+"&endtime="+request.getEndTime()/1000;
            logger.info("queryDuplicateNumForMonitor request:"+url);
            String response = HttpUtil.getForMonitor(url);
           /* String response = "{\"code\":0,\"data\":[{\"ssid\":1,\"duplicateNumber\":2,\"totalNumber\":3,\"duplicateNumberPercentage\":\"66\",\"time\":\"2020061200\"},"
            		+ "{\"ssid\":0,\"duplicateNumber\":10,\"totalNumber\":20,\"duplicateNumberPercentage\":\"50\",\"time\":\"2020061201\"},"
            		+ "{\"ssid\":0,\"duplicateNumber\":40,\"totalNumber\":80,\"duplicateNumberPercentage\":\"50\",\"time\":\"2020061202\"},"
            		+ "{\"ssid\":0,\"duplicateNumber\":60,\"totalNumber\":120,\"duplicateNumberPercentage\":\"50\",\"time\":\"2020061203\"}],"
            		+ "\"message\":\"SUCCESS\",\"transId\":\"db755aa8-5d4a-4ad8-9a89-385a25b16fc6\"}";*/
             logger.info("queryDuplicateNumForMonitor response:"+response);             
            List<String> timeList = new ArrayList<String>();
            List<String> duplicatePercentList = new ArrayList<String>();
            List<Integer> totalList = new ArrayList<Integer>();
            List<Integer> duplicateList = new ArrayList<Integer>();
            report.setDuplicateNumber(duplicateList);
            report.setDuplicateNumberPercentage(duplicatePercentList);
            report.setTimeList(timeList);
            report.setTotalNumber(totalList);
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                if (json.get("data")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
					List<Map<String, Object>> datas = (List<Map<String, Object>>)json.get("data");
					for (Map<String, Object> timingData : datas) {
						String timing = String.valueOf(timingData.get("Hourly"));
						timeList.add(timing);
						String percent = String.valueOf(timingData.get("duplicateNumberPercentage"));
						if (StringUtils.isNoneBlank(percent)) {
							percent = percent.substring(0, percent.length()-1);
						}
						duplicatePercentList.add(percent);
						totalList.add((int)timingData.get("totalnum"));
						duplicateList.add((int)timingData.get("dupnum"));						
					}
				}
            }
           return ConvertDuplicateNumResponseToOutPut(request, report);
        } catch (Exception e) {
            logger.error("queryDuplicateNumForMonitor throw exception", e);
        }
        return null;
    }
    
    public static final List<PeerVolumeResponse> queryPeervolumnsumForMonitor(MonitorRequest request, String host) {
        JSONObject json = null;
        List<PeerVolumeResponse> responses = new ArrayList<PeerVolumeResponse>();
        try {           
        	MonitorDuplicateNumResponse report = new MonitorDuplicateNumResponse();
        	//http://47.243.8.143:5000/api/v1/traffic/peervolumnsum?ossid=0&rssid=230&country=ID&starttime=1518814660&endtime=1618836260
        	///api/v1/traffic/sendvolumn? ossid=<number>&rssid=<number> type=m&starttime=<long>&endtime=<long>
            String url = host+"/traffic/peervolumnsum?ossid="+request.getOssid()
            		+"&rssid="+request.getRssid()+"&country="+request.getCountry()
            		+"&starttime="+request.getStartTime()/1000+"&endtime="+request.getEndTime()/1000;
            logger.info("queryPeervolumnsumForMonitor request:"+url);
            String response = HttpUtil.getForMonitor(url);
           /* String response = ""data": [
        {
            "country": "ID",
            "duration": "2018/02/17 04:57:40 - 2021/04/19 20:44:20",
            "inSubmitMsgNum": 1,
            "ossid": 19,
            "rssid": 230
        },
        {
            "country": "ID",
            "duration": "2018/02/17 04:57:40 - 2021/04/19 20:44:20",
            "inSubmitMsgNum": 2,
            "ossid": 114,
            "rssid": 230
        },
        {
            "country": "ID",
            "duration": "2018/02/17 04:57:40 - 2021/04/19 20:44:20",
            "inSubmitMsgNum": 16028,
            "ossid": 166,
            "rssid": 230
        }
    ],
    "message": "SUCCESS",
    "transId": "42856019-c658-4a41-9aca-9e9887e82087"
}";*/
             logger.info("queryPeervolumnsumForMonitor response:"+response); 
             
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                if (json.get("data")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
					List<Map<String, Object>> list = (List<Map<String, Object>>)json.get("data");
					
					if (list!=null && !list.isEmpty()) {
						for (Map<String, Object> map : list) {				
							PeerVolumeResponse pv = new PeerVolumeResponse();
							String sn = String.valueOf(map.get("country"));
							pv.setSn(sn);
							int ossid = Integer.parseInt(String.valueOf(map.get("ossid")));
							int rssid = Integer.parseInt(String.valueOf(map.get("rssid")));
							int inSubmitMsgNum = Integer.parseInt(String.valueOf(map.get("inSubmitMsgNum")));
							String countryName = (String)CountryInfoDictCacheManager.getInstance().get(sn);
							if (countryName == null) {
								countryName = sn;
							}
							pv.setCountryName(countryName);
							String customer = (String)CustomerSSIDDictCacheManager.getInstance().get(""+ossid);
							String vendor = (String)CustomerSSIDDictCacheManager.getInstance().get(""+rssid);
							if(StringUtils.isBlank(vendor)){
								logger.info("msg vendor is null for ssid: {}", rssid);
								vendor="";
							}
							if(StringUtils.isBlank(customer)){
								logger.info("msg customer is null for ssid: {}", ossid);
								customer="";
							}
							pv.setCustomer(customer);
							pv.setVendor(vendor);
							pv.setInsubmitNum(inSubmitMsgNum);
							pv.setOssid(ossid);
							pv.setRssid(rssid);
							responses.add(pv);
						}
					}
				}
            }
            Collections.sort(responses);            
           return responses;
        } catch (Exception e) {
            logger.error("queryPeervolumnsumForMonitor throw exception", e);
        }
        return responses;
    }
    
    public static final EnumberDTO enumquery(String number, String host) {
        JSONObject json = null;
        EnumberDTO enumber = new EnumberDTO();
        try{
        	String url = host+"/query/enumquery?number="+number;
        	logger.info("enumquery request:"+url);
            String response = HttpUtil.get(url);
             logger.info("enumquery response:"+response);
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                if (json.get("data")!=null &&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
                	Map<String, Object> datas = (Map<String, Object>)json.get("data");
                   enumber.setCity(String.valueOf(datas.get("city")));
                   String countryName = (String)CountryInfoDictCacheManager.getInstance().get(String.valueOf(datas.get("country")));
					if (countryName == null) {
						countryName = String.valueOf(datas.get("country"));
					}
                   enumber.setCountry(countryName);
                   enumber.setOperator(String.valueOf(datas.get("operator")));
				}
            }
           return enumber;     
        }catch(Exception e){
        	logger.error("enumquery throw exception", e);
        }
        return enumber;
    }
    
    
    
    public static final MonitorReport queryDRSummaryForMonitor(MonitorRequest request, String host) {
        JSONObject json = null;
        try {           
        	MonitorReport report = new MonitorReport();
        	///api/v1/traffic/deliveryvolumn? ossid=<number>&rssid=<number> type=m&starttime=<long>&endtime=<long>
            String url = host+"/traffic/deliveryvolumn?ossid="+request.getOssid()
            		+"&rssid="+request.getRssid()+"&type="+request.getType()+"&country="+request.getCountry()
            		+"&starttime="+request.getStartTime()/1000+"&endtime="+request.getEndTime()/1000;
            logger.info("queryDRSummaryForMonitor request:"+url);
            String response = HttpUtil.getForMonitor(url);
             logger.info("queryDRSummaryForMonitor response:"+response);
             List<Report> inList = new ArrayList<Report>();
             List<Report> outList = new ArrayList<Report>();
             report.setInDR(inList);
             report.setOutDR(outList);
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                if (json.get("data")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
					List<Map<String, Object>> datas = (List<Map<String, Object>>)json.get("data");
					for (Map<String, Object> timingData : datas) {
						String timing = String.valueOf(timingData.get("time"));
						Map<String, Object> inDR = (Map<String, Object>)timingData.get("inDR");
						Map<String, Object> outDR = (Map<String, Object>)timingData.get("outDR");
						Report inReport  = new Report();
						inReport.setFailNum((int)inDR.get("failedMsgNumber"));
						inReport.setStartTime(timing);
						inReport.setSuccessNum((int)inDR.get("successfulMsgNumber"));
						inReport.setSuccessRatio(String.valueOf(inDR.get("SuccessRatio")));
						inReport.setTotalNum((int)inDR.get("totalMsgNumber"));
						inList.add(inReport);
						Report outReport  = new Report();
						outReport.setFailNum((int)outDR.get("failedMsgNumber"));
						outReport.setStartTime(timing);
						outReport.setSuccessNum((int)outDR.get("successfulMsgNumber"));
						outReport.setSuccessRatio(String.valueOf(outDR.get("SuccessRatio")));
						outReport.setTotalNum((int)outDR.get("totalMsgNumber"));
						outList.add(outReport);
					}
				}
            }
           return ConvertResponseToOutPut(request, report);                        
        } catch (Exception e) {
            logger.error("queryDRSummaryForMonitor throw exception", e);
        }
        return null;
    }
    
    public static final List<StBillingBalance> queryStBillingBalance(long startTime, long endTime, String host) {
        JSONObject json = null;
        try {           
            String url = host+"/billing/stbalance?starttime="+startTime/1000+"&endtime="+endTime/1000;
            logger.info("queryStBillingBalance request:"+url);
            String response = HttpUtil.get(url);
           /* String response = "{\"code\":0,\"data\":[{\"date\":\"2021-03-01\",\"updateTime\":\"2021-03-01\",\"balance\":3,\"duplicateNumberPercentage\":\"66\",\"time\":\"2020061200\"},"
            		+ "{\"date\":\"2021-05-02\",\"updateTime\":\"2021-03-01\",\"balance\":3,\"duplicateNumberPercentage\":\"50\",\"time\":\"2020061201\"},"
            		+ "{\"date\":\"2021-06-14\",\"updateTime\":\"2021-03-01\",\"balance\":4,\"duplicateNumberPercentage\":\"50\",\"time\":\"2020061202\"},"
            		+ "{\"date\":\"2020-04-01\",\"updateTime\":\"2021-03-01\",\"balance\":7,\"duplicateNumberPercentage\":\"50\",\"time\":\"2020061203\"}],"
            		+ "\"message\":\"SUCCESS\",\"transId\":\"db755aa8-5d4a-4ad8-9a89-385a25b16fc6\"}";
             logger.info("queryStBillingBalance response:"+response);*/
            List<StBillingBalance> list = new ArrayList<StBillingBalance>();
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                if (json.get("data")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
					List<Map<String, Object>> datas = (List<Map<String, Object>>)json.get("data");
					for (Map<String, Object> timingData : datas) {
						String timing = String.valueOf(timingData.get("date"));
						String updateTime = String.valueOf(timingData.get("updateTime"));
						String balance = String.valueOf(timingData.get("balance"));
						StBillingBalance stBillingBalance = new StBillingBalance();
						stBillingBalance.setBalance(balance);
						stBillingBalance.setDate(timing);
						stBillingBalance.setUpdateTime(updateTime);
						list.add(stBillingBalance);
					}
				}
            }
            Collections.sort(list);
           return list;                        
        } catch (Exception e) {
            logger.error("queryStBillingBalance throw exception", e);
        }
        return null;
    }
       
    
    public static final Page<SMSLogging> querySMSLogging(SMSLoggingRequestVo request, String host) {
        JSONObject json = null;
        Page<SMSLogging> pages = new Page<SMSLogging>();
        List<SMSLogging> smsList = new ArrayList<SMSLogging>();
        pages.setRecords(smsList);
        try {           
        	MonitorReport report = new MonitorReport();
        	///api/v1/traffic/deliveryvolumn? ossid=<number>&rssid=<number> type=m&starttime=<long>&endtime=<long>
            String url = host+"/query/troubleshooting";          
            String body = JSONObject.toJSONString(request);
            logger.info("querySMSLogging request:"+url +", body:"+body);
            String response = HttpUtil.postJson(url, body);
             logger.info("querySMSLogging response:"+response);             
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                if (StringUtils.isNotBlank(json.getString("data"))&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
					List<Map<String, Object>> datas = (List<Map<String, Object>>)json.get("data");					
					for (Map<String, Object> smsData : datas) {
						SMSLogging logging = new SMSLogging();
						logging.setMsgID(String.valueOf(smsData.get("MsgID")));
						logging.setInMsgID(String.valueOf(smsData.get("InMsgID")));
						logging.setOutMsgID(String.valueOf(smsData.get("OutMsgID")));
						logging.setOutSender(String.valueOf(smsData.get("OutSender")));
						String customerName = (String)CustomerSSIDDictCacheManager.getInstance().get(String.valueOf(smsData.get("OSsID")));
						String dcName = (String)CustomerSSIDDictCacheManager.getInstance().get(String.valueOf(smsData.get("RSsID")));
						logging.setVendor(dcName);
						logging.setCustomer(customerName);
						logging.setOperator(String.valueOf(smsData.get("Operator")));
						logging.setSenderAddresses(String.valueOf(smsData.get("SenderAddresses")));
						logging.setRecipientAddresses(String.valueOf(smsData.get("RecipientAddresses")));
						String countryName = (String)CountryInfoDictCacheManager.getInstance().get(String.valueOf(smsData.get("RCountry")));
						if (countryName == null) {
							countryName = String.valueOf(smsData.get("RCountry"));
						}
						logging.setCountry(countryName);
						logging.setInContentType(String.valueOf(smsData.get("InContentType")));
						logging.setOutContentType(String.valueOf(smsData.get("OutContentType")));
						logging.setInContent(String.valueOf(smsData.get("InTextContent")));
						logging.setOutContent(String.valueOf(smsData.get("OutTextContent")));
						logging.setInMsgSize(String.valueOf(smsData.get("inmsgsize")));
						logging.setOutMsgSize(String.valueOf(smsData.get("outmsgsize")));	
						logging.setRetryTimes(String.valueOf(smsData.get("RetryTimes")));
						String status = String.valueOf(smsData.get("Status"));
						logging.setStatusCode(status);
						String desc = "";
						if (StringUtils.isNotBlank(status) && !"null".equalsIgnoreCase(status)) {
							switch (status) {
							case "1":
								desc= "insubmit success";
								break;
							case "2":
								desc= "insubmit error";
								break;
							case "3":
								desc= "outsubmit success";
								break;
							case "4":
								desc= "outsubmit error";
								break;
							case "5":
								desc= "outdr success";
								break;
							case "6":
								desc= "outdr error";
								break;
							case "7":
								desc= "indr success";
								break;
							case "8":
								desc= "indr error";
								break;
							default:
								break;
							}
						}
						logging.setStatusText(desc);
						String timeFormat = "yyyyMMdd HH:mm:ss";
						String insubmitDate = "";
						if (StringUtils.isNotBlank(String.valueOf(smsData.get("insubmit_time")))
								&& !"null".equalsIgnoreCase(String.valueOf(smsData.get("insubmit_time")))
								&& !"-1".equalsIgnoreCase(String.valueOf(smsData.get("insubmit_time")))) {
							long insubmitTime = Long.parseLong(String.valueOf(smsData.get("insubmit_time")));
							insubmitDate = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(insubmitTime, timeFormat, "GMT+8");							
						}
						logging.setInsubmitTime(insubmitDate);
						String outsubmitDate = "";
						if (StringUtils.isNotBlank(String.valueOf(smsData.get("outsubmit_time")))
								&& !"null".equalsIgnoreCase(String.valueOf(smsData.get("outsubmit_time")))
								&& !"-1".equalsIgnoreCase(String.valueOf(smsData.get("outsubmit_time")))) {
							long outsubmitTime = Long.parseLong(String.valueOf(smsData.get("outsubmit_time")));
							outsubmitDate = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(outsubmitTime, timeFormat, "GMT+8");							
						}
						logging.setOutsubmitTime(outsubmitDate);
						String indrDate = "";
						if (StringUtils.isNotBlank(String.valueOf(smsData.get("in_delivery_time")))
								&& !"null".equalsIgnoreCase(String.valueOf(smsData.get("in_delivery_time")))
								&& !"-1".equalsIgnoreCase(String.valueOf(smsData.get("in_delivery_time")))) {
							long indrTime = Long.parseLong(String.valueOf(smsData.get("in_delivery_time")));
							indrDate = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(indrTime, timeFormat, "GMT+8");							
						}
						logging.setInDeliveryTime(indrDate);
						
						String outdrDate = "";
						if (StringUtils.isNotBlank(String.valueOf(smsData.get("out_deliver_time")))
								&& !"null".equalsIgnoreCase(String.valueOf(smsData.get("out_deliver_time")))
								&& !"-1".equalsIgnoreCase(String.valueOf(smsData.get("out_deliver_time")))) {
							long outdrTime = Long.parseLong(String.valueOf(smsData.get("out_deliver_time")));
							outdrDate = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(outdrTime, timeFormat, "GMT+8");							
						}
						logging.setOutDeliverTime(outdrDate);
						logging.setInDRStatusCode(getStatus(Integer.parseInt(String.valueOf(smsData.get("InDRStatusCode")))));
						logging.setInSubmitStatusCode(getStatus(Integer.parseInt(String.valueOf(smsData.get("InSubmitStatusCode")))));
						logging.setOutDRStatusCode(getStatus(Integer.parseInt(String.valueOf(smsData.get("OutDRStatusCode")))));
						logging.setOutSubmitStatusCode(getStatus(Integer.parseInt(String.valueOf(smsData.get("OutSubmitStatusCode")))));
						String drLatency = String.valueOf(smsData.get("DR_latency"));
						if (StringUtils.isNotBlank(drLatency)) {
							logging.setDrLatency(Long.parseLong(drLatency));
						}
						
						String subLatency = String.valueOf(smsData.get("submit_latency"));
						if (StringUtils.isNotBlank(subLatency)) {
							logging.setSubmitLatency(Long.parseLong(subLatency));																											
						}				
						List<SMSLoggingField> fields = new ArrayList<SMSLoggingField>();
						SMSLoggingField inSubmitStatusCode = new SMSLoggingField();
						inSubmitStatusCode.setField("InSubmitStatus");
						inSubmitStatusCode.setValue(""+logging.getInSubmitStatusCode());
						fields.add(inSubmitStatusCode);
												
						SMSLoggingField outSubmitStatusCode = new SMSLoggingField();
						outSubmitStatusCode.setField("OutSubmitStatus");
						outSubmitStatusCode.setValue(""+logging.getOutSubmitStatusCode());
						fields.add(outSubmitStatusCode);
						

						SMSLoggingField outdrStatusCode = new SMSLoggingField();
						outdrStatusCode.setField("OutDRStatus");
						outdrStatusCode.setValue(""+logging.getOutDRStatusCode());
						fields.add(outdrStatusCode);
						
						SMSLoggingField indrStatusCode = new SMSLoggingField();
						indrStatusCode.setField("InDRStatus");
						indrStatusCode.setValue(""+logging.getInDRStatusCode());
						fields.add(indrStatusCode);
						
						SMSLoggingField field = new SMSLoggingField();
						field.setField("inmsgid");
						field.setValue(logging.getInMsgID());
						fields.add(field);
						SMSLoggingField outmsgid = new SMSLoggingField();
						outmsgid.setField("outmsgid");
						outmsgid.setValue(logging.getOutMsgID());
						fields.add(outmsgid);
						SMSLoggingField vendor = new SMSLoggingField();
						vendor.setField("vendor");
						vendor.setValue(logging.getVendor());
						fields.add(vendor);
						SMSLoggingField country = new SMSLoggingField();
						country.setField("country");
						country.setValue(logging.getCountry());
						fields.add(country);
						
						SMSLoggingField operator = new SMSLoggingField();
						operator.setField("operator");
						operator.setValue(logging.getOperator());
						fields.add(operator);
						
						SMSLoggingField outContent = new SMSLoggingField();
						outContent.setField("outContent");
						outContent.setValue(logging.getOutContent());
						fields.add(outContent);
						
						SMSLoggingField inCharset = new SMSLoggingField();
						inCharset.setField("inCharset");
						inCharset.setValue(logging.getInContentType());
						fields.add(inCharset);
						
						SMSLoggingField outCharset = new SMSLoggingField();
						outCharset.setField("outCharset");
						outCharset.setValue(logging.getOutContentType());
						fields.add(outCharset);												
						SMSLoggingField inmsgsize = new SMSLoggingField();
						inmsgsize.setField("inmsgsize");
						inmsgsize.setValue(logging.getInMsgSize());
						fields.add(inmsgsize);
						
						SMSLoggingField outmsgsize = new SMSLoggingField();
						outmsgsize.setField("outmsgsize");
						outmsgsize.setValue(logging.getOutMsgSize());
						fields.add(outmsgsize);												
						
						SMSLoggingField insubmit_time = new SMSLoggingField();
						insubmit_time.setField("insubmit_time");
						insubmit_time.setValue(logging.getInsubmitTime());
						fields.add(insubmit_time);
						
						SMSLoggingField outsubmit_time = new SMSLoggingField();
						outsubmit_time.setField("outsubmit_time");
						outsubmit_time.setValue(logging.getOutsubmitTime());
						fields.add(outsubmit_time);
						
						SMSLoggingField indr_time = new SMSLoggingField();
						indr_time.setField("indr_time");
						indr_time.setValue(logging.getInDeliveryTime());
						fields.add(indr_time);
						
						SMSLoggingField outdr_time = new SMSLoggingField();
						outdr_time.setField("outdr_time");
						outdr_time.setValue(logging.getOutDeliverTime());
						fields.add(outdr_time);
						
						SMSLoggingField submitLC = new SMSLoggingField();
						submitLC.setField("submit_latency(ms)");
						submitLC.setValue(""+logging.getSubmitLatency());
						fields.add(submitLC);
						
						SMSLoggingField drLC = new SMSLoggingField();
						drLC.setField("outdr_latency(ms)");
						drLC.setValue(""+logging.getDrLatency());
						fields.add(drLC);
																							
						SMSLoggingField retryTimes = new SMSLoggingField();
						retryTimes.setField("RetryTimes");
						retryTimes.setValue(logging.getRetryTimes());
						fields.add(retryTimes);
												
						
						logging.setSmsLoggingFields(fields);												
						smsList.add(logging);
					}
					
					pages.setTotal((int)json.get("totalSize"));
					pages.setCurrent(request.getPageIndex());
					pages.setSize(smsList.size());
				}
            }
           return pages;                        
        } catch (Exception e) {
            logger.error("querySMSLogging throw exception", e);
        }
        return pages;
    }
    
    public static final Page<SMSLogging> querySMSCustomerLogging(SMSLoggingRequestVo request, String host) {
        JSONObject json = null;
        Page<SMSLogging> pages = new Page<SMSLogging>();
        List<SMSLogging> smsList = new ArrayList<SMSLogging>();
        pages.setRecords(smsList);
        try {           
        	MonitorReport report = new MonitorReport();
        	///api/v1/traffic/deliveryvolumn? ossid=<number>&rssid=<number> type=m&starttime=<long>&endtime=<long>
            String url = host+"/query/customerdetails";          
            String body = JSONObject.toJSONString(request);
            logger.info("querySMSCustomerLogging request:"+url +", body:"+body);
            String response = HttpUtil.postJson(url, body);
             logger.info("querySMSCustomerLogging response:"+response);             
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                if (StringUtils.isNotBlank(json.getString("data"))&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
					List<Map<String, Object>> datas = (List<Map<String, Object>>)json.get("data");					
					for (Map<String, Object> smsData : datas) {
						SMSLogging logging = new SMSLogging();
						logging.setInMsgID(String.valueOf(smsData.get("InMsgID")));					
						logging.setOperator(String.valueOf(smsData.get("Operator")));
						logging.setSenderAddresses(String.valueOf(smsData.get("SenderAddresses")));
						logging.setRecipientAddresses(String.valueOf(smsData.get("RecipientAddresses")));
						String countryName = (String)CountryInfoDictCacheManager.getInstance().get(String.valueOf(smsData.get("RCountry")));
						if (countryName == null) {
							countryName = String.valueOf(smsData.get("RCountry"));
						}
						logging.setCountry(countryName);
						logging.setInContentType(String.valueOf(smsData.get("InContentType")));						
						logging.setInContent(String.valueOf(smsData.get("InTextContent")));						
						logging.setInMsgSize(String.valueOf(smsData.get("inmsgsize")));
						logging.setRetryTimes(String.valueOf(smsData.get("RetryTimes")));						
						String status = String.valueOf(smsData.get("Status"));
						logging.setStatusCode(status);
						String desc = "";
						if (StringUtils.isNotBlank(status) && !"null".equalsIgnoreCase(status)) {
							switch (status) {
							case "1":
								desc= "insubmit success";
								break;
							case "2":
								desc= "insubmit error";
								break;
							case "3":
								desc= "outsubmit success";
								break;
							case "4":
								desc= "outsubmit error";
								break;
							case "5":
								desc= "outdr success";
								break;
							case "6":
								desc= "outdr error";
								break;
							case "7":
								desc= "indr success";
								break;
							case "8":
								desc= "indr error";
								break;
							default:
								break;
							}
						}
						logging.setStatusText(desc);
						String timeFormat = "yyyyMMdd HH:mm:ss";
						String insubmitDate = "";
						if (StringUtils.isNotBlank(String.valueOf(smsData.get("insubmit_time")))
								&& !"null".equalsIgnoreCase(String.valueOf(smsData.get("insubmit_time")))
								&& !"-1".equalsIgnoreCase(String.valueOf(smsData.get("insubmit_time")))) {
							long insubmitTime = Long.parseLong(String.valueOf(smsData.get("insubmit_time")));
							insubmitDate = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(insubmitTime, timeFormat, "GMT+8");							
						}
						logging.setInsubmitTime(insubmitDate);						
						String indrDate = "";
						if (StringUtils.isNotBlank(String.valueOf(smsData.get("in_delivery_time")))
								&& !"null".equalsIgnoreCase(String.valueOf(smsData.get("in_delivery_time")))
								&& !"-1".equalsIgnoreCase(String.valueOf(smsData.get("in_delivery_time")))) {
							long indrTime = Long.parseLong(String.valueOf(smsData.get("in_delivery_time")));
							indrDate = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(indrTime, timeFormat, "GMT+8");							
						}
						logging.setInDeliveryTime(indrDate);
						
						
						logging.setInDRStatusCode(getStatus(Integer.parseInt(String.valueOf(smsData.get("InDRStatusCode")))));
						logging.setInSubmitStatusCode(getStatus(Integer.parseInt(String.valueOf(smsData.get("InSubmitStatusCode")))));
						String drLatency = String.valueOf(smsData.get("DR_latency"));
						if (StringUtils.isNotBlank(drLatency)) {
							logging.setDrLatency(Long.parseLong(drLatency));
						}
						
						String subLatency = String.valueOf(smsData.get("submit_latency"));
						if (StringUtils.isNotBlank(subLatency)) {
							logging.setSubmitLatency(Long.parseLong(subLatency));																											
						}				
						List<SMSLoggingField> fields = new ArrayList<SMSLoggingField>();
						SMSLoggingField inSubmitStatusCode = new SMSLoggingField();
						inSubmitStatusCode.setField("InSubmitStatus");
						inSubmitStatusCode.setValue(""+logging.getInSubmitStatusCode());
						fields.add(inSubmitStatusCode);																		
						
						SMSLoggingField indrStatusCode = new SMSLoggingField();
						indrStatusCode.setField("InDRStatus");
						indrStatusCode.setValue(""+logging.getInDRStatusCode());
						fields.add(indrStatusCode);
						
						SMSLoggingField field = new SMSLoggingField();
						field.setField("inmsgid");
						field.setValue(logging.getInMsgID());
						fields.add(field);
						
						SMSLoggingField country = new SMSLoggingField();
						country.setField("country");
						country.setValue(logging.getCountry());
						fields.add(country);
						
						SMSLoggingField operator = new SMSLoggingField();
						operator.setField("operator");
						operator.setValue(logging.getOperator());
						fields.add(operator);												
						
						SMSLoggingField inCharset = new SMSLoggingField();
						inCharset.setField("inCharset");
						inCharset.setValue(logging.getInContentType());
						fields.add(inCharset);
						
																	
						SMSLoggingField inmsgsize = new SMSLoggingField();
						inmsgsize.setField("inmsgsize");
						inmsgsize.setValue(logging.getInMsgSize());
						fields.add(inmsgsize);
						
																
						
						SMSLoggingField insubmit_time = new SMSLoggingField();
						insubmit_time.setField("insubmit_time");
						insubmit_time.setValue(logging.getInsubmitTime());
						fields.add(insubmit_time);												
						
						SMSLoggingField indr_time = new SMSLoggingField();
						indr_time.setField("indr_time");
						indr_time.setValue(logging.getInDeliveryTime());
						fields.add(indr_time);	
						
						/*SMSLoggingField retryTimes = new SMSLoggingField();
						retryTimes.setField("RetryTimes");
						retryTimes.setValue(logging.getRetryTimes());
						fields.add(retryTimes);*/
						
						logging.setSmsLoggingFields(fields);												
						smsList.add(logging);
					}
					
					pages.setTotal((int)json.get("totalSize"));
					pages.setCurrent(request.getPageIndex());
					pages.setSize(smsList.size());
				}
            }
           return pages;                        
        } catch (Exception e) {
            logger.error("querySMSLogging throw exception", e);
        }
        return pages;
    }
    
    public static final String downloadSMSCustomerLogging(SMSLoggingRequestVo request, String host) {
        JSONObject json = null;
        String fileName = null;
        try {           
        	//MonitorReport report = new MonitorReport();
        	///api/v1/traffic/deliveryvolumn? ossid=<number>&rssid=<number> type=m&starttime=<long>&endtime=<long>
        	/*result = {
            "code": 0,
            "message": "SUCCESS",
            "fileName":csv_file_name,
            "transId":commonlib.generate_transid()
        }*/
            String url = host+"/downloadmsgdetails";          
            String body = JSONObject.toJSONString(request);
            logger.info("downloadSMSCustomerLogging request:"+url +", body:"+body);
            String response = HttpUtil.postJson(url, body);
            logger.info("downloadSMSCustomerLogging response:"+response);             
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                if (StringUtils.isNotBlank(json.getString("fileName"))&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
					fileName = (String)json.get("fileName");					
				}
            }
           return fileName;                        
        } catch (Exception e) {
            logger.error("querySMSLogging throw exception", e);
        }
        return fileName;
    }

	private static MonitorReport ConvertResponseToOutPut(MonitorRequest request,
			MonitorReport report) {
		long interval = 5*60*1000;
		long startTime = request.getStartTime()/1000/60/5*5*60*1000;
		long endTime = request.getEndTime()/1000/60/5*5*60*1000;
		String timeFormat = "yyyyMMddHHmm";
		String showtimeFormat = "yy-MM-dd HH:mm";
		switch (request.getType()) {
		case "h":
			interval = 60*60*1000;
			timeFormat = "yyyyMMddHH";
			showtimeFormat = "yy-MM-dd HH";
			startTime = request.getStartTime()/1000/60/60*60*60*1000;
		    endTime = request.getEndTime()/1000/60/60*60*60*1000;
			break;
		case "1m":
			interval = 1*60*1000;
			timeFormat = "yyyyMMddHHmm";
			showtimeFormat = "yy-MM-dd HH:mm";
			startTime = request.getStartTime()/1000/60/1*1*60*1000;
		    endTime = request.getEndTime()/1000/60/1*1*60*1000;
			break;
		case "d":
			interval = 24*60*60*1000;
			timeFormat = "yyyyMMdd";
			showtimeFormat = "yy-MM-dd";
			startTime = request.getStartTime()/1000/60/60/24*24*60*60*1000;
		    endTime = request.getEndTime()/1000/60/60/24*24*60*60*1000;
			break;
		default:
			break;
		}            
		MonitorReport reports  = new MonitorReport();
		List<Report> outputInSubmitList = new ArrayList<Report>();
		List<Report> outputOutSubmitList = new ArrayList<Report>();
		List<Report> outputInDRList = new ArrayList<Report>();
		List<Report> outputOutDRList = new ArrayList<Report>();
		reports.setInSubmit(outputInSubmitList);
		reports.setInDR(outputInDRList);
		reports.setOutDR(outputOutDRList);
		reports.setOutSubmit(outputOutSubmitList);
		for (int i = 0; i <= (endTime-startTime)/interval; i++) {
			long dayTime = startTime+i*interval;
			String startDate = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(dayTime, timeFormat, "GMT+8");
			Report submit = new Report();
			submit.setStartTime(startDate);
			List<Report> respInSumitList = report.getInSubmit();	
			if (respInSumitList != null) {
				for (Report temp: respInSumitList) {
					if (temp.getStartTime().equalsIgnoreCase(startDate)) {
						submit.setFailNum(temp.getFailNum());
						submit.setSuccessNum(temp.getSuccessNum());
						submit.setSuccessRatio(temp.getSuccessRatio());
						submit.setTotalNum(temp.getTotalNum());
						break;
					}
				}				
			}	
			String showStartDate = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(dayTime, showtimeFormat, "GMT+8");
			submit.setStartTime(showStartDate);
			outputInSubmitList.add(submit);
			//outsubmit
			Report outSubmit = new Report();
			outSubmit.setStartTime(startDate);
			List<Report> respOutSumitList = report.getOutSubmit();
			if (respOutSumitList !=null) {
				for (Report temp: respOutSumitList) {
					if (temp.getStartTime().equalsIgnoreCase(startDate)) {
						outSubmit.setFailNum(temp.getFailNum());
						outSubmit.setSuccessNum(temp.getSuccessNum());
						outSubmit.setSuccessRatio(temp.getSuccessRatio());
						outSubmit.setTotalNum(temp.getTotalNum());
						break;
					}
				}
				
			}	
			outSubmit.setStartTime(showStartDate);
			outputOutSubmitList.add(outSubmit);
			//outDR
			Report outDReport = new Report();
			outDReport.setStartTime(startDate);
			List<Report> respOutDRList = report.getOutDR();
			if (respOutDRList != null) {
				for (Report temp: respOutDRList) {
					if (temp.getStartTime().equalsIgnoreCase(startDate)) {
						outDReport.setFailNum(temp.getFailNum());
						outDReport.setSuccessNum(temp.getSuccessNum());
						outDReport.setSuccessRatio(temp.getSuccessRatio());
						outDReport.setTotalNum(temp.getTotalNum());
						break;
					}
				}
				
			}	
			outDReport.setStartTime(showStartDate);
			outputOutDRList.add(outDReport);
			//inDR
			Report inDReport = new Report();
			inDReport.setStartTime(startDate);			
			List<Report> respInDRList = report.getInDR();	
			if (respInDRList != null) {
				for (Report temp: respInDRList) {
					if (temp.getStartTime().equalsIgnoreCase(startDate)) {
						inDReport.setFailNum(temp.getFailNum());
						inDReport.setSuccessNum(temp.getSuccessNum());
						inDReport.setSuccessRatio(temp.getSuccessRatio());
						inDReport.setTotalNum(temp.getTotalNum());
						break;
					}
				}				
			}
			inDReport.setStartTime(showStartDate);
			outputInDRList.add(inDReport);
		}		
		return reports;
	}
	
	private static MonitorCRReportResponse ConvertCRResponseToOutPut(MonitorRequest request,
			List<CRReport> crReports, Set<String> snList) {
		long interval = 5*60*1000;
		long startTime = request.getStartTime()/1000/60/5*5*60*1000;
		long endTime = request.getEndTime()/1000/60/5*5*60*1000;
		String timeFormat = "yyyy-MM-dd HH:mm";
		String showtimeFormat = "yy-MM-dd HH:mm";
		          
        List<String> timeList =new ArrayList<String>();
        List<String> countrySNList = new ArrayList<>();
        Map<String, List<CRReport>> crSNReportMap = new HashMap<String, List<CRReport>>();
        MonitorCRReportResponse crResponse = new MonitorCRReportResponse();
        crResponse.setCrSNReportMap(crSNReportMap);
        crResponse.setSn(countrySNList);
        crResponse.setTimeList(timeList);
		for (int i = 0; i < (endTime-startTime)/interval; i++) {
			long dayTime = startTime+i*interval;
			String startDate = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(dayTime, timeFormat, "GMT+8");	
			String showStartDate = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(dayTime, showtimeFormat, "GMT+8");			
			boolean isTimeRecordExist = false;
			timeList.add(showStartDate);
			for (String sn: snList) {	
				isTimeRecordExist = false;
				countrySNList.add(sn);
				//获取显示sn的数据
				List<CRReport> list = crSNReportMap.get(sn);
				if(list == null) {
					list = new ArrayList<>();
					crSNReportMap.put(sn, list);
				}
				for (int k=0; k<crReports.size(); k++) {
					
					CRReport cr = crReports.get(k);
					if(cr.getCountrySN().equalsIgnoreCase(sn)) {
						if(startDate.equalsIgnoreCase(cr.getStartTime())) {
							isTimeRecordExist = true;	
							cr.setStartTime(showStartDate);
							list.add(cr);
							break;
						}
					}
					
				}
				if(!isTimeRecordExist) {
					CRReport nullReport = new CRReport();
					nullReport.setCountrySN(sn);
					nullReport.setOssid(request.getOssid());
					nullReport.setRssid(request.getRssid());
					nullReport.setStartTime(showStartDate);
					nullReport.setTotalNum(0);
					nullReport.setSuccessRatio("0");
					nullReport.setSuccessNum(0);
					list.add(nullReport);
				}
			}
			
			/*
			 * if (isExist) { continue; }else { timeList.add(showStartDate);
			 * less1MNum.add(0); b1a5MNum.add(0); b5a15MNum.add(0); morethan15MNum.add(0);
			 * nodrNum.add(0); less15Sec.add(0); b15a30Sec.add(0); b30a45Sec.add(0); }
			 */
		}		
		return crResponse;
	}
	
	private static MonitorLatencyDistributeResponse ConvertDistributeResponseToOutPut(MonitorRequest request,
			MonitorLatencyDistributeResponse response) {
		long interval = 5*60*1000;
		long startTime = request.getStartTime()/1000/60/5*5*60*1000;
		long endTime = request.getEndTime()/1000/60/5*5*60*1000;
		String timeFormat = "yyyyMMddHHmm";
		String showtimeFormat = "yy-MM-dd HH:mm";
		switch (request.getType()) {
		case "h":
			interval = 60*60*1000;
			timeFormat = "yyyyMMddHH";
			showtimeFormat = "yy-MM-dd HH";
			startTime = request.getStartTime()/1000/60/60*60*60*1000;
		    endTime = request.getEndTime()/1000/60/60*60*60*1000;
			break;
		case "d":
			interval = 24*60*60*1000;
			timeFormat = "yyyyMMdd";
			showtimeFormat = "yy-MM-dd";
			startTime = request.getStartTime()/1000/60/60/24*24*60*60*1000;
		    endTime = request.getEndTime()/1000/60/60/24*24*60*60*1000;
			break;
		default:
			break;
		}            
		MonitorLatencyDistributeResponse report = new MonitorLatencyDistributeResponse();
        List<String> timeList =new ArrayList<String>();
        List<Integer> less1MNum = new ArrayList<Integer>();
    	List<Integer> b1a5MNum = new ArrayList<Integer>();
    	List<Integer> b5a15MNum = new ArrayList<Integer>();
    	List<Integer> morethan15MNum = new ArrayList<Integer>();
    	List<Integer> nodrNum = new ArrayList<Integer>();
    	List<Integer> less15Sec = new ArrayList<Integer>();
        List<Integer> b15a30Sec = new ArrayList<Integer>();
        List<Integer> b30a45Sec = new ArrayList<Integer>();
        report.setTimeList(timeList);
        report.setB1a5MNum(b1a5MNum);
        report.setB5a15MNum(b5a15MNum);
        report.setLess1MNum(less1MNum);
        report.setMorethan15MNum(morethan15MNum);
        report.setNodrNum(nodrNum);
        report.setLess15Sec(less15Sec);
        report.setB15a30Sec(b15a30Sec);
        report.setB30a45Sec(b30a45Sec);
		for (int i = 0; i < (endTime-startTime)/interval; i++) {
			long dayTime = startTime+i*interval;
			String startDate = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(dayTime, timeFormat, "GMT+8");	
			String showStartDate = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(dayTime, showtimeFormat, "GMT+8");			
			List<String> tList = response.getTimeList();
			boolean isExist = false;
			for (int j=0; j<tList.size(); j++) {
				if (tList.get(j).equalsIgnoreCase(startDate)) {
					isExist = true;
					timeList.add(showStartDate);
					less1MNum.add(response.getLess1MNum().get(j));
					b1a5MNum.add(response.getB1a5MNum().get(j));
					b5a15MNum.add(response.getB5a15MNum().get(j));
					morethan15MNum.add(response.getMorethan15MNum().get(j));
					nodrNum.add(response.getNodrNum().get(j));
					less15Sec.add(response.getLess15Sec().get(j));
					b15a30Sec.add(response.getB15a30Sec().get(j));
					b30a45Sec.add(response.getB30a45Sec().get(j));
					break;
				}
			}
			if (isExist) {
				continue;
			}else {
				timeList.add(showStartDate);
				less1MNum.add(0);
				b1a5MNum.add(0);
				b5a15MNum.add(0);
				morethan15MNum.add(0);
				nodrNum.add(0);
				less15Sec.add(0);
				b15a30Sec.add(0);
				b30a45Sec.add(0);
			}
		}		
		return report;
	}
	
	private static MonitorSecondLatencyDistributeResponse ConvertSecondDistributeResponseToOutPut(MonitorRequest request,
			MonitorSecondLatencyDistributeResponse response) {
		long interval = 5*60*1000;
		long startTime = request.getStartTime()/1000/60/5*5*60*1000;
		long endTime = request.getEndTime()/1000/60/5*5*60*1000;
		String timeFormat = "yyyyMMddHHmm";
		String showtimeFormat = "yy-MM-dd HH:mm";
		switch (request.getType()) {
		case "h":
			interval = 60*60*1000;
			timeFormat = "yyyyMMddHH";
			showtimeFormat = "yy-MM-dd HH";
			startTime = request.getStartTime()/1000/60/60*60*60*1000;
		    endTime = request.getEndTime()/1000/60/60*60*60*1000;
			break;
		case "d":
			interval = 24*60*60*1000;
			timeFormat = "yyyyMMdd";
			showtimeFormat = "yy-MM-dd";
			startTime = request.getStartTime()/1000/60/60/24*24*60*60*1000;
		    endTime = request.getEndTime()/1000/60/60/24*24*60*60*1000;
			break;
		default:
			break;
		}            
		MonitorSecondLatencyDistributeResponse report = new MonitorSecondLatencyDistributeResponse();
		List<String> timeList =new ArrayList<String>();
        List<Integer> lessFives = new ArrayList<Integer>();
    	List<Integer> tens = new ArrayList<Integer>();
    	List<Integer> thirtys = new ArrayList<Integer>();
    	List<Integer> sixtys = new ArrayList<Integer>();
    	List<Integer> oversixtys = new ArrayList<Integer>();
    	List<Integer> nodrNum = new ArrayList<Integer>();
        report.setTimeList(timeList);
        report.setLessFives(lessFives);
        report.setNodrNum(nodrNum);
        report.setOversixtys(oversixtys);
        report.setSixtys(sixtys);
        report.setTens(tens);
        report.setThirtys(thirtys);
		for (int i = 0; i < (endTime-startTime)/interval; i++) {
			long dayTime = startTime+i*interval;
			String startDate = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(dayTime, timeFormat, "GMT+8");	
			String showStartDate = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(dayTime, showtimeFormat, "GMT+8");			
			List<String> tList = response.getTimeList();
			boolean isExist = false;
			for (int j=0; j<tList.size(); j++) {
				if (tList.get(j).equalsIgnoreCase(startDate)) {
					isExist = true;
					timeList.add(showStartDate);
					lessFives.add(response.getLessFives().get(j));
					tens.add(response.getTens().get(j));
					thirtys.add(response.getThirtys().get(j));
					sixtys.add(response.getSixtys().get(j));
					oversixtys.add(response.getOversixtys().get(j));
					nodrNum.add(response.getNodrNum().get(j));
					break;
				}
			}
			if (isExist) {
				continue;
			}else {
				timeList.add(showStartDate);
				lessFives.add(0);
				tens.add(0);
				thirtys.add(0);
				sixtys.add(0);
				oversixtys.add(0);
				nodrNum.add(0);
			}
		}		
		return report;
	}
    
	private static MonitorDuplicateNumResponse ConvertDuplicateNumResponseToOutPut(MonitorRequest request,
			MonitorDuplicateNumResponse response) {
		long interval = 5*60*1000;
		long startTime = request.getStartTime()/1000/60/5*5*60*1000;
		long endTime = request.getEndTime()/1000/60/5*5*60*1000;
		String timeFormat = "yyyyMMddHHmm";
		String showtimeFormat = "yy-MM-dd HH:mm";
		switch (request.getType()) {
		case "h":
			interval = 60*60*1000;
			timeFormat = "yyyyMMddHH";
			showtimeFormat = "yy-MM-dd HH";
			startTime = request.getStartTime()/1000/60/60*60*60*1000;
		    endTime = request.getEndTime()/1000/60/60*60*60*1000;
			break;
		case "d":
			interval = 24*60*60*1000;
			timeFormat = "yyyyMMdd";
			showtimeFormat = "yy-MM-dd";
			startTime = request.getStartTime()/1000/60/60/24*24*60*60*1000;
		    endTime = request.getEndTime()/1000/60/60/24*24*60*60*1000;
			break;
		default:
			break;
		}            
		MonitorDuplicateNumResponse report = new MonitorDuplicateNumResponse();
		List<String> timeList = new ArrayList<String>();
        List<String> duplicatePercentList = new ArrayList<String>();
        List<Integer> totalList = new ArrayList<Integer>();
        List<Integer> duplicateList = new ArrayList<Integer>();
        report.setDuplicateNumber(duplicateList);
        report.setDuplicateNumberPercentage(duplicatePercentList);
        report.setTimeList(timeList);
        report.setTotalNumber(totalList);
		for (int i = 0; i < (endTime-startTime)/interval; i++) {
			long dayTime = startTime+i*interval;
			String startDate = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(dayTime, timeFormat, "GMT+8");	
			String showStartDate = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(dayTime, showtimeFormat, "GMT+8");			
			List<String> tList = response.getTimeList();
			boolean isExist = false;
			for (int j=0; j<tList.size(); j++) {
				if (tList.get(j).equalsIgnoreCase(startDate)) {
					isExist = true;
					timeList.add(showStartDate);
					duplicateList.add(response.getDuplicateNumber().get(j));
					duplicatePercentList.add(response.getDuplicateNumberPercentage().get(j));
					totalList.add(response.getTotalNumber().get(j));					
					break;
				}
			}
			if (isExist) {
				continue;
			}else {
				timeList.add(showStartDate);
				duplicateList.add(0);
				duplicatePercentList.add("0");
				totalList.add(0);
			}
		}		
		return report;
	}
	
    public static final List<MonitorCountryReport> queryCountrySummaryForMonitor(MonitorRequest request, String host) {
        JSONObject json = null;
        try {           
        	
        	///api/v1/traffic/sendvolumn? ossid=<number>&rssid=<number> type=m&starttime=<long>&endtime=<long>
            String url = host+"/traffic/countryvolumn?ossid="+request.getOssid()
            		+"&rssid="+request.getRssid()+"&type="+request.getType()+"&country="+request.getCountry()
            		+"&starttime="+request.getStartTime()/1000+"&endtime="+request.getEndTime()/1000;
            logger.info("queryCountrySummaryForMonitor request:"+url);
            String response = HttpUtil.getForMonitor(url);
             logger.info("queryCountrySummaryForMonitor response:"+response);
             List<MonitorCountryReport> countryReports = new ArrayList<MonitorCountryReport>();
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                if (json.get("data")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
					List<Map<String, Object>> datas = (List<Map<String, Object>>)json.get("data");
					for (Map<String, Object> timingData : datas) {
							MonitorCountryReport report = new MonitorCountryReport();
							String cn = String.valueOf(timingData.get("countryName"));
							report.setCountry(cn);
							Map<String, Object> inSubmit = (Map<String, Object>)timingData.get("inSubmit");
							Map<String, Object> outSubmit = (Map<String, Object>)timingData.get("outSubmit");
							Report inReport  = new Report();
							inReport.setFailNum((int)inSubmit.get("failedMsgNumber"));
							inReport.setSuccessNum((int)inSubmit.get("successfulMsgNumber"));
							inReport.setSuccessRatio(String.valueOf(inSubmit.get("SuccessRatio")));
							inReport.setTotalNum((int)inSubmit.get("totalMsgNumber"));
                            report.setInSubmit(inReport);
							Report outReport  = new Report();
							outReport.setFailNum((int)outSubmit.get("failedMsgNumber"));
							outReport.setSuccessNum((int)outSubmit.get("successfulMsgNumber"));
							outReport.setSuccessRatio(String.valueOf(outSubmit.get("SuccessRatio")));
							outReport.setTotalNum((int)outSubmit.get("totalMsgNumber"));
							report.setOutSubmit(outReport);
							
							Map<String, Object> inDR = (Map<String, Object>)timingData.get("inDR");
							Map<String, Object> outDR = (Map<String, Object>)timingData.get("outDR");
							Report inDRReport  = new Report();
							inDRReport.setFailNum((int)inDR.get("failedMsgNumber"));
							inDRReport.setSuccessNum((int)inDR.get("successfulMsgNumber"));
							inDRReport.setSuccessRatio(String.valueOf(inDR.get("SuccessRatio")));
							inDRReport.setTotalNum((int)inDR.get("totalMsgNumber"));
							report.setInDR(inDRReport);
							Report outDRReport  = new Report();
							outDRReport.setFailNum((int)outDR.get("failedMsgNumber"));
							outDRReport.setSuccessNum((int)outDR.get("successfulMsgNumber"));
							outDRReport.setSuccessRatio(String.valueOf(outDR.get("SuccessRatio")));
							outDRReport.setTotalNum((int)outDR.get("totalMsgNumber"));
							report.setOutDR(outDRReport);
							countryReports.add(report);
						
					}
				}
            }
           return countryReports;
        } catch (Exception e) {
            logger.error("queryCountrySummaryForMonitor throw exception", e);
        }
        return null;
    }
    
    public static final MonitorLatencyReport queryLatencyForMonitor(MonitorRequest request, String host) {
        try {           
        	MonitorLatencyReport report = new MonitorLatencyReport();
        	
        	List<LatencyReport> subList = new ArrayList<LatencyReport>();
            List<LatencyReport> outdrList = new ArrayList<LatencyReport>();
            List<LatencyReport> indrList = new ArrayList<LatencyReport>();
            
            String submitHost = host+"/traffic/submitlatency";
            String outDRHost = host+"/traffic/dcdrlatency";
            String inDRHost = host+"/traffic/jxdrlatency";
            doLatencyQuery(request, submitHost, subList, true);
            doLatencyQuery(request, outDRHost, outdrList, false);
            doLatencyQuery(request, inDRHost, indrList, false);
            
            convertToOutputLatencyReport(request, report, subList, outdrList,
					indrList);
           return report;
        } catch (Exception e) {
            logger.error("queryLatencyForMonitor throw exception", e);
        }
        return null;
    }

	private static void convertToOutputLatencyReport(MonitorRequest request,
			MonitorLatencyReport report, List<LatencyReport> subList,
			List<LatencyReport> outdrList, List<LatencyReport> indrList) {
		long interval = 5*60*1000;
		long startTime = request.getStartTime()/1000/60/5*5*60*1000;
		long endTime = request.getEndTime()/1000/60/5*5*60*1000;
		String timeFormat = "yyyyMMddHHmm";
		String showtimeFormat = "yy-MM-dd HH:mm";
		switch (request.getType()) {
		case "h":
			interval = 60*60*1000;
			timeFormat = "yyyyMMddHH";
			showtimeFormat = "yy-MM-dd HH";
			startTime = request.getStartTime()/1000/60/60*60*60*1000;
		    endTime = request.getEndTime()/1000/60/60*60*60*1000;
			break;
		case "d":
			interval = 24*60*60*1000;
			timeFormat = "yyyyMMdd";
			showtimeFormat = "yy-MM-dd";
			startTime = request.getStartTime()/1000/60/60/24*24*60*60*1000;
		    endTime = request.getEndTime()/1000/60/60/24*24*60*60*1000;
			break;
		default:
			break;
		} 
		List<LatencyReport> outputSubList = new ArrayList<LatencyReport>();
		List<LatencyReport> outputOutdrList = new ArrayList<LatencyReport>();
		List<LatencyReport> outputIndrList = new ArrayList<LatencyReport>();
		report.setSubmitLC(outputSubList);
		report.setOutDRLC(outputOutdrList);
		report.setInDRLC(outputIndrList);
		for (int i = 0; i < (endTime-startTime)/interval; i++) {
			long dayTime = startTime+i*interval;
			String startDate = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(dayTime, timeFormat, "GMT+8");
			LatencyReport insubmit = new LatencyReport();
			insubmit.setStartTime(startDate);
			for (LatencyReport temp: subList) {
				if (temp.getStartTime().equalsIgnoreCase(startDate)) {
					insubmit.setLatency(temp.getLatency());
				}
			}
			String showstartDate = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(dayTime, showtimeFormat, "GMT+8");
			insubmit.setStartTime(showstartDate);
			outputSubList.add(insubmit);
			
			//dcdr
			LatencyReport dcDReport = new LatencyReport();
			dcDReport.setStartTime(startDate);
			for (LatencyReport temp: outdrList) {
				if (temp.getStartTime().equalsIgnoreCase(startDate)) {
					dcDReport.setLatency(temp.getLatency());
				}
			}
			dcDReport.setStartTime(showstartDate);
			outputOutdrList.add(dcDReport);
			//indr
			LatencyReport inDReport = new LatencyReport();
			inDReport.setStartTime(startDate);
			for (LatencyReport temp: indrList) {
				if (temp.getStartTime().equalsIgnoreCase(startDate)) {
					inDReport.setLatency(temp.getLatency());
				}
			}
			inDReport.setStartTime(showstartDate);
			outputIndrList.add(inDReport);
		}
	}

	private static void doLatencyQuery(MonitorRequest request, String host,
			List<LatencyReport> subList, boolean isSubmit) {
		JSONObject json;
		String url = host+"?ossid="+request.getOssid()
				+"&rssid="+request.getRssid()+"&type="+request.getType()+"&country="+request.getCountry()
				+"&starttime="+request.getStartTime()/1000+"&endtime="+request.getEndTime()/1000;
		logger.info("queryLatencyForMonitor request:"+url);
		String response = HttpUtil.getForMonitor(url);
		 logger.info("queryLatencyForMonitor response:"+response);             
		if (response != null && StringUtils.isNotBlank(response)) {
		    json = JSON.parseObject(response);
		    if (json.get("data")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
				List<Map<String, Object>> datas = (List<Map<String, Object>>)json.get("data");
				for (Map<String, Object> timingData : datas) {
					// {"time":202003082205,// 表示22 00：05-22 09：59 秒的数据
				   // "submitLatency":150,//ms
				   //},
					String timing = String.valueOf(timingData.get("time"));
					LatencyReport latency = new LatencyReport();
					if (isSubmit) {
						latency.setLatency((int)timingData.get("submitLatency"));
					}else {
						latency.setLatency((int)timingData.get("drLatency"));
					}
					latency.setStartTime(timing);
					subList.add(latency);						
				}
			}
		}
	}
    
    public static final List<ProvinceReportWithOPResponse> queryProvinceReportWithBatch(AdminInfo admin, String host, long starttime, long endtime, int batch) {
        int ssid = admin.getSsid();
        List<ProvinceReportWithOPResponse> list = new ArrayList<ProvinceReportWithOPResponse>();
        try {           
        	
            String url = host+"/successrate/batch_provincebase?ssid="+ssid+"&batchid="+batch+"&starttime="+starttime/1000+"&endtime="+endtime/1000;
            logger.info("queryProvinceReportWithBatch request:"+url);
            String response = HttpUtil.get(url);
            logger.info("queryCdrSummary response:"+response);
           if (response != null && StringUtils.isNotBlank(response)) {
        	   JSONObject json = JSON.parseObject(response);
               if (json.get("data")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
					List<Map<String, Object>> datas = (List<Map<String, Object>>)json.get("data");
					for (Map<String, Object> map : datas) {
						ProvinceReportWithOPResponse province = new ProvinceReportWithOPResponse();
						province.setProvince((String)map.get("province"));
						province.setSuccessfulRate((String)map.get("successfulRate"));
						province.setFailedRate((String)map.get("failedRate"));
						province.setTotalMsgNumber((int)map.get("totalMsgNumber"));
						OperatorReportResponse defalutOP = new OperatorReportResponse();
						province.setCm(defalutOP);
						province.setCt(defalutOP);
						province.setCu(defalutOP);
						List<Map<String, Object>> opDataList = (List<Map<String, Object>>)map.get("opRate");
						if (opDataList != null) {
							for (Map<String, Object> opMap : opDataList) {
								OperatorReportResponse op = new OperatorReportResponse();
								String success = (String)opMap.get("successfulRate");								
								String fail = (String)opMap.get("failedRate");								
				                op.setFailedRate(fail);
				                op.setSuccessfulRate(success);
				                op.setOperator((String)opMap.get("operator"));
				                op.setTotalMsgNumber((int)opMap.get("totalMsgNumber"));
				                if ("移动".equalsIgnoreCase(op.getOperator())) {
									province.setCm(op);
								}else if ("联通".equalsIgnoreCase(op.getOperator())) {
									province.setCu(op);
								}else if ("电信".equalsIgnoreCase(op.getOperator())) {
									province.setCt(op);
								}
							}
						}						
						list.add(province);
					}
				}
           }            
            return list;
        } catch (Exception e) {
            logger.error("queryProvinceReportWithBatch throw exception", e);
        }
        return list;
    }
    
    public static final List<ProvinceReportWithOPResponse> queryProvinceReport(AdminInfo admin, String host, long starttime, long endtime) {
        int ssid = admin.getSsid();
        List<ProvinceReportWithOPResponse> list = new ArrayList<ProvinceReportWithOPResponse>();
        try {                  	
            String url = host+"/successrate/provincebase?ssid="+ssid+"&starttime="+starttime/1000+"&endtime="+endtime/1000;
            logger.info("queryProvinceReportWithBatch request:"+url);
            String response = HttpUtil.get(url);
            logger.info("queryCdrSummary response:"+response);
           if (response != null && StringUtils.isNotBlank(response)) {
        	   JSONObject json = JSON.parseObject(response);
               if (json.get("data")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
					List<Map<String, Object>> datas = (List<Map<String, Object>>)json.get("data");
					for (Map<String, Object> map : datas) {
						ProvinceReportWithOPResponse province = new ProvinceReportWithOPResponse();
						province.setProvince((String)map.get("province"));
						province.setSuccessfulRate((String)map.get("successfulRate"));
						province.setFailedRate((String)map.get("failedRate"));
						province.setTotalMsgNumber((int)map.get("totalMsgNumber"));
						OperatorReportResponse defalutOP = new OperatorReportResponse();
						province.setCm(defalutOP);
						province.setCt(defalutOP);
						province.setCu(defalutOP);
						List<Map<String, Object>> opDataList = (List<Map<String, Object>>)map.get("opRate");
						if (opDataList != null) {
							for (Map<String, Object> opMap : opDataList) {
								OperatorReportResponse op = new OperatorReportResponse();
								String success = (String)opMap.get("successfulRate");								
								String fail = (String)opMap.get("failedRate");								
				                op.setFailedRate(fail);
				                op.setSuccessfulRate(success);
				                op.setOperator((String)opMap.get("operator"));
				                op.setTotalMsgNumber((int)opMap.get("totalMsgNumber"));
				                if ("移动".equalsIgnoreCase(op.getOperator())) {
									province.setCm(op);
								}else if ("联通".equalsIgnoreCase(op.getOperator())) {
									province.setCu(op);
								}else if ("电信".equalsIgnoreCase(op.getOperator())) {
									province.setCt(op);
								}
							}
						}						
						list.add(province);
					}
				}
           }            
            return list;
        } catch (Exception e) {
            logger.error("queryProvinceReportWithBatch throw exception", e);
        }
        return list;
    }
    
    public static final List<OperatorReportResponse> queryOpReport(AdminInfo admin, String host, long starttime, long endtime) {
        int ssid = admin.getSsid();
        List<OperatorReportResponse> list = new ArrayList<OperatorReportResponse>();
        try {                   	
            String url = host+"/successrate/operatorbase?ssid="+ssid+"&starttime="+starttime/1000+"&endtime="+endtime/1000;
            logger.info("queryOpReport request:"+url);
            String response = HttpUtil.get(url);
            logger.info("queryCdrSummary response:"+response);
            if (response != null && StringUtils.isNotBlank(response)) {
            	JSONObject json = JSON.parseObject(response);
               if (json.get("data")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
					List<Map<String, Object>> datas = (List<Map<String, Object>>)json.get("data");
					for (Map<String, Object> map : datas) {
						OperatorReportResponse op = new OperatorReportResponse();
						String success = (String)map.get("successfulRate");
						if (StringUtils.isNotBlank(success)) {
							success=success.substring(0, success.length()-1);
						}else{
							success = "0";
						}
						
						String fail = (String)map.get("failedRate");
						if (StringUtils.isNotBlank(fail)) {
							fail=fail.substring(0, fail.length()-1);
						}else{
							fail = "0";
						}
						
		                op.setFailedRate(fail);
		                op.setSuccessfulRate(success);
		                op.setOperator((String)map.get("operator"));
		                op.setTotalMsgNumber((int)map.get("totalMsgNumber"));
						list.add(op);						
					}
				}
           }
            
            
            /*//String response = HttpUtil.get(url);
            
            for (int i = 0; i < 4; i++) {
            	OperatorReportResponse op = new OperatorReportResponse();
                op.setFailedRate("20%");
                op.setSuccessfulRate("80");
                op.setOperator("电信"+i);
                op.setTotalMsgNumber(100+i);
				list.add(op);
			}*/
            return list;
        } catch (Exception e) {
            logger.error("queryOpReport throw exception", e);
        }
        return list;
    }
    
    public static final Page<SmsCdrInfo> queryCdrDetail(AdminInfo admin, String host, long starttime, long endtime, int pageSize, int pageIndex) {
        JSONObject json = null;
        int ssid = admin.getSsid();
        try {           
        	Page<SmsCdrInfo> pages = new Page<SmsCdrInfo>();
        	//querymsgdetails?pageIndex=2&pageSize=20&ssid=66&starttime=1570117049&endtime=1570462649
            String url = host+"/querymsgdetails?ssid="+ssid+"&starttime="+starttime/1000+"&endtime="+endtime/1000+"&pageIndex="+pageIndex+"&pageSize="+pageSize;
            logger.info("queryCdrSummary request:"+url);
            String response = HttpUtil.get(url);
             logger.info("queryCdrSummary response:"+response);
             List<SmsCdrInfo> cdrs = new ArrayList<SmsCdrInfo>();
             int total = 0;
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                if (json.get("data")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
					List<Map<String, Object>> datas = (List<Map<String, Object>>)json.get("data");
					for (Map<String, Object> map : datas) {
						SmsCdrInfo report = new SmsCdrInfo();
						report.setMsisdn((String)map.get("RecipientAddresses"));
						String statuscode = String.valueOf(map.get("Status"));
						int status = 0;
						try {
							status = Integer.parseInt(statuscode);
						} catch (Exception e) {
							status=0;
						}
						report.setStatus(status);
						report.setContent((String)map.get("TextContent"));
						Date date = new Date((long)map.get("TimeMark"));
						//report.setTimemark(QuotaManagerUtil.getFormatTimeFromMsWithTimeZone((long)map.get("timemark"), "yyyy-MM-dd HH:mm:ss", "GMT+8"));
					    report.setTimemark(date);
					    report.setProvince((String)map.get("Location"));
					    report.setCity((String)map.get("Location"));
					    cdrs.add(report);
					}
				}
                total = (int)json.get("totalSize");
            }
            pages.setRecords(cdrs);
            pages.setTotal(total);
            pages.setSize(cdrs.size());
            return pages;
        } catch (Exception e) {
            logger.error("queryCdrSummary throw exception", e);
        }
        return null;
    }

	private static int getStatusCode(String statuscode) {
		int status;
		switch (statuscode) {
		case "0":
			status =0;
			break;
		case "10000":
			status =2;
			break;                           
		default:
			status = 3;
			break;
		}
		return status;
	}
    
    
    
    public static final Charges queryCharge(int ssid, String host, int page, int size) {
        JSONObject json = null;
        //Map<String, Map<String, String>> result = new HashMap<String, List<String>>();
        try {           
            String url = host+"?pageIndex="+page+"&pageSize="+size+"&ssid="+ssid;
             String response = HttpUtil.get(url);
             //String response = "{\"code\":200,\"data\":"
             //		+ "{\"current\":1,\"pages\":26,\"records\":"
             //		+ "[{\"id\":687,\"ssid\":80,\"recharge\":\"10000\",\"timemark\":\"2019-08-27 08:02:01\",\"balance\":\"100001\"},"
             //		+ "{\"id\":688,\"ssid\":80,\"recharge\":\"10000\",\"timemark\":\"2019-08-27 08:02:01\",\"balance\":\"100001\"}],"
             //		+ "\"size\":10,\"total\":258},\"message\":\"Success\"}";
            //String response ="{\"code\": 0,\"message\": \"SUCCESS\",\"price\": {\"0\": {\"0\": \"0.085\"},\"62\": {\"0\": \"0.028\"}},\"ssid\": \"66\"}";
            // String tokenRes = httpClient(tokenUrl);
            // {"access_token":"2.00AvYzKGWraycB344b3eb242NUbiQB","remind_in":"157679999","expires_in":157679999,"uid":"5659232590"}
            logger.info("queryCharge response:"+response);
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                Charges charges = JSON.parseObject(response, Charges.class);
                if (charges != null && charges.getRecords() != null) {
					return charges;
				}
            }
        } catch (Exception e) {
            logger.error("queryCharge throw exception", e);
        }
        return null;
    }
    
    public static final TexterResponse texter(String host, String mccmnc, String duration, String token) {
        JSONObject json = null;
        try {           
        	Map<String, String> map = new HashMap<String, String>();  
            map.put("MCCMNC", mccmnc);
            map.put("TestDuration", duration);
            Map<String, String> header = new HashMap<String, String>();
            header.put("X-CM-ProductToken", token);
            String response = HttpUtil.post(host, map, header);
            /*String response ="{\"details\": \"string\",\"mccmnc\": \"45678\","
            		+ "\"test\": {\"id\":\"string\",\"msisdn\":\"string\","
            		+ "\"messageKey\":\"string\",\"preferredAlphaNumericSender\":\"string\",\"preferredNumericSender\":\"string\"}}";*/
            logger.info("query texter message key:"+response);
            if (response != null && response.indexOf("id") > -1
            		&& response.indexOf("test") > -1) {
                json = JSON.parseObject(response);
                TexterResponse texterResponse = json.getObject("test", TexterResponse.class);
                return texterResponse;
            }
        } catch (Exception e) {
            logger.error("", e);
        }
        return null;
    }
    
    public static final List<String> queryCurrentavailableoperators(String url,String token) {
        try {   
        	Map<String, String> header = new HashMap<String, String>();
            header.put("X-CM-ProductToken", token);
             String response = HttpUtil.getTexterResult(url, header);
        	//String response="[\"45000\",\"78911\"]";
             logger.info("queryCurrentavailableoperators response:"+response);
            if (response != null && StringUtils.isNotBlank(response)) {
                List<String> mccmncs= JSON.parseObject(response, List.class);
                return mccmncs;
            }
        } catch (Exception e) {
            logger.error("queryCurrentavailableoperators throw exception", e);
        }
        return null;
    }
    
    public static final TexterJsonResult queryTexterResult(String url, String token) {
        try {
        	logger.info("queryTexterResult request:"+url);
        	Map<String, String> header = new HashMap<String, String>();
            header.put("X-CM-ProductToken", token);
             String response = HttpUtil.getTexterResult(url, header);
            //String response="{\"id\":\"string\",\"statusCode\":0,\"status\":\"string\",\"messageKey\":\"string\",\"result\": {\"sender\":\"string\",\"content\":\"string\",\"phoneReceivedDateTime\":\"2017-03-31T14:13:42.518Z\",\"msisdn\":\"string\",\"serviceCenter\":\"string\",\"syncedWithNTP\": true,\"resultReceivedDateTime\":\"2017-03-31T14:13:42.518Z\" }}"; 
        	logger.info("queryTexterResult response:"+response);
            if (response != null && StringUtils.isNotBlank(response)) {
            	TexterJsonResult result= JSON.parseObject(response, TexterJsonResult.class);
                return result;
            }
        } catch (Exception e) {
            logger.error("queryTexterResult throw exception", e);
        }
        return null;
    }  
    
    public static String getStatus(int code) {
        switch (code) {
            case -1:
                return "no-1";
            case -2:
                return "InDelivery-2";
            case 0:
                return "Success-0";
            case 105:
                return "Partial Success-105";
            case 2000:
                return "Client Error-2000";
            case 2010:
                return "Operation Not Available-2010";
            case 2100:
                return "Invalid Message Field-2100";
            case 2110:
                return "Sender Address Error-2110";
            case 2111:
                return "Sender Reject By BL-2111";
            case 2112:
                return "Sender Reject By WL-2112";
            case 2120:
                return "Recipient Address Error-2120";
            case 2130:
                return "Invalid Message Format-2130";
            case 2140:
            	return "Send In_Submit_Resp failed-2140";
            case 2150:
                return "Invalid ServiceTypeID-2150";
            case 2160:
                return "Duplicate Message-2160";
            case 2170:
            	return "Invalid Scheduled Delivery Time-2170";
            case 2200:
                return "Policy Denied-2200";
            case 2210:
                return "Spamed-2210";
            case 2201:
                return "Spamed by Content_BL-2201";
            case 2202:
                return "Spamed by Content_WL-2202";
            case 2220:
                return "Binary Filter-2220";
            case 2240:
                return "Replace Template Failed-2240";
            case 2250:
                return "Msg Size Over Length-2250";                
            case 2260:
                return "Msg Recipient length or rule error-2260";                
            case 2300:
                return "Undelivered for Submit-2300";
            case 2500:
                return "Communication Error-2500";
            case 2600:
                return "Throttling Control-2600";
            case 3000:
                return "Server Error-3000";
            case 4000:
                return "Service Error-4000";
            case 5000:
                return "Authentication Error-5000";
            case 5100:
                return "Insufficient balance-5100";
            case 9000:
                return "Submit Unknown Error-9000";
            case 9005:
                return "Fail to query delivery report-9005";
            case 10000:
                return "DR Success-10000";
            case 10001:
                return "DR Accepted-10001";
            case 10105:
                return "DR Enroute-10105";
            case 10200:
                return "DR Retrieved-10200";
            case 10300:
                return "DR Deleted-10300";
            case 10400:
                return "DR Undeliverable-10400";
            case 10500:
                return "DR Rejected-10500";
            case 10600:
                return "DR msg not found-10600";
            case 10700:
                return "DR Rejected by Anti-Spam-10700";
            case 10800:
                return "Rejected by NotPaid-10800";
            case 10801:
                return "Rejected by Sender_BL-10801";
            case 10802:
                return "Rejected by Sender_WL-10802";
            case 10803:
                return "Rejected by Content_BL-10803";
            case 10804:
                return "Rejected by Content_WL-10804";
            case 10900:
                return "DR Unknown Error-10900";
            case 11005:
                return "DR send to customer error-11005";
            default:
                return "no mapping error-"+code; 
        }
    }
    
    public static final boolean reset(String host, int ossid, int rssid) {
        try {           
        	HttpPost httpPost = new HttpPost(host);
        	CloseableHttpClient client = HttpClients.createDefault();
        	JSONObject jsonParam = new JSONObject();  
        	jsonParam.put("inSsid", ossid);
        	jsonParam.put("outSsid", rssid);
        	jsonParam.put("timemark", System.currentTimeMillis());
        	jsonParam.put("tranId", "reset-"+System.currentTimeMillis());
        	logger.info("simulator reset request, ossid:{}, rssid:{}",ossid, rssid);
        	StringEntity entity = new StringEntity(jsonParam.toString(),"UTF-8");//解决中文乱码问题    
        	entity.setContentEncoding("UTF-8");    
        	entity.setContentType("application/json");    
        	httpPost.setEntity(entity);
            HttpResponse resp = client.execute(httpPost);
            if(resp.getStatusLine().getStatusCode() == 200) {
                 HttpEntity he = resp.getEntity();
                 String response = EntityUtils.toString(he,"UTF-8");
                 logger.info("simulator reset response is:"+response);
                 if (response != null && response.indexOf("Success") > -1) {
                     return true;
                 } else {
                     return false;
                 }
            }
        } catch (Exception e) {
            logger.error("", e);
        }
        return false;
    }
    
    public static final boolean resetCountry(String host, List<Map<String, Object>> ossids, List<Map<String, Object>> rssids) {
        try {           
        	HttpPost httpPost = new HttpPost(host);
        	CloseableHttpClient client = HttpClients.createDefault();
        	JSONObject jsonParam = new JSONObject();  
        	jsonParam.put("inSsids", ossids);
        	jsonParam.put("outSsids", rssids);
        	jsonParam.put("timemark", System.currentTimeMillis());
        	jsonParam.put("tranId", "reset-"+System.currentTimeMillis());
        	logger.info("simulator reset request {}",jsonParam.toJSONString());
        	StringEntity entity = new StringEntity(jsonParam.toString(),"UTF-8");//解决中文乱码问题    
        	entity.setContentEncoding("UTF-8");    
        	entity.setContentType("application/json");    
        	httpPost.setEntity(entity);
            HttpResponse resp = client.execute(httpPost);
            if(resp.getStatusLine().getStatusCode() == 200) {
                 HttpEntity he = resp.getEntity();
                 String response = EntityUtils.toString(he,"UTF-8");
                 logger.info("simulator reset response is:"+response);
                 if (response != null && response.indexOf("Success") > -1) {
                     return true;
                 } else {
                     return false;
                 }
            }
        } catch (Exception e) {
            logger.error("", e);
        }
        return false;
    }
    
    public static final boolean resetAll(String host, List<Integer> ossids, List<Integer> rssids) {
        try {           
        	HttpPost httpPost = new HttpPost(host);
        	CloseableHttpClient client = HttpClients.createDefault();
        	JSONObject jsonParam = new JSONObject();  
        	jsonParam.put("inSsids", ossids);
        	jsonParam.put("outSsids", rssids);
        	jsonParam.put("timemark", System.currentTimeMillis());
        	jsonParam.put("tranId", "reset-"+System.currentTimeMillis());
        	logger.info("simulator reset request {}",jsonParam.toJSONString());
        	StringEntity entity = new StringEntity(jsonParam.toString(),"UTF-8");//解决中文乱码问题    
        	entity.setContentEncoding("UTF-8");    
        	entity.setContentType("application/json");    
        	httpPost.setEntity(entity);
            HttpResponse resp = client.execute(httpPost);
            if(resp.getStatusLine().getStatusCode() == 200) {
                 HttpEntity he = resp.getEntity();
                 String response = EntityUtils.toString(he,"UTF-8");
                 logger.info("simulator reset response is:"+response);
                 if (response != null && response.indexOf("Success") > -1) {
                     return true;
                 } else {
                     return false;
                 }
            }
        } catch (Exception e) {
            logger.error("", e);
        }
        return false;
    }
    
    public static final boolean setGap(String host, int gap) {
        try {           
        	HttpPost httpPost = new HttpPost(host+"/updatethreshold");
        	CloseableHttpClient client = HttpClients.createDefault();
        	JSONObject jsonParam = new JSONObject();  
        	jsonParam.put("threshold", gap);
        	logger.info("simulator set gap request, gap:{}",gap);
        	StringEntity entity = new StringEntity(jsonParam.toString(),"UTF-8");//解决中文乱码问题    
        	entity.setContentEncoding("UTF-8");    
        	entity.setContentType("application/json");    
        	httpPost.setEntity(entity);
            HttpResponse resp = client.execute(httpPost);
            if(resp.getStatusLine().getStatusCode() == 200) {
                 HttpEntity he = resp.getEntity();
                 String response = EntityUtils.toString(he,"UTF-8");
                 logger.info("simulator set gap response is:"+response);
                 if (response != null && response.indexOf("Success") > -1) {
                     return true;
                 } else {
                     return false;
                 }
            }
        } catch (Exception e) {
            logger.error("", e);
        }
        return false;
    }
    
    public static final int queryGap(String host) {
    	JSONObject json = null;
        //Map<String, Map<String, String>> result = new HashMap<String, List<String>>();
        try {           
            String url = host+"/querythreshold";
            String response = HttpUtil.getForMonitor(url);
            logger.info("queryGap response:"+response);
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                int gap = json.getInteger("threshold");
                return gap;
            }
        } catch (Exception e) {
            logger.error("queryGap throw exception", e);
        }
        return -1;
    }
    
    public static final Map<String, Object> queryMsgCountryCount(String host, List<Integer> ossids, List<Integer> rssids) {
        try {           
        	HttpPost httpPost = new HttpPost(host);
        	CloseableHttpClient client = HttpClients.createDefault();
        	JSONObject jsonParam = new JSONObject();  
        	jsonParam.put("inSsids", ossids);
        	jsonParam.put("outSsids", rssids);
        	jsonParam.put("timemark", System.currentTimeMillis());
        	jsonParam.put("tranId", "query-"+System.currentTimeMillis());
        	logger.info("simulator query country request: {}",jsonParam.toJSONString());
        	StringEntity entity = new StringEntity(jsonParam.toString(),"UTF-8");//解决中文乱码问题    
        	entity.setContentEncoding("UTF-8");    
        	entity.setContentType("application/json");    
        	httpPost.setEntity(entity);
            HttpResponse resp = client.execute(httpPost);
            if(resp.getStatusLine().getStatusCode() == 200) {
                 HttpEntity he = resp.getEntity();
                 String response = EntityUtils.toString(he,"UTF-8");
                 logger.info("simulator query msg country count response is:"+response);                 
                 if (response != null && StringUtils.isNotBlank(response)) {
                	 JSONObject json = JSON.parseObject(response);
                     if (json.get("data")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
     					Map<String, Object> datas = (Map<String, Object>)json.get("data");
     					return datas;
                     }
                     return null;
                 } else {
                     return null;
                 }
            }
        } catch (Exception e) {
            logger.error("", e);
        }
        return null;
    }
    
    public static final Map<String, Object> queryMsgCount(String host, int ossid, int rssid) {
        try {           
        	HttpPost httpPost = new HttpPost(host);
        	CloseableHttpClient client = HttpClients.createDefault();
        	JSONObject jsonParam = new JSONObject();  
        	jsonParam.put("inSsid", ossid);
        	jsonParam.put("outSsid", rssid);
        	jsonParam.put("timemark", System.currentTimeMillis());
        	jsonParam.put("tranId", "query-"+System.currentTimeMillis());
        	logger.info("simulator query request, ossid:{}, rssid:{}",ossid, rssid);
        	StringEntity entity = new StringEntity(jsonParam.toString(),"UTF-8");//解决中文乱码问题    
        	entity.setContentEncoding("UTF-8");    
        	entity.setContentType("application/json");    
        	httpPost.setEntity(entity);
            HttpResponse resp = client.execute(httpPost);
            if(resp.getStatusLine().getStatusCode() == 200) {
                 HttpEntity he = resp.getEntity();
                 String response = EntityUtils.toString(he,"UTF-8");
                 logger.info("simulator query msg count response is:"+response);                 
                 if (response != null && StringUtils.isNotBlank(response)) {
                	 JSONObject json = JSON.parseObject(response);
                     if (json.get("data")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
     					Map<String, Object> datas = (Map<String, Object>)json.get("data");
     					return datas;
                     }
                     return null;
                 } else {
                     return null;
                 }
            }
        } catch (Exception e) {
            logger.error("", e);
        }
        return null;
    }
    
    public static final MonitorTopSenders queryTop20SenderForMonitor(MonitorRequest request, String host) {
        JSONObject json = null;
        try {                   	
        	///api/v1/traffic/sendvolumn? ossid=<number>&rssid=<number> type=m&starttime=<long>&endtime=<long>
            String url = host+"/traffic/topsenders?ossid="+request.getOssid()
            		+"&rssid="+request.getRssid()+"&top=20&sender=0&type="+request.getType()+"&country="+request.getCountry()
            		+"&starttime="+request.getStartTime()/1000+"&endtime="+request.getEndTime()/1000;
            logger.info("queryTop20SenderForMonitor request:"+url);
            String response = HttpUtil.getForMonitor(url);
            logger.info("queryTop20SenderForMonitor response:"+response);
            MonitorTopSenders topSenderReport = new MonitorTopSenders();
            List<TopSenders> senders = new ArrayList<TopSenders>();            
            topSenderReport.setTopSenders(senders);           
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                if (json.get("data")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
					List<Map<String, Object>> datas = (List<Map<String, Object>>)json.get("data");
					for (Map<String, Object> topSenderData : datas) {
							String sender = String.valueOf(topSenderData.get("sender"));
							int index = Integer.parseInt(String.valueOf(topSenderData.get("index")));
							int slaveVolume = Integer.parseInt(String.valueOf(topSenderData.get("slaveVolume")));
							int primaryVolume = Integer.parseInt(String.valueOf(topSenderData.get("primaryVolume")));
							TopSenders topSender = new TopSenders();
							topSender.setIndex(index);
							topSender.setPrimaryVolume(-primaryVolume);
							topSender.setSlaveVolume(slaveVolume);
							topSender.setSenders(sender);
							senders.add(topSender);
					}
				}
            }
            Collections.sort(senders);
            topSenderReport.ConvertToList();
           return topSenderReport;
        } catch (Exception e) {
            logger.error("queryTop20SenderForMonitor throw exception", e);
        }
        return null;
    }
    
    public static final List<MonitorTopSenderDetailResponse> queryTopSenderDetail(MonitorTopSenderDetailRequest request, String host) {
    	JSONObject json = null;
        try {           
        	
        	///api/v1/traffic/sendvolumn? ossid=<number>&rssid=<number> type=m&starttime=<long>&endtime=<long>
        	String senderReq = request.getSender();
        	if(StringUtils.isBlank(senderReq)){
        		senderReq = "0";
        	}
        	senderReq = URLEncoder.encode(senderReq,"UTF-8");
        	String countryReq = request.getCountry();
        	if(StringUtils.isBlank(countryReq)){
        		countryReq = "0";
        	}
            String url = host+"/traffic/topsendersdetails?ossid="+request.getOssid()
            		+"&rssid="+request.getRssid()+"&sender="+senderReq+"&top="+request.getTop()
            		+"&country="+countryReq
            		+"&starttime="+request.getStartTime()+"&endtime="+request.getEndTime();
            logger.info("queryTopSenderDetail request:"+url);
            String response = HttpUtil.getForMonitor(url);
             logger.info("queryTopSenderDetail response:"+response);
             List<MonitorTopSenderDetailResponse> topSenderReports = new ArrayList<MonitorTopSenderDetailResponse>();
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                if (json.get("data")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
					List<Map<String, Object>> datas = (List<Map<String, Object>>)json.get("data");
					for (Map<String, Object> topSenderData : datas) {
						MonitorTopSenderDetailResponse report = new MonitorTopSenderDetailResponse();
							String sn = String.valueOf(topSenderData.get("country"));
							String countryName = (String)CountryInfoDictCacheManager.getInstance().get(sn);
							if (countryName == null) {
								countryName = sn;
							}
							report.setCountry(countryName);
							report.setCountryCode(sn);							
							
							String sender = String.valueOf(topSenderData.get("sender"));
							int volume = Integer.parseInt(String.valueOf(topSenderData.get("volume")));
							int ossid = Integer.parseInt(String.valueOf(topSenderData.get("ossid")));
							int rssid = Integer.parseInt(String.valueOf(topSenderData.get("rssid")));
							String percentage = String.valueOf(topSenderData.get("percentage"));
							String customer = (String)CustomerSSIDDictCacheManager.getInstance().get(""+ossid);
							String vendor = (String)CustomerSSIDDictCacheManager.getInstance().get(""+rssid);
							if(StringUtils.isBlank(vendor)){
								logger.info("msg vendor is null for ssid: {}", rssid);
								vendor="";
							}
							if(StringUtils.isBlank(customer)){
								logger.info("msg customer is null for ssid: {}", ossid);
								customer="";
							}
							report.setCustomer(customer);
							report.setVendor(vendor);
							report.setOssid(ossid);
							report.setRssid(rssid);
							report.setPercentage(percentage);
							report.setSender(sender);
							report.setVolume(volume);
							topSenderReports.add(report);						
					}
				}
            }
           return topSenderReports;
        } catch (Exception e) {
            logger.error("queryTopSenderDetail throw exception", e);
        }
        return null;
    }
    
    public static final List<EnumberDTO> localEnumquery(String number, String host) {
    	JSONObject json = null;
    	List<EnumberDTO> dtos = new ArrayList<>();
    	try {  
    	String url = host+"/mnp/localenumquery";
    	HttpPost httpPost = new HttpPost(url);
    	CloseableHttpClient client = HttpClients.createDefault();
    	JSONObject jsonParam = new JSONObject();  
    	jsonParam.put("number", number);
    	logger.info("localEnumquery request, numbers:{}",number);
    	StringEntity entity = new StringEntity(jsonParam.toString(),"UTF-8");//解决中文乱码问题    
    	entity.setContentEncoding("UTF-8");    
    	entity.setContentType("application/json");    
    	httpPost.setEntity(entity);
        HttpResponse resp = client.execute(httpPost);
        
        if(resp.getStatusLine().getStatusCode() == 200) {
             HttpEntity he = resp.getEntity();
             String response = EntityUtils.toString(he,"UTF-8");
             logger.info("localEnumquery response:{}",response);
                json = JSON.parseObject(response);               
                if (json.get("data")!=null &&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("errmsg")))) {
                	JSONArray data = (JSONArray)json.get("data");
                	for(int i=0; i<data.size(); i++){
                		Map enumMap = (Map)data.get(i);                	
                	for( Object key: enumMap.keySet()){
                		EnumberDTO dto = new EnumberDTO();               
                    	dto.setNumber(String.valueOf(key));
                    	dto.setCity(String.valueOf(((Map)enumMap.get(key)).get("city")));
                        String countryName = (String)CountryInfoDictCacheManager.getInstance().get(String.valueOf(((Map)enumMap.get(key)).get("country")));
     					if (countryName == null) {
     						countryName = String.valueOf(((Map)enumMap.get(key)).get("country"));
     					}
     					dto.setCountry(countryName);
     					dto.setOperator(String.valueOf(((Map)enumMap.get(key)).get("operator")));
     					dto.setType(String.valueOf(((Map)enumMap.get(key)).get("type")));
     					dto.setQueryMethod("localEnumquery");
     					dto.setMccmnc(String.valueOf(((Map)enumMap.get(key)).get("mcc"))+""+String.valueOf(((Map)enumMap.get(key)).get("mnc")));
     					dto.setQueryTime(QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(System.currentTimeMillis(), "yyyy-MM-dd HH:mm:ss", "GMT+8"));      					
     					dtos.add(dto);
                	}
                	
                }
                   
			}
        }
           return dtos;     
        }catch(Exception e){
        	logger.error("enumquery throw exception", e);
        }
        return dtos;
    }
    
    public static final List<EnumberDTO> phoneverify(String number, String host) {
    	JSONObject json = null;
    	List<EnumberDTO> dtos = new ArrayList<>();
    	try {  
    	String url = host+"/number/phoneverify";
    	HttpPost httpPost = new HttpPost(url);
    	CloseableHttpClient client = HttpClients.createDefault();
    	JSONObject jsonParam = new JSONObject();  
    	jsonParam.put("number", number);
    	logger.info("phoneverify request, numbers:{}",number);
    	StringEntity entity = new StringEntity(jsonParam.toString(),"UTF-8");//解决中文乱码问题    
    	entity.setContentEncoding("UTF-8");    
    	entity.setContentType("application/json");    
    	httpPost.setEntity(entity);
        HttpResponse resp = client.execute(httpPost);
        
        if(resp.getStatusLine().getStatusCode() == 200) {
             HttpEntity he = resp.getEntity();
             String response = EntityUtils.toString(he,"UTF-8");
             logger.info("phoneverify response:{}",response);
                json = JSON.parseObject(response);               
                if (json.get("data")!=null &&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("errmsg")))) {
                	JSONArray data = (JSONArray)json.get("data");
                	for(int i=0; i<data.size(); i++){
                		Map enumMap = (Map)data.get(i);                	
                	for( Object key: enumMap.keySet()){
                		EnumberDTO dto = new EnumberDTO();               
                    	dto.setNumber(String.valueOf(key));                   	
     					dto.setType(String.valueOf(((Map)enumMap.get(key)).get("value")));
     					dtos.add(dto);
                	}
                	
                }
                   
			}
        }
           return dtos;     
        }catch(Exception e){
        	logger.error("phoneverify throw exception", e);
        }
        return dtos;
    }
    
    public static final List<EnumberDTO> realEnumquery(String number, String host) {
    	JSONObject json = null;
    	List<EnumberDTO> dtos = new ArrayList<>();
    	try {  
    	String url = host+"/mnp/realenumquery2";
    	HttpPost httpPost = new HttpPost(url);
    	CloseableHttpClient client = HttpClients.createDefault();
    	JSONObject jsonParam = new JSONObject();  
    	jsonParam.put("number", number);
    	logger.info("realEnumquery request, numbers:{}",number);
    	StringEntity entity = new StringEntity(jsonParam.toString(),"UTF-8");//解决中文乱码问题    
    	entity.setContentEncoding("UTF-8");    
    	entity.setContentType("application/json");    
    	httpPost.setEntity(entity);
        HttpResponse resp = client.execute(httpPost);
        
        if(resp.getStatusLine().getStatusCode() == 200) {
             HttpEntity he = resp.getEntity();
             String response = EntityUtils.toString(he,"UTF-8");
             logger.info("realEnumquery response:{}",response);
                json = JSON.parseObject(response);               
                if (json.get("data")!=null &&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("errmsg")))) {
                	JSONArray data = (JSONArray)json.get("data");
                	for(int i=0; i<data.size(); i++){
                		Map enumMap = (Map)data.get(i);                	
                     	for( Object key: enumMap.keySet()){
                     		EnumberDTO dto = new EnumberDTO();               
                         	dto.setNumber(String.valueOf(key));
                         	dto.setCity(String.valueOf(((Map)enumMap.get(key)).get("city")));
                             String countryName = (String)CountryInfoDictCacheManager.getInstance().get(String.valueOf(((Map)enumMap.get(key)).get("country")));
          					if (countryName == null) {
          						countryName = String.valueOf(((Map)enumMap.get(key)).get("country"));
          					}
          					dto.setCountry(countryName);
          					dto.setOperator(String.valueOf(((Map)enumMap.get(key)).get("operator")));
          					dto.setType(String.valueOf(((Map)enumMap.get(key)).get("type")));
          					dto.setQueryMethod("realEnumquery");
          					dto.setMccmnc(String.valueOf(((Map)enumMap.get(key)).get("mcc"))+""+String.valueOf(((Map)enumMap.get(key)).get("mnc")));
          					dto.setQueryTime(QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(System.currentTimeMillis(), "yyyy-MM-dd HH:mm:ss", "GMT+8"));
          					dtos.add(dto);
                     	}
                     	
                 }
                     
                     
                
             }
        }
           return dtos;     
        }catch(Exception e){
        	logger.error("enumquery throw exception", e);
        }
        return dtos;
    }
    	
    	public static boolean uploadFile2BillingServer(String host, File file, String fileType) {
    		String result = "";
            //每个post参数之间的分隔。随意设定，只要不会和其他的字符串重复即可。
            String boundary ="--------------4585696313564699";
            CloseableHttpClient client = HttpUtil.getHttpClient(300000);
            String url = host+"/upload";
            try {
            	
            	   //文件名
                   // String fileName = file.getName();
                    HttpPost httpPost = new HttpPost(url);
                                 
                    //设置请求头
                    httpPost.setHeader("Content-Type","multipart/form-data; boundary="+boundary);

                    //HttpEntity builder
                    MultipartEntityBuilder builder = MultipartEntityBuilder.create();
                    //字符编码
                    builder.setCharset(Charset.forName("UTF-8"));
                    //模拟浏览器
                    builder.setMode(HttpMultipartMode.BROWSER_COMPATIBLE);
                    //boundary
                    builder.setBoundary(boundary);
                    //multipart/form-data
                    builder.addPart("uploadFile",new FileBody(file));
                    // binary
//        builder.addBinaryBody("name=\"multipartFile\"; filename=\"test.docx\"", new FileInputStream(file), ContentType.MULTIPART_FORM_DATA, fileName);// 文件流
                    //其他参数
                    //builder.addTextBody("filename", fileName,  ContentType.create("text/plain", Consts.UTF_8));
                    builder.addTextBody("fileType", fileType);
                    //HttpEntity
                    HttpEntity entity = builder.build();
                    httpPost.setEntity(entity);
                    // 执行提交
                    HttpResponse response = client.execute(httpPost);
                    //响应
                    HttpEntity responseEntity = response.getEntity();
                    if (responseEntity != null) {
                            // 将响应内容转换为字符串
                            result = EntityUtils.toString(responseEntity, Charset.forName("UTF-8"));
                    }
            } catch (IOException e) {
            	logger.error("uploadFile2BillingServer throw ioexception", e);
            } catch (Exception e) {
            	logger.error("uploadFile2BillingServer throw exception", e);
            }
            logger.info("uploadFile2BillingServer response:{}",result);
            if (result != null && StringUtils.isNotBlank(result)) {
            	JSONObject json = JSON.parseObject(result);
                if ("0".equalsIgnoreCase(String.valueOf(json.get("code")))) {
                	return true;
                }                
            }
            return false;
    }
    	
    	public static final String downloadFailedCDRFile(Integer ossid, Integer rssid, Integer outsubmitcode, 
    			Integer outdrcode, long startTime, long endTime, String host) {
    		
    		/*{
    			 "ossid":178,
    			 "rssid":0,
    			 "outsubmitcode":-2,
    			 "outdrcode":10800,
    			 "startTime":1666403867,
    			 "endTime": 1666533467
    			}*/
    		
        	JSONObject json = null;
        	try {  
        	String url = host+"/traffic/downloaderrorrecords";
        	HttpPost httpPost = new HttpPost(url);
        	CloseableHttpClient client = HttpClients.createDefault();
        	JSONObject jsonParam = new JSONObject();  
        	jsonParam.put("ossid", ossid);
        	jsonParam.put("rssid", rssid);
        	jsonParam.put("outsubmitcode", outsubmitcode);
        	jsonParam.put("outdrcode", outdrcode);
        	jsonParam.put("startTime", startTime);
        	jsonParam.put("endTime", endTime);
        	logger.info("downloadFailedCDRFile request, ossid:{}, rssid:{},"
        			+ " outsubmitcode:{}, outdrcode:{},startTime:{}, endTime:{}",ossid, rssid, outsubmitcode, outdrcode, startTime, endTime);
        	StringEntity entity = new StringEntity(jsonParam.toString(),"UTF-8");//解决中文乱码问题    
        	entity.setContentEncoding("UTF-8");    
        	entity.setContentType("application/json");    
        	httpPost.setEntity(entity);
            HttpResponse resp = client.execute(httpPost);
            
            if(resp.getStatusLine().getStatusCode() == 200) {
                 HttpEntity he = resp.getEntity();
                 String response = EntityUtils.toString(he,"UTF-8");
                 logger.info("downloadFailedCDRFile response:{}",response);
                    json = JSON.parseObject(response);               
                    if (json.get("fileName")!=null &&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
                    	String fileName = (String)json.get("fileName");
                    	return fileName;                       
    			}
            }
               return null;     
            }catch(Exception e){
            	logger.error("downloadFailedCDRFile throw exception", e);
            }
            return null;
        }
    	
    	public static final boolean sendWhitelistFileToBilling(String host, File file, String country) throws Exception{
    		HttpPost httpPost = new HttpPost(host);
    		CloseableHttpClient client = HttpClients.createDefault();
    		MultipartEntityBuilder builder = MultipartEntityBuilder.create();
    		builder.setCharset(java.nio.charset.Charset.forName("UTF-8"));
    		builder.setMode(HttpMultipartMode.BROWSER_COMPATIBLE);
    		//String fileName = com.liugh.util.FileUtil.safeFileName(file.getOriginalFilename());
    		//builder.addBinaryBody("senderidFile", file.getInputStream(), ContentType.MULTIPART_FORM_DATA, fileName);// 文件流
    		//决中文乱码
    		ContentType contentType = ContentType.create(HTTP.PLAIN_TEXT_TYPE, HTTP.UTF_8);
    		//builder.addTextBody("country", country, contentType);
    		builder.addPart("country", new StringBody(country, contentType));
    		builder.addPart("senderidFile", new FileBody(file));
    		/*for (Map.Entry<String, Object> entry : params.entrySet()) {
    			if(entry.getValue() == null)
    				continue;
    			// 类似浏览器表单提交，对应input的name和value
    			
    		}*/
    		HttpEntity entity = builder.build();
    		httpPost.setEntity(entity);
    		HttpResponse response = client.execute(httpPost);// 执行提交
    		logger.info("sendWhitelistFileToBilling response:{} for country: {}", response.getEntity(), country);
    		return true;
    	}
    	
    	public static final void reloadCNTemplate(String host) {
    		try {
                TelnetClient telnetClient = new TelnetClient("vt200");
                telnetClient.setDefaultTimeout(5000); //socket延迟时间：5000ms
                telnetClient.connect(host,7000);  //建立一个连接,默认端口是23
                InputStream inputStream = telnetClient.getInputStream(); //读取命令的流
                PrintStream pStream = new PrintStream(telnetClient.getOutputStream());  //写命令的流
                byte[] b = new byte[1024];
                int size;
                StringBuffer sBuffer = new StringBuffer(300);
                size = inputStream.read(b);
                if(-1 != size) {
                    sBuffer.append(new String(b,0,size));                    
                }
                pStream.println("contentTemplate -a");            
                pStream.flush(); //将命令发送到telnet Server            
                size = inputStream.read(b);
                if(-1 != size) {
                    sBuffer.append(new String(b,0,size));                    
                }
                System.out.println(sBuffer.toString());
                pStream.println("quit");            
                pStream.flush(); //将命令发送到telnet Server 
                if(null != pStream) {
                    pStream.close();
                }
                telnetClient.disconnect();
            } catch (SocketException e) {
                // TODO Auto-generated catch block
                e.printStackTrace();
            } catch (IOException e) {
                // TODO Auto-generated catch block
                e.printStackTrace();
            }
    	}
    	
    	public static final void reloadRoute(String host) {
    		try {
                TelnetClient telnetClient = new TelnetClient("vt200");
                telnetClient.setDefaultTimeout(5000); //socket延迟时间：5000ms
                telnetClient.connect(host,7000);  //建立一个连接,默认端口是23
                InputStream inputStream = telnetClient.getInputStream(); //读取命令的流
                PrintStream pStream = new PrintStream(telnetClient.getOutputStream());  //写命令的流
                byte[] b = new byte[1024];
                int size;
                StringBuffer sBuffer = new StringBuffer(300);
                size = inputStream.read(b);
                if(-1 != size) {
                    sBuffer.append(new String(b,0,size));                    
                }
                pStream.println("routingInfo -a");            
                pStream.flush(); //将命令发送到telnet Server            
                size = inputStream.read(b);
                if(-1 != size) {
                    sBuffer.append(new String(b,0,size));                    
                }
                System.out.println(sBuffer.toString());
                pStream.println("quit");            
                pStream.flush(); //将命令发送到telnet Server 
                if(null != pStream) {
                    pStream.close();
                }
                telnetClient.disconnect();
            } catch (SocketException e) {
                // TODO Auto-generated catch block
                e.printStackTrace();
            } catch (IOException e) {
                // TODO Auto-generated catch block
                e.printStackTrace();
            }
    	}
    	
    	public static final void reloadVendorRP(String host) {
    		try {
                TelnetClient telnetClient = new TelnetClient("vt200");
                telnetClient.setDefaultTimeout(5000); //socket延迟时间：5000ms
                telnetClient.connect(host,7000);  //建立一个连接,默认端口是23
                InputStream inputStream = telnetClient.getInputStream(); //读取命令的流
                PrintStream pStream = new PrintStream(telnetClient.getOutputStream());  //写命令的流
                byte[] b = new byte[1024];
                int size;
                StringBuffer sBuffer = new StringBuffer(300);
                size = inputStream.read(b);
                if(-1 != size) {
                    sBuffer.append(new String(b,0,size));                    
                }
                pStream.println("vendorRP -a");            
                pStream.flush(); //将命令发送到telnet Server            
                size = inputStream.read(b);
                if(-1 != size) {
                    sBuffer.append(new String(b,0,size));                    
                }
                System.out.println(sBuffer.toString());
                pStream.println("quit");            
                pStream.flush(); //将命令发送到telnet Server 
                if(null != pStream) {
                    pStream.close();
                }
                telnetClient.disconnect();
            } catch (SocketException e) {
                // TODO Auto-generated catch block
                e.printStackTrace();
            } catch (IOException e) {
                // TODO Auto-generated catch block
                e.printStackTrace();
            }
    	}
    
    
    public static void main(String[] args) {		
		/*
		 * try { TelnetClient telnetClient = new TelnetClient("vt200");
		 * telnetClient.setDefaultTimeout(5000); //socket延迟时间：5000ms
		 * telnetClient.connect("39.104.174.46",7000); //建立一个连接,默认端口是23 InputStream
		 * inputStream = telnetClient.getInputStream(); //读取命令的流 PrintStream pStream =
		 * new PrintStream(telnetClient.getOutputStream()); //写命令的流 byte[] b = new
		 * byte[1024]; int size; StringBuffer sBuffer = new StringBuffer(300); size =
		 * inputStream.read(b); if(-1 != size) { sBuffer.append(new String(b,0,size)); }
		 * System.out.println(sBuffer.toString());
		 * pStream.println("contentTemplate -a"); pStream.flush(); //将命令发送到telnet Server
		 * size = inputStream.read(b); if(-1 != size) { sBuffer.append(new
		 * String(b,0,size)); } System.out.println(sBuffer.toString());
		 * pStream.println("quit"); pStream.flush(); //将命令发送到telnet Server if(null !=
		 * pStream) { pStream.close(); } telnetClient.disconnect(); } catch
		 * (SocketException e) { // TODO Auto-generated catch block e.printStackTrace();
		 * } catch (IOException e) { // TODO Auto-generated catch block
		 * e.printStackTrace(); }
		 */
    	String r="abc";
    	String[]v = r.split(";");
    	for(String roomNum : v) {
    		System.out.println(roomNum);
    	}
    	System.out.println(v);
    	
    }
    
    public static final String downloadCDRFileByCondition(Integer ossid, Integer rssid, String toCountry,Integer outsubmitcode, 
            Integer outdrcode, Integer indrcode, long startTime, long endTime, String host) {
        
        /*{
             "ossid":178,
             "rssid":0,
             "outsubmitcode":-2,
             "outdrcode":10800,
             "startTime":1666403867,
             "endTime": 1666533467
            }*/
        
        JSONObject json = null;
        try {  
        String url = host+"/downloadmsgdetailsbycondition";
        HttpPost httpPost = new HttpPost(url);
        CloseableHttpClient client = HttpClients.createDefault();
        JSONObject jsonParam = new JSONObject();  
        jsonParam.put("ossid", ossid);
        jsonParam.put("rssid", rssid);
        jsonParam.put("toCountry", toCountry);
        jsonParam.put("outSubmitStatusCode", outsubmitcode);
        jsonParam.put("outDRStatusCode", outdrcode);
        jsonParam.put("inDRStatusCode", indrcode);
        jsonParam.put("startTime", startTime/1000);
        jsonParam.put("endTime", endTime/1000);
        logger.info("downloadCDRFileByCondition request, ossid:{}, rssid:{},tocountry:{}"
                + " outsubmitcode:{}, outdrcode:{}, indrcode:{},startTime:{}, endTime:{}",ossid, rssid, toCountry, outsubmitcode, outdrcode, indrcode, startTime/1000, endTime/1000);
        StringEntity entity = new StringEntity(jsonParam.toString(),"UTF-8");//解决中文乱码问题    
        entity.setContentEncoding("UTF-8");    
        entity.setContentType("application/json");    
        httpPost.setEntity(entity);
        HttpResponse resp = client.execute(httpPost);
        
        if(resp.getStatusLine().getStatusCode() == 200) {
             HttpEntity he = resp.getEntity();
             String response = EntityUtils.toString(he,"UTF-8");
             logger.info("downloadCDRFileByCondition response:{}",response);
                json = JSON.parseObject(response);               
                if (json.get("fileName")!=null &&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
                    String fileName = (String)json.get("fileName");
                    return fileName;                       
            }
        }
           return null;     
        }catch(Exception e){
            logger.error("downloadFailedCDRFile throw exception", e);
        }
        return null;
    }
    
    public static final MonitorCRReportResponse queryCRSummaryForMonitor(MonitorRequest request, String host) {
        JSONObject json = null;
        try {           
        	MonitorReport report = new MonitorReport();
        	///api/v1/traffic/deliveryvolumn? ossid=<number>&rssid=<number> type=m&starttime=<long>&endtime=<long>
            String url = host+"?ossid="+request.getOssid()
            		+"&rssid="+request.getRssid()+"&type="+request.getType()+"&country="+request.getCountry()
            		+"&starttime="+request.getStartTime()/1000+"&endtime="+request.getEndTime()/1000;
            logger.info("queryCRSummaryForMonitor request:"+url);
            String response = HttpUtil.getForMonitor(url);
             logger.info("queryCRSummaryForMonitor response:"+response);
             Set<String> countryList = new HashSet<>();
             List<CRReport> crReports = new ArrayList<>();
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                if (json.get("data")!=null&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
					List<Map<String, Object>> datas = (List<Map<String, Object>>)json.get("data");
					for (Map<String, Object> smsData : datas) {
						CRReport crReport = new CRReport();	
						String sn = String.valueOf(smsData.get("country"));
						crReport.setCountrySN(sn);
					    crReport.setStartTime(String.valueOf(smsData.get("time")));
					    crReport.setSuccessNum((int)smsData.get("successfulMsgNumber"));					   
					    crReport.setSuccessRatio(String.valueOf(smsData.get("SuccessRatio")));
					    crReport.setTotalNum((int)(smsData.get("totalMsgNumber")));
					    crReport.setOssid((int)smsData.get("ossid"));
					    crReport.setRssid((int)smsData.get("rssid"));
					    countryList.add(sn);
					    crReports.add(crReport);
					}
				}
            }
           return ConvertCRResponseToOutPut(request, crReports, countryList);                     
        } catch (Exception e) {
            logger.error("queryCRSummaryForMonitor throw exception", e);
        }
        return null;
    }
    
    public static final Page<SMSLogging> queryCR(SMSLoggingRequestVo request, String host) {
        JSONObject json = null;
        Page<SMSLogging> pages = new Page<SMSLogging>();
        List<SMSLogging> smsList = new ArrayList<SMSLogging>();
        pages.setRecords(smsList);
        try {           
        	MonitorReport report = new MonitorReport();
        	///api/v1/backendapi/crsum?ossid=0&rssid=0&country=NG&starttime=1697106893&endtime=1698399969
            String url = host+"/backendapi/crsum";          
            String body = JSONObject.toJSONString(request);
            logger.info("queryCR request:"+url +", body:"+body);
            String response = HttpUtil.postJson(url, body);
            logger.info("queryCR response:"+response); 
            Set<String> countryList = new HashSet<>();
            List<CRReport> crReports = new ArrayList<>();
            if (response != null && StringUtils.isNotBlank(response)) {
                json = JSON.parseObject(response);
                if (StringUtils.isNotBlank(json.getString("data"))&&"SUCCESS".equalsIgnoreCase(String.valueOf(json.get("message")))) {
					List<Map<String, Object>> datas = (List<Map<String, Object>>)json.get("data");	
					/*
					 * { "SuccessRatio": "0.0%", "country": "NG", "ossid": 790, "rssid": 708,
					 * "successfulMsgNumber": 0, "time": "2023-10-12 23:55", "totalMsgNumber": 1 },
					 */
					for (Map<String, Object> smsData : datas) {
						CRReport crReport = new CRReport();	
						String sn = String.valueOf(smsData.get("country"));
						crReport.setCountrySN(sn);
					    crReport.setStartTime(String.valueOf(smsData.get("time")));
					    crReport.setSuccessNum((int)smsData.get("successfulMsgNumber"));
					    String ratio = String.valueOf(smsData.get("SuccessRatio"));
					    if (ratio.contains("%")) {
							ratio = ratio.substring(0, ratio.length()-1);
						}
					    crReport.setSuccessRatio(ratio);
					    crReport.setTotalNum((int)(smsData.get("totalMsgNumber")));
					    crReport.setOssid((int)smsData.get("ossid"));
					    crReport.setRssid((int)smsData.get("rssid"));
					    countryList.add(sn);
					    crReports.add(crReport);
					}	
				}
            }
            
           return pages;                        
        } catch (Exception e) {
            logger.error("querySMSLogging throw exception", e);
        }
        return pages;
    }
    

    // ============================================================
    //   ComReg SMS Sender ID Registry (SSIR) API Methods
    // ============================================================

    /**
     * 调用 SSIR Endpoint 3：获取全量已注册 Sender ID 列表
     * GET {baseUrl}/senderid-list/json
     *
     * @param baseUrl SSIR API 基础地址
     * @param token   Personal Access Token
     * @return 已注册 Sender ID 列表；调用失败返回空 List
     */
    public static final List<com.liugh.entity.ssir.SsirSenderIdRecord> querySsirSenderIdList(
            String baseUrl, String token) {
        List<com.liugh.entity.ssir.SsirSenderIdRecord> result = new ArrayList<>();
        String url = baseUrl + "/senderid-list/json";
        logger.info("querySsirSenderIdList request url: {}", url);
        CloseableHttpClient client = HttpClients.createDefault();
        try {
            org.apache.http.client.methods.HttpGet httpGet =
                    new org.apache.http.client.methods.HttpGet(url);
            httpGet.setHeader("x-personal-access-token", token);
            httpGet.setHeader("Accept", "application/json");

            HttpResponse resp = client.execute(httpGet);
            int statusCode = resp.getStatusLine().getStatusCode();
            logger.info("querySsirSenderIdList response status: {}", statusCode);
            if (statusCode == 200) {
                String body = EntityUtils.toString(resp.getEntity(), "UTF-8");
                logger.info("querySsirSenderIdList response size: {} bytes", body.length());
                JSONArray arr = JSON.parseArray(body);
                if (arr != null) {
                    for (int i = 0; i < arr.size(); i++) {
                        JSONObject obj = arr.getJSONObject(i);
                        String sid = obj.getString("SenderID");
                        if (StringUtils.isNotBlank(sid)) {
                            com.liugh.entity.ssir.SsirSenderIdRecord record =
                                    new com.liugh.entity.ssir.SsirSenderIdRecord();
                            record.setSenderID(sid.trim());
                            result.add(record);
                        }
                    }
                }
                logger.info("querySsirSenderIdList parsed {} records", result.size());
            } else if (statusCode == 401) {
                logger.error("querySsirSenderIdList 401 Unauthorized - SSIR token may be expired");
            } else {
                logger.error("querySsirSenderIdList failed with HTTP {}", statusCode);
            }
        } catch (Exception e) {
            logger.error("querySsirSenderIdList throw exception", e);
        } finally {
            try { client.close(); } catch (Exception ignore) {}
        }
        return result;
    }

    /**
     * 调用 SSIR Endpoint 1：获取当前 OPA 被授权的 Sender ID 列表
     * GET {baseUrl}/opa-auth-list/json
     * 注意：仅 OPA 角色有权调用此端点
     *
     * @param baseUrl SSIR API 基础地址
     * @param token   Personal Access Token
     * @return OPA 授权 Sender ID 列表；调用失败返回空 List
     */
    public static final List<com.liugh.entity.ssir.SsirOpaAuthRecord> querySsirOpaAuthList(
            String baseUrl, String token) {
        List<com.liugh.entity.ssir.SsirOpaAuthRecord> result = new ArrayList<>();
        String url = baseUrl + "/opa-auth-list/json";
        logger.info("querySsirOpaAuthList request url: {}", url);
        CloseableHttpClient client = HttpClients.createDefault();
        try {
            org.apache.http.client.methods.HttpGet httpGet =
                    new org.apache.http.client.methods.HttpGet(url);
            httpGet.setHeader("x-personal-access-token", token);
            httpGet.setHeader("Accept", "application/json");

            HttpResponse resp = client.execute(httpGet);
            int statusCode = resp.getStatusLine().getStatusCode();
            logger.info("querySsirOpaAuthList response status: {}", statusCode);
            if (statusCode == 200) {
                String body = EntityUtils.toString(resp.getEntity(), "UTF-8");
                logger.info("querySsirOpaAuthList response size: {} bytes", body.length());
                JSONArray arr = JSON.parseArray(body);
                if (arr != null) {
                    for (int i = 0; i < arr.size(); i++) {
                        JSONObject obj = arr.getJSONObject(i);
                        String sid = obj.getString("SenderID");
                        if (StringUtils.isNotBlank(sid)) {
                            com.liugh.entity.ssir.SsirOpaAuthRecord record =
                                    new com.liugh.entity.ssir.SsirOpaAuthRecord();
                            record.setSidrId(obj.getString("SidrId"));
                            record.setSidoName(obj.getString("SidoName"));
                            record.setSenderID(sid.trim());
                            JSONArray tp = obj.getJSONArray("ThirdParties");
                            if (tp != null) {
                                record.setThirdParties(tp.toJavaList(String.class));
                            }
                            result.add(record);
                        }
                    }
                }
                logger.info("querySsirOpaAuthList parsed {} records", result.size());
            } else if (statusCode == 401) {
                logger.error("querySsirOpaAuthList 401 Unauthorized - SSIR token may be expired");
            } else if (statusCode == 403) {
                logger.warn("querySsirOpaAuthList 403 Forbidden - current PA may not be an OPA");
            } else {
                logger.error("querySsirOpaAuthList failed with HTTP {}", statusCode);
            }
        } catch (Exception e) {
            logger.error("querySsirOpaAuthList throw exception", e);
        } finally {
            try { client.close(); } catch (Exception ignore) {}
        }
        return result;
    }

    /**
     * 调用 SSIR Endpoint 2：获取所有已注册 PA/MSP 组织名单
     * GET {baseUrl}/pa-list/json
     *
     * @param baseUrl SSIR API 基础地址
     * @param token   Personal Access Token
     * @return PA/MSP 列表；调用失败返回空 List
     */
    public static final List<com.liugh.entity.ssir.SsirPaListRecord> querySsirPaList(
            String baseUrl, String token) {
        List<com.liugh.entity.ssir.SsirPaListRecord> result = new ArrayList<>();
        String url = baseUrl + "/pa-list/json";
        logger.info("querySsirPaList request url: {}", url);
        CloseableHttpClient client = HttpClients.createDefault();
        try {
            org.apache.http.client.methods.HttpGet httpGet =
                    new org.apache.http.client.methods.HttpGet(url);
            httpGet.setHeader("x-personal-access-token", token);
            httpGet.setHeader("Accept", "application/json");

            HttpResponse resp = client.execute(httpGet);
            int statusCode = resp.getStatusLine().getStatusCode();
            logger.info("querySsirPaList response status: {}", statusCode);
            if (statusCode == 200) {
                String body = EntityUtils.toString(resp.getEntity(), "UTF-8");
                logger.info("querySsirPaList response size: {} bytes", body.length());
                JSONArray arr = JSON.parseArray(body);
                if (arr != null) {
                    for (int i = 0; i < arr.size(); i++) {
                        JSONObject obj = arr.getJSONObject(i);
                        String erauRef = obj.getString("ErauRef");
                        String orgName = obj.getString("PamspOrgName");
                        if (StringUtils.isNotBlank(erauRef)) {
                            com.liugh.entity.ssir.SsirPaListRecord record =
                                    new com.liugh.entity.ssir.SsirPaListRecord();
                            record.setErauRef(erauRef.trim());
                            record.setPamspOrgName(orgName != null ? orgName.trim() : "");
                            result.add(record);
                        }
                    }
                }
                logger.info("querySsirPaList parsed {} records", result.size());
            } else if (statusCode == 401) {
                logger.error("querySsirPaList 401 Unauthorized - SSIR token may be expired");
            } else {
                logger.error("querySsirPaList failed with HTTP {}", statusCode);
            }
        } catch (Exception e) {
            logger.error("querySsirPaList throw exception", e);
        } finally {
            try { client.close(); } catch (Exception ignore) {}
        }
        return result;
    }

}
