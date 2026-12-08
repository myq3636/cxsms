package it;

import com.king.message.gmms.GmmsMessage;
import com.king.message.gmms.GmmsStatus;

/** Core routing priority: number, sender, keyword, prefix, backup, default; proportional split; blackhole and its DR status. */
public class CoreRouteIT extends CoreBizSupport {
	public static void main(String[] a) throws Exception {
		home = System.getProperty("a2p_home");
		StringBuilder cm = new StringBuilder(cust("V401", 401, "") + cust("V402", 402, "") + cust("V403", 403, "") + cust("V404", 404, "") + cust("V405", 405, ""));
		cm.append(cust("R500", 500, "")).append(cust("R501", 501, "")).append(cust("R502", 502, "")).append(cust("R503", 503, "CustomerServiceType: SVC\n"));
		cm.append(cust("R504", 504, "BlackholePercent: (Percent=100)\n")).append(cust("R505", 505, "")).append(cust("BH", 490, "Role: blackhole\n")).append(cust("R506", 506, ""));
		// BlackholeDrStatusCode: the customer's, else the customer's SMSOptionBlackholeDRSuccessRatio, else the channel's, else 10000
		cm.append(cust("BH2", 491, "Role: blackhole\nBlackholeDrStatusCode: 10300\n")).append(cust("V406", 406, "BlackholeDrStatusCode: 10300\n"));
		cm.append(cust("R507", 507, "BlackholeDrStatusCode: 10400\n")).append(cust("R508", 508, "")).append(cust("R509", 509, "SMSOptionBlackholeDRSuccessRatio: 100\n"));
		cm.append(cust("R510", 510, "BlackholePercent: (Percent=100)\nBlackholeDrStatusCode: 10400\n")).append(cust("R511", 511, "BlackholePercent: (Percent=100)\n"));
		appendCm(cm.toString());
		// the old sender and keyword routes, in the new rules: before the prefix routes in 86 and 8613 (as the converter writes them)
		route("R500", 500, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V401);(Priority=31,PhonePrefix=8613,Relay=V402)"
				+ ";(Priority=10,PhonePrefix=86;8613,Sender=SENDA,Relay=V403);(Priority=20,PhonePrefix=86;8613,KeywordId=K1,Relay=V404)",
				"A2PBackupRouting: (Priority=30,PhonePrefix=852,Relay=V405)",
				"A2PNumberRouting: (Number=8613800000099,Relay=405,Priority=1)");
		route("R505", 505, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=BH)");
		route("R506", 506, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V401)",
				"A2PNumberRouting: (Number=8613800000090;8613800000091,Relay=405,Priority=1);(Number=8613800000092,Relay=403,Priority=2);(Number=8613800000092,Relay=402,Priority=1);(Number=8613800000093,Relay=999,Priority=1);(Number=8613800000094,Relay=402:50,403:50,Priority=1)");
		route("R501", 501, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V401:20,V402:80)");
		route("R502", 502, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V401)");
		route("R504", 504, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V401)");
		for (String r : new String[] {"R507", "R508", "R509"}) route(r, Integer.parseInt(r.substring(1)), "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=BH2)");
		for (String r : new String[] {"R510", "R511"}) route(r, Integer.parseInt(r.substring(1)), "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V406)");
		Files_writeDefault();
		conf("contentTemplate.cfg", "[K1]\nEnglish: your otp .*\n");
		java.nio.file.Path cfg = java.nio.file.Paths.get(home + "Gmms/GmmsConfig.properties");
		java.nio.file.Files.write(cfg, (new String(java.nio.file.Files.readAllBytes(cfg), "UTF-8") + "\nBlackholeSsid=490\n").getBytes("UTF-8"));
		try {
			start();
			Thread.sleep(800);
			Out o;
			o = send(500, "18667991226", "8618600000000", "plain"); check(o.routedTo(401), "RT-01a prefix 86: " + o);
			o = send(500, "18667991226", DST, "plain"); check(o.routedTo(402), "RT-01b longest prefix 8613 wins: " + o);
			o = send(500, "SENDA", DST, "plain"); check(o.routedTo(403), "RT-02 sender routing beats the prefix: " + o);
			o = send(500, "18667991226", DST, "your otp 1234"); check(o.routedTo(404), "RT-03a keyword routing beats the prefix: " + o);
			o = send(500, "SENDA", DST, "your otp 1234"); check(o.routedTo(403), "RT-03b sender routing beats keyword routing: " + o);
			o = send(500, "18667991226", "85212345678", "plain"); check(o.routedTo(405), "RT-06 no main route for 852: backup route: " + o);
			o = send(500, "18667991226", "8613800000099", "plain"); check(o.routedTo(405), "RT-07 number routing beats the prefix: " + o);
			o = send(500, "SENDA", "8613800000099", "plain"); check(o.routedTo(405), "RT-07b number routing beats sender routing: " + o);
			o = send(506, "18667991226", "8613800000090", "plain"); check(o.routedTo(405), "RT-07c several numbers in one group, first: " + o);
			o = send(506, "18667991226", "8613800000091", "plain"); check(o.routedTo(405), "RT-07d several numbers in one group, second: " + o);
			o = send(506, "18667991226", "8613800000092", "plain"); check(o.routedTo(402), "RT-07e same number twice: the lowest Priority wins: " + o);
			o = send(506, "18667991226", "8613800000089", "plain"); check(o.routedTo(401), "RT-07f number not listed: prefix routing: " + o);
			o = send(502, "18667991226", "8613800000090", "plain"); check(o.routedTo(401), "RT-07g number routing is per customer: another customer uses its prefix route: " + o);
			o = send(506, "18667991226", "8613800000093", "plain"); check(o.rssid == -1 && o.dr != null, "RT-07h number rule to an ssid of no channel: not routed (no other main rule is tried; no backup route here): " + o);
			java.util.Set<Integer> mix = new java.util.HashSet<>();
			for (int i = 0; i < 30; i++) { o = send(506, "18667991226", "8613800000094", "m" + i); mix.add(o.rssid); }
			check(mix.equals(new java.util.HashSet<>(java.util.Arrays.asList(402, 403))), "RT-07i split on one number, 402:50,403:50: both used: " + mix);
			o = send(502, "18667991226", "85212345678", "plain"); check(o.rssid == -1 && o.dr != null && o.acked, "RT-13 no route: failure DR, acked: " + o);
			o = send(503); check(o.routedTo(403), "RT-12 customer without a route: default route of its service type: " + o);
			int v1 = 0, v2 = 0, other = 0;
			for (int i = 0; i < 300; i++) { GmmsMessage m = msg(501, "18667991226", DST, "m" + i); com.king.gmms.messagequeue.StreamQueueManager.getInstance().produceSubmitMessage(m); }
			final int total = 300; waitFor(() -> count(401, "501_") + count(402, "501_") >= total, 60000);
			v1 = count(401, "501_"); v2 = count(402, "501_");
			check(v1 + v2 == 300 && v1 >= 30 && v1 <= 90, "RT-04 split 20:80 over 300 MTs: " + v1 + "/" + v2);
			o = send(505); final String bh = o.id;
			check(o.rssid == -1 && logLine(bh, "[CDR] type=OUT_SUBMIT status=0") != null && logLine(bh, "[CDR] type=OUT_DELI_REP status=10000") != null, "RT-16a route to a Role=blackhole channel: not sent out, CDRs as if sent and delivered: " + o);
			o = send(504); check(o.routedTo(401), "RT-16b BlackholePercent=100: first MT of a timer window still goes out (number == 1): " + o);
			o = send(504); check(o.rssid == -1 && o.inCdr == 1, "RT-16c BlackholePercent=100: next MT of the window is not sent out: " + o);
			o = send(505); check(bhDr(o, 10000, "from default"), "RT-16d neither the customer nor the blackhole channel has BlackholeDrStatusCode: DR 10000: " + o);
			o = send(507); check(bhDr(o, 10400, "from customer"), "RT-16e customer BlackholeDrStatusCode 10400 beats the channel's 10300: " + o);
			o = send(508); check(bhDr(o, 10300, "from channel 491"), "RT-16f customer without it: the blackhole channel's 10300: " + o);
			o = send(509); check(bhDr(o, 10000, "from customer ratio 100"), "RT-16g customer SMSOptionBlackholeDRSuccessRatio 100 beats the channel's code: DELIVERED: " + o);
			o = send(510); check(o.routedTo(406), "RT-16h BlackholePercent=100, first MT of the window goes out: " + o);
			o = send(510); check(bhDr(o, 10400, "from customer"), "RT-16h BlackholePercent=100, customer BlackholeDrStatusCode 10400: " + o);
			o = send(511); check(o.routedTo(406), "RT-16i BlackholePercent=100, first MT of the window goes out: " + o);
			o = send(511); check(bhDr(o, 10300, "from channel 406"), "RT-16i BlackholePercent=100, customer without it: the routed channel's 10300 (not the BlackholeSsid block): " + o);
		} catch (Throwable t) { t.printStackTrace(System.out); failures++; }
		exit();
	}
	/** a blackholed MT: not sent out, the DR to the customer has this status and the [BLACKHOLE-DR] line says where it came from */
	static boolean bhDr(Out o, int status, String from) throws Exception {
		String l = logLine(o.id, "[BLACKHOLE-DR]");
		return o.rssid == -1 && o.dr != null && o.dr.getStatusCode() == status && l != null && l.contains(from);
	}
	static int count(int rssid, String prefix) throws Exception {
		int n = 0;
		for (String k : jedis.keys("stream:mt:routed:" + rssid + ":*"))
			for (redis.clients.jedis.resps.StreamEntry e : jedis.xrange(k, (redis.clients.jedis.StreamEntryID) null, (redis.clients.jedis.StreamEntryID) null)) {
				GmmsMessage m = com.king.redis.SerializableHandler.convertRedisMssage2GmmsMessage(e.getFields().get("body"));
				if (m != null && m.getMsgID().startsWith(prefix)) n++;
			}
		return n;
	}
	static void Files_writeDefault() throws Exception {
		java.nio.file.Files.write(java.nio.file.Paths.get(home + "conf/routing/SVC_default_routingInfo.cfg"), "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V403)\n".getBytes("UTF-8"));
	}
}
