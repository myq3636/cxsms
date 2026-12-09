package com.liugh.service.impl;

import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;

import com.liugh.entity.AppInfo;
import com.liugh.entity.Cdr;
import com.liugh.entity.GroupCdrType;
import com.liugh.entity.GroupStatusCode;
import com.liugh.entity.UserInfo;
import com.liugh.mapper.CdrMapper;
import com.liugh.mapper.CountryInfoMapper;
import com.liugh.mapper.CustomerInfoMapper;
import com.liugh.service.ICdrService;
import com.liugh.service.IRedisService;
import com.liugh.service.entity.CdrStatusResponse;
import com.liugh.service.entity.CdrTypeResponse;
import com.liugh.service.entity.SsidStatusResponse;
import com.liugh.service.util.CustomerSSIDDictCacheManager;
import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.plugins.Page;
import com.baomidou.mybatisplus.service.impl.ServiceImpl;

import org.apache.commons.lang3.StringUtils;
import org.apache.ibatis.annotations.Param;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author liugh123
 * @since 2019-03-05
 */
@Service
public class CdrServiceImpl extends ServiceImpl<CdrMapper, Cdr> implements ICdrService {
	
	@Autowired
	private CdrMapper mapper; 
	@Value("${sms.hide.ssids:75,248,252,329,330}")
	private String hideSsids;

	
	private CustomerSSIDDictCacheManager<String, String> cacheManager = CustomerSSIDDictCacheManager.getInstance();
	
	public Map<String, Object> getCdrStatus(){
		List<GroupStatusCode> groupStatus = mapper.groupByCodes();
		List<GroupCdrType> groupCdrTypes = mapper.groupByCdrType();
		List<CdrStatusResponse> res = new ArrayList<CdrStatusResponse>();
		Map<String, Object> result = new HashMap<>();
		List<CdrStatusResponse> statusList = new ArrayList<CdrStatusResponse>();
		for (GroupStatusCode status: groupStatus) {
			CdrStatusResponse response = new CdrStatusResponse();
			response.setCdrCode(status.getStatusCode());
			response.setCodeCount(status.getCount());
			if ("2500".equalsIgnoreCase(status.getStatusCode()) 
					|| "3000".equalsIgnoreCase(status.getStatusCode())) {
				//TODO
			}
			statusList.add(response);
		}
		
		List<CdrTypeResponse> typeList = new ArrayList<CdrTypeResponse>();
		for (GroupCdrType status: groupCdrTypes) {
			CdrTypeResponse response = new CdrTypeResponse();
			response.setCdrType(status.getCdrType());
			response.setTypeCount(status.getCount());
			typeList.add(response);
		}
		
		result.put("cdrStatus", statusList);
		result.put("cdrType", typeList);
		return result;
	}
	
	public Map<String, Object> groupByOSSIDAndStatus(){
		List<Map<String, Object>> mapperOSSIDList = mapper.groupByOSSIDAndStatus();
		List<Map<String, Object>> mapperRSSIDList = mapper.groupByRSSIDAndStatus();
		List<SsidStatusResponse> ssidStatus = new ArrayList<SsidStatusResponse>();		
		List<SsidStatusResponse> rssidStatus = new ArrayList<SsidStatusResponse>();		
		doGroupBySsidAndStatus(mapperOSSIDList, ssidStatus, "IN");
		doGroupBySsidAndStatus(mapperRSSIDList, rssidStatus, "OUT");
		ssidStatus.addAll(rssidStatus);
		Collections.sort(ssidStatus);
		Map<String, Object> result = new HashMap<>();
		result.put("list", ssidStatus);
		return result;
	}

	private void doGroupBySsidAndStatus(List<Map<String, Object>> mapperList,
			List<SsidStatusResponse> ssidStatus, String direct) {
		if (mapperList!=null && !mapperList.isEmpty()) {
			Map<String, Long> baseCountMap = new HashMap<String, Long>();
			for (Map<String, Object> map : mapperList) {
				Integer ssid1 = (Integer)map.get("ssid");
				//TODO
				List<String> list = Arrays.asList(hideSsids.split(","));
				String ssid = ssid1+"";
				if (list.contains(ssid)) {
					continue;
				}				
				SsidStatusResponse ssidStatusResponse = new SsidStatusResponse();
				Long count = (Long)map.get("count");
				ssidStatusResponse.setCount(count);
				
				String customerName = cacheManager.get(ssid);
				if (customerName!=null) {
					ssid = customerName;
				}				
				ssidStatusResponse.setSsid(ssid);
				String code = (String)map.get("StatusCode");
				if(StringUtils.isBlank(code)){
					code="-1";
				}
				ssidStatusResponse.setStatusCode(code);
				ssidStatusResponse.setDirection(direct);
				if (Integer.parseInt(code)<10000) {
					Long baseCount = baseCountMap.get(ssid);
					if (baseCount ==null) {
						baseCount = count;
					}else {
						baseCount = baseCount+count;
					}
					baseCountMap.put(ssid, baseCount);
				}
				ssidStatus.add(ssidStatusResponse);
			}
			for (SsidStatusResponse temp: ssidStatus) {
				DecimalFormat df = new DecimalFormat("00.00");
				Long baseCount = baseCountMap.get(temp.getSsid());
				if (baseCount == null) {
					temp.setRate("未知");
				}else{
					temp.setRate(df.format(Double.parseDouble(String.valueOf(temp.getCount()))/baseCount*100)+"%");
				}
							
			}
		}
	}
	
	@Override
	public Page<Cdr> selectPageByConditionUser(Page<Cdr> page, Integer statusCode, String cdrType, String effectiveStartTime,
             int order, String effectiveEndTime) {
		// 注意！！ 分页 total 是经过插件自动 回写 到传入 page 对象
		List<Cdr> cdrList = mapper.selectPageByConditionCdr(page, statusCode, cdrType, effectiveStartTime, order, effectiveEndTime);
		return page.setRecords(cdrList);
	}
	@Override
	public Map<String, Object> selectCodes() {

		List<String> cdrList = mapper.selectCodes();
		Map<String, Object> result = new HashMap<>();
		result.put("codes", cdrList);
		return result;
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
	public int renameTable(String tableName) {
		// TODO Auto-generated method stub
		return mapper.renameTable(tableName);
	}

	@Override
	public int createNewTable(String tableName) {
		// TODO Auto-generated method stub
		return mapper.createNewTable(tableName);
	}

	@Override
	public long purgeCdrBefore(long before, int batch, long pauseMs, int maxBatches) {
		long total = 0;
		for (int i = 0; i < maxBatches; i++) {
			int n = mapper.deleteBefore(before, batch);
			total += n;
			if (n < batch) {
				break;
			}
			try {
				Thread.sleep(pauseMs);   // let the writers and the readers of cdr in between
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				break;
			}
		}
		return total;
	}

	@Override
	public Map<String, Cdr> findByInMsgIds(String type, java.util.Collection<String> ids) {
		Map<String, Cdr> out = new HashMap<String, Cdr>();
		List<String> all = new ArrayList<String>();
		for (String id : ids) {
			if (id != null && !id.isEmpty() && !all.contains(id)) {
				all.add(id);
			}
		}
		for (int i = 0; i < all.size(); i += 500) {
			for (Cdr c : mapper.selectByInMsgIds(type, all.subList(i, Math.min(all.size(), i + 500)))) {
				Cdr was = out.get(c.getInMsgID());
				if (was == null || c.getId() < was.getId()) {
					out.put(c.getInMsgID(), c);   // the lowest ID of an InMsgID (several parts of a long message)
				}
			}
		}
		return out;
	}

	@Override
	public int insert(String tableName, Cdr cdr) {
		// TODO Auto-generated method stub
		return mapper.insertCdr(tableName, cdr);
	}

	@Override
	public List<GroupStatusCode> groupByStatus(String effectiveStartTime,
			String effectiveEndTime, int ssid, int batch) {
		return mapper.groupByCodesBetweenTimeStamp(effectiveStartTime, effectiveEndTime, ssid, batch);
	}

	@Override
	public Page<Cdr> selectCdrByAddr(Page<Cdr> page, Integer statusCode,
			String cdrType, String effectiveStartTime, int order,
			String effectiveEndTime, String addr) {
		List<Cdr> cdrList = mapper.selectCdrByReciptAddr(page, addr);
		return page.setRecords(cdrList);
	}
	
}
