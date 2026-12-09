package com.liugh.service.impl;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.PostConstruct;

import lombok.extern.slf4j.Slf4j;

import com.liugh.base.OperatorInfoResponse;
import com.liugh.base.TexterJsonResult;
import com.liugh.base.TexterResponse;
import com.liugh.entity.CustomerInfo;
import com.liugh.entity.OperatorInfo;
import com.liugh.entity.TexterMsgInfo;
import com.liugh.mapper.CustomerInfoMapper;
import com.liugh.mapper.OperatorInfoMapper;
import com.liugh.mapper.TexterMsgInfoMapper;
import com.liugh.service.ICustomerInfoService;
import com.liugh.service.IOperatorInfoService;
import com.liugh.service.util.CustomerSSIDDictCacheManager;
import com.liugh.service.util.ThirdPartyLoginHelper;
import com.liugh.util.QuotaManagerUtil;
import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.plugins.Page;
import com.baomidou.mybatisplus.service.impl.ServiceImpl;

import org.apache.commons.lang3.StringUtils;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author liugh123
 * @since 2019-04-30
 */
@Service
@Slf4j
public class OperatorInfoServiceImpl extends ServiceImpl<OperatorInfoMapper, OperatorInfo> implements IOperatorInfoService {
	@Value("${cm.texter.url}")
	private String texterURL;
	
	@Value("${cm.texter.token}")
	private String texterToken;
	
	@Value("${cm.texter.account}")
	private String texterAccount;

    @Autowired
    private OperatorInfoMapper operatorInfoMapper;
    
    @Autowired
    private TexterMsgInfoMapper texterMsgInfoMapper;
    
    private Map<String, String> mccCountry = new HashMap<String, String>();
    
    @PostConstruct
    public void init() {
    	List<OperatorInfo> infos = selectList(new EntityWrapper<OperatorInfo>());
    	if (infos!= null && !infos.isEmpty()) {
			mccCountry.clear();
			for (OperatorInfo info : infos) {
				mccCountry.put(info.getMccmnc(), info.getCountryName()+"("+info.getCountryCode()+")-"+info.getOperatorName()+"("+info.getMccmnc()+")");				
			}			
    	}
	}
	
	public List<OperatorInfoResponse> queryMccMncList() {
		String path = texterURL+"/support/currentavailableoperators";
		List<String> mccmncs = ThirdPartyLoginHelper.queryCurrentavailableoperators(path, texterToken);
		List<OperatorInfoResponse> responses = new ArrayList<OperatorInfoResponse>();
		if (mccmncs!=null && !mccmncs.isEmpty()) {
			for (String mccmnc : mccmncs) {
				String value = mccCountry.get(mccmnc);
				if (value!=null) {
					OperatorInfoResponse response = new OperatorInfoResponse();
					response.setMccmnc(mccmnc);
					response.setInfo(value);
				    responses.add(response);
				}
			}
		}
		Collections.sort(responses);
		return responses;
	}

	@Override
	public TexterResponse queryTexter(String mccmnc, String duration) {
	    String host = texterURL+"/testrequest/"+texterAccount;
	    TexterResponse response =  ThirdPartyLoginHelper.texter(host, mccmnc, duration, texterToken);
	    if (response!=null) {
	    	TexterMsgInfo entity = new TexterMsgInfo();	 
	    	entity.setTexterId(response.getId());
	    	entity.setMessageKey(response.getMessageKey());
	    	entity.setMsisdn(response.getMsisdn());
	    	entity.setPreferredAlphaNumericSender(response.getPreferredAlphaNumericSender());
	    	entity.setPreferredNumericSender(response.getPreferredNumericSender());
	    	long currentTime = System.currentTimeMillis();
	    	entity.setTimemark(currentTime);
	    	String timemarkDate = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(currentTime, "yyyy-MM-dd HH:mm:ss", "GMT+8");
	    	entity.setTimemarkDate(timemarkDate);
	    	long expired = currentTime+Integer.parseInt(duration)*60*1000;
	    	String expiredDate = QuotaManagerUtil.getFormatTimeFromMsWithTimeZone(expired, "yyyy-MM-dd HH:mm:ss", "GMT+8");
	    	entity.setTimemarkDate(expiredDate);
	    	entity.setExpirdTime(expired);
		    texterMsgInfoMapper.insert(entity);
		}	    
	    return response;
	}

	@Override
	public Page<TexterMsgInfo> queryTexterResult(Page<TexterMsgInfo> page, String messageKey) {
		List<TexterMsgInfo> msgs = null;
		if (StringUtils.isNotBlank(messageKey)) {
			msgs = texterMsgInfoMapper.selectPage(page,new EntityWrapper<TexterMsgInfo>().eq("message_key", messageKey).orderBy("timemark", false));
		}else {
			msgs = texterMsgInfoMapper.selectPage(page,new EntityWrapper<TexterMsgInfo>().orderBy("timemark", false));
		}
		if (msgs!=null) {
			for (TexterMsgInfo msg : msgs) {
				if (StringUtils.isBlank(msg.getPhoneReceivedDateTime()) && msg.getExpired() == 0) {
					String url = texterURL+"/testresult/"+texterAccount+"/"+msg.getTexterId();
					TexterJsonResult result = ThirdPartyLoginHelper.queryTexterResult(url,texterToken);
					if (result!=null && result.getResult()!=null) {
						msg.setContent(result.getResult().getContent());
						msg.setExpirationDate(result.getExpirationDate());
						msg.setExpired(1);
						msg.setMccMnc(result.getMccMnc());
						msg.setPhoneReceivedDateTime(result.getResult().getPhoneReceivedDateTime());
						msg.setRequestDate(result.getRequestDate());
						msg.setResultReceivedDateTime(result.getResult().getResultReceivedDateTime());
						msg.setSender(result.getResult().getSender());
						msg.setServiceCenter(result.getResult().getServiceCenter());
						msg.setStatus(result.getStatus());
						msg.setStatusCode(result.getStatusCode());
						msg.setSyncedWithNTP(result.getResult().isSyncedWithNTP());
						texterMsgInfoMapper.updateById(msg);
					}
				}
			}
		}
		page.setRecords(msgs);
		return page;
	}
	
}
