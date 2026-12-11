package com.king.gmms.metrics;

import com.king.message.gmms.CDR;
import com.king.message.gmms.GmmsMessage;
import com.king.message.gmms.GmmsStatus;

/**
 * The DR results (docs/DR结果监控设计.md): the DRs the customers get (CDR IN_DELI_REP, stage outdr, by ossid) and the
 * DRs the channels send (CDR OUT_DELI_REP, stage indr, by rssid): success, fail, and the ones that never came.
 * Counted from the CDRs as they are written (CDRManager.add, once per CDR), at the expiry of the wait for a channel's
 * DR (MessageStoreManager.getExpiredMessage) and when a DR to a customer is given up. System counters
 * {m}.business.core.{outdr|indr}.{action}; by customer / channel {m}.ssid.{ssid}.{outdr|indr}.{action} while
 * Metrics.DrResult.Ssid.Enable (default true, independent of Metrics.Ssid.Enable).
 */
public final class DrResultMetrics {
	/** milterActionCode: a DR the gateway made when the wait for the channel's DR expired (was the old fake DR flag, unused since 2026-11-10) */
	public static final int EXPIRY_BIT = 13;

	static final String CUSTOMER = MetricsNames.STAGE_OUT_DR, CHANNEL = MetricsNames.STAGE_IN_DR;
	public static final String EXPECTED = "expected", SUCCESS = "success", FAIL = "fail", NONE = "none", NO_REQUEST = "no_request",
			GIVE_UP = "give_up", LATE = "late", FAKE_SUCCESS = "fake_success", FAKE_FAIL = "fake_fail", EXPIRY_EXPIRED = "expiry_expired",
			EXPIRY_DELIVERED = "expiry_delivered", EXPIRY_UNDELIV = "expiry_undeliv";

	private static volatile boolean ssidEnabled = true;

	private DrResultMetrics() {
	}

	public static void configureSsid(boolean enabled) {
		ssidEnabled = enabled;
	}

	public static boolean isSsidEnabled() {
		return ssidEnabled;
	}

	/** a CDR written (after CDRManager's duplicate check) */
	public static void onCdr(CDR c) {
		if (c == null || c.getCdrType() == null) return;
		try {
			String type = c.getCdrType();
			if (CDR.TYPE_IN_SUBMIT.equals(type)) {
				// a message the customer sent in parts: its parts are counted (IN_SUBMIT_PARTIAL), one DR each
				if (!c.isInCsm()) inSubmit(c);
			} else if (CDR.TYPE_IN_SUBMIT_PARTIAL.equals(type)) {
				inSubmit(c);
			} else if (CDR.TYPE_OUT_SUBMIT.equals(type)) {
				if (c.getRSsID() > 0 && c.getStatusCode() <= 0 && c.getDeliveryReport()) count(CHANNEL, c.getRSsID(), EXPECTED, true);
			} else if (CDR.TYPE_IN_DELI_REP.equals(type)) {
				customerDr(c);
			} else if (CDR.TYPE_OUT_DELI_REP.equals(type)) {
				// a DR the gateway made at the expiry is not the channel's
				if (!c.getMilterActionCode(EXPIRY_BIT)) result(CHANNEL, c.getRSsID(), c.getStatusCode());
			}
		} catch (RuntimeException e) {
			// a metric never fails a CDR
		}
	}

	private static void inSubmit(CDR c) {
		count(CUSTOMER, c.getOSsID(), c.getDeliveryReport() ? EXPECTED : NO_REQUEST, true);
	}

	private static void customerDr(CDR c) {
		int st = c.getStatusCode();
		// not a result: the Server could not send it (it is sent again from RDQ, or given up: giveUp)
		if (st == GmmsStatus.FAIL_SENDOUT_DELIVERYREPORT.getCode()) return;
		if (c.getMilterActionCode(EXPIRY_BIT)) {
			String a = st == GmmsStatus.DELIVERED.getCode() ? EXPIRY_DELIVERED : st / 100 == 102 ? EXPIRY_EXPIRED : EXPIRY_UNDELIV;
			count(CUSTOMER, c.getOSsID(), a, true);
			return;
		}
		result(CUSTOMER, c.getOSsID(), st);
	}

	/** success or fail, the fail by class (system counter only); intermediate states (ACCEPTD, ENROUTE) not counted */
	private static void result(String stage, int ssid, int status) {
		if (status == GmmsStatus.ACCEPT.getCode() || status == GmmsStatus.ENROUTE.getCode() || status < 10000) return;
		boolean ok = status == GmmsStatus.DELIVERED.getCode();
		count(stage, ssid, ok ? SUCCESS : FAIL, true);
		if (!ok) count(stage, ssid, "fail_" + failClass(status), false);
	}

	/**
	 * a fake DR decided (FakeDr.send): the share of the customers' results that is fake. Counted when decided: the
	 * fake DR itself carries no mark (FakeDr.build clears GIVEN_BIT, the bit would stop the DR)
	 */
	public static void onFake(GmmsMessage dr) {
		if (dr != null) count(CUSTOMER, dr.getOSsID(), dr.getStatusCode() == GmmsStatus.DELIVERED.getCode() ? FAKE_SUCCESS : FAKE_FAIL, false);
	}

	static String failClass(int status) {
		int c = status / 100;
		if (c == 102) return "expired";
		if (c == 104) return "undeliv";
		if (c == 105 || c == 107 || c == 108) return "rejected";
		return "other";
	}

	/**
	 * getExpiredMessage made this DR for the customer: marked, so its IN_DELI_REP counts as made at the expiry;
	 * waited: the MT was with the channel and its DR never came (counted for the channel)
	 */
	public static void onExpiry(GmmsMessage dr, boolean waited) {
		if (dr == null) return;
		dr.setMilterActionCode(EXPIRY_BIT, true);
		if (waited) count(CHANNEL, dr.getRSsID(), NONE, true);
	}

	/**
	 * the channel's DR came after the expiry (its MT kept as Retrieved for it): counted as none at the expiry, so the
	 * channels' DRs that never came = none - late
	 */
	public static void onLate(GmmsMessage dr) {
		if (dr != null) count(CHANNEL, dr.getRSsID(), LATE, true);
	}

	/** a DR to the customer given up (its retries in RDQ used up) */
	public static void onGiveUp(GmmsMessage dr) {
		if (dr != null) count(CUSTOMER, dr.getOSsID(), GIVE_UP, true);
	}

	private static void count(String stage, int ssid, String action, boolean bySsid) {
		MetricsCollector m = MetricsCollector.getInstance();
		m.incrementCounter(MetricsNames.build(MetricsNames.COMPONENT_BUSINESS, MetricsNames.FLOW_CORE, stage, action));
		if (bySsid && ssidEnabled && ssid > 0) {
			m.incrementCounter(MetricsNames.metric("ssid." + ssid + "." + stage + "." + action));
		}
	}
}
