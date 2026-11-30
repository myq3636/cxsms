package it;

import java.nio.file.*;
import java.util.*;

import com.king.gmms.messagequeue.CoreMQMStreamConsumer;
import com.king.gmms.messagequeue.InboundDRStreamConsumer;
import com.king.gmms.messagequeue.ResultStreamConsumer;
import com.king.gmms.messagequeue.StreamQueueManager;
import com.king.message.gmms.GmmsMessage;
import com.king.message.gmms.GmmsStatus;

/**
 * NeedStatisticMsgCount / NeedStatisticMsgCountByCountry (CDRManager): the hash StMsgCount of the state Redis counts, for an
 * account with the option, IN:{ossid} on its IN_SUBMIT CDRs (a customer), OUT:{rssid} on its OUT_SUBMIT CDRs but those of
 * 2500, OUTDR:{rssid} on its OUT_DELI_REP CDRs (a vendor); ByCountry the same with :{region of the recipient} (CN, HK).
 * StatisticMsgCountHttpServlet reads and resets them (not deployed on the test server).
 */
public class StatisticCountIT extends CoreDrBizIT {
	static final String HK = "85212345678";

	static String count(String field) { String v = jedis.hget("StMsgCount", field); return v == null ? "-" : v; }
	/** waits for the asynchronous HINCRBY */
	static boolean is(String field, String want) throws Exception { return waitFor(() -> want.equals(count(field)), 4000); }
	static String all(String... fields) { StringBuilder b = new StringBuilder(); for (String f : fields) b.append(f).append('=').append(count(f)).append(' '); return b.toString().trim(); }

	public static void main(String[] a) throws Exception {
		home = System.getProperty("a2p_home");
		String stat = "NeedStatisticMsgCount: yes\nNeedStatisticMsgCountByCountry: yes\n";
		StringBuilder cm = new StringBuilder();
		cm.append(cust("V961", 961, stat + "SMSOptionSubmitRetryCode: 2600\n"));
		cm.append(cust("V962", 962, ""));
		cm.append(cust("V965", 965, stat + "ChlMsgSplit: yes\nSMSOptionAsciiMsgSplitLen: 70\nMsgSplitLen: 70\n"));
		cm.append(cust("R960", 960, stat));
		cm.append(cust("R963", 963, ""));
		cm.append(cust("R964", 964, stat));
		cm.append(cust("R966", 966, stat));
		cm.append(cust("R967", 967, "NeedStatisticMsgCount: yes\n"));
		appendCm(cm.toString());
		route("R960", 960, "A2PMainRouting: (Priority=30,PhonePrefix=86;852,Relay=V961)");
		route("R963", 963, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V961)");
		route("R964", 964, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V962)");
		route("R966", 966, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V965)");
		route("R967", 967, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V962)");
		Path cfg = Paths.get(home + "Gmms/GmmsConfig.properties");
		Files.write(cfg, (new String(Files.readAllBytes(cfg), "UTF-8") + "\nAsyncSqlWriterEnable=false\n").getBytes("UTF-8"));
		// the test server has no vendorTemplateReplacement.cfg: the Core must start without it (2026-12-01 deploy)
		Files.deleteIfExists(Paths.get(home + "conf/vendorTemplateReplacement.cfg"));
		msmFactory = RecordingStore::new;
		try {
			start();
			check(com.king.gmms.GmmsUtility.getInstance().getCustomerManager() != null, "ST-00 the Core starts without conf/vendorTemplateReplacement.cfg");
			q = StreamQueueManager.getInstance();
			ResultStreamConsumer.getInstance().start();
			InboundDRStreamConsumer.getInstance().start();
			CoreMQMStreamConsumer.getInstance().start();
			Thread.sleep(800);
			jedis.del("StMsgCount");

			// ---- a customer and a vendor with both options: one MT to 86, accepted, its DR ----
			GmmsMessage m = accept(first(960, "18667991226", 961));
			vendorDr(m, GmmsStatus.DELIVERED);
			check(is("IN:960", "1") && is("IN:960:CN", "1"), "ST-01 customer R960: IN_SUBMIT counted, all and by country: " + all("IN:960", "IN:960:CN"));
			check(is("OUT:961", "1") && is("OUT:961:CN", "1"), "ST-02 vendor V961: OUT_SUBMIT counted, all and by country: " + all("OUT:961", "OUT:961:CN"));
			check(is("OUTDR:961", "1") && is("OUTDR:961:CN", "1"), "ST-03 vendor V961: its DR (OUT_DELI_REP) counted, all and by country: " + all("OUTDR:961", "OUTDR:961:CN"));
			check(count("OUT:960").equals("-") && count("IN:961").equals("-"), "ST-04 by direction only: no OUT for the customer, no IN for the vendor");

			// ---- another country ----
			GmmsMessage h = msg(960, "18667991226", HK, "hello");
			h = firstMsg(h, 961);
			accept(h);
			check(is("IN:960", "2") && is("IN:960:HK", "1") && is("OUT:961", "2") && is("OUT:961:HK", "1") && "1".equals(count("IN:960:CN")),
					"ST-05 an MT to 852: the all count 2, HK 1, CN still 1: " + all("IN:960", "IN:960:CN", "IN:960:HK", "OUT:961", "OUT:961:HK"));

			// ---- only one side has the option ----
			accept(first(963, "18667991226", 961));
			check(is("OUT:961", "3") && count("IN:963").equals("-"), "ST-06 customer R963 without the option, vendor V961 with: OUT counted, no IN:963: " + all("OUT:961", "IN:963"));
			accept(first(964, "18667991226", 962));
			check(is("IN:964", "1") && count("OUT:962").equals("-"), "ST-07 customer R964 with, vendor V962 without: IN counted, no OUT:962: " + all("IN:964", "OUT:962"));
			accept(first(967, "18667991226", 962));
			check(is("IN:967", "1") && count("IN:967:CN").equals("-"), "ST-08 NeedStatisticMsgCount only: the all count, none by country: " + all("IN:967", "IN:967:CN"));

			// ---- failed submits ----
			GmmsMessage f1 = first(960, "18667991226", 961);
			fail(f1, GmmsStatus.COMMUNICATION_ERROR);
			final String f1id = f1.getMsgID();
			waitFor(() -> cdrCount(f1id, "OUT_SUBMIT") >= 1, 5000);
			Thread.sleep(500);
			check(is("IN:960", "3") && "3".equals(count("OUT:961")), "ST-09 submit failed with 2500: IN counted, OUT not (2500 is left out): " + all("IN:960", "OUT:961"));
			GmmsMessage f2 = first(960, "18667991226", 961);
			fail(f2, GmmsStatus.UNDELIVERABLE);
			check(is("OUT:961", "4"), "ST-10 submit failed with another code: OUT counted: " + all("OUT:961"));

			// ---- a long MT split in 3 for the vendor ----
			GmmsMessage lm = msg(966, "18667991226", DST, "y".repeat(150));
			q.produceSubmitMessage(lm);
			final String lid = lm.getMsgID();
			waitFor(() -> inStreams("stream:mt:routed:965:*", lid).size() >= 3, 6000);
			for (GmmsMessage p : inStreams("stream:mt:routed:965:*", lid)) accept(p);
			check(is("IN:966", "1") && is("OUT:965", "3") && is("OUT:965:CN", "3"), "ST-11 a long MT of one IN_SUBMIT, 3 parts sent: IN 1, OUT 3: " + all("IN:966", "OUT:965", "OUT:965:CN"));
		} catch (Throwable t) { t.printStackTrace(System.out); failures++; }
		exit();
	}
}
