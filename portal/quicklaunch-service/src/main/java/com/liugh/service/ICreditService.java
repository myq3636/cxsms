package com.liugh.service;

import java.util.List;


import com.liugh.base.StBillingBalance;
import com.liugh.entity.CreditInfo;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author liugh123
 * @since 2019-01-01
 */
public interface ICreditService {
	public CreditInfo addCredit(int ssid, long credit) throws Exception;
	public CreditInfo queryCredit(int ssid) throws Exception;
	public List<StBillingBalance> queryStBalance(String startDate) throws Exception;
}
