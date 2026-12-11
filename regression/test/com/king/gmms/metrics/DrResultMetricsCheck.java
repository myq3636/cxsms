package com.king.gmms.metrics;

import com.king.message.gmms.CDR;
import com.king.message.gmms.GmmsMessage;
import com.king.message.gmms.GmmsStatus;

/**
 * DrResultMetrics (docs/DR结果监控设计.md): the DR results counted from the CDRs, the expiry, the late channel DR, the
 * give-up and the fake DR, system and by ssid, and the switch Metrics.DrResult.Ssid.Enable.
 */
public class DrResultMetricsCheck {
	static int failures = 0;

	static void check(boolean ok, String what) {
		System.out.println((ok ? "PASS " : "FAIL ") + what);
		if (!ok) failures++;
	}

	static final MetricsCollector M = MetricsCollector.getInstance();

	static long sys(String stage, String action) {
		return M.getCounter(MetricsNames.build(MetricsNames.COMPONENT_BUSINESS, MetricsNames.FLOW_CORE, stage, action));
	}

	static long ssid(int ssid, String stage, String action) {
		return M.getCounter(MetricsNames.metric("ssid." + ssid + "." + stage + "." + action));
	}

	static GmmsMessage msg(int ossid, int rssid, int status, boolean dr) {
		GmmsMessage m = new GmmsMessage();
		m.setOSsID(ossid);
		m.setRSsID(rssid);
		m.setStatusCode(status);
		m.setDeliveryReport(dr);
		m.setServiceTypeID(1); // CDR(msg) looks up the customer only for 0
		return m;
	}

	static void cdr(GmmsMessage m, String type) {
		CDR c = new CDR(m);
		c.setCdrType(type);
		DrResultMetrics.onCdr(c);
	}

	public static void main(String[] args) {
		M.setEnabled(true);
		String C = "outdr", V = "indr";

		// the customer's side
		cdr(msg(101, 0, 0, true), CDR.TYPE_IN_SUBMIT);
		cdr(msg(101, 0, 0, false), CDR.TYPE_IN_SUBMIT);
		GmmsMessage parts = msg(101, 0, 0, true);
		parts.setInCsm(true);
		cdr(parts, CDR.TYPE_IN_SUBMIT);                  // sent in parts: the parts count
		cdr(msg(101, 0, 0, true), CDR.TYPE_IN_SUBMIT_PARTIAL);
		cdr(msg(101, 0, 0, true), CDR.TYPE_IN_SUBMIT_PARTIAL);
		check(ssid(101, C, "expected") == 3 && ssid(101, C, "no_request") == 1,
				"DM-01 expected: a short MT 1, an MT in 2 parts 2 (its IN_SUBMIT not); no DR asked: no_request: " + ssid(101, C, "expected") + " " + ssid(101, C, "no_request"));
		cdr(msg(101, 201, 10000, true), CDR.TYPE_IN_DELI_REP);
		cdr(msg(101, 201, 10400, true), CDR.TYPE_IN_DELI_REP);
		cdr(msg(101, 201, 10200, true), CDR.TYPE_IN_DELI_REP);
		cdr(msg(101, 201, 10500, true), CDR.TYPE_IN_DELI_REP);
		check(ssid(101, C, "success") == 1 && ssid(101, C, "fail") == 3, "DM-02 customer DRs: 1 success, 3 fail");
		check(sys(C, "fail_undeliv") == 1 && sys(C, "fail_expired") == 1 && sys(C, "fail_rejected") == 1 && sys(C, "fail_other") == 0,
				"DM-03 the fails by class (system): undeliv, expired, rejected");
		cdr(msg(101, 201, GmmsStatus.FAIL_SENDOUT_DELIVERYREPORT.getCode(), true), CDR.TYPE_IN_DELI_REP);
		cdr(msg(101, 201, 10105, true), CDR.TYPE_IN_DELI_REP);
		cdr(msg(101, 201, 10001, true), CDR.TYPE_IN_DELI_REP);
		check(ssid(101, C, "success") == 1 && ssid(101, C, "fail") == 3, "DM-04 not results: 11005 (could not send, sent again from RDQ), ENROUTE, ACCEPTD");

		// the channel's side
		cdr(msg(101, 201, 0, true), CDR.TYPE_OUT_SUBMIT);
		cdr(msg(101, 201, 0, true), CDR.TYPE_OUT_SUBMIT);
		cdr(msg(101, 201, 2500, true), CDR.TYPE_OUT_SUBMIT);
		cdr(msg(101, 201, 0, false), CDR.TYPE_OUT_SUBMIT);
		cdr(msg(101, 0, 2120, true), CDR.TYPE_OUT_SUBMIT);
		check(ssid(201, V, "expected") == 2, "DM-05 channel expected: accepted and DR asked (not 2500, not without DR, not channel 0): " + ssid(201, V, "expected"));
		cdr(msg(101, 201, 10000, true), CDR.TYPE_OUT_DELI_REP);
		cdr(msg(101, 201, 10400, true), CDR.TYPE_OUT_DELI_REP);
		check(ssid(201, V, "success") == 1 && ssid(201, V, "fail") == 1 && ssid(101, C, "success") == 1, "DM-06 channel DRs: 1 success, 1 fail; the customer's not changed");

		// the expiry: the gateway's DR to the customer, the channel's DR not come
		GmmsMessage e1 = msg(101, 201, 10200, true), e2 = msg(101, 201, 10000, true), e3 = msg(101, 201, 10400, true);
		DrResultMetrics.onExpiry(e1, true);
		DrResultMetrics.onExpiry(e2, true);
		DrResultMetrics.onExpiry(e3, false);
		check(e1.getMilterActionCode(DrResultMetrics.EXPIRY_BIT) && e3.getMilterActionCode(DrResultMetrics.EXPIRY_BIT) && ssid(201, V, "none") == 2,
				"DM-07 expiry: the DRs marked (bit 13); none for the 2 that waited for the channel: " + ssid(201, V, "none"));
		cdr(e1, CDR.TYPE_IN_DELI_REP);
		cdr(e2, CDR.TYPE_IN_DELI_REP);
		cdr(e3, CDR.TYPE_IN_DELI_REP);
		cdr(e2, CDR.TYPE_OUT_DELI_REP);
		check(ssid(101, C, "expiry_expired") == 1 && ssid(101, C, "expiry_delivered") == 1 && ssid(101, C, "expiry_undeliv") == 1
				&& ssid(101, C, "success") == 1 && ssid(101, C, "fail") == 3 && ssid(201, V, "success") == 1,
				"DM-08 the gateway's DRs: expiry_*, not in the customer's success / fail, an OUT_DELI_REP of one not the channel's");
		DrResultMetrics.onLate(msg(101, 201, 10000, true));
		check(ssid(201, V, "late") == 1, "DM-09 the channel's DR after the expiry: late (none - late = never came)");

		DrResultMetrics.onGiveUp(msg(101, 201, 10000, true));
		DrResultMetrics.onFake(msg(101, 201, 10000, true));
		DrResultMetrics.onFake(msg(101, 201, 10400, true));
		check(ssid(101, C, "give_up") == 1 && sys(C, "fake_success") == 1 && sys(C, "fake_fail") == 1 && ssid(101, C, "fake_success") == 0,
				"DM-10 given up: give_up; fake DRs: system only");

		// the switch: by ssid off, the system counters go on
		long before = sys(C, "success");
		DrResultMetrics.configureSsid(false);
		cdr(msg(102, 202, 10000, true), CDR.TYPE_IN_DELI_REP);
		check(sys(C, "success") == before + 1 && ssid(102, C, "success") == 0, "DM-11 Metrics.DrResult.Ssid.Enable false: system counted, not by ssid");
		DrResultMetrics.configureSsid(true);
		cdr(msg(102, 202, 10000, true), CDR.TYPE_IN_DELI_REP);
		check(ssid(102, C, "success") == 1, "DM-12 on again");
		check(!MetricsNames.isSsidMetricsEnabled(), "DM-13 independent of Metrics.Ssid.Enable (off here)");
		DrResultMetrics.onCdr(null);
		check(true, "DM-14 a null CDR ignored");

		// the mark travels with the DR from module to module (the Redis Stream entries) as the fake DR bits do
		GmmsMessage x = msg(101, 201, 10200, true);
		x.setMsgID("DM15");
		x.setMessageType(GmmsMessage.MSG_TYPE_DELIVERY_REPORT);
		DrResultMetrics.onExpiry(x, false);
		GmmsMessage back = com.king.redis.SerializableHandler.convertRedisMssage2GmmsMessage(com.king.redis.SerializableHandler.convertGmmsMessage2RedisMessage(x));
		check(back != null && back.getMilterActionCode(DrResultMetrics.EXPIRY_BIT) && !back.getMilterActionCode(15),
				"DM-15 bit 13 kept through the stream format (and in the MilterActionCode int of the DB rows): " + (back == null ? "none" : back.getMilterActionCode()));

		System.out.println(failures == 0 ? "ALL CHECKS PASSED" : failures + " CHECK(S) FAILED");
		System.exit(failures == 0 ? 0 : 1);
	}
}
