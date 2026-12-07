package it;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.concurrent.Callable;

import com.king.gmms.GmmsUtility;
import com.king.gmms.messagequeue.DrLookup;
import com.king.message.gmms.GmmsMessage;
import com.king.message.gmms.GmmsStatus;
import com.king.message.gmms.MessageStoreManager;

/**
 * A channel without DRs (cm ChlIsSupportDeliveryReport: No): what Core does with its submit result
 * (MessageStoreManager.handleOutSubmitRes; docs/测试用例说明/近期配置功能测试 2.9). Success: the customer gets a DELIVERED DR at
 * once, one for each segment it sent, and no DR lookup is written; an MT to another A2P keeps its lookup for the DR that
 * A2P sends; a failure gives the failure DR; a later part of an MT the gateway split gives no DR.
 */
public class NoDrChannelIT extends ItSupport {
	static final int CH = 82;

	public static void main(String[] args) throws Exception {
		try {
			run();
		} catch (Throwable t) {
			t.printStackTrace(System.out);
			failures++;
		}
		exit();
	}

	static GmmsMessage result(String id, GmmsStatus status) {
		GmmsMessage m = mt(id, 8888, CH, 0);
		m.setOutMsgID("OUT-" + id);
		m.setStatus(status);
		m.setActionCode(1);
		m.setMessageType(GmmsMessage.MSG_TYPE_SUBMIT);
		return m;
	}

	static void handle(final GmmsMessage m) throws Exception {
		final MessageStoreManager msm = GmmsUtility.getInstance().getMessageStoreManager();
		MessageStoreManager.withInlineDrDispatch(new Callable<Void>() {
			public Void call() {
				msm.handleOutSubmitRes(m, false);
				return null;
			}
		});
	}

	static void run() throws Exception {
		home = System.getProperty("a2p_home");
		Path cm = Paths.get(home + "conf/cm.cfg");
		Files.write(cm, (new String(Files.readAllBytes(cm), "UTF-8")
				+ "\n[VENDOR82]\nCCBSSID: " + CH + "\nA2PPlayerType: operator\nProtocol: SMPP\nConnectionType: MC\nChlIsSupportDeliveryReport: No\n").getBytes("UTF-8"));
		boot();
		check(GmmsUtility.getInstance().getCustomerManager().isRssidNotSupportDR(CH), "ND-01 ChlIsSupportDeliveryReport: No read for channel " + CH);

		// ---- success: DELIVERED at once, no lookup ----
		GmmsMessage m2 = result("ND2", GmmsStatus.SUCCESS);
		handle(m2);
		List<GmmsMessage> d2 = inStreams("stream:dr:pending:8888:*", "ND2");
		check(d2.size() == 1 && d2.get(0).getStatusCode() == GmmsStatus.DELIVERED.getCode(),
				"ND-02 submit accepted: one DELIVERED DR to the customer at once: " + d2.size());
		check(!jedis.exists(DrLookup.key("OUT-ND2")) && !jedis.exists(DrLookup.wdqMarkKey("OUT-ND2")),
				"ND-02b no DR lookup and no WDQ mark written");

		// ---- a long SMS the customer sent in 3 segments: 3 DRs ----
		GmmsMessage m3 = result("ND3", GmmsStatus.SUCCESS);
		m3.setInMsgID("IN-ND3A,IN-ND3B,IN-ND3C");
		m3.setSarMsgRefNum("33");
		m3.setSarTotalSegments(3);
		handle(m3);
		List<GmmsMessage> d3 = inStreams("stream:dr:pending:8888:*", "ND3");
		java.util.Set<String> ins = new java.util.TreeSet<String>();
		for (GmmsMessage d : d3) ins.add(d.getInMsgID() + "#" + d.getSarSegmentSeqNum());
		check(d3.size() == 3 && ins.equals(new java.util.TreeSet<String>(java.util.Arrays.asList("IN-ND3A#1", "IN-ND3B#2", "IN-ND3C#3"))),
				"ND-03 long SMS of 3 segments: 3 DELIVERED DRs, one per segment the customer sent: " + ins);

		// ---- a later part of an MT the gateway split: no DR of its own ----
		GmmsMessage m6 = result("ND6", GmmsStatus.SUCCESS);
		m6.setSplitStatus(2);
		handle(m6);
		check(inStreams("stream:dr:pending:8888:*", "ND6").isEmpty(), "ND-06 a later part (split 2): no DR of its own");

		// ---- to another A2P: the lookup kept for the DR that A2P sends ----
		GmmsMessage m4 = result("ND4", GmmsStatus.SUCCESS);
		m4.setRA2P(m4.getOA2P() + 1);
		handle(m4);
		check(jedis.exists(DrLookup.key("OUT-ND4")) && inStreams("stream:dr:pending:8888:*", "ND4").isEmpty(),
				"ND-04 to another A2P: the DR lookup written, no DR yet");

		// ---- a failure (no retry code on the channel): the failure DR ----
		GmmsMessage m5 = result("ND5", GmmsStatus.REJECTED);
		handle(m5);
		List<GmmsMessage> d5 = inStreams("stream:dr:pending:8888:*", "ND5");
		check(d5.size() == 1 && d5.get(0).getStatusCode() != GmmsStatus.DELIVERED.getCode(),
				"ND-05 submit failed: a failure DR to the customer: " + (d5.isEmpty() ? "none" : String.valueOf(d5.get(0).getStatusCode())));
	}
}
