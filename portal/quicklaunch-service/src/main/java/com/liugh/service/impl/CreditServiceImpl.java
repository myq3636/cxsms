package com.liugh.service.impl;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.liugh.base.StBillingBalance;
import com.liugh.entity.CreditInfo;
import com.liugh.service.ICreditService;
import com.liugh.service.util.ThirdPartyLoginHelper;
import com.liugh.util.QuotaManagerUtil;
@Service
public class CreditServiceImpl implements ICreditService {
	
	@Value("${billing.url}")
	private String billingUrl;

	@Override
	public CreditInfo addCredit(int ssid, long credit) throws Exception {
		
		return null;
	}

	@Override
	public CreditInfo queryCredit(int ssid) throws Exception {
		
		return null;
	}

	@Override
	public List<StBillingBalance> queryStBalance(String startDate) throws Exception {
		long startTime= QuotaManagerUtil.getFirstDayLongOfCertainMonth(startDate, "GMT+8", 0);
		long monthEndTime= QuotaManagerUtil.getFirstDayLongOfCertainMonth(startDate, "GMT+8", 1)-1;
		long endTime = System.currentTimeMillis();
		if (endTime>monthEndTime) {
			endTime = monthEndTime;
		}
		return ThirdPartyLoginHelper.queryStBillingBalance(startTime, endTime, billingUrl);
	}

}
