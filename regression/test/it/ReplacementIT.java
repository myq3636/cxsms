package it;

import java.nio.file.*;
import java.util.*;

import com.king.gmms.messagequeue.CoreMQMStreamConsumer;
import com.king.gmms.messagequeue.ResultStreamConsumer;
import com.king.gmms.messagequeue.StreamQueueManager;
import com.king.message.gmms.GmmsMessage;
import com.king.message.gmms.GmmsStatus;

/**
 * Replacements on the way out of Core: SMSOptionContentReplacementPolicy (customer), ReplaceContentByTemplate (routing rule,
 * contentTemplate.cfg), SMSOptionOriNumberLenControl (channel), SenderReplacement (senderReplacement.cfg, customer and
 * channel side), SMSOption*Prefix4NewMT / Prefix4DRMO, the channel's lists. What the channel's outbound stream gets.
 * The channel side ones (C, D6, prefixes, lists) lived in the internal Core->Client session of the old modules (InternalCoreEngineSession
 * sendNewMessage, f49bd6d), which stream mode never calls.
 */
public class ReplacementIT extends CoreContentIT {
	static GmmsMessage ucs2(int ossid, String sender, String recipient, String text) throws Exception {
		GmmsMessage m = msg(ossid, sender, recipient, text);
		m.setContentType(GmmsMessage.AIC_CS_UCS2);
		m.setMessageSize(text.getBytes(GmmsMessage.AIC_CS_UCS2).length);
		return m;
	}
	/** a WARN line of the Core log with every part */
	static boolean warned(String... parts) throws Exception {
		for (String l : Files.readAllLines(Paths.get(home + "log/it.log"))) {
			boolean all = l.contains("WARN");
			for (String p : parts) all &= l.contains(p);
			if (all) return true;
		}
		return false;
	}
	static String text(GmmsMessage g) { return g == null ? "none" : "[" + g.getTextContent() + "]"; }
	static boolean is(GmmsMessage g, String text) { return g != null && text.equals(g.getTextContent()); }
	/** n MTs of ossid from sender to recipient, the senders they reached channel rssid with: sender -> count */
	static Map<String, Integer> senders(int ossid, String sender, String recipient, int n, int rssid) throws Exception {
		List<GmmsMessage> sent = new ArrayList<GmmsMessage>();
		for (int i = 0; i < n; i++) {
			GmmsMessage m = msg(ossid, sender, recipient, "hi " + i);
			q.produceSubmitMessage(m);
			sent.add(m);
		}
		Map<String, Integer> out = new TreeMap<String, Integer>();
		for (GmmsMessage m : sent) {
			GmmsMessage o = out(rssid, m.getMsgID(), 1);
			out.merge(o == null ? "none" : o.getSenderAddress(), 1, Integer::sum);
		}
		return out;
	}
	/**
	 * An MT split for V832 (retry code 2500, a random sender, split by 70): part 2 fails, goes to RMQ and is sent again by
	 * MQM. It must go out as it went the first time: the same text, the same sender, not replaced again, no template failure.
	 */
	static void partRetry(String id, GmmsMessage m, int parts, boolean contentReplaced) throws Exception {
		q.produceSubmitMessage(m);
		final String mid = m.getMsgID();
		waitFor(() -> inStreams("stream:mt:routed:832:*", mid).size() >= parts, 8000);
		List<GmmsMessage> first = inStreams("stream:mt:routed:832:*", mid);
		GmmsMessage p2 = null;
		Set<String> senders = new TreeSet<String>();
		StringBuilder whole = new StringBuilder();
		for (GmmsMessage p : first) {
			senders.add(p.getSenderAddress());
			whole.append(p.getTextContent());
			if (p.getSplitStatus() == 2) p2 = p;
		}
		check(first.size() == parts && p2 != null && senders.size() == 1,
				id + "a split into " + first.size() + " parts with one sender " + senders + ": " + whole);
		if (contentReplaced) check(whole.toString().startsWith("foofoo ") && whole.toString().endsWith(" foofoo end") && p2 != null && p2.getTextContent().contains("foofoo"),
				id + "b the text replaced once before the split, part 2 has a foofoo too (replaced again it would be foofoofoofoo): part 2 [" + (p2 == null ? "" : p2.getTextContent()) + "]");
		else check(whole.toString().startsWith("your code is 1357, ") && p2 != null && !p2.getTextContent().contains("1357"),
				id + "b the template before the split, its code only in part 1: part 2 [" + (p2 == null ? "" : p2.getTextContent()) + "]");
		if (p2 == null) return;
		final String text2 = p2.getTextContent(), sender2 = p2.getSenderAddress();
		fail(p2, GmmsStatus.COMMUNICATION_ERROR);
		check(sqlSeen("INSERT", "RMQ", mid, 1), id + "c part 2 failed (2500): in RMQ");
		check(q.produceMqmSubmitMessage(fromRmq(p2, 1)), id + "d MQM sends part 2 again");
		waitFor(() -> inStreams("stream:mt:routed:832:*", mid).size() >= parts + 1, 8000);
		List<GmmsMessage> after = inStreams("stream:mt:routed:832:*", mid);
		GmmsMessage again = after.size() > parts ? after.get(after.size() - 1) : null;
		check(again != null && again.getSplitStatus() == 2 && text2.equals(again.getTextContent()) && sender2.equals(again.getSenderAddress()),
				id + "e sent again as the first time: the same text and sender " + sender2 + ": "
						+ (again == null ? "none" : "split=" + again.getSplitStatus() + " sender=" + again.getSenderAddress() + " same text=" + text2.equals(again.getTextContent())));
		check(dr(m.getOSsID(), mid, 1500) == null, id + "f no DR (no template failure 10503, nothing failed)");
	}

	/** the status of the OUT_SUBMIT CDR of a refused MT */
	static String cdrStatus(String id) throws Exception {
		waitFor(() -> !cdrLines(id, "OUT_SUBMIT").isEmpty(), 4000);
		List<String> l = cdrLines(id, "OUT_SUBMIT");
		if (l.isEmpty()) return "none";
		for (String c : new String[] { "2111", "2112", "2121", "2201" }) if (l.get(0).contains("," + c + ",")) return c;
		return "other";
	}

	public static void main(String[] a) throws Exception {
		home = System.getProperty("a2p_home");
		String retry = "SMSOptionSubmitRetryCode: 2500\nSMSOptionMTRetryPolicy: 1S,1S\n";
		StringBuilder cm = new StringBuilder();
		cm.append(cust("V801", 801, ""));
		cm.append(cust("V802", 802, "SMSOptionOriNumberLenControl: (Min=8,Max=11,Suffix=00)\n"));
		cm.append(cust("V803", 803, "SMSOptionAdvancedSenderReplacement: true\n"));
		cm.append(cust("V804", 804, "ChlMsgSplit: yes\nSMSOptionAsciiMsgSplitLen: 70\nMsgSplitLen: 70\n"));
		cm.append(cust("V807", 807, retry));
		cm.append(cust("V808", 808, ""));
		cm.append(cust("V805", 805, "SMSOptionAddOriPrefix4NewMT: 00\nSMSOptionRemoveRecPrefix4NewMT: 86\n"));
		cm.append(cust("V806", 806, "ChlMsgSplit: yes\nSMSOptionAsciiMsgSplitLen: 70\nMsgSplitLen: 70\nSMSOptionAdvancedSenderReplacement: true\n"));
		cm.append(cust("V809", 809, ""));
		cm.append(cust("V816", 816, ""));
		cm.append(cust("V817", 817, retry + "SMSOptionAddOriPrefix4NewMT: 11\n"));
		cm.append(cust("V818", 818, "SMSOptionAddOriPrefix4NewMT: 22\n"));
		cm.append(cust("V815", 815, "CustomerTypeBySender: VIP\n"));
		String randomSender = "SMSOptionReplaceOriPrefix4NewMT: 149118,855%4&62%4|2000,66%4&62%4\n";
		cm.append(cust("V819", 819, randomSender));
		cm.append(cust("V831", 831, randomSender + "ChlMsgSplit: yes\nSMSOptionAsciiMsgSplitLen: 70\nMsgSplitLen: 70\n"));
		cm.append(cust("R854", 854, ""));
		cm.append(cust("R855", 855, ""));
		cm.append(cust("R856", 856, "SMSOptionReplaceOriPrefix4NewMO: all, 149118\n"));
		cm.append(cust("V832", 832, retry + randomSender + "ChlMsgSplit: yes\nSMSOptionAsciiMsgSplitLen: 70\nMsgSplitLen: 70\n"));
		cm.append(cust("R857", 857, "SMSOptionContentReplacementPolicy: (prefix=all,value=foo:foofoo)\n"));
		cm.append(cust("R858", 858, ""));
		// Foreword of the channel
		cm.append(cust("V833", 833, retry + "Foreword: MKTPT:2034:\n"));
		cm.append(cust("V834", 834, "Foreword: FW2:\n"));
		cm.append(cust("V835", 835, "Foreword: MKTPT:2034:\nChlMsgSplit: yes\nSMSOptionAsciiMsgSplitLen: 70\nMsgSplitLen: 70\n"));
		cm.append(cust("R862", 862, "")).append(cust("R863", 863, "")).append(cust("R864", 864, ""));
		// vendorTemplateReplacement.cfg: the channel's template
		cm.append(cust("V839", 839, ""));
		cm.append(cust("R868", 868, "")).append(cust("R869", 869, ""));
		cm.append(cust("R870", 870, "SMSOptionAdvancedSenderReplacement: true\n"));
		// ExcludeOssid / ExcludeSenderAddress (docs/发送方替换排除客户设计.md 7)
		cm.append(cust("V843", 843, "SMSOptionAdvancedSenderReplacement: true\n")).append(cust("V844", 844, ""));
		cm.append(cust("R871", 871, "")).append(cust("R872", 872, "")).append(cust("R873", 873, ""));
		cm.append(cust("R874", 874, "SMSOptionAdvancedSenderReplacement: true\n"));
		cm.append(cust("R875", 875, "")).append(cust("R876", 876, ""));
		// SP: a sender pool in senderReplacement.cfg (docs/发送方替换sender池设计.md)
		cm.append(cust("V896", 896, retry + "SMSOptionAdvancedSenderReplacement: true\nChlMsgSplit: yes\nSMSOptionAsciiMsgSplitLen: 70\nMsgSplitLen: 70\n"));
		cm.append(cust("V899", 899, "SMSOptionAdvancedSenderReplacement: true\n"));
		cm.append(cust("R897", 897, "SMSOptionAdvancedSenderReplacement: true\n")).append(cust("R898", 898, "")).append(cust("R900", 900, ""));
		// VP: pass-through in vendorTemplateReplacement.cfg (docs/通道模板替换内容透传设计.md)
		cm.append(cust("V902", 902, retry)).append(cust("V903", 903, ""));
		cm.append(cust("V907", 907, "Foreword: FW:\nChlMsgSplit: yes\nSMSOptionAsciiMsgSplitLen: 70\nMsgSplitLen: 70\n"));
		cm.append(cust("R904", 904, "")).append(cust("R905", 905, "")).append(cust("R906", 906, ""));
		// RX: an HTTP channel with the sender pool and pass-through (docs/测试用例说明/替换配置与近期配置项生效检查测试 RX-11)
		cm.append("\n[V908]\nCCBSSID: 908\nA2PPlayerType: operator\nProtocol: HTTP\nChlQueue: CommonHttpClient\nChlInit: true\nChlURL: http://127.0.0.1:18080/sms\n"
				+ "SMSOptionAdvancedSenderReplacement: true\n");
		cm.append(cust("R909", 909, ""));
		// A: content replacement policy
		cm.append(cust("R810", 810, "SMSOptionContentReplacementPolicy: (prefix=all,value=foo:bar|hello^world:hi|spam|你好:您好)"
				+ ";(prefix=86,value=baz:qux|\\{@phone#(\\d+)\\}:\\{@phone#(\\d+)\\})"
				+ ";(prefix=8613,value=one:two);(prefix=852,value=hk:HKG|ab:AB)\n"));
		cm.append(cust("R811", 811, "SMSOptionContentReplacementPolicy: (prefix=all,value=price:$5|foo:bar)\n"));
		cm.append(cust("R812", 812, "SMSOptionContentReplacementPolicy: (prefix=all,value=[0-9]{6}:******)\n"));
		cm.append(cust("R813", 813, "SMSOptionContentReplacementPolicy: (prefix=all,value=LONGWORD:0123456789012345678901234567890123456789)\n"));
		cm.append(cust("R814", 814, "SMSOptionContentReplacementPolicy: (prefix=all,value=foo:foofoo)\n"));
		// the rules in the order written (a HashMap runs b1, c1, d1, e1 the other way round); the same prefix twice; \ escapes
		cm.append(cust("R760", 760, "SMSOptionContentReplacementPolicy: (prefix=all,value=b1:c1|c1:d1|d1:e1|e1:f1)\n"));
		cm.append(cust("R761", 761, "SMSOptionContentReplacementPolicy: (prefix=all,value=b1:c1|c1:d1);(prefix=all,value=d1:e1|e1:f1)\n"));
		cm.append(cust("R762", 762, "SMSOptionContentReplacementPolicy: (prefix=86,value=([\\s\\S]{6})(http):\\ CODE http|(.{5})(http):CODE http|credito:CODE|cliente:CODE)\n"));
		cm.append(cust("R763", 763, "SMSOptionContentReplacementPolicy: (prefix=all,value=foo:\\$5|bar:a\\\\b|qux:\\ Q\\ |end:E\\|zz:zz)\n"));
		// B: templates
		for (int c : new int[] { 820, 821, 822, 823, 824, 825, 827, 828, 829 }) cm.append(cust("R" + c, c, ""));
		cm.append(cust("R826", 826, "SMSOptionTemplateCodeRegex: [A-Z]{2}[0-9]{4}\n"));
		// TC: which match is the code, by country; a capturing group (docs/模板验证码指定第几次匹配设计.md)
		String[][] tc = { { "880", "" }, { "881", "SMSOptionTemplateCodeIndex:2" }, { "882", "SMSOptionTemplateCodeIndex: -1" },
				{ "883", "SMSOptionTemplateCodeIndex: -2" }, { "884", "SMSOptionTemplateCodeIndex: 3" }, { "885", "SMSOptionTemplateCodeIndex: -3" },
				{ "886", "SMSOptionTemplateCodeIndex: (prefix=62,value=2);(prefix=6281,value=-2);(prefix=all,value=1)" },
				{ "887", "SMSOptionTemplateCodeIndex: (prefix=62;63,value=2)" }, { "888", "SMSOptionTemplateCodeIndex: abc" },
				{ "889", "SMSOptionTemplateCodeIndex: (prefix=62,value=0)" }, { "890", "SMSOptionTemplateCodeRegex: kamu (\\d+)" },
				{ "891", "SMSOptionTemplateCodeRegex: (?:code|kode)\\D{0,10}(\\d{4,8})\nSMSOptionTemplateCodeIndex: -1" },
				{ "892", "SMSOptionTemplateCodeRegex: \\d{2} \\d{2}\nSMSOptionTemplateCodeIndex: 2" },
				{ "893", "SMSOptionTemplateCodeRegex: (\\d+)?x" }, { "894", "SMSOptionTemplateCodeRegex: ([0-9" },
				{ "895", "SMSOptionTemplateCodeIndex: 2" } };
		for (String[] c : tc) cm.append(cust("R" + c[0], Integer.parseInt(c[0]), c[1].isEmpty() ? "" : c[1] + "\n"));
		// C, D
		cm.append(cust("R830", 830, ""));
		cm.append(cust("R840", 840, "SMSOptionAdvancedSenderReplacement: true\n"));
		cm.append(cust("R841", 841, ""));
		cm.append(cust("R842", 842, ""));
		for (int c : new int[] { 845, 846, 847, 848, 849, 853 }) cm.append(cust("R" + c, c, ""));
		cm.append(cust("R850", 850, "SMSOptionAddOriPrefix4DRMO: 99\n"));
		cm.append(cust("R851", 851, "SMSOptionContentReplacementPolicy: (prefix=all,value=foo:foofoo)\n"));
		cm.append(cust("R852", 852, "SMSOptionContentReplacementPolicy: (prefix=all,value=([0-9]{3})[0-9]{4}:$1****)\n"));
		appendCm(cm.toString());

		for (int c : new int[] { 810, 811, 812 }) route("R" + c, c, "A2PMainRouting: (Priority=30,PhonePrefix=86;852,Relay=V801)");
		for (int c : new int[] { 760, 761, 762, 763 }) route("R" + c, c, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V801)");
		route("R813", 813, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V804)");
		route("R814", 814, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V807)", "A2PBackupRouting: (Priority=30,PhonePrefix=86,Relay=V808)");
		route("R820", 820, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V801,ReplaceContentByTemplate=T1)");
		route("R821", 821, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V801,ReplaceContentByTemplate=T2)");
		route("R822", 822, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V801,ReplaceContentByTemplate=T3)");
		route("R823", 823, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V801,ReplaceContentByTemplate=T86);(Priority=30,PhonePrefix=8613,Relay=V801,ReplaceContentByTemplate=T8613)");
		route("R824", 824, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V801,ReplaceContentByTemplate=T1);(Priority=30,PhonePrefix=8613,Relay=V801)");
		route("R825", 825, "A2PMainRouting: (Priority=30,PhonePrefix=86,Sender=SND1,Relay=V801,ReplaceContentByTemplate=T1,IsReplaceTemplateBySender=true);(Priority=31,PhonePrefix=86,Relay=V801)");
		route("R826", 826, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V801,ReplaceContentByTemplate=T1)");
		route("R827", 827, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V801,ReplaceContentByTemplate=T5)");
		route("R828", 828, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V807,ReplaceContentByTemplate=T1)", "A2PBackupRouting: (Priority=30,PhonePrefix=86,Relay=V808)");
		route("R829", 829, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V801,ReplaceContentByTemplate=T9)");
		route("R830", 830, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V802)");
		for (int c = 880; c <= 894; c++) route("R" + c, c, "A2PMainRouting: (Priority=30,PhonePrefix=86;62;63,Relay=V801,ReplaceContentByTemplate=T1)");
		route("R895", 895, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V839)");
		route("R840", 840, "A2PMainRouting: (Priority=30,PhonePrefix=86;852,Relay=V801)");
		route("R841", 841, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V801)");
		route("R842", 842, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V803)");
		route("R845", 845, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V805)");
		route("R846", 846, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V806)");
		route("R847", 847, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V809)");
		route("R848", 848, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V816)");
		route("R849", 849, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V817)", "A2PBackupRouting: (Priority=30,PhonePrefix=86,Relay=V818)");
		route("R850", 850, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V803)");
		route("R862", 862, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V833)", "A2PBackupRouting: (Priority=30,PhonePrefix=86,Relay=V834)");
		route("R863", 863, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V833)");
		route("R864", 864, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V835)");
		route("R868", 868, "A2PMainRouting: (Priority=30,PhonePrefix=86;852,Relay=V839)");
		route("R869", 869, "A2PMainRouting: (Priority=30,PhonePrefix=86;852,Relay=V839)");
		route("R870", 870, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V801)");
		for (int c = 871; c <= 873; c++) route("R" + c, c, "A2PMainRouting: (Priority=30,PhonePrefix=86;852,Relay=V843)");
		route("R874", 874, "A2PMainRouting: (Priority=30,PhonePrefix=86;852,Relay=V801)");
		for (int c = 875; c <= 876; c++) route("R" + c, c, "A2PMainRouting: (Priority=30,PhonePrefix=86;852,Relay=V844)");
		route("R851", 851, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V817)");
		route("R900", 900, "A2PMainRouting: (Priority=30,PhonePrefix=62,Relay=V896)");
		route("R904", 904, "A2PMainRouting: (Priority=30,PhonePrefix=6201;6202;6203;6204;6207;6208;6209;6210;6212;6213;6214,Relay=V902)"
				+ ";(Priority=30,PhonePrefix=6206,Relay=V903);(Priority=30,PhonePrefix=6211,Relay=V907)");
		route("R906", 906, "A2PMainRouting: (Priority=30,PhonePrefix=6208,Relay=V902)");
		route("R905", 905, "A2PMainRouting: (Priority=30,PhonePrefix=6202,Relay=V902)", "A2PBackupRouting: (Priority=30,PhonePrefix=6202,Relay=V903)");
		route("R897", 897, "A2PMainRouting: (Priority=30,PhonePrefix=62,Relay=V831)");
		route("R898", 898, "A2PMainRouting: (Priority=30,PhonePrefix=62,Relay=V896)", "A2PBackupRouting: (Priority=30,PhonePrefix=62,Relay=V899)");
		route("R909", 909, "A2PMainRouting: (Priority=30,PhonePrefix=6230,Relay=V908)");
		route("R852", 852, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V801)");
		route("R853", 853, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V815)");
		route("R854", 854, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V819)");
		route("R855", 855, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V831)");
		route("R856", 856, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V819)");
		route("R857", 857, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V832)");
		route("R858", 858, "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V832,ReplaceContentByTemplate=TL)");

		conf("contentTemplate.cfg", "[T1]\nEnglish: your code is $shortcode$ ok\nUNICODE: 验证码$shortcode$\n\n"
				+ "[T2]\nEnglish: sender tpl $shortcode$\nSender: TPLSENDER\n\n"
				+ "[T3_a]\nEnglish: pool a $shortcode$\nSender: POOLSENDER\n\n"
				+ "[T86]\nEnglish: T86 $shortcode$\n\n[T8613]\nEnglish: T8613 $shortcode$\n\n"
				+ "[T5]\nUNICODE: 只有中文$shortcode$\n\n"
				+ "[TL]\nEnglish: your code is $shortcode$, " + "w".repeat(90) + "\n\n"
				// keywords of the pass-through rules (VP): the English lines are the patterns
				+ "[MKT]\nEnglish: promo\n\n[BANK]\nEnglish: bank\n");
		final String VT844 = "[VT844]\nCCBSSID: 844\nContentReplacement: "
				+ "(PhonePrefix=86,TemplateId=T1,SenderAddress=all,Ossid=-1,Rssid=844,ExcludeOssid=875)"
				+ ";(PhonePrefix=all,TemplateId=T2,SenderAddress=all,Ossid=-1,Rssid=844,ExcludeSenderAddress=VIP1)"
				+ ";(PhonePrefix=8613,TemplateId=T86,SenderAddress=S1,Ossid=-1,Rssid=844)"
				+ ";(PhonePrefix=8613,TemplateId=T8613,SenderAddress=S1,Ossid=-1,Rssid=844)"
				+ ";(PhonePrefix=852,TemplateId=T1,SenderAddress=all,Ossid=R876,Rssid=844)\n";
		conf("vendorTemplateReplacement.cfg", "[VT839]\nCCBSSID: 839\nContentReplacement: (PhonePrefix=86,TemplateId=T1,SenderAddress=all,Ossid=-1,Rssid=839)"
				+ ";(PhonePrefix=8613,TemplateId=T86,SenderAddress=SNDX,Ossid=-1,Rssid=839);(PhonePrefix=852,TemplateId=T2,SenderAddress=all,Ossid=868,Rssid=839)\n\n" + VT844);
		final String S843 = "[S843]\nCCBSSID: 843\nSenderReplacement: "
				+ "(PhonePrefix=86,SenderAddress=OLD9,ReplaceTo=NEW9,Ossid=-1,Rssid=843,ExcludeOssid=871|872)"
				+ ";(PhonePrefix=all,SenderAddress=OLD9,ReplaceTo=ALL9,Ossid=-1,Rssid=843)"
				+ ";(PhonePrefix=86,SenderAddress=OLD9,ReplaceTo=OWN9,Ossid=872,Rssid=843)"
				+ ";(PhonePrefix=8613,SenderAddress=all,ReplaceTo=ANY13,Ossid=-1,Rssid=843,ExcludeSenderAddress=VIP1|VIP2)"
				+ ";(PhonePrefix=8613,SenderAddress=all,ReplaceTo=ANY13B,Ossid=-1,Rssid=843)"
				+ ";(PhonePrefix=852,SenderAddress=DUP,ReplaceTo=FIRST,Ossid=-1,Rssid=843)"
				+ ";(PhonePrefix=852,SenderAddress=DUP,ReplaceTo=SECOND,Ossid=-1,Rssid=843)"
				+ ";(PhonePrefix=852,SenderAddress=A1|B1,ReplaceTo=AB,Ossid=-1,Rssid=843)"
				+ ";(PhonePrefix=852,SenderAddress=A1,ReplaceTo=A,Ossid=-1,Rssid=843)"
				+ ";(PhonePrefix=86,SenderAddress=OLDX,ReplaceTo=NEWX,Ossid=872,Rssid=843,ExcludeOssid=871)"
				+ ";(PhonePrefix=86,SenderAddress=OLD10,ReplaceTo=NEW10,Ossid=R871,Rssid=843)"
				+ ";(PhonePrefix=86,SenderAddress=OLD11,ReplaceTo=NEW11,Ossid=-1,Rssid=843,ExcludeOssid=871|abc)"
				+ ";(PhonePrefix=86,SenderAddress=OLD12,ReplaceTo=NEW12,Ossid=-1,Rssid=843,ExcludeSenderAddress=OLD12)\n";
		final String S874 = "[S874]\nCCBSSID: 874\nSenderReplacement: "
				+ "(PhonePrefix=852,SenderAddress=all,ReplaceTo=C852,Ossid=-1,Rssid=-1,ExcludeOssid=874)"
				+ ";(PhonePrefix=all,SenderAddress=all,ReplaceTo=CUST,Ossid=874,Rssid=-1,ExcludeSenderAddress=KEEP)\n";
		final String S870 = "[S870]\nCCBSSID: 870\nSenderReplacement: (PhonePrefix=86,SenderAddress=OLD7,ReplaceTo=NEW7,Ossid=870,Rssid=-1)"
				+ ";(PhonePrefix=8613,SenderAddress=OLD8,ReplaceTo=NEW8,Ossid=870,Rssid=-1)\n";
		conf("senderReplacement.cfg", "[S840]\nCCBSSID: 840\nSenderReplacement: (PhonePrefix=86,SenderAddress=OLD1,ReplaceTo=NEW1,Ossid=840,Rssid=-1)"
				+ ";(PhonePrefix=8613,SenderAddress=OLD1,ReplaceTo=NEW13,Ossid=840,Rssid=-1);(PhonePrefix=all,SenderAddress=all,ReplaceTo=ALLNEW,Ossid=840,Rssid=-1)\n\n"
				+ "[S841]\nCCBSSID: 841\nSenderReplacement: (PhonePrefix=86,SenderAddress=OLD1,ReplaceTo=NEW1,Ossid=841,Rssid=-1)\n\n"
				+ "[S803]\nCCBSSID: 803\nSenderReplacement: (PhonePrefix=86,SenderAddress=OLD3,ReplaceTo=NEW3,Ossid=842,Rssid=803);(PhonePrefix=86,SenderAddress=OLD3,ReplaceTo=NEW3X,Ossid=-1,Rssid=803)\n\n"
				+ "[S806]\nCCBSSID: 806\nSenderReplacement: (PhonePrefix=86,SenderAddress=OLD6,ReplaceTo=NEW6,Ossid=-1,Rssid=806)\n\n"
				+ S870 + "\n" + S843 + "\n" + S874);
		conf("senderactiondir/809_sender_blacklist.cfg", "86:VBAD\n");
		conf("senderactiondir/815_sender_blacklist.cfg", "86:VBAD\n");
		conf("senderactiondir/816_sender_whitelist.cfg", "86:wl:VGOOD:x\n");
		conf("recipientactiondir/809_recipient_blacklist.cfg", "8613899999999\n");
		conf("contentactiondir/809_content_blacklist.cfg", "86:vendorbad\n");
		conf("senderactiondir/-1_sender_blacklist.cfg", "");
		conf("senderactiondir/-1_sender_whitelist.cfg", "");
		Path cfg = Paths.get(home + "Gmms/GmmsConfig.properties");
		Files.write(cfg, (new String(Files.readAllBytes(cfg), "UTF-8") + "\nAsyncSqlWriterEnable=false\n").getBytes("UTF-8"));
		msmFactory = RecordingStore::new;
		final String N13 = "8613812345678", N15 = "8615912345678", HK = "85212345678";
		try {
			start();
			q = StreamQueueManager.getInstance();
			ResultStreamConsumer.getInstance().start();
			CoreMQMStreamConsumer.getInstance().start();
			com.king.gmms.messagequeue.InboundDRStreamConsumer.getInstance().start();
			Thread.sleep(800);
			GmmsMessage g;

			// ================= A. SMSOptionContentReplacementPolicy =================
			g = sent(msg(810, "S", N15, "foo hello world spam end"), 801);
			check(g != null && g.getTextContent().startsWith("bar hi") && !g.getTextContent().contains("spam") && g.getTextContent().endsWith("end"),
					"CR-01 prefix=all: foo:bar, hello^world (^ is a space), spam alone is removed: " + text(g));
			g = sent(msg(810, "S", N15, "baz hk"), 801);
			check(is(g, "qux hk"), "CR-02a prefix=86: applies to 86 only: " + text(g));
			g = sent(msg(810, "S", HK, "baz hk"), 801);
			check(is(g, "baz HKG"), "CR-02b prefix=852: its own group, not 86's: " + text(g));
			g = sent(msg(810, "S", HK, "ab"), 801);
			check(is(g, "AB"), "CR-02c ab:AB, a change of case only (key and value equal ignoring case are taken as a phone pattern): " + text(g));
			g = sent(msg(810, "S", N13, "baz one"), 801);
			check(is(g, "qux two"), "CR-03 8613 number: both prefix=86 and prefix=8613 apply: " + text(g));
			g = sent(msg(810, "S", N15, "code {@phone#4} end"), 801);
			check(is(g, "code 5678 end"), "CR-04a {@phone#4}: the last 4 digits of the recipient: " + text(g));
			g = sent(msg(810, "S", N13, "code {@phone#4} end"), 801);
			check(is(g, "code 5678 end"), "CR-04b the same to 8613: prefix=8613's one:two must not change the placeholder first: " + text(g));
			g = sent(msg(810, "S", "+" + N15, "baz"), 801);
			check(is(g, "qux"), "CR-05 recipient with +: matches prefix=86: " + text(g));
			g = sent(ucs2(810, "S", N15, "你好世界"), 801);
			check(is(g, "您好世界") && g.getMessageSize() == 8, "CR-06 UCS2 text replaced, size in UCS2 bytes: " + show(g));
			g = sent(msg(812, "S", N15, "code 123456 end"), 801);
			check(is(g, "code ****** end"), "CR-07 the key is a regex: [0-9]{6}: " + text(g));
			g = sent(msg(811, "S", N15, "price foo"), 801);
			check(is(g, "$5 bar"), "CR-08 a value with $ (taken as a group reference by replaceAll): " + text(g));
			GmmsMessage lm = msg(813, "S", N15, "head LONGWORD " + "x".repeat(40));
			q.produceSubmitMessage(lm);
			final String lid = lm.getMsgID();
			waitFor(() -> inStreams("stream:mt:routed:804:*", lid).size() >= 2, 6000);
			List<GmmsMessage> lp = inStreams("stream:mt:routed:804:*", lid);
			StringBuilder lt = new StringBuilder(); for (GmmsMessage p : lp) lt.append(p.getTextContent());
			check(lp.size() == 2 && lt.toString().contains("0123456789012345678901234567890123456789"),
					"CR-09 replaced to 86 characters on a channel splitting by 70: split after the replacement: " + lp.size() + " parts");
			GmmsMessage r1 = sent(msg(814, "S", N15, "foo"), 807);
			check(is(r1, "foofoo"), "CR-10a foo:foofoo on the first send: " + text(r1));
			if (r1 != null) {
				fail(r1, GmmsStatus.COMMUNICATION_ERROR);
				GmmsMessage b1 = out(808, r1.getMsgID(), 1);
				check(is(b1, "foofoo"), "CR-10b the backup route gets it replaced once, not twice: " + text(b1));
			}
			g = sent(msg(760, "S", N15, "b1"), 801);
			check(is(g, "f1"), "CR-11a rules of a group in the order written: b1 -> c1 -> d1 -> e1 -> f1 (a HashMap gives c1): " + text(g));
			g = sent(msg(761, "S", N15, "b1"), 801);
			check(is(g, "f1"), "CR-11b prefix=all in two groups: both, the later group's rules after the earlier's: " + text(g));
			String mx = "Tu orden de entrega por 650 pesos en saldo quedo validada hoy. Evita que el sistema la cancele: entra ahora mismo y reclamala! https://cutt.ly/OyHPJ6RP";
			g = sent(msg(762, "S", N15, mx), 801);
			check(is(g, mx.replace("reclamala! http", "recla CODE http")),
					"CR-12 \\ CODE http: \\ and a space is a space (the value is trimmed), the 6 characters before http replaced: " + text(g));
			g = sent(msg(763, "S", N15, "foo bar qux end"), 801);
			check(is(g, "$5 a\\b  Q  E\\"), "CR-13 \\$5 is $5, \\\\ is \\, \\ and a space at the end of a value kept, a \\ at the end is literal: " + text(g));

			// ================= B. ReplaceContentByTemplate =================
			g = sent(msg(820, "S", N15, "your otp 1234"), 801);
			check(is(g, "your code is 1234 ok"), "TP-01 code of 4 digits into the English template: " + text(g));
			g = sent(msg(820, "S", N15, "otp 12-34"), 801);
			check(is(g, "your code is 1234 ok"), "TP-02 12-34: the - removed: " + text(g));
			g = sent(ucs2(820, "S", N15, "验证码 5678"), 801);
			check(is(g, "验证码5678") && GmmsMessage.AIC_CS_UCS2.equalsIgnoreCase(g.getContentType()) && !g.isGsm7bit(),
					"TP-03 UCS2 message: the UNICODE template, UCS2: " + show(g));
			g = sent(msg(827, "S", N15, "otp 4321"), 801);
			check(is(g, "只有中文4321") && GmmsMessage.AIC_CS_UCS2.equalsIgnoreCase(g.getContentType()),
					"TP-04 template with UNICODE only, ASCII message: the UNICODE text, UCS2: " + show(g));
			g = sent(msg(821, "S", N15, "otp 1234"), 801);
			check(is(g, "sender tpl 1234"), "TP-05a template T2: text: " + text(g));
			check(g != null && "TPLSENDER".equals(g.getSenderAddress()), "TP-05b template T2 with Sender: the sender replaced: " + (g == null ? "none" : g.getSenderAddress()));
			g = sent(msg(822, "S", N15, "otp 1234"), 801);
			check(is(g, "pool a 1234") && "POOLSENDER".equals(g.getSenderAddress()),
					"TP-06 T3 not a template, T3_a is: taken from the pool, with its sender: " + show(g));
			g = sent(msg(823, "S", N13, "otp 1234"), 801);
			GmmsMessage g2 = sent(msg(823, "S", N15, "otp 1234"), 801);
			check(is(g, "T8613 1234") && is(g2, "T86 1234"), "TP-07 rules 86 (T86) and 8613 (T8613): the template of the rule that routed it: " + text(g) + " " + text(g2));
			g = sent(msg(824, "S", N13, "otp 1234"), 801);
			check(is(g, "otp 1234"), "TP-08 8613 routed by the rule without a template (86 has one, same channel): not replaced: " + text(g));
			g = sent(msg(825, "SND1", N15, "otp 1234"), 801);
			g2 = sent(msg(825, "SND2", N15, "otp 1234"), 801);
			check(is(g, "your code is 1234 ok") && is(g2, "otp 1234"), "TP-09 IsReplaceTemplateBySender, Sender=SND1: SND1 replaced, SND2 not: " + text(g) + " " + text(g2));
			g = sent(msg(826, "S", N15, "ref AB1234 x"), 801);
			check(is(g, "your code is AB1234 ok"), "TP-10 SMSOptionTemplateCodeRegex [A-Z]{2}[0-9]{4}: " + text(g));
			GmmsMessage t1 = sent(msg(828, "S", N15, "otp 2468"), 807);
			check(is(t1, "your code is 2468 ok"), "TP-11a primary channel with the template: replaced: " + text(t1));
			if (t1 != null) {
				fail(t1, GmmsStatus.COMMUNICATION_ERROR);
				GmmsMessage tb = out(808, t1.getMsgID(), 1);
				check(is(tb, "otp 2468"), "TP-11b backup route without a template: the customer's text: " + text(tb));
			}
			GmmsMessage nt = msg(829, "S", N15, "otp 1357");
			q.produceSubmitMessage(nt);
			String d = drOf(829, nt.getMsgID());
			check(out(801, nt.getMsgID(), 1) == null && String.valueOf(GmmsStatus.REJECT_TEMPLATE_ERROR.getCode()).equals(d),
					"TP-12 template T9 in no file: not sent, DR " + d);

			// ---- which match is the code (SMSOptionTemplateCodeIndex), by country; a capturing group ----
			final String WS = "WeSing 15633 adalah kode verifikasi WeSing kamu 1234455.", ID = "6285712345678", ID81 = "6281312345678";
			String[][] codes = {
				{ "TC-01 not set: the first match, as before", "880", N15, WS, "15633" },
				{ "TC-02 index 2", "881", ID, WS, "1234455" },
				{ "TC-03 index -1: the last", "882", ID, WS, "1234455" },
				{ "TC-04 index -2", "883", ID, WS, "15633" },
				{ "TC-05 index 3, only 2 matches: the first", "884", ID, WS, "15633" },
				{ "TC-06 index -3, only 2 matches: the first", "885", ID, WS, "15633" },
				{ "TC-08a by country: 62 -> 2", "886", ID, WS, "1234455" },
				{ "TC-09 by country: 6281 (longest prefix) -> -2", "886", ID81, WS, "15633" },
				{ "TC-08b by country: 86 -> all = 1", "886", N15, WS, "15633" },
				{ "TC-08c prefix=62;63: 63", "887", "6391712345678", WS, "1234455" },
				{ "TC-10 no rule for 86 and no all: 1", "887", N15, WS, "15633" },
				{ "TC-11a index abc: not used, 1", "888", ID, WS, "15633" },
				{ "TC-11b index 0: not used, 1", "889", ID, WS, "15633" },
				{ "TC-12 regex with a capturing group: kamu (\\d+)", "890", ID, WS, "1234455" },
				{ "TC-13 capturing group and index -1", "891", ID, "code 1111, kode 2222", "2222" },
				{ "TC-14 regex without a group, index 2, spaces removed", "892", ID, "order 11 22, code 33 44", "3344" },
				{ "TC-15 a match whose group is empty does not count", "893", ID, "ax 12x", "12" },
				{ "TC-16 a regex that does not compile: the default", "894", ID, WS, "15633" },
				{ "TC-19 index 2, 400-800 is one match", "881", ID, "id 400-800, code 5678", "5678" },
			};
			for (String[] c : codes) {
				g = sent(msg(Integer.parseInt(c[1]), "S", c[2], c[3]), 801);
				check(is(g, "your code is " + c[4] + " ok"), c[0] + ": " + text(g));
			}
			GmmsMessage none = msg(881, "S", ID, "hello there");
			q.produceSubmitMessage(none);
			String dn = drOf(881, none.getMsgID());
			check(out(801, none.getMsgID(), 1) == null && dn != null, "TC-07 index 2, no match at all: not sent, a DR " + dn);
			g = sent(msg(895, "S", N15, WS), 839);
			check(is(g, "your code is 1234455 ok"), "TC-17 the channel's template (vendorTemplateReplacement.cfg) takes the customer's index 2 too: " + text(g));
			java.nio.file.Path cmf = java.nio.file.Paths.get(home + "conf/cm.cfg");
			java.nio.file.Files.write(cmf, new String(java.nio.file.Files.readAllBytes(cmf), "UTF-8").replace("SMSOptionTemplateCodeIndex:2\n", "SMSOptionTemplateCodeIndex:1\n").getBytes("UTF-8"));
			jedis.publish("channel:gmms:control", "RELOAD_CUSTOMER");
			Thread.sleep(2500);
			g = sent(msg(881, "S", ID, WS), 801);
			check(is(g, "your code is 15633 ok"), "TC-18 index changed to 1, RELOAD_CUSTOMER: the first match: " + text(g));

			// ================= C. SMSOptionOriNumberLenControl (channel V802: Min 8, Max 11, Suffix 00) =================
			g = sent(msg(830, "1234567", N15, "hi"), 802);
			check(g != null && "123456700".equals(g.getSenderAddress()), "OL-01 7 digits, under Min 8: Suffix 00 appended: " + (g == null ? "none" : g.getSenderAddress()));
			g = sent(msg(830, "123456789012", N15, "hi"), 802);
			check(g != null && "12345678901".equals(g.getSenderAddress()), "OL-02 12 digits, over Max 11: cut to 11: " + (g == null ? "none" : g.getSenderAddress()));
			g = sent(msg(830, "12345678", N15, "hi"), 802);
			check(g != null && "12345678".equals(g.getSenderAddress()), "OL-03 8 digits: unchanged: " + (g == null ? "none" : g.getSenderAddress()));
			g = sent(msg(830, "ABC", N15, "hi"), 802);
			check(g != null && "ABC00".equals(g.getSenderAddress()), "OL-05 alphanumeric ABC: Suffix appended too: " + (g == null ? "none" : g.getSenderAddress()));
			g = sent(msg(841, "ABC", N15, "hi"), 801);
			check(g != null && "ABC".equals(g.getSenderAddress()), "OL-04 a channel without the option: unchanged");

			// ================= D. sender and recipient replacement =================
			g = sent(msg(840, "OLD1", N13, "hi"), 801);
			check(g != null && "NEW13".equals(g.getSenderAddress()), "SR-01 SenderReplacement, customer side: 8613 is the longest prefix: " + (g == null ? "none" : g.getSenderAddress()));
			g = sent(msg(840, "OLD1", N15, "hi"), 801);
			check(g != null && "NEW1".equals(g.getSenderAddress()), "SR-02 8615: PhonePrefix=86: " + (g == null ? "none" : g.getSenderAddress()));
			g = sent(msg(840, "OTHER", HK, "hi"), 801);
			check(g != null && "ALLNEW".equals(g.getSenderAddress()), "SR-03 852, another sender: PhonePrefix=all, SenderAddress=all: " + (g == null ? "none" : g.getSenderAddress()));
			g = sent(msg(840, "OTHER", N15, "hi"), 801);
			check(g != null && "ALLNEW".equals(g.getSenderAddress()), "SR-04 86 but no rule for this sender: falls to PhonePrefix=all: " + (g == null ? "none" : g.getSenderAddress()));
			g = sent(msg(841, "OLD1", N15, "hi"), 801);
			check(g != null && "OLD1".equals(g.getSenderAddress()), "SR-05 the customer without SMSOptionAdvancedSenderReplacement: not replaced");
			g = sent(msg(842, "OLD3", N15, "hi"), 803);
			check(g != null && "NEW3".equals(g.getSenderAddress()), "SR-06 SenderReplacement, channel side (V803 SMSOptionAdvancedSenderReplacement, Ossid=842,Rssid=803): " + (g == null ? "none" : g.getSenderAddress()));
			g = sent(msg(842, "OTHER", N15, "hi"), 803);
			check(g != null && "OTHER".equals(g.getSenderAddress()), "SR-06b channel side, no rule for this sender: unchanged: " + (g == null ? "none" : g.getSenderAddress()));
			g = sent(msg(850, "OLD3", N15, "hi"), 803);
			check(g != null && "NEW3X".equals(g.getSenderAddress()), "SR-06c channel side, Ossid=-1: for any customer: " + (g == null ? "none" : g.getSenderAddress()));

			// ---- Prefix4NewMT of the channel (V805: AddOri 00, RemoveRec 86) ----
			g = sent(msg(845, "12345", N15, "hi"), 805);
			check(g != null && "0012345".equals(g.getSenderAddress()) && "15912345678".equals(g.getRecipientAddress()),
					"PX-01 SMSOptionAddOriPrefix4NewMT 00, SMSOptionRemoveRecPrefix4NewMT 86: " + (g == null ? "none" : g.getSenderAddress() + " " + g.getRecipientAddress()));

			// ---- long SMS: every part with the same sender (V806 splits by 70, its SenderReplacement OLD6 -> NEW6) ----
			GmmsMessage ls = msg(846, "OLD6", N15, "y".repeat(150));
			q.produceSubmitMessage(ls);
			final String lsid = ls.getMsgID();
			waitFor(() -> inStreams("stream:mt:routed:806:*", lsid).size() >= 3, 6000);
			List<GmmsMessage> lsp = inStreams("stream:mt:routed:806:*", lsid);
			boolean same = lsp.size() >= 3;
			for (GmmsMessage p : lsp) same &= "NEW6".equals(p.getSenderAddress());
			check(same, "LS-01 3 parts, each with the channel's sender NEW6: " + lsp.size() + " parts");

			// ---- the channel's lists (V809), whitelist (V816), a VIP channel (V815) ----
			GmmsMessage lb = msg(847, "VBAD", N15, "hi");
			q.produceSubmitMessage(lb);
			check(out(809, lb.getMsgID(), 1) == null && "2111".equals(cdrStatus(lb.getMsgID())), "LT-01 sender on the channel's blacklist: not sent, 2111: " + cdrStatus(lb.getMsgID()));
			GmmsMessage lr = msg(847, "S", "8613899999999", "hi");
			q.produceSubmitMessage(lr);
			check(out(809, lr.getMsgID(), 1) == null && "2121".equals(cdrStatus(lr.getMsgID())), "LT-02 recipient on the channel's blacklist: 2121: " + cdrStatus(lr.getMsgID()));
			GmmsMessage lc = msg(847, "S", N15, "a vendorbad text");
			q.produceSubmitMessage(lc);
			check(out(809, lc.getMsgID(), 1) == null && "2201".equals(cdrStatus(lc.getMsgID())), "LT-03 content on the channel's blacklist: 2201: " + cdrStatus(lc.getMsgID()));
			g = sent(msg(847, "S", N15, "fine"), 809);
			check(g != null, "LT-04 nothing listed: sent");
			GmmsMessage lw = msg(848, "OTHER", N15, "hi");
			q.produceSubmitMessage(lw);
			check(out(816, lw.getMsgID(), 1) == null && "2112".equals(cdrStatus(lw.getMsgID())), "LT-05 channel's whitelist (V816) without this sender: 2112: " + cdrStatus(lw.getMsgID()));
			g = sent(msg(848, "VGOOD", N15, "hi"), 816);
			check(g != null, "LT-06 sender on the channel's whitelist: sent");
			g = sent(msg(853, "VBAD", N15, "hi"), 815);
			check(g != null, "LT-07 a VIP channel (CustomerTypeBySender: VIP): its sender lists not checked: sent");

			// ---- a backup channel and a retry start from the sender before the channel's steps ----
			GmmsMessage bk = sent(msg(849, "S", N15, "hi"), 817);
			check(bk != null && "11S".equals(bk.getSenderAddress()), "RB-01 main channel V817 (AddOri 11): " + (bk == null ? "none" : bk.getSenderAddress()));
			if (bk != null) {
				fail(bk, GmmsStatus.COMMUNICATION_ERROR);
				GmmsMessage b2 = out(818, bk.getMsgID(), 1);
				check(b2 != null && "22S".equals(b2.getSenderAddress()), "RB-02 backup channel V818 (AddOri 22): 22S, not 2211S: " + (b2 == null ? "none" : b2.getSenderAddress()));
			}
			GmmsMessage rq = sent(msg(851, "S", N15, "foo"), 817);
			check(rq != null && "11S".equals(rq.getSenderAddress()) && is(rq, "foofoo"), "RB-03 first send: 11S, foofoo: " + show(rq));
			if (rq != null) {
				fail(rq, GmmsStatus.COMMUNICATION_ERROR);
				sqlSeen("INSERT", "RMQ", rq.getMsgID(), 1);
				q.produceMqmSubmitMessage(fromRmq(rq, 1));
				GmmsMessage r2 = out(817, rq.getMsgID(), 2);
				check(r2 != null && "11S".equals(r2.getSenderAddress()) && is(r2, "foofoo"), "RB-04 retried from RMQ: the same 11S, foofoo (not 1111S, foofoofoofoo): " + show(r2));
			}

			// ---- the customer's DR gets the customer's sender back, then its Prefix4DRMO ----
			GmmsMessage dm = sent(msg(850, "OLD3", N15, "hi"), 803);
			if (dm != null) {
				CoreDrBizIT.accept(dm);
				CoreDrBizIT.vendorDr(dm, GmmsStatus.DELIVERED);
				GmmsMessage dd = dr(850, dm.getMsgID(), 6000);
				check(dd != null && "99OLD3".equals(dd.getSenderAddress()), "DR-01 sent as NEW3X; the DR: the customer's OLD3 back, SMSOptionAddOriPrefix4DRMO 99: " + (dd == null ? "none" : dd.getSenderAddress()));
			} else check(false, "DR-01 not sent");

			// ---- a random sender of the channel: SMSOptionReplaceOriPrefix4NewMT 149118,855%4&62%4|2000,66%4&62%4 ----
			java.util.regex.Pattern r149 = java.util.regex.Pattern.compile("855\\d{4}|62\\d{4}"), r2000 = java.util.regex.Pattern.compile("66\\d{4}|62\\d{4}");
			Set<String> seen = new TreeSet<String>();
			boolean inRange = true;
			for (int i = 0; i < 12; i++) {
				g = sent(msg(854, "1491180" + i, N15, "hi"), 819);
				String snd = g == null ? "none" : g.getSenderAddress();
				inRange &= r149.matcher(snd).matches();
				seen.add(snd);
			}
			check(inRange, "RP-01 sender 149118…: a number of 855xxxx or 62xxxx, 12 sends: " + seen);
			check(seen.size() > 1, "RP-02 a new number each time (dynamic): " + seen.size() + " different of 12");
			g = sent(msg(854, "2000123", N15, "hi"), 819);
			check(g != null && r2000.matcher(g.getSenderAddress()).matches(), "RP-03 sender 2000…: 66xxxx or 62xxxx: " + (g == null ? "none" : g.getSenderAddress()));
			g = sent(msg(854, "9999", N15, "hi"), 819);
			check(g != null && "9999".equals(g.getSenderAddress()), "RP-04 a sender of neither prefix: unchanged: " + (g == null ? "none" : g.getSenderAddress()));
			GmmsMessage ex = sent(msg(856, "ABC", N15, "hi"), 819);
			check(ex != null && r149.matcher(ex.getSenderAddress()).matches(),
					"RP-05 customer SMSOptionReplaceOriPrefix4NewMO all,149118, then the channel's random number: ABC -> 149118 -> " + (ex == null ? "none" : ex.getSenderAddress()));
			if (ex != null) {
				CoreDrBizIT.accept(ex);
				CoreDrBizIT.vendorDr(ex, GmmsStatus.DELIVERED);
				GmmsMessage exd = dr(856, ex.getMsgID(), 6000);
				check(exd != null && "ABC".equals(exd.getSenderAddress()), "RP-06 the customer's DR: its own ABC: " + (exd == null ? "none" : exd.getSenderAddress()));
			}
			GmmsMessage lr6 = msg(855, "149118", N15, "z".repeat(150));
			q.produceSubmitMessage(lr6);
			final String lrid = lr6.getMsgID();
			waitFor(() -> inStreams("stream:mt:routed:831:*", lrid).size() >= 3, 6000);
			List<GmmsMessage> lrp = inStreams("stream:mt:routed:831:*", lrid);
			Set<String> lrs = new TreeSet<String>();
			for (GmmsMessage p : lrp) lrs.add(p.getSenderAddress());
			check(lrp.size() == 3 && lrs.size() == 1 && r149.matcher(lrs.iterator().next()).matches(),
					"RP-07 long SMS of 150 characters, the channel splits by 70: 3 parts, one random number for all: " + lrp.size() + " parts " + lrs);

			String ref = "R" + (System.currentTimeMillis() % 100000);
			List<String> segIds = new ArrayList<String>();
			for (int i = 1; i <= 3; i++) {
				GmmsMessage sg = msg(855, "149118", N13, "s" + i + "x".repeat(58));
				sg.setSarMsgRefNum(ref);
				sg.setSarTotalSegments(3);
				sg.setSarSegmentSeqNum(i);
				segIds.add(sg.getMsgID());
				q.produceSubmitMessage(sg);
			}
			waitFor(() -> { int n = 0; for (String k : jedis.keys("stream:mt:routed:831:*")) for (redis.clients.jedis.resps.StreamEntry e : jedis.xrange(k, (redis.clients.jedis.StreamEntryID) null, (redis.clients.jedis.StreamEntryID) null)) { GmmsMessage m = com.king.redis.SerializableHandler.convertRedisMssage2GmmsMessage(e.getFields().get("body")); if (m != null && N13.equals(m.getRecipientAddress()) && m.getTextContent() != null && m.getTextContent().contains("x")) n++; } return n >= 3; }, 8000);
			Set<String> sgs = new TreeSet<String>();
			int sgParts = 0;
			for (String k : jedis.keys("stream:mt:routed:831:*"))
				for (redis.clients.jedis.resps.StreamEntry e : jedis.xrange(k, (redis.clients.jedis.StreamEntryID) null, (redis.clients.jedis.StreamEntryID) null)) {
					GmmsMessage m = com.king.redis.SerializableHandler.convertRedisMssage2GmmsMessage(e.getFields().get("body"));
					if (m != null && N13.equals(m.getRecipientAddress())) { sgParts++; sgs.add(m.getSenderAddress()); }
				}
			check(sgParts == 3 && sgs.size() == 1 && r149.matcher(sgs.iterator().next()).matches(),
					"RP-08 3 segments from the customer, put together (180 characters) and split by 70 again: 3 parts, one random number: " + sgParts + " parts " + sgs);

			// ---- a part already split, retried from RMQ: sent as it was the first time ----
			partRetry("PR-01", msg(857, "149118", N15, "foo " + "v".repeat(70) + " foo end"), 2, true);
			partRetry("PR-02", msg(858, "149118", N15, "otp 1357"), 2, false);

			// ---- Foreword of the channel: in front of the text sent to it ----
			GmmsMessage fw = sent(msg(862, "S", N15, "abc"), 833);
			check(is(fw, "MKTPT:2034:abc"), "FW-01 Foreword: MKTPT:2034: on V833: " + text(fw));
			if (fw != null) {
				fail(fw, GmmsStatus.COMMUNICATION_ERROR);
				GmmsMessage f2 = out(834, fw.getMsgID(), 1);
				check(is(f2, "FW2:abc"), "FW-02 failed, backup channel V834 (Foreword FW2:): its own Foreword on the customer's text: " + text(f2));
			}
			GmmsMessage fr = sent(msg(863, "S", N15, "abc"), 833);
			if (fr != null) {
				fail(fr, GmmsStatus.COMMUNICATION_ERROR);
				sqlSeen("INSERT", "RMQ", fr.getMsgID(), 1);
				q.produceMqmSubmitMessage(fromRmq(fr, 1));
				GmmsMessage f3 = out(833, fr.getMsgID(), 2);
				check(is(f3, "MKTPT:2034:abc"), "FW-03 retried from RMQ on V833: the Foreword once, as the first time: " + text(f3));
			}
			GmmsMessage fl = msg(864, "S", N15, "w".repeat(150));
			q.produceSubmitMessage(fl);
			final String flid = fl.getMsgID();
			waitFor(() -> inStreams("stream:mt:routed:835:*", flid).size() >= 3, 8000);
			StringBuilder whole = new StringBuilder(); int fwParts = 0;
			for (GmmsMessage p : inStreams("stream:mt:routed:835:*", flid)) { whole.append(p.getTextContent()); if (p.getTextContent().startsWith("MKTPT")) fwParts++; }
			check(whole.toString().equals("MKTPT:2034:" + "w".repeat(150)) && fwParts == 1,
					"FW-04 a long text: the Foreword once in front of the whole text, then split: " + whole.length() + " characters, parts starting with it " + fwParts);

			// ---- vendorTemplateReplacement.cfg: the channel's template on the customer's text ----
			g = sent(msg(869, "S", N15, "otp 1234"), 839);
			check(is(g, "your code is 1234 ok"), "VT-01 86, SenderAddress=all, Ossid=-1: template T1: " + text(g));
			g = sent(msg(869, "SNDX", N13, "otp 1234"), 839);
			check(is(g, "T86 1234"), "VT-02 8613 and sender SNDX: the 8613 rule, T86: " + text(g));
			g = sent(msg(869, "OTHER", N13, "otp 1234"), 839);
			check(is(g, "your code is 1234 ok"), "VT-03 8613, another sender: not the 8613 rule, the 86 rule (T1): " + text(g));
			g = sent(msg(868, "S", HK, "otp 1234"), 839);
			check(is(g, "sender tpl 1234") && g != null && "TPLSENDER".equals(g.getSenderAddress()),
					"VT-04 852 rule with Ossid=868, from R868: T2, its Sender: " + show(g));
			g = sent(msg(869, "S", HK, "otp 1234"), 839);
			check(is(g, "otp 1234"), "VT-05 852 from R869 (the rule is for 868 only): not replaced: " + text(g));
			GmmsMessage vn = msg(869, "S", N15, "hello");
			q.produceSubmitMessage(vn);
			String vd = drOf(869, vn.getMsgID());
			check(out(839, vn.getMsgID(), 1) == null && String.valueOf(GmmsStatus.REJECT_TEMPLATE_ERROR.getCode()).equals(vd),
					"VT-06 no code in the text: not sent, DR " + vd);
			// ---- ExcludeOssid / ExcludeSenderAddress in vendorTemplateReplacement.cfg (V844) ----
			g = sent(msg(876, "S", N15, "otp 1234"), 844);
			check(is(g, "your code is 1234 ok"), "VT-11 R876, 86: rule 1 (T1): " + text(g));
			g = sent(msg(875, "S", N15, "otp 1234"), 844);
			check(is(g, "sender tpl 1234") && "TPLSENDER".equals(g.getSenderAddress()), "VT-12 R875 excluded from rule 1: rule 2 (all, T2): " + show(g));
			g = sent(msg(875, "VIP1", N15, "otp 1234"), 844);
			check(is(g, "otp 1234"), "VT-13 R875 excluded from rule 1, VIP1 excluded from rule 2: not replaced: " + text(g));
			g = sent(msg(876, "S1", N13, "otp 1234"), 844);
			check(is(g, "T86 1234") && warned("[VT844]", "T8613", "never used"), "VT-14 rules 3 and 4 the same: the first (T86), a WARN: " + text(g));
			g = sent(msg(876, "VIP1", HK, "otp 1234"), 844);
			check(is(g, "otp 1234") && warned("[VT844]", "R876", "not names"), "VT-15 rule 5 (Ossid=R876) dropped with a WARN; rule 2 excludes VIP1: " + text(g));

			// vendorContentRP -a: RELOAD_VENDOR_REPLACE
			conf("vendorTemplateReplacement.cfg", "[VT839]\nCCBSSID: 839\nContentReplacement: (PhonePrefix=86,TemplateId=T2,SenderAddress=all,Ossid=-1,Rssid=839)\n");
			jedis.publish("channel:gmms:control", "RELOAD_VENDOR_REPLACE");
			Thread.sleep(1500);
			g = sent(msg(869, "S", N15, "otp 1234"), 839);
			check(is(g, "sender tpl 1234"), "VT-07 the file changed (86: T2), RELOAD_VENDOR_REPLACE: the new template: " + text(g));
			g = sent(msg(869, "SNDX", N13, "otp 1234"), 839);
			check(is(g, "sender tpl 1234"), "VT-08 the 8613 rule removed by the reload: the 86 rule: " + text(g));
			java.nio.file.Files.deleteIfExists(java.nio.file.Paths.get(home + "conf/vendorTemplateReplacement.cfg"));
			jedis.publish("channel:gmms:control", "RELOAD_VENDOR_REPLACE");
			Thread.sleep(1500);
			g = sent(msg(869, "S", N15, "otp 1234"), 839);
			check(is(g, "sender tpl 1234"), "VT-10 the file cannot be read (deleted), RELOAD_VENDOR_REPLACE: the rules in use kept: " + text(g));
			conf("vendorTemplateReplacement.cfg", "");
			jedis.publish("channel:gmms:control", "RELOAD_VENDOR_REPLACE");
			Thread.sleep(1500);
			g = sent(msg(869, "S", N15, "otp 1234"), 839);
			check(is(g, "otp 1234"), "VT-09 every rule removed from the file, RELOAD_VENDOR_REPLACE: not replaced any more: " + text(g));

			// ---- $1 still a group reference ----
			g = sent(msg(852, "S", N15, "call 1234567 now"), 801);
			check(is(g, "call 123**** now"), "CR-08b ([0-9]{3})[0-9]{4}:$1****: the group reference works: " + text(g));

			// ---- ExcludeOssid / ExcludeSenderAddress in senderReplacement.cfg, channel side (V843) ----
			String[][] sr = {
				{ "SR-14", "873", N15, "OLD9", "NEW9", "not excluded: rule 1" },
				{ "SR-15", "871", N15, "OLD9", "ALL9", "excluded from rule 1: on to the all rule 2" },
				{ "SR-16", "872", N15, "OLD9", "OWN9", "its own rule 3 before the Ossid=-1 rules" },
				{ "SR-17", "871", HK, "OLD9", "ALL9", "852: only rule 2" },
				{ "SR-18", "873", N13, "OTHER", "ANY13", "8613, SenderAddress=all: rule 4" },
				{ "SR-19", "873", N13, "VIP1", "ANY13B", "VIP1 excluded from rule 4: rule 5" },
				{ "SR-20", "873", N13, "OLD9", "ANY13", "the all rule of 8613 before the OLD9 rule of 86" },
				{ "SR-21", "873", HK, "DUP", "FIRST", "rules 6 and 7 the same: the first" },
				{ "SR-22", "873", HK, "A1", "AB", "A1 in rules 8 and 9: the first written" },
				{ "SR-23", "872", N15, "OLDX", "NEWX", "ExcludeOssid of an Ossid=872 rule ignored" },
				{ "SR-24", "871", N15, "OLD10", "OLD10", "Ossid=R871 (a name): the rule dropped" },
				{ "SR-25a", "871", N15, "OLD11", "OLD11", "ExcludeOssid=871|abc: 871 still excluded" },
				{ "SR-25b", "873", N15, "OLD11", "NEW11", "ExcludeOssid=871|abc: 873 not" },
				{ "SR-26", "873", N15, "OLD12", "NEW12", "ExcludeSenderAddress of a SenderAddress=OLD12 rule ignored" } };
			for (String[] c : sr) {
				g = sent(msg(Integer.parseInt(c[1]), c[3], c[2], "hi"), 843);
				check(g != null && c[4].equals(g.getSenderAddress()), c[0] + " R" + c[1] + " " + c[2] + " " + c[3] + ": " + c[5] + ": " + (g == null ? "none" : g.getSenderAddress()));
			}
			check(warned("[S843]", "SECOND", "never used"), "SR-21w a WARN for rule 7");
			check(warned("[S843]", "OLDX", "ExcludeOssid ignored"), "SR-23w a WARN for rule 10");
			check(warned("[S843]", "R871", "not names"), "SR-24w a WARN for rule 11");
			check(warned("[S843]", "OLD11", "ExcludeOssid abc ignored"), "SR-25w a WARN for abc");
			check(warned("[S843]", "OLD12", "ExcludeSenderAddress ignored"), "SR-26w a WARN for rule 13");
			// customer side (R874, its own block S874)
			g = sent(msg(874, "S", N15, "hi"), 801);
			check(g != null && "CUST".equals(g.getSenderAddress()), "SR-27 customer side, rule 2: " + (g == null ? "none" : g.getSenderAddress()));
			g = sent(msg(874, "KEEP", N15, "hi"), 801);
			check(g != null && "KEEP".equals(g.getSenderAddress()), "SR-28 KEEP excluded from rule 2: not replaced: " + (g == null ? "none" : g.getSenderAddress()));
			g = sent(msg(874, "S", HK, "hi"), 801);
			check(g != null && "C852".equals(g.getSenderAddress()) && warned("[S874]", "C852", "ExcludeOssid ignored"),
					"SR-29 ExcludeOssid in a customer's block ignored (a WARN): rule 1: " + (g == null ? "none" : g.getSenderAddress()));

			// ---- senderReplacement.cfg: back to a shorter prefix; RELOAD_PHONE_PREFIX (senderReplacement -a); last: it rewrites the file ----
			g = sent(msg(870, "OLD8", N13, "hi"), 801);
			check(g != null && "NEW8".equals(g.getSenderAddress()), "SR-07 8613, OLD8: the 8613 rule: " + (g == null ? "none" : g.getSenderAddress()));
			g = sent(msg(870, "OLD7", N13, "hi"), 801);
			check(g != null && "NEW7".equals(g.getSenderAddress()), "SR-08 8613, OLD7 (only the 86 rule has it): back to 86: " + (g == null ? "none" : g.getSenderAddress()));
			conf("senderReplacement.cfg", "[S870]\nCCBSSID: 870\nSenderReplacement: (PhonePrefix=86,SenderAddress=OLD7,ReplaceTo=NEW7B,Ossid=870,Rssid=-1)\n");
			jedis.publish("channel:gmms:control", "RELOAD_PHONE_PREFIX");
			Thread.sleep(1500);
			g = sent(msg(870, "OLD7", N15, "hi"), 801);
			check(g != null && "NEW7B".equals(g.getSenderAddress()), "SR-09 the file changed (OLD7 -> NEW7B), RELOAD_PHONE_PREFIX: " + (g == null ? "none" : g.getSenderAddress()));
			g = sent(msg(870, "OLD8", N13, "hi"), 801);
			check(g != null && "OLD8".equals(g.getSenderAddress()), "SR-10 the 8613 rule removed by the reload: not replaced: " + (g == null ? "none" : g.getSenderAddress()));
			g = sent(msg(840, "OLD1", N15, "hi"), 801);
			check(g != null && "OLD1".equals(g.getSenderAddress()), "SR-11 block S840 removed from the file: R840 not replaced any more: " + (g == null ? "none" : g.getSenderAddress()));
			java.nio.file.Files.deleteIfExists(java.nio.file.Paths.get(home + "conf/senderReplacement.cfg"));
			jedis.publish("channel:gmms:control", "RELOAD_PHONE_PREFIX");
			Thread.sleep(1500);
			g = sent(msg(870, "OLD7", N15, "hi"), 801);
			check(g != null && "NEW7B".equals(g.getSenderAddress()), "SR-12 the file cannot be read (deleted): the rules in use kept: " + (g == null ? "none" : g.getSenderAddress()));
			check(warned("not loaded, the sender replacement rules in use are kept"), "SR-12w the file cannot be read: a WARN, the rules in use kept");
			conf("senderReplacement.cfg", "");
			jedis.publish("channel:gmms:control", "RELOAD_PHONE_PREFIX");
			Thread.sleep(1500);
			g = sent(msg(870, "OLD7", N15, "hi"), 801);
			check(g != null && "OLD7".equals(g.getSenderAddress()), "SR-13 every rule removed from the file: not replaced any more: " + (g == null ? "none" : g.getSenderAddress()));
			conf("senderReplacement.cfg", S843.replace("ExcludeOssid=871|872", "ExcludeOssid=872"));
			jedis.publish("channel:gmms:control", "RELOAD_PHONE_PREFIX");
			Thread.sleep(1500);
			g = sent(msg(871, "OLD9", N15, "hi"), 843);
			check(g != null && "NEW9".equals(g.getSenderAddress()), "SR-30 ExcludeOssid of rule 1 changed to 872, senderReplacement -a: R871 not excluded any more: " + (g == null ? "none" : g.getSenderAddress()));
			conf("vendorTemplateReplacement.cfg", VT844.replace(",ExcludeOssid=875", ""));
			jedis.publish("channel:gmms:control", "RELOAD_VENDOR_REPLACE");
			Thread.sleep(1500);
			g = sent(msg(875, "S", N15, "otp 1234"), 844);
			check(is(g, "your code is 1234 ok"), "VT-16 ExcludeOssid of rule 1 removed, vendorContentRP -a: R875 gets T1: " + text(g));

			// ================= SP. a sender pool in senderReplacement.cfg (docs/发送方替换sender池设计.md) =================
			final String SP = "[S896]\nCCBSSID: 896\nSenderReplacement: (PhonePrefix=6201,SenderAddress=all,ReplaceTo=NEW1,Ossid=-1,Rssid=896)"
					+ ";(PhonePrefix=6202,SenderAddress=all,ReplaceTo=A|B|C,Ossid=-1,Rssid=896)"
					+ ";(PhonePrefix=6203,SenderAddress=all,ReplaceTo=A:90|B:10,Ossid=-1,Rssid=896)"
					+ ";(PhonePrefix=6204,SenderAddress=all,ReplaceTo=855%4|BANKA,Ossid=-1,Rssid=896)"
					+ ";(PhonePrefix=6205,SenderAddress=all,ReplaceTo=X|Y|Z,Ossid=-1,Rssid=896,PoolMode=recipient)"
					+ ";(PhonePrefix=6206,SenderAddress=all,ReplaceTo=A:0|B,Ossid=-1,Rssid=896)"
					+ ";(PhonePrefix=6207,SenderAddress=all,ReplaceTo=A||A|B,Ossid=-1,Rssid=896)"
					+ ";(PhonePrefix=6208,SenderAddress=all,ReplaceTo=855%x|B,Ossid=-1,Rssid=896)"
					+ ";(PhonePrefix=6209,SenderAddress=all,ReplaceTo=A:0|B:0,Ossid=-1,Rssid=896)"
					+ ";(PhonePrefix=6210,SenderAddress=all,ReplaceTo=A|B,Ossid=-1,Rssid=896,PoolMode=abc)"
					+ ";(PhonePrefix=6211,SenderAddress=all,ReplaceTo=P|Q,Ossid=-1,Rssid=896,ExcludeSenderAddress=VIP1)\n\n"
					+ "[S899]\nCCBSSID: 899\nSenderReplacement: (PhonePrefix=6205,SenderAddress=all,ReplaceTo=X|Y|Z,Ossid=-1,Rssid=899,PoolMode=recipient)\n\n"
					+ "[S897]\nCCBSSID: 897\nSenderReplacement: (PhonePrefix=6205,SenderAddress=all,ReplaceTo=X|Y|Z,Ossid=897,Rssid=-1,PoolMode=recipient)\n";
			conf("senderReplacement.cfg", SP);
			jedis.publish("channel:gmms:control", "RELOAD_PHONE_PREFIX");
			Thread.sleep(1500);
			Map<String, Integer> c = senders(900, "S1", "620112345678", 3, 896);
			check(c.equals(java.util.Collections.singletonMap("NEW1", 3)), "SP-01 ReplaceTo=NEW1, one sender: as before " + c);
			c = senders(900, "S1", "620212345678", 150, 896);
			check(c.keySet().equals(new TreeSet<String>(Arrays.asList("A", "B", "C"))) && c.values().stream().allMatch(v -> v >= 25 && v <= 75),
					"SP-02 A|B|C, 150 MTs: each about a third " + c);
			c = senders(900, "S1", "620312345678", 150, 896);
			check(c.keySet().equals(new TreeSet<String>(Arrays.asList("A", "B"))) && c.get("A") >= 120 && c.get("A") <= 147,
					"SP-03 A:90|B:10, 150 MTs: A about 135 " + c);
			c = senders(900, "S1", "620412345678", 40, 896);
			check(c.containsKey("BANKA") && c.keySet().stream().anyMatch(k -> k.matches("855\\d{4}"))
					&& c.keySet().stream().allMatch(k -> k.equals("BANKA") || k.matches("855\\d{4}")), "SP-04 855%4|BANKA: BANKA or 855 and 4 digits " + c);
			boolean fixed = true;
			Set<String> spSeen = new TreeSet<String>();
			for (String r : new String[] { "620511111111", "620522222222", "620533333333", "620544444444" }) {
				Map<String, Integer> one = senders(900, "S1", r, 10, 896);
				fixed &= one.size() == 1;
				spSeen.addAll(one.keySet());
			}
			check(fixed && Arrays.asList("X", "Y", "Z").containsAll(spSeen), "SP-05 PoolMode=recipient: each recipient always the same of X|Y|Z " + spSeen);
			GmmsMessage lg = msg(900, "S1", "620212345678", "L".repeat(150));
			q.produceSubmitMessage(lg);
			waitFor(() -> inStreams("stream:mt:routed:896:*", lg.getMsgID()).size() >= 3, 8000);
			Set<String> lgs = new TreeSet<String>();
			for (GmmsMessage p : inStreams("stream:mt:routed:896:*", lg.getMsgID())) lgs.add(p.getSenderAddress());
			check(inStreams("stream:mt:routed:896:*", lg.getMsgID()).size() == 3 && lgs.size() == 1, "SP-07 channel side, random, 150 characters split by 70: 3 parts, one sender " + lgs);
			String spRef = "P" + (System.currentTimeMillis() % 100000);
			for (int i = 1; i <= 3; i++) {
				GmmsMessage sg = msg(897, "S1", "620555555555", "s" + i + "x".repeat(58));
				sg.setSarMsgRefNum(spRef);
				sg.setSarTotalSegments(3);
				sg.setSarSegmentSeqNum(i);
				q.produceSubmitMessage(sg);
			}
			List<GmmsMessage> parts = new ArrayList<GmmsMessage>();
			waitFor(() -> {
				parts.clear();
				for (String k : jedis.keys("stream:mt:routed:831:*")) for (redis.clients.jedis.resps.StreamEntry e : jedis.xrange(k, (redis.clients.jedis.StreamEntryID) null, (redis.clients.jedis.StreamEntryID) null)) {
					GmmsMessage m = com.king.redis.SerializableHandler.convertRedisMssage2GmmsMessage(e.getFields().get("body"));
					if (m != null && "620555555555".equals(m.getRecipientAddress())) parts.add(m);
				}
				return parts.size() >= 3;
			}, 8000);
			Set<String> ps = new TreeSet<String>();
			for (GmmsMessage p : parts) ps.add(p.getSenderAddress());
			check(parts.size() == 3 && ps.size() == 1 && Arrays.asList("X", "Y", "Z").containsAll(ps) && parts.stream().anyMatch(p -> !p.getTextContent().startsWith("s")),
					"SP-06 customer side, PoolMode=recipient, 3 segments from the customer: one sender, put together and split again " + ps);
			GmmsMessage f1 = msg(898, "S1", "620566666666", "hi");
			q.produceSubmitMessage(f1);
			GmmsMessage a1 = out(896, f1.getMsgID(), 1);
			if (a1 != null) fail(a1, GmmsStatus.COMMUNICATION_ERROR);
			GmmsMessage b1 = out(899, f1.getMsgID(), 1);
			check(a1 != null && b1 != null && a1.getSenderAddress().equals(b1.getSenderAddress()),
					"SP-08 PoolMode=recipient, rerouted to the backup channel with the same pool: the same sender " + (a1 == null ? "none" : a1.getSenderAddress()) + " / " + (b1 == null ? "none" : b1.getSenderAddress()));
			c = senders(900, "S1", "620612345678", 10, 896);
			check(c.equals(java.util.Collections.singletonMap("B", 10)), "SP-11a A:0|B: A left out, B " + c);
			c = senders(900, "S1", "620712345678", 40, 896);
			check(c.keySet().equals(new TreeSet<String>(Arrays.asList("A", "B"))), "SP-11b A||A|B: the empty and the second A left out, A or B " + c);
			c = senders(900, "S1", "620812345678", 10, 896);
			check(c.equals(java.util.Collections.singletonMap("B", 10)), "SP-11c 855%x|B: the range left out, B " + c);
			c = senders(900, "S1", "620912345678", 3, 896);
			check(c.equals(java.util.Collections.singletonMap("S1", 3)), "SP-12 A:0|B:0: nothing left, the rule not used: not replaced " + c);
			c = senders(900, "S1", "621012345678", 40, 896);
			check(c.keySet().equals(new TreeSet<String>(Arrays.asList("A", "B"))), "SP-13 PoolMode=abc: random " + c);
			Map<String, Integer> vip = senders(900, "VIP1", "621112345678", 5, 896);
			c = senders(900, "S1", "621112345678", 20, 896);
			check(vip.equals(java.util.Collections.singletonMap("VIP1", 5)) && new TreeSet<String>(Arrays.asList("P", "Q")).containsAll(c.keySet()),
					"SP-14 a pool with ExcludeSenderAddress=VIP1: VIP1 not replaced " + vip + ", the others P or Q " + c);
			conf("senderReplacement.cfg", SP.replace("ReplaceTo=NEW1,", "ReplaceTo=NEW2|NEW3,"));
			jedis.publish("channel:gmms:control", "RELOAD_PHONE_PREFIX");
			Thread.sleep(1500);
			c = senders(900, "S1", "620112345678", 30, 896);
			check(c.keySet().equals(new TreeSet<String>(Arrays.asList("NEW2", "NEW3"))), "SP-15 NEW1 changed to NEW2|NEW3, senderReplacement -a: the pool " + c);

			// ================= VP. pass-through in vendorTemplateReplacement.cfg (docs/通道模板替换内容透传设计.md) =================
			String all = ",SenderAddress=all,Ossid=-1,Rssid=902)";
			final String VP = "[VT902]\nCCBSSID: 902\nContentReplacement: (PhonePrefix=6201,TemplateId=T1" + all
					+ ";(PhonePrefix=6202,KeywordId=MKT,PassThrough=true" + all + ";(PhonePrefix=6202,TemplateId=T1" + all
					+ ";(PhonePrefix=6203,TemplateId=T1" + all + ";(PhonePrefix=6203,KeywordId=MKT,PassThrough=true" + all
					+ ";(PhonePrefix=6204,TemplateId=T1,ExcludeKeywordId=MKT" + all
					+ ";(PhonePrefix=6207,KeywordId=BANK,TemplateId=T2" + all + ";(PhonePrefix=6207,TemplateId=T1" + all
					+ ";(PhonePrefix=6208,KeywordId=MKT,PassThrough=true,SenderAddress=all,Ossid=904,Rssid=902);(PhonePrefix=6208,TemplateId=T1" + all
					+ ";(PhonePrefix=6209,TemplateId=T1,NoCodePassThrough=true" + all + ";(PhonePrefix=6210,TemplateId=T1" + all
					+ ";(PhonePrefix=6212,KeywordId=MKT,PassThrough=true,TemplateId=T1" + all
					+ ";(PhonePrefix=6213,KeywordId=MKT,ExcludeKeywordId=MKT,TemplateId=T1" + all
					+ ";(PhonePrefix=6214,KeywordId=NOPE,TemplateId=T1" + all + ";(PhonePrefix=6214,TemplateId=T2" + all + "\n\n"
					+ "[VT903]\nCCBSSID: 903\nContentReplacement: (PhonePrefix=6206,TemplateId=T2,ExcludeKeywordId=BANK,SenderAddress=all,Ossid=-1,Rssid=903)"
					+ ";(PhonePrefix=all,TemplateId=T1,SenderAddress=all,Ossid=-1,Rssid=903)\n\n"
					+ "[VT907]\nCCBSSID: 907\nContentReplacement: (PhonePrefix=6211,KeywordId=MKT,PassThrough=true,SenderAddress=all,Ossid=-1,Rssid=907)"
					+ ";(PhonePrefix=6211,TemplateId=T1,SenderAddress=all,Ossid=-1,Rssid=907)\n";
			conf("vendorTemplateReplacement.cfg", VP);
			jedis.publish("channel:gmms:control", "RELOAD_VENDOR_REPLACE");
			Thread.sleep(1500);
			String[][] vps = {
				{ "VP-01 a template rule: replaced as before", "904", "620112345678", "otp 1234", "902", "your code is 1234 ok" },
				{ "VP-02 pass-through rule (KeywordId=MKT) before the template rule: promo sent as it is", "904", "620212345678", "promo 1234", "902", "promo 1234" },
				{ "VP-03 same rules, another text: the template", "904", "620212345678", "otp 1234", "902", "your code is 1234 ok" },
				{ "VP-04 pass-through rule written after the template rule: the template (the order written)", "904", "620312345678", "promo 1234", "902", "your code is 1234 ok" },
				{ "VP-05 ExcludeKeywordId=MKT, no other rule: sent as it is", "904", "620412345678", "promo 1234", "902", "promo 1234" },
				{ "VP-05b ExcludeKeywordId=MKT, another text: the template", "904", "620412345678", "otp 1234", "902", "your code is 1234 ok" },
				{ "VP-06a 6206 rule ExcludeKeywordId=BANK: bank goes on to all (T1)", "904", "620612345678", "bank 1234", "903", "your code is 1234 ok" },
				{ "VP-06b 6206, another text: the 6206 rule (T2)", "904", "620612345678", "otp 1234", "903", "sender tpl 1234" },
				{ "VP-07a KeywordId=BANK,TemplateId=T2: bank -> T2", "904", "620712345678", "bank 1234", "902", "sender tpl 1234" },
				{ "VP-07b KeywordId=BANK, another text: not this rule, the next (T1)", "904", "620712345678", "otp 1234", "902", "your code is 1234 ok" },
				{ "VP-08a pass-through rule of one customer (Ossid=904): R904 promo sent as it is", "904", "620812345678", "promo 1234", "902", "promo 1234" },
				{ "VP-08b another customer R906: the template", "906", "620812345678", "promo 1234", "902", "your code is 1234 ok" },
				{ "VP-09 NoCodePassThrough=true, no code in the text: sent as it is", "904", "620912345678", "hello no code", "902", "hello no code" },
				{ "VP-09b NoCodePassThrough=true, a code: the template", "904", "620912345678", "otp 1234", "902", "your code is 1234 ok" },
				{ "VP-13a PassThrough=true and TemplateId: pass-through", "904", "621212345678", "promo 1234", "902", "promo 1234" },
				{ "VP-13b KeywordId=MKT,ExcludeKeywordId=MKT: the rule not used, no rule: as it is", "904", "621312345678", "otp 1234", "902", "otp 1234" },
				{ "VP-13c KeywordId=NOPE (no such keyword): never matches, the next rule (T2)", "904", "621412345678", "otp 1234", "902", "sender tpl 1234" },
			};
			for (String[] v : vps) {
				g = sent(msg(Integer.parseInt(v[1]), "S", v[2], v[3]), Integer.parseInt(v[4]));
				check(is(g, v[5]), v[0] + ": " + text(g));
			}
			GmmsMessage nc = msg(904, "S", "621012345678", "hello no code");
			q.produceSubmitMessage(nc);
			String dnc = drOf(904, nc.getMsgID());
			check(out(902, nc.getMsgID(), 1) == null && "10503".equals(dnc), "VP-10 no NoCodePassThrough, no code: not sent, DR 10503 as before: " + dnc);
			GmmsMessage vpLong = msg(904, "S", "621112345678", "promo " + "p".repeat(150));
			q.produceSubmitMessage(vpLong);
			waitFor(() -> inStreams("stream:mt:routed:907:*", vpLong.getMsgID()).size() >= 3, 8000);
			StringBuilder vpWhole = new StringBuilder();
			List<GmmsMessage> vpParts = inStreams("stream:mt:routed:907:*", vpLong.getMsgID());
			for (GmmsMessage p : vpParts) vpWhole.append(p.getTextContent());
			check(vpParts.size() == 3 && vpWhole.toString().equals("FW:promo " + "p".repeat(150)), "VP-11 pass-through, then the channel's Foreword and split as usual: " + vpParts.size() + " parts, " + vpWhole.length() + " characters");
			GmmsMessage rr = msg(905, "S", "620212345678", "promo 1234");
			q.produceSubmitMessage(rr);
			GmmsMessage rr1 = out(902, rr.getMsgID(), 1);
			if (rr1 != null) fail(rr1, GmmsStatus.COMMUNICATION_ERROR);
			GmmsMessage rr2 = out(903, rr.getMsgID(), 1);
			check(is(rr1, "promo 1234") && is(rr2, "your code is 1234 ok"), "VP-12 main channel passes promo through, the backup channel (no pass-through rule) replaces it: " + text(rr1) + " / " + text(rr2));
			Path ctf = Paths.get(home + "conf/contentTemplate.cfg");
			Files.write(ctf, new String(Files.readAllBytes(ctf), "UTF-8").replace("[MKT]\nEnglish: promo", "[MKT]\nEnglish: sale").getBytes("UTF-8"));
			jedis.publish("channel:gmms:control", "RELOAD_CONTENT_TEMPLATE");
			Thread.sleep(1500);
			g = sent(msg(904, "S", "620212345678", "promo 1234"), 902);
			GmmsMessage vpSale = sent(msg(904, "S", "620212345678", "sale 1234"), 902);
			check(is(g, "your code is 1234 ok") && is(vpSale, "sale 1234"), "VP-14 keyword MKT changed to sale, RELOAD_CONTENT_TEMPLATE: promo replaced, sale sent as it is: " + text(g) + " " + text(vpSale));
			conf("senderReplacement.cfg", "[S896]\nCCBSSID: 896\nSenderReplacement: (PhonePrefix=6216,SenderAddress=all,ReplaceTo=KW1,Ossid=-1,Rssid=896,KeywordId=MKT)\n");
			jedis.publish("channel:gmms:control", "RELOAD_PHONE_PREFIX");
			Thread.sleep(1500);
			g = sent(msg(900, "S1", "621612345678", "otp 1234"), 896);
			check(g != null && "KW1".equals(g.getSenderAddress()) && logLine("", "KeywordId ignored, it is for ContentReplacement") != null,
					"VP-15 KeywordId in senderReplacement.cfg: ignored (WARN), the sender replaced as before: " + (g == null ? "none" : g.getSenderAddress()));

			// ================= RX. what SP, SR and VP left out (docs/测试用例说明/替换配置与近期配置项生效检查测试 2.2) =================
			// RX-01: PoolMode=recipient picks by the recipient alone: two pools parsed apart (two modules, a restart) agree
			Class<?> poolClass = Class.forName("com.king.gmms.domain.SenderPool");
			java.lang.reflect.Method parse = poolClass.getDeclaredMethod("parse", String.class, String.class, String.class);
			java.lang.reflect.Method pick = poolClass.getDeclaredMethod("pick", GmmsMessage.class);
			parse.setAccessible(true);
			pick.setAccessible(true);
			Object pool1 = parse.invoke(null, "X|Y|Z|855%4", "recipient", "RX-01"), pool2 = parse.invoke(null, "X|Y|Z|855%4", "recipient", "RX-01");
			boolean rxSame = true;
			Set<String> rxSeen = new TreeSet<String>();
			for (int i = 0; i < 20; i++) {
				GmmsMessage m = msg(900, "S1", "6281" + (10000000 + i * 7919), "hi");
				String p1 = (String) pick.invoke(pool1, m), p2 = (String) pick.invoke(pool2, m);
				rxSame &= p1.equals(p2) && p1.equals(pick.invoke(pool1, m));
				rxSeen.add(p1.matches("855\\d{4}") ? "855xxxx" : p1);
			}
			check(rxSame && rxSeen.size() > 1, "RX-01 PoolMode=recipient: two pools parsed apart pick the same for each of 20 recipients " + rxSeen);

			final String RX = "[S896]\nCCBSSID: 896\nSenderReplacement: (PhonePrefix=6221,SenderAddress=all,ReplaceTo=855%4,Ossid=-1,Rssid=896,PoolMode=recipient)"
					+ ";(PhonePrefix=6222,SenderAddress=all,ReplaceTo=A:0,Ossid=-1,Rssid=896)"
					+ ";(PhonePrefix=6223,SenderAddress=all,ReplaceTo=A:3|B,Ossid=-1,Rssid=896)\n\n"
					+ "[S843]\nCCBSSID: 843\nSenderReplacement: (PhonePrefix=852,SenderAddress=all,ReplaceTo=EX1,Ossid=-1,Rssid=843,ExcludeOssid=871,ExcludeSenderAddress=VIP1)"
					+ ";(PhonePrefix=852,SenderAddress=all,ReplaceTo=EX2,Ossid=-1,Rssid=843)\n\n"
					+ "[S897]\nCCBSSID: 897\nSenderReplacement: (PhonePrefix=6205,SenderAddress=all,ReplaceTo=X|Y|Z,Ossid=897,Rssid=-1,PoolMode=recipient)\n\n"
					+ "[S908]\nCCBSSID: 908\nSenderReplacement: (PhonePrefix=6230,SenderAddress=all,ReplaceTo=H1|H2,Ossid=-1,Rssid=908)\n";
			conf("senderReplacement.cfg", RX);
			jedis.publish("channel:gmms:control", "RELOAD_PHONE_PREFIX");
			Thread.sleep(1500);
			Map<String, Integer> rx1 = senders(900, "S1", "622111111111", 5, 896), rx2 = senders(900, "S1", "622122222222", 5, 896);
			check(rx1.size() == 1 && rx2.size() == 1 && rx1.keySet().iterator().next().matches("855\\d{4}") && rx2.keySet().iterator().next().matches("855\\d{4}"),
					"RX-02 855%4 with PoolMode=recipient: one number for each recipient, 855 and 4 digits " + rx1 + " " + rx2);
			c = senders(900, "S1", "622212345678", 3, 896);
			check(c.equals(java.util.Collections.singletonMap("A:0", 3)), "RX-03 ReplaceTo=A:0 (one value, no pool): A:0 as it is " + c);
			c = senders(900, "S1", "622312345678", 200, 896);
			check(c.keySet().equals(new TreeSet<String>(Arrays.asList("A", "B"))) && c.get("A") >= 120 && c.get("A") <= 180,
					"RX-04 A:3|B (B weight 1): A about 150 of 200 " + c);
			GmmsMessage x1 = sent(msg(871, "OTHER", "85212345678", "hi"), 843);
			GmmsMessage x2 = sent(msg(873, "VIP1", "85212345678", "hi"), 843);
			GmmsMessage x3 = sent(msg(873, "OTHER", "85212345678", "hi"), 843);
			check(x1 != null && "EX2".equals(x1.getSenderAddress()) && x2 != null && "EX2".equals(x2.getSenderAddress()) && x3 != null && "EX1".equals(x3.getSenderAddress()),
					"RX-05 ExcludeOssid and ExcludeSenderAddress on one rule: R871 and VIP1 the next rule, the others this one: "
							+ (x1 == null ? "none" : x1.getSenderAddress()) + " " + (x2 == null ? "none" : x2.getSenderAddress()) + " " + (x3 == null ? "none" : x3.getSenderAddress()));
			GmmsMessage cd = sent(msg(897, "S1", "620577777777", "hi"), 831);
			if (cd != null) {
				CoreDrBizIT.accept(cd);
				CoreDrBizIT.vendorDr(cd, GmmsStatus.DELIVERED);
				GmmsMessage cdr = dr(897, cd.getMsgID(), 6000);
				check(Arrays.asList("X", "Y", "Z").contains(cd.getSenderAddress()) && cdr != null && "S1".equals(cdr.getSenderAddress()),
						"RX-12 customer side pool: sent as " + cd.getSenderAddress() + ", the customer's DR has its own S1: " + (cdr == null ? "none" : cdr.getSenderAddress()));
			} else check(false, "RX-12 not sent");

			Path ctf2 = Paths.get(home + "conf/contentTemplate.cfg");
			Files.write(ctf2, new String(Files.readAllBytes(ctf2), "UTF-8").replace("[MKT]\nEnglish: sale", "[MKT]\nEnglish: sale\nUNICODE: 优惠").getBytes("UTF-8"));
			jedis.publish("channel:gmms:control", "RELOAD_CONTENT_TEMPLATE");
			String rxAll = ",SenderAddress=all,Ossid=-1,Rssid=902)";
			conf("vendorTemplateReplacement.cfg", "[VT902]\nCCBSSID: 902\nContentReplacement: (PhonePrefix=6208,KeywordId=MKT,PassThrough=true,SenderAddress=all,Ossid=-1,Rssid=902,ExcludeOssid=904)"
					+ ";(PhonePrefix=6208,TemplateId=T1" + rxAll
					+ ";(PhonePrefix=6201,TemplateId=NOPE,NoCodePassThrough=true" + rxAll
					+ ";(PhonePrefix=6203,PassThrough=yes,TemplateId=T1" + rxAll
					+ ";(PhonePrefix=6204,KeywordId=MKT,TemplateId=T1" + rxAll + ";(PhonePrefix=6204,KeywordId=BANK,TemplateId=T1" + rxAll
					+ ";(PhonePrefix=6204,TemplateId=T2" + rxAll + "\n\n"
					+ "[VT908]\nCCBSSID: 908\nContentReplacement: (PhonePrefix=6230,KeywordId=MKT,PassThrough=true,SenderAddress=all,Ossid=-1,Rssid=908)"
					+ ";(PhonePrefix=6230,TemplateId=T1,SenderAddress=all,Ossid=-1,Rssid=908)\n");
			jedis.publish("channel:gmms:control", "RELOAD_VENDOR_REPLACE");
			Thread.sleep(1500);
			GmmsMessage v6a = sent(msg(904, "S", "620812345678", "sale 1234"), 902), v6b = sent(msg(906, "S", "620812345678", "sale 1234"), 902);
			check(is(v6a, "your code is 1234 ok") && is(v6b, "sale 1234"),
					"RX-06 pass-through rule with ExcludeOssid=904: R904 skips it (the template), R906 passes through: " + text(v6a) + " / " + text(v6b));
			GmmsMessage v7 = sent(ucs2(906, "S", "620812345678", "优惠 1234"), 902);
			check(is(v7, "优惠 1234"), "RX-07 keyword MKT by its UNICODE line, a UCS2 text: passed through: " + text(v7));
			GmmsMessage v8 = msg(904, "S", "620112345678", "otp 1234");
			q.produceSubmitMessage(v8);
			String d8 = drOf(904, v8.getMsgID());
			check(out(902, v8.getMsgID(), 1) == null && "10503".equals(d8), "RX-08 NoCodePassThrough with a template not in contentTemplate.cfg: not sent, DR 10503: " + d8);
			GmmsMessage v9 = sent(msg(904, "S", "620312345678", "promo 1234"), 902);
			check(is(v9, "your code is 1234 ok") && warned("PassThrough=yes is not true or false"),
					"RX-09 PassThrough=yes: false (WARN), the template: " + text(v9));
			GmmsMessage v10 = sent(msg(904, "S", "620412345678", "bank 1234"), 902), v10b = sent(msg(904, "S", "620412345678", "otp 1234"), 902);
			check(is(v10, "your code is 1234 ok") && is(v10b, "sender tpl 1234") && !warned("never used for PhonePrefix 6204"),
					"RX-10 two rules apart only by KeywordId: no WARN, bank by the second, the others T2: " + text(v10) + " / " + text(v10b));
			// an HTTP channel's MTs go to stream:http:submit:{rssid}:*, not mt:routed
			Set<String> h = new TreeSet<String>();
			GmmsMessage hs = null, ho = null;
			for (int i = 0; i < 12; i++) {
				final GmmsMessage m = msg(909, "S1", "623012345678", i % 2 == 0 ? "sale 1234" : "otp 1234");
				q.produceSubmitMessage(m);
				waitFor(() -> !inStreams("stream:http:submit:908:*", m.getMsgID()).isEmpty(), 4000);
				List<GmmsMessage> got = inStreams("stream:http:submit:908:*", m.getMsgID());
				GmmsMessage o = got.isEmpty() ? null : got.get(0);
				h.add(o == null ? "none" : o.getSenderAddress());
				if (i % 2 == 0 && (hs == null || is(o, "sale 1234"))) hs = o;
				if (i % 2 == 1 && (ho == null || is(o, "your code is 1234 ok"))) ho = o;
			}
			check(h.equals(new TreeSet<String>(Arrays.asList("H1", "H2"))) && is(hs, "sale 1234") && is(ho, "your code is 1234 ok"),
					"RX-11 HTTP channel (stream:http:submit): the pool " + h + ", pass-through " + text(hs) + ", template " + text(ho));
		} catch (Throwable t) { t.printStackTrace(System.out); failures++; }
		exit();
	}
}
