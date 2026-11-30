package com.king.gmms.domain;

import java.util.ArrayList;
import java.util.List;

import com.king.gmms.GmmsUtility;
import com.king.gmms.PhoneUtils;

/**
 * SMSOptionChargeByGateWay / SMSOptionChargeCountryByGateWay: a customer's messages taken from its stock in the state
 * Redis when the gateway accepts them (charged on acceptance: a message refused later is not given back). The stock of
 * the account (stock:{ssid}) and of the recipient's country (stock:{ssid}:{region}) are taken together, both or
 * neither; a stock not set, not enough, or Redis not answering: refused.
 */
public final class GatewayCharge {
	private GatewayCharge() {
	}

	/** true: taken, or the customer is not charged by the gateway; false: refused */
	public static boolean charge(A2PCustomerInfo customer, String recipient, int count) {
		if (customer == null) {
			return true;
		}
		List<String> keys = new ArrayList<String>(2);
		if (customer.isSmsOptionChargeByGateWay()) {
			keys.add("stock:" + customer.getSSID());
		}
		if (customer.isSmsOptionChargeCountryByGateWay()) {
			keys.add("stock:" + customer.getSSID() + ":" + PhoneUtils.getRegionCodeByPhone(recipient));
		}
		if (keys.isEmpty()) {
			return true;
		}
		Long left = GmmsUtility.getInstance().getRedisClient().stockAll(keys, Math.max(1, count));
		return left != null && left >= 0;
	}
}
