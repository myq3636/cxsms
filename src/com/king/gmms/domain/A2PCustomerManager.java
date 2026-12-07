package com.king.gmms.domain;

import com.king.gmms.ConfigFilePublisher;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.TreeMap;
import java.util.LinkedHashMap;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Hashtable;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.axis.utils.StringUtils;

import com.google.common.collect.HashBasedTable;
import com.google.common.collect.Table;
import com.king.framework.A2PThreadGroup;
import com.king.framework.SystemLogger;
import com.king.framework.lifecycle.LifecycleListener;
import com.king.framework.lifecycle.LifecycleSupport;
import com.king.framework.lifecycle.event.Event;
import com.king.gmms.BlackList;
import com.king.gmms.Constant;
import com.king.gmms.ContentScan;
import com.king.gmms.ContentTemplate;
import com.king.gmms.DuplicateMessageCheck;
import com.king.gmms.GmmsUtility;
import com.king.gmms.RetryPolicyInfo;
import com.king.gmms.RetryPolicyManager;
import com.king.gmms.WhiteList;
import com.king.gmms.customerconnectionfactory.AcceletClientFactory;
import com.king.gmms.customerconnectionfactory.ClickatellClientFactory;
import com.king.gmms.customerconnectionfactory.CommonHttpClientFactory;
import com.king.gmms.customerconnectionfactory.MultiSmppClientFactory;
import com.king.gmms.customerconnectionfactory.MultiSmppServerFactory;
import com.king.gmms.customerconnectionfactory.PeeringTcp2ClientFactory;
import com.king.gmms.customerconnectionfactory.PeeringTcp2ServerFactory;
import com.king.gmms.customerconnectionfactory.SpringClientFactory;
import com.king.gmms.customerconnectionfactory.SslSmppClientFactory;
import com.king.gmms.ha.ModuleURI;
import com.king.gmms.protocol.commonhttp.HttpUtils;
import com.king.gmms.protocol.tcp.ByteBuffer;
import com.king.gmms.throttle.DistributedThrottlingManager;
import com.king.gmms.throttle.ThrottlingControl;
import com.king.gmms.util.SystemConstants;
import com.king.message.gmms.GmmsMessage;
import com.king.message.gmms.GmmsStatus;
import com.king.rest.util.StringUtility;

public class A2PCustomerManager implements LifecycleListener {

	private static SystemLogger log = SystemLogger
			.getSystemLogger(A2PCustomerManager.class);

	private String confFile = null;
	private String recipientRuleFileVersion = null; // recipientRule.cfg file version
	private Map<String, A2PCustomerConfig> confBlockMap2Reload = new ConcurrentHashMap<String, A2PCustomerConfig>();
	private Map<String, A2PCustomerConfig> confBlockMap2Remove = new ConcurrentHashMap<String, A2PCustomerConfig>();
	private Map<String, A2PCustomerConfig> routingInfoMap = new ConcurrentHashMap<String, A2PCustomerConfig>();
	private Map<String, A2PCustomerConfig> phonePrefixMap = new ConcurrentHashMap<String, A2PCustomerConfig>();

	// all customer indexes built from cm.cfg, published as a whole by the reload thread
	private final AtomicReference<CustomerSnapshot> customers = new AtomicReference<CustomerSnapshot>(
			new CustomerSnapshot().freeze());
	// customer objects a connection factory replaced for its own module (SingleNodeCustomerInfo),
	// kept apart from the snapshot so they never leak into a reload
	private final Map<Integer, A2PCustomerInfo> connectionCustomers = new ConcurrentHashMap<Integer, A2PCustomerInfo>();
	// all cm.cfg / routing reloads run on this thread, it is the only writer of the snapshot
	private final ExecutorService reloadExecutor = Executors.newSingleThreadExecutor(new ThreadFactory() {
		public Thread newThread(Runnable r) {
			Thread t = new Thread(A2PThreadGroup.getInstance(), r, "CustomerReload");
			t.setDaemon(true);
			return t;
		}
	});
	// a customer reload is queued and not started yet: further reload events are merged into it
	private final AtomicBoolean customerReloadPending = new AtomicBoolean(false);
	// Cache all the info of mms connectrelay between A2P and CP or DC,
	private Map<Integer, Integer> smsIPConnectRelayinfo = new ConcurrentHashMap<Integer, Integer>();
	// Cache all the info of sms connectrelay between A2P and CP or DC,
	private Map<Integer, Integer> smsSS7ConnectRelayinfo = new ConcurrentHashMap<Integer, Integer>();
	// Cache all the info of VP connectrelay
	private Map<Integer, Integer> vpConnectRelayinfo = new ConcurrentHashMap<Integer, Integer>();

	private Map<String, Boolean> policyInfo = new ConcurrentHashMap<String, Boolean>();
	private Set<Integer> oWhitelistInfo = Collections.newSetFromMap(new ConcurrentHashMap<Integer, Boolean>()); // Cache
	// whitelist
	private Set<Integer> rWhitelistInfo = Collections.newSetFromMap(new ConcurrentHashMap<Integer, Boolean>()); // Cache
	// whitelist

	private Map<String, Integer> charsetRelay = new ConcurrentHashMap<String, Integer>();

	//senderAddress replacement <ssid,<ossid_rssid,<prefix,<senderAddress, replaceTo>>>>
	/** senderReplacement.cfg: block ssid -> "Ossid_Rssid" -> phone prefix -> rules in the order written */
	private volatile Map<Integer, Map<String, Map<String, List<ReplaceRule>>>> senderReplacementPrefix = new ConcurrentHashMap<Integer, Map<String, Map<String, List<ReplaceRule>>>>();
	
	//base vendor template replacement <ssid,<ossid_rssid,<prefix,<senderAddress, templateId>>>>
	/** vendorTemplateReplacement.cfg: as senderReplacementPrefix, the value a TemplateId */
	private volatile Map<Integer, Map<String, Map<String, List<ReplaceRule>>>> templateReplacementPrefix = new ConcurrentHashMap<Integer, Map<String, Map<String, List<ReplaceRule>>>>();
	
	// cache (OOP,ROP),Rssid
	private Map<String, Integer> routingRelayInfo = new ConcurrentHashMap<String, Integer>();
	
	
	
    
	
	
	
	private HashBasedTable<String,Long,Map<Integer,String>> customerNumberBackupRoutingRelayInfo= HashBasedTable.create();
	/**
	 * key: Ossid_ROP </br>
	 * value: backupDC
	 */
	private Map<String, Integer> backupRoutingRelayInfo = new ConcurrentHashMap<String, Integer>();

	/**
	 * key: O_OP/O_Ssid + R_OP + ServiceTypeID value: Relay
	 */
	private Map<String, Integer> serviceTypeIDRelayInfo = new ConcurrentHashMap<String, Integer>();

	// cache (ssid, DR mode)
	//<ssid,cc>
	private Map<String, List<Pattern>> ssidPrefixListPatternForSenderBlackList = new ConcurrentHashMap<String, List<Pattern>>();
	//<ssid, number>
	private Map<String, List<Pattern>> ssidPrefixListPatternForRecipientBlackList = new ConcurrentHashMap<String, List<Pattern>>();
	//<ssid_cc,blacklist>
	private Map<String, List<Pattern>> prefixBlackListPatternForSenderBlackList = new ConcurrentHashMap<String, List<Pattern>>();
	//<ssid,cc>
	private Map<String, List<Pattern>> ssidPrefixListPatternForSenderWLList = new ConcurrentHashMap<String, List<Pattern>>();
	
	//<ssid_action(wl;rp)_cc,wlsender:action(wl;rp):cc>
	private Map<String, List<Pattern>> prefixWLListPatternForSenderWLList = new ConcurrentHashMap<String, List<Pattern>>();
	//<wlsender:action(wl;rp):cc, sender>
	private Map<String, String> prefixWLSenderMappingForSenderWL = new ConcurrentHashMap<String, String>();
	// the same lists as sets for the per-message check (a sender is in a list when it is equal to an entry, special
	// characters and spaces included): a lookup instead of scanning alternations of 50 entries
	//<ssid_cc, senders>
	private volatile Map<String, Set<String>> senderBlackSets = new HashMap<String, Set<String>>();
	//<ssid_action(wl;rp)_cc, wlsender:action:cc -> rp sender (x for wl)>; ssid -1 for every customer
	private volatile Map<String, Map<String, String>> senderWhiteSets = new HashMap<String, Map<String, String>>();
	
	//<ssid,cc>
	private Map<String, List<Pattern>> ssidPrefixListPatternForContentBlackList = new ConcurrentHashMap<String, List<Pattern>>();
	//<ssid_cc,blacklist>
	private Map<String, List<Pattern>> prefixBlackListPatternForContentBlackList = new ConcurrentHashMap<String, List<Pattern>>();
	//<ssid,cc>
	private Map<String, List<Pattern>> ssidPrefixListPatternForContentWhiteList = new ConcurrentHashMap<String, List<Pattern>>();
	//<ssid_cc,blacklist>
	private Map<String, List<Pattern>> prefixBlackListPatternForContentWhiteList = new ConcurrentHashMap<String, List<Pattern>>();

	private BlackList blacklist;
	private WhiteList whitelist;
	//<country, <ossid_rssid, rpssid>>
	private Map<String, Map<String, Integer>> systemRoutingReplacementMap = new ConcurrentHashMap<String, Map<String, Integer>>();
    private List<Pattern> systemRoutingReplacementPrefixPattern = new ArrayList<>();
	/**
	 * content template
	 */
	private ContentTemplate contentTpl;

	/**
	 * content white list map
	 * <p>
	 * key: Ossid_Oaddr or Ossid, value:List contentTplID
	 * </p>
	 */
	private Map<String, List<String>> contentWhiteListInfo = new ConcurrentHashMap<String, List<String>>();

	/**
	 * content relay info map
	 * <p>
	 * key:Ossid_Rop, value:List relay+contentTplID>
	 * </p>
	 */
	private Map<String, List<RelayMark>> contentRelayInfo = new ConcurrentHashMap<String, List<RelayMark>>();

	/**
	 * sender addr relay info map
	 * <p>
	 * key:Ossid_Rop, value:List<relay+Oaddr>
	 * </p>
	 */
	private Map<String, List<RelayMark>> senderAddrRelayInfo = new ConcurrentHashMap<String, List<RelayMark>>();

	/**
	 * sender addr replace info map
	 * <p>
	 * key:Ossid_OAddr_Relay or Ossid_Relay, value:OAddrReplace
	 * </p>
	 */
	private Map<String, String> senderAddrReplaceInfo = new ConcurrentHashMap<String, String>();

	/**
	 * recipient addr replace info map
	 * <p>
	 * key:Ossid_RAddr_Relay or Ossid_Relay, value:RAddrReplace
	 * </p>
	 */
	private Map<String, String> recipientAddrReplaceInfo = new ConcurrentHashMap<String, String>();

	/**
	 * content signature Map
	 * <p>
	 * key: rssid <br/>
	 * value rssidSignatureMap: key: O_SSID + R_SSID + R_OP + O_Addr etc. value:
	 * signatureMap
	 * </p>
	 * key:signature_charset, value: signature
	 */
	private Map<Integer, Map<String, Map<String, String>>> contentSignatureMap = new ConcurrentHashMap<Integer, Map<String, Map<String, String>>>();

	/**
	 * HashMap: contentKeywordMap<OSSID,HashMap<Keyword,ROP SSID>>
	 */
	private Map<Integer, Map<String, Integer>> contentKeywordMap = new ConcurrentHashMap<Integer, Map<String, Integer>>();
	

	private static final String CONF_SEPERATOR = "_";




	private Map<String, String> connectionNodeMap = Collections
			.synchronizedMap(new HashMap<String, String>());
	private Map<String, String> connectionIPMap = Collections
			.synchronizedMap(new HashMap<String, String>());
	private Map<String, ArrayList<ConnectionInfo>> serverInfoMap = Collections
			.synchronizedMap(new HashMap<String, ArrayList<ConnectionInfo>>());
	private final Object serverInfoMapLock = new Object();
	private String a2pIP = null;

	private Set<Integer> ssidsInStoreMode = Collections
			.synchronizedSet(new HashSet<Integer>());
	private Set<Integer> ssidsInRopBusyMode = Collections
			.synchronizedSet(new HashSet<Integer>());
	private Set<Integer> ssidsInRopFailedMode = Collections
			.synchronizedSet(new HashSet<Integer>());

	private Set<Integer> ssidsInDRStoreMode = Collections.newSetFromMap(new ConcurrentHashMap<Integer, Boolean>());
	private LifecycleSupport lifecycle;

	/**
	 * allowRoutingInfoMap is used to load RoutingInfo allow configure item
	 * Key:OSSID Value:List<Allow RSSID>
	 * */
	protected Map<Integer, List<Integer>> allowRoutingInfoMap = new ConcurrentHashMap<Integer, List<Integer>>();

	protected Map<String, RecipientAddressRule> recipientRuleMap = new ConcurrentHashMap<String, RecipientAddressRule>();
	
	private List<Pattern>  recipientRuleRegexs = new ArrayList<Pattern>();

	private  long phonePrefixTime;
	private  long vendorTemplateTime;
	//random for loadbalance routing;
	private int loadbalanceRandom = 0;
	
	/**
	 * Routing tables of one RELOAD_ROUTING. Published by one volatile reference and never changed
	 * after that, so a lookup reads one complete version whatever a reload does meanwhile.
	 */
	/** what is loaded from one routing file: its state on disk, its block and its rules */
	private static final class RoutingFile {
		final String state;
		final A2PCustomerConfig block;
		final com.king.gmms.routing.rule.RuleSet tables;

		RoutingFile(String state, A2PCustomerConfig block, com.king.gmms.routing.rule.RuleSet tables) {
			this.state = state;
			this.block = block;
			this.tables = tables;
		}
	}

	/** the routing rules of every file (docs/路由重构设计.md), replaced as a whole on reload */
	private volatile com.king.gmms.routing.rule.RuleIndex ruleIndex = com.king.gmms.routing.rule.RuleIndex.EMPTY;
	/** routing file block name -> loaded file; a file that fails keeps its entry, so it keeps its routing */
	private volatile Map<String, RoutingFile> routingFiles = new HashMap<String, RoutingFile>();
	private volatile boolean routingHasFailed = false;
	/** number routing files (docs/号码路由单独文件设计.md): block name ({customer}_num) -> block, for Redis */
	private volatile Map<String, A2PCustomerConfig> numberRoutingInfoMap = new ConcurrentHashMap<String, A2PCustomerConfig>();
	private volatile boolean numberRoutingHasFailed = false;
	/** a number routing file in routingFiles: number/{customer}_num */
	private static final String NUMBER_FILE_KEY = Constant.NUMBER_ROUTING_DIR + "/";
	private static final int CONFIG_FILE_STABLE_ATTEMPTS = 10;

	public A2PCustomerManager(String conFile) {
		this.confFile = conFile;
		init();
		// clearCache();
		lifecycle = GmmsUtility.getInstance().getLifecycleSupport();
		lifecycle.addListener(Event.TYPE_ROUTINFO_RELOAD, this, 1);
		lifecycle.addListener(Event.TYPE_CUSTOMER_RELOAD, this, 1);
		lifecycle.addListener(Event.TYPE_PHONEPREFIX_RELOAD, this, 1);
		lifecycle.addListener(Event.TYPE_RECEIPIENT_RULE_RELOAD, this, 1);
		lifecycle.addListener(Event.TYPE_SENDER_WHITELIST_RELOAD, this, 1);
		lifecycle.addListener(Event.TYPE_SENDER_BLACKLIST_RELOAD, this, 1);
		lifecycle.addListener(Event.TYPE_RECIPIENT_BLACKLIST_RELOAD, this, 1);
		lifecycle.addListener(Event.TYPE_VENDOR_CONTENT_REPLACE__RELOAD, this, 1);
		lifecycle.addListener(Event.TYPE_SYSTEM_VENDOR_REPLACE_RELOAD, this, 1);
		lifecycle.addListener(Event.TYPE_CONTENT_WHITELIST_RELOAD, this, 1);
		lifecycle.addListener(Event.TYPE_CONTENT_BLACKLIST_RELOAD, this, 1);
	}

	/**
	 * Every reload runs on reloadExecutor, one at a time. Each event arrives on its
	 * own Notify Thread, which only hands the work over.
	 */
	public int OnEvent(final Event event) {
		log.info("Event Received. Type: {}", event.getEventType());
		if (event.getEventType() == Event.TYPE_CUSTOMER_RELOAD) {
			// customer reload is notified asynchronously, nobody waits for its result
			if (customerReloadPending.compareAndSet(false, true)) {
				reloadExecutor.execute(new Runnable() {
					public void run() {
						// cleared before reloading: an event arriving meanwhile queues one more reload
						customerReloadPending.set(false);
						try {
							loadCustomers();
						} catch (Throwable t) {
							log.error("customer reload failed", t);
						}
					}
				});
			} else {
				log.info("customer reload already queued, event merged");
			}
			return 0;
		}
		Future<Integer> result = reloadExecutor.submit(new Callable<Integer>() {
			public Integer call() {
				return handleEvent(event);
			}
		});
		try {
			return result.get();
		} catch (Exception e) {
			log.error("reload failed, event type: " + event.getEventType(), e);
			return 1;
		}
	}

	private int handleEvent(Event event) {
		if (event.getEventType() == Event.TYPE_ROUTINFO_RELOAD) {
			String action = getRoutingReloadAction(event);
			if (action == null) {
				return 1;
			}
			return loadRoutingInfo(action);
		}else if (event.getEventType() == Event.TYPE_PHONEPREFIX_RELOAD) {
			return loadPhonePrefix();
		}else if (event.getEventType() == Event.TYPE_RECEIPIENT_RULE_RELOAD) {
			return loadRecipientAddressRule();
		}else if (event.getEventType() == Event.TYPE_SENDER_WHITELIST_RELOAD) {
			return loadSsidSenderWhitelist(false);
		}else if (event.getEventType() == Event.TYPE_SENDER_BLACKLIST_RELOAD) {
			return loadSsidSenderBlacklist(false);
		}else if (event.getEventType() == Event.TYPE_CONTENT_WHITELIST_RELOAD) {
			return loadSsidContentlist(false, false);
		}else if (event.getEventType() == Event.TYPE_CONTENT_BLACKLIST_RELOAD) {
			return loadSsidContentlist(false, true);
		}else if (event.getEventType() == Event.TYPE_VENDOR_CONTENT_REPLACE__RELOAD) {
			return loadVendorTemplateReplacement();
		}else if (event.getEventType() == Event.TYPE_RECIPIENT_BLACKLIST_RELOAD) {
			return loadSsidRecipientBlacklist(false);
		}else if (event.getEventType() == Event.TYPE_SYSTEM_VENDOR_REPLACE_RELOAD) {
			return loadVendorReplacement(false);
		}else {
			return 1;
		}
	}

	private String getRoutingReloadAction(Event event) {
		String action = "-a";
		Object[] args = event.getArgs();
		if (args != null && args.length > 0 && args[0] != null) {
			action = String.valueOf(args[0]).trim();
		}
		if (action.length() == 0) {
			action = "-a";
		}
		if (!"-a".equalsIgnoreCase(action) && !"-r".equalsIgnoreCase(action) && !"-f".equalsIgnoreCase(action)) {
			log.warn("Unsupported routingInfo reload action: {}", action);
			return null;
		}
		return action;
	}
	
	private int loadRecipientAddressRule() {
		String path = GmmsUtility.getInstance().getRecipientRuleFile();
		try {
			if (path != null) {
				File conf = new File(path);
				String md5Sum = this.getFileCheckSum(conf);
				if (md5Sum == null || md5Sum.equals(this.recipientRuleFileVersion)) {
					log.warn("No need to load recipientRule.cfg or md5Sum error. recipientRuleFileVersion={}, md5Sum={}",new Object[] { recipientRuleFileVersion, md5Sum });
					return 0;
				} else {
					if (log.isInfoEnabled()) {
						log.info("recipientRule.cfg change, recipientRuleFileVersion={}, md5Sum={}",new Object[] { recipientRuleFileVersion, md5Sum });
					}
					this.recipientRuleFileVersion = md5Sum;
				}
				
				List<RecipientAddressRule> list = A2PCustomerConfig.parseRecipientRuleInfo(conf);
				List<String> ccList = new ArrayList<String> ();
				Map<String, RecipientAddressRule> map = new ConcurrentHashMap();
				if(list!=null && !list.isEmpty()){
					for(RecipientAddressRule rule: list){
						ccList.add(rule.getCc());
						map.put(rule.getCc(), rule);
					}
				}
				Collections.sort(ccList,  new Comparator (){
					 @Override
				     public int compare(Object o1, Object o2)
				    {
				           String prefix1= (String )o1;
				           String prefix2= (String )o2;

				           return prefix2.length()-prefix1.length();
				    }
				});
				List<Pattern>  regexs  = new ArrayList<Pattern>();
				constructPhonePrefixPattern(ccList, regexs);
				this.recipientRuleRegexs = regexs;
				this.recipientRuleMap = map;
				ConfigFilePublisher.getInstance().publishFileLines("recipientRule", conf);
			}
		} catch (Exception e) {
			log.error("load recipientRule file failed", e);
			ConfigFilePublisher.getInstance().publishFailure("recipientRule");
		}
		return 0;
	}
	
	private int loadSsidSenderBlacklist(boolean isInit) {
		String path = GmmsUtility.getInstance().getSenderActionDir();
		
		try {
			if (path != null) {
				File conf = new File(path);				
				Map<String, Map<String, List<String>>> ssidSenderConfigMap = A2PCustomerConfig.parseSenderActionDir(conf);
				if(ssidSenderConfigMap!=null && !ssidSenderConfigMap.isEmpty()){
					Map<String, List<Pattern>> tempssidPrefixListPatternForSenderBlackList = new ConcurrentHashMap<String, List<Pattern>>();
					Map<String, List<Pattern>> tempprefixBlackListPatternForSenderBlackList = new ConcurrentHashMap<String, List<Pattern>>();
					Map<String, Set<String>> tempSenderBlackSets = new HashMap<String, Set<String>>();
					for(Map.Entry<String, Map<String, List<String>>> entry: ssidSenderConfigMap.entrySet()){
						String ssid = entry.getKey();
						Map<String, List<String>> ccSenders = entry.getValue();
						if(ccSenders!=null && !ccSenders.isEmpty()){
							Set<String> ccSet = new HashSet<>();
							for(Map.Entry<String, List<String>> ccsenderEntry: ccSenders.entrySet()){
								String cc = ccsenderEntry.getKey();
								List<String> senders = ccsenderEntry.getValue();
								if(senders!=null && !senders.isEmpty()){
									Collections.sort(senders,  new Comparator (){
										 @Override
									     public int compare(Object o1, Object o2)
									    {
									           String prefix1= (String )o1;
									           String prefix2= (String )o2;

									           return prefix2.length()-prefix1.length();
									    }
									});
									List<Pattern>  regexs  = new ArrayList<Pattern>();
									constructSenderListPattern(senders, regexs);
									tempprefixBlackListPatternForSenderBlackList.put(ssid+"_"+cc, regexs);
									tempSenderBlackSets.put(ssid+"_"+cc, new HashSet<String>(senders));
								}
								ccSet.add(cc);
							}
							List<String> ccList = new ArrayList<>();
							ccList.addAll(ccSet);
							Collections.sort(ccList,  new Comparator (){
								 @Override
							     public int compare(Object o1, Object o2)
							    {
							           String prefix1= (String )o1;
							           String prefix2= (String )o2;

							           return prefix2.length()-prefix1.length();
							    }
							});
							List<Pattern>  regexs  = new ArrayList<Pattern>();
							constructSenderListPattern(ccList, regexs);
							tempssidPrefixListPatternForSenderBlackList.put(ssid, regexs);
						}
					}										
					Map<String, List<Pattern>> temp = this.ssidPrefixListPatternForSenderBlackList;
					this.ssidPrefixListPatternForSenderBlackList = tempssidPrefixListPatternForSenderBlackList;
					temp.clear();
					temp = this.prefixBlackListPatternForSenderBlackList;
					this.prefixBlackListPatternForSenderBlackList = tempprefixBlackListPatternForSenderBlackList;
					this.senderBlackSets = tempSenderBlackSets;
					temp.clear();

					if(!isInit){
						String moduleName = System.getProperty("module");
				        if (ModuleManager.getInstance().getRouterModules().contains(moduleName)) {
				        	loadSenderBlacklistToRedis(moduleName);
				        }
					}					
				}				
			}
		} catch (Exception e) {
			log.error("load loadSsidSenderBlacklist file failed", e);
		}
		return 0;
	}
	
	private int loadSsidRecipientBlacklist(boolean isInit) {
		String path = GmmsUtility.getInstance().getRecipientActionDir();
		
		try {
			if (path != null) {
				File conf = new File(path);				
				Map<String, Set<String>> ssidRecipientConfigMap = A2PCustomerConfig.parseRecipientActionDir(conf);
				if(ssidRecipientConfigMap!=null && !ssidRecipientConfigMap.isEmpty()){
					Map<String, List<Pattern>> tempssidPrefixListPatternForSenderBlackList = new ConcurrentHashMap<String, List<Pattern>>();
					for(Map.Entry<String, Set<String>> entry: ssidRecipientConfigMap.entrySet()){
						String ssid = entry.getKey();
						Set<String> recipientSet = entry.getValue();
						if(recipientSet!=null && !recipientSet.isEmpty()){							
							List<String> ccList = new ArrayList<>();
							ccList.addAll(recipientSet);
							Collections.sort(ccList,  new Comparator (){
								 @Override
							     public int compare(Object o1, Object o2)
							    {
							           String prefix1= (String )o1;
							           String prefix2= (String )o2;

							           return prefix2.length()-prefix1.length();
							    }
							});
							List<Pattern>  regexs  = new ArrayList<Pattern>();
							constructSenderListPattern(ccList, regexs);
							tempssidPrefixListPatternForSenderBlackList.put(ssid, regexs);
						}
					}										
					Map<String, List<Pattern>> temp = this.ssidPrefixListPatternForRecipientBlackList;
					this.ssidPrefixListPatternForRecipientBlackList = tempssidPrefixListPatternForSenderBlackList;
					temp.clear();
					if(!isInit){
						String moduleName = System.getProperty("module");
				        if (ModuleManager.getInstance().getRouterModules().contains(moduleName)) {
				        	loadRecipientBlacklistToRedis(moduleName);
				        }
					}					
				}				
			}
		} catch (Exception e) {
			log.error("load loadSsidSenderBlacklist file failed", e);
		}
		return 0;
	}
	
	
	private int loadVendorReplacement(boolean isInit) {
		String path = GmmsUtility.getInstance().getVendorRoutingFile();		
		try {
			if (path != null) {
				File conf = new File(path);				
				Map<String, Map<String,Integer>> ccVendorReplacementMap = A2PCustomerConfig.parseVendorReplacement(conf);
							
				Map<String, Map<String,Integer>> temp = this.systemRoutingReplacementMap;
				this.systemRoutingReplacementMap = ccVendorReplacementMap;
				ConfigFilePublisher.getInstance().publishMap("systemVendorReplace", path, ccVendorReplacementMap);
				temp.clear();
				if(systemRoutingReplacementMap!=null && !systemRoutingReplacementMap.isEmpty()) {
					List<String> ccList = new ArrayList<>();
					ccList.addAll(systemRoutingReplacementMap.keySet());
					Collections.sort(ccList,  new Comparator (){
						 @Override
					     public int compare(Object o1, Object o2)
					    {
					           String prefix1= (String )o1;
					           String prefix2= (String )o2;

					           return prefix2.length()-prefix1.length();
					    }
					});
					List<Pattern>  regexs  = new ArrayList<Pattern>();
					constructPhonePrefixPattern(ccList, regexs);
					List<Pattern> tempPrefix = systemRoutingReplacementPrefixPattern;
					systemRoutingReplacementPrefixPattern = regexs;
					tempPrefix.clear();
				}else {
					systemRoutingReplacementPrefixPattern.clear();
				}
				if(!isInit){
					String moduleName = System.getProperty("module");
			        if (ModuleManager.getInstance().getRouterModules().contains(moduleName)) {
			        	loadSystemRoutingReplaceToRedis(moduleName);
			        }
				}					
			}							
		} catch (Exception e) {
			log.error("load VendorReplacement file failed", e);
			ConfigFilePublisher.getInstance().publishFailure("systemVendorReplace");
		}
		return 0;
	}
	
	
	
	private int loadSsidContentlist(boolean isInit, boolean isContentBlack) {
		String path = GmmsUtility.getInstance().getContentActionDir();
		String suffer = Constant.CONTENT_BLACK_SUFFER_FEX;
		if(!isContentBlack){
			suffer = Constant.CONTENT_WHITLE_SUFFER_FEX;
		}
		try {
			if (path != null) {
				File conf = new File(path);				
				Map<String, Map<String, List<String>>> ssidSenderConfigMap = A2PCustomerConfig.parseContentActionDir(conf, suffer);
				if(ssidSenderConfigMap!=null && !ssidSenderConfigMap.isEmpty()){
					Map<String, List<Pattern>> tempssidPrefixListPatternForSenderBlackList = new ConcurrentHashMap<String, List<Pattern>>();
					Map<String, List<Pattern>> tempprefixBlackListPatternForSenderBlackList = new ConcurrentHashMap<String, List<Pattern>>();
					for(Map.Entry<String, Map<String, List<String>>> entry: ssidSenderConfigMap.entrySet()){
						String ssid = entry.getKey();
						Map<String, List<String>> ccSenders = entry.getValue();
						if(ccSenders!=null && !ccSenders.isEmpty()){
							Set<String> ccSet = new HashSet<>();
							for(Map.Entry<String, List<String>> ccsenderEntry: ccSenders.entrySet()){
								String cc = ccsenderEntry.getKey();
								List<String> senders = ccsenderEntry.getValue();
								if(senders!=null && !senders.isEmpty()){
									Collections.sort(senders,  new Comparator (){
										 @Override
									     public int compare(Object o1, Object o2)
									    {
									           String prefix1= (String )o1;
									           String prefix2= (String )o2;

									           return prefix2.length()-prefix1.length();
									    }
									});
									List<Pattern>  regexs  = new ArrayList<Pattern>();
									constructPhonePrefixPattern(senders, regexs);
									tempprefixBlackListPatternForSenderBlackList.put(ssid+"_"+cc, regexs);
								}
								ccSet.add(cc);
							}
							List<String> ccList = new ArrayList<>();
							ccList.addAll(ccSet);
							Collections.sort(ccList,  new Comparator (){
								 @Override
							     public int compare(Object o1, Object o2)
							    {
							           String prefix1= (String )o1;
							           String prefix2= (String )o2;

							           return prefix2.length()-prefix1.length();
							    }
							});
							List<Pattern>  regexs  = new ArrayList<Pattern>();
							constructPhonePrefixPattern(ccList, regexs);
							tempssidPrefixListPatternForSenderBlackList.put(ssid, regexs);
						}
					}	
					if(isContentBlack){
						Map<String, List<Pattern>> temp = this.ssidPrefixListPatternForContentBlackList;
						this.ssidPrefixListPatternForContentBlackList = tempssidPrefixListPatternForSenderBlackList;
						temp.clear();
						temp = this.prefixBlackListPatternForContentBlackList;
						this.prefixBlackListPatternForContentBlackList = tempprefixBlackListPatternForSenderBlackList;
						temp.clear();
					}else{
						Map<String, List<Pattern>> temp = this.ssidPrefixListPatternForContentWhiteList;
						this.ssidPrefixListPatternForContentWhiteList = tempssidPrefixListPatternForSenderBlackList;
						temp.clear();
						temp = this.prefixBlackListPatternForContentWhiteList;
						this.prefixBlackListPatternForContentWhiteList = tempprefixBlackListPatternForSenderBlackList;
						temp.clear();
					}
					

					if(!isInit){
						String moduleName = System.getProperty("module");
				        if (ModuleManager.getInstance().getRouterModules().contains(moduleName)) {
				        	loadContentActionlistToRedis(moduleName, isContentBlack);
				        }
					}					
				}				
			}
		} catch (Exception e) {
			log.error("load loadSsidSenderBlacklist file failed", e);
		}
		return 0;
	}
	
	public void loadSenderBlacklistToRedis(String core){
		Set<String> keys = GmmsUtility.getInstance().getRedisClient().smembers("senderBlacklist");
		if (keys != null && !keys.isEmpty()) {
			for (String key : keys) {
				if (key.contains(core)) {
					GmmsUtility.getInstance().getRedisClient().del(key);
				}				
			}			
		}
		
		if(ssidPrefixListPatternForSenderBlackList!= null && !ssidPrefixListPatternForSenderBlackList.isEmpty()){
			for (Map.Entry<String,List<Pattern>> entry : ssidPrefixListPatternForSenderBlackList.entrySet()) {
				List<Pattern> senderRegexList = entry.getValue();
				String ssidcc = entry.getKey();
				if(senderRegexList!=null && !senderRegexList.isEmpty()){
					for(Pattern pn: senderRegexList){
						String senderValue = pn.pattern();
						log.info("load sender ssid blacklist {},{}",ssidcc, senderValue);
					}
				}
			}			
		}		
		
		if(prefixBlackListPatternForSenderBlackList!= null && !prefixBlackListPatternForSenderBlackList.isEmpty()){
			for (Map.Entry<String,List<Pattern>> entry : prefixBlackListPatternForSenderBlackList.entrySet()) {
				List<Pattern> senderRegexList = entry.getValue();
				String ssidcc = entry.getKey();
				String ssid = ssidcc.split("_")[0];
				String cc = ssidcc.split("_")[1];
				Map<String, String> ccsenderMap = new HashMap<>();
				if(senderRegexList!=null && !senderRegexList.isEmpty()){
					for(Pattern pn: senderRegexList){
						String senderValue = pn.pattern();						
						ccsenderMap.put(cc+"_"+HttpUtils.encryptUP(senderValue, "MD5"), senderValue);
					}
				}
				GmmsUtility.getInstance().getRedisClient().setHashAndSet("senderBlacklist", "senderBlacklist"+core+"_"+ssid, ccsenderMap);
			}			
		}		
	}
	
	public void loadRecipientBlacklistToRedis(String core){
		Set<String> keys = GmmsUtility.getInstance().getRedisClient().smembers("recipientBlacklist");
		if (keys != null && !keys.isEmpty()) {
			for (String key : keys) {
				if (key.contains(core)) {
					GmmsUtility.getInstance().getRedisClient().del(key);
				}				
			}			
		}
		
		if(ssidPrefixListPatternForRecipientBlackList!= null && !ssidPrefixListPatternForRecipientBlackList.isEmpty()){
			for (Map.Entry<String,List<Pattern>> entry : ssidPrefixListPatternForRecipientBlackList.entrySet()) {
				List<Pattern> senderRegexList = entry.getValue();
				String ssid = entry.getKey();				
				Map<String, String> ccsenderMap = new HashMap<>();
				if(senderRegexList!=null && !senderRegexList.isEmpty()){
					for(Pattern pn: senderRegexList){
						String senderValue = pn.pattern();						
						ccsenderMap.put(ssid+"_"+HttpUtils.encryptUP(senderValue, "MD5"), senderValue);
					}
				}
				GmmsUtility.getInstance().getRedisClient().setHashAndSet("recipientBlacklist", "recipientBlacklist"+core+"_"+ssid, ccsenderMap);
			}			
		}		
	}
	
	public void loadSystemRoutingReplaceToRedis(String core){
		/*
		 * Set<String> keys = GmmsUtility.getInstance().getRedisClient().smembers(
		 * "systemRoutingReplacement."+core); if (keys != null && !keys.isEmpty()) { for
		 * (String key : keys) { if (key.contains(core)) {
		 * 
		 * } } }
		 */
		GmmsUtility.getInstance().getRedisClient().del("systemRoutingReplacement."+core);		
		if(systemRoutingReplacementMap!= null && !systemRoutingReplacementMap.isEmpty()){
			List<String> value = new ArrayList<>();
			for (Map.Entry<String,Map<String,Integer>> entry : systemRoutingReplacementMap.entrySet()) {
				Map<String,Integer> vendor = entry.getValue();
				String prefix = entry.getKey();				
				for(Map.Entry<String, Integer> entry1 : vendor.entrySet()) {
					value.add(prefix+":"+entry1.getKey()+":"+entry1.getValue());
				}				
			}
			GmmsUtility.getInstance().getRedisClient().sadd("systemRoutingReplacement."+core, value);
		}		
	}
	
	public void loadContentActionlistToRedis(String core, boolean isBlack){
		String prefix = "contentBlacklist";
		Map<String, List<Pattern>> temp = prefixBlackListPatternForContentBlackList;
		if(!isBlack){
			prefix = "contentWhitelist";
			temp = prefixBlackListPatternForContentWhiteList;
		}
		Set<String> keys = GmmsUtility.getInstance().getRedisClient().smembers(prefix);
		if (keys != null && !keys.isEmpty()) {
			for (String key : keys) {
				if (key.contains(core)) {
					GmmsUtility.getInstance().getRedisClient().del(key);
				}				
			}			
		}	
		
		if(temp!= null && !temp.isEmpty()){
			for (Map.Entry<String,List<Pattern>> entry : temp.entrySet()) {
				List<Pattern> senderRegexList = entry.getValue();
				String ssidcc = entry.getKey();
				String ssid = ssidcc.split("_")[0];
				String cc = ssidcc.split("_")[1];
				Map<String, String> ccsenderMap = new HashMap<>();
				if(senderRegexList!=null && !senderRegexList.isEmpty()){
					for(Pattern pn: senderRegexList){
						String senderValue = pn.pattern();						
						ccsenderMap.put(cc+"_"+HttpUtils.encryptUP(senderValue, "MD5"), senderValue);
					}
				}
				GmmsUtility.getInstance().getRedisClient().setHashAndSet(prefix, prefix+core+"_"+ssid, ccsenderMap);
			}			
		}		
	}
	
	public void loadSenderWhitelistToRedis(String core){
		Set<String> keys = GmmsUtility.getInstance().getRedisClient().smembers("senderWhitelist");
		if (keys != null && !keys.isEmpty()) {
			for (String key : keys) {
				if (key.contains(core)) {
					GmmsUtility.getInstance().getRedisClient().del(key);
				}				
			}			
		}
		
		
		if(ssidPrefixListPatternForSenderWLList!= null && !ssidPrefixListPatternForSenderWLList.isEmpty()){
			for (Map.Entry<String,List<Pattern>> entry : ssidPrefixListPatternForSenderWLList.entrySet()) {
				List<Pattern> senderRegexList = entry.getValue();
				String ssidcc = entry.getKey();
				if(senderRegexList!=null && !senderRegexList.isEmpty()){
					for(Pattern pn: senderRegexList){
						String senderValue = pn.pattern();
						log.info("load sender ssid whitelist {},{}",ssidcc, senderValue);
					}
				}
			}			
		}
				
		if(prefixWLListPatternForSenderWLList!= null && !prefixWLListPatternForSenderWLList.isEmpty()){
			for (Map.Entry<String,List<Pattern>> entry : prefixWLListPatternForSenderWLList.entrySet()) {
				List<Pattern> senderRegexList = entry.getValue();
				String ssidcc = entry.getKey();
				String ssid = ssidcc.split("_")[0];
				String cc = ssidcc.split("_")[2];
				Map<String, String> ccsenderMap = new HashMap<>();
				if(senderRegexList!=null && !senderRegexList.isEmpty()){
					for(Pattern pn: senderRegexList){
						String senderValue = pn.pattern();
						String senderValues[] = senderValue.split("\\|");
						StringBuilder builder = new StringBuilder();
						for(int i =0; i<senderValues.length; i++){
							String senderAction = senderValues[i];
							String rpSender = prefixWLSenderMappingForSenderWL.get(senderAction);
							String sender = senderAction.substring(0,senderAction.lastIndexOf(":"));
							if(rpSender!=null){
								sender = sender+":"+rpSender;
							}
							builder.append(sender).append("|");
						}
						ccsenderMap.put(cc+"_"+HttpUtils.encryptUP(builder.toString(), "MD5"), builder.toString());
					}
				}
				GmmsUtility.getInstance().getRedisClient().setHashAndSet("senderWhitelist", "senderWhitelist"+core+"_"+ssid, ccsenderMap);
			}			
		}		
	}
	
	public boolean doSenderBlacklistCheck(int ssid, GmmsMessage msg) {
		
		List<Pattern> prefixList = ssidPrefixListPatternForSenderBlackList.get(""+ssid);
		if (prefixList == null || prefixList.isEmpty() ) {
			return false;		    
		}
		String recipientAddress = msg.getRecipientAddress();
		if (recipientAddress.startsWith("+")) {
			recipientAddress = recipientAddress.substring(1);
		}
		if (recipientAddress.startsWith("00")) {
			recipientAddress = recipientAddress.substring(2);
		}
		if (recipientAddress.startsWith("0")) {
			recipientAddress = recipientAddress.substring(1);
		}
		for (Pattern pattern : prefixList) {
			if (pattern != null) {
				Matcher matcher = null;
				matcher = pattern.matcher(recipientAddress);
				while (matcher != null && matcher.find()) {
					String key = matcher.group();
					if (recipientAddress.startsWith(key)) {
						log.trace(msg, "match cc {}", key);
						if(doSenderBlacklistRegex(msg, ""+ssid, key, msg.getSenderAddress())){
							return true;
						}
					}else{
						continue;
					}/*else {
						if(doSenderBlacklistCheckSecondMatch(msg, pattern, key, recipientAddress, ""+ssid)){
							return true;
						}
					}	*/											
				}
			}
		}		
		return doSenderBlacklistRegex(msg, ""+ssid, "all",  msg.getSenderAddress());												
	} 
	
    public boolean doRecipientBlacklistCheck(int ssid, GmmsMessage msg) {
		
		List<Pattern> prefixList = ssidPrefixListPatternForRecipientBlackList.get(""+ssid);
		if (prefixList == null || prefixList.isEmpty() ) {
			return false;		    
		}
		String recipientAddress = msg.getRecipientAddress();
		if (recipientAddress.startsWith("+")) {
			recipientAddress = recipientAddress.substring(1);
		}
		if (recipientAddress.startsWith("00")) {
			recipientAddress = recipientAddress.substring(2);
		}
		if (recipientAddress.startsWith("0")) {
			recipientAddress = recipientAddress.substring(1);
		}
		for (Pattern pattern : prefixList) {
			if (pattern != null) {
				Matcher matcher = null;
				matcher = pattern.matcher(recipientAddress);
				while (matcher != null && matcher.find()) {
					String key = matcher.group();
					log.trace(msg, "match recipient {}", key);
					if (recipientAddress.startsWith(key)) {
						return true;
					}else{
						continue;
					}											
				}
			}
		}		
		return false;												
	} 
	
	
	
	private boolean doSenderBlacklistCheckSecondMatch(GmmsMessage msg, Pattern pattern, String matchString, 
			String recipientAddress, String ssid) {
		String senderPatternString = pattern.pattern();
		if (StringUtility.stringIsNotEmpty(senderPatternString)) {
			String newPatString = senderPatternString.replaceAll(matchString, "a-a-a");
			Pattern newPattern = Pattern.compile(newPatString);
			Matcher matcher = newPattern.matcher(recipientAddress);
			if (matcher != null && matcher.find()) {
				String key = matcher.group();
				if (recipientAddress.startsWith(key)) {
					if(doSenderBlacklistRegex(msg, ""+ssid, key, msg.getSenderAddress())){
						return true;
					}
				}else {
					return doSenderBlacklistCheckSecondMatch(msg, newPattern, key, recipientAddress, ssid);
				}												
			}								
		}
		return false;
	}
	
    public boolean doContentBlacklistCheck(int ssid, GmmsMessage msg) {
		
		List<Pattern> prefixList = ssidPrefixListPatternForContentBlackList.get(""+ssid);
		if (prefixList == null || prefixList.isEmpty() ) {
			return false;		    
		}
		String recipientAddress = msg.getRecipientAddress();
		if (recipientAddress.startsWith("+")) {
			recipientAddress = recipientAddress.substring(1);
		}
		if (recipientAddress.startsWith("00")) {
			recipientAddress = recipientAddress.substring(2);
		}
		if (recipientAddress.startsWith("0")) {
			recipientAddress = recipientAddress.substring(1);
		}
		for (Pattern pattern : prefixList) {
			if (pattern != null) {
				Matcher matcher = null;
				matcher = pattern.matcher(recipientAddress);
				while (matcher != null && matcher.find()) {
					String key = matcher.group();
					if (recipientAddress.startsWith(key)) {
						log.trace(msg, "match cc {}", key);
						if(doContentBlacklistRegex(msg, ""+ssid, key, msg.getTextContent())){
							return true;
						}
					}else{
						continue;
					}											
				}
			}
		}		
		return doContentBlacklistRegex(msg, ""+ssid, "all",  msg.getTextContent());												
	}

	private boolean doContentBlacklistRegex(GmmsMessage msg, String ssid, String cc, String content) {
		log.trace(msg, "do login doContentBlacklistRegex method {}, {}, {}", ssid, cc, content);
		List<Pattern> senderRegex = prefixBlackListPatternForContentBlackList.get(ssid+"_"+cc);
		if (senderRegex == null) {
			return false;			
		}
		for (Pattern pattern : senderRegex) {
			if (pattern != null) {
				Matcher matcher = null;
				matcher = pattern.matcher(content);
				while (matcher != null && matcher.find()) {
					String key = matcher.group();
					log.info(msg,"msg is policy deny by content blacklist is:{}", key);
					return true;											
				}
			}
		}	
		if(!"all".equalsIgnoreCase(content)){
			return doContentBlacklistRegex(msg, ssid, cc, "all");
		}
		return false;
	}
	
    public boolean doContentWhitelistCheck(int ssid, GmmsMessage msg) {
		boolean result = true;
		List<Pattern> prefixList = ssidPrefixListPatternForContentWhiteList.get(""+ssid);
		if (prefixList == null || prefixList.isEmpty() ) {
			if(ssid!=-1){
				return doContentWhitelistCheck(-1, msg);
			}else{
				return true;
			}					    
		}
		String recipientAddress = msg.getRecipientAddress();
		if (recipientAddress.startsWith("+")) {
			recipientAddress = recipientAddress.substring(1);
		}
		if (recipientAddress.startsWith("00")) {
			recipientAddress = recipientAddress.substring(2);
		}
		if (recipientAddress.startsWith("0")) {
			recipientAddress = recipientAddress.substring(1);
		}
		for (Pattern pattern : prefixList) {
			if (pattern != null) {
				Matcher matcher = null;
				matcher = pattern.matcher(recipientAddress);
				while (matcher != null && matcher.find()) {
					String key = matcher.group();
					if (recipientAddress.startsWith(key)) {
						log.trace(msg, "match cc {}", key);
						result = false;
						if(doContentWhitelistRegex(msg, ""+ssid, key, msg.getTextContent())){
							return true;
						}
					}else{
						continue;
					}											
				}
			}
		}		
		List<Pattern> senderRegex = prefixBlackListPatternForContentWhiteList.get(ssid+"_all");
		if (senderRegex != null) {
			result = false;
			if(doContentWhitelistRegex(msg, ""+ssid, "all", msg.getTextContent())){
				return true;
			}			
		}
		if(result == false){
			return false;
		}else{
			//ssid = -1, default whitelist check
			if(ssid!=-1){
				return doContentWhitelistCheck(-1, msg);
			}
		}
		return result;
	}
    
    public boolean doVendorContentWhitelistCheck(int ssid, GmmsMessage msg) {
		boolean result = true;
		List<Pattern> prefixList = ssidPrefixListPatternForContentWhiteList.get(""+ssid);
		if (prefixList == null || prefixList.isEmpty() ) {
			if(ssid!=-2){
				return doVendorContentWhitelistCheck(-2, msg);
			}else{
				return true;
			}					    
		}
		String recipientAddress = msg.getRecipientAddress();
		if (recipientAddress.startsWith("+")) {
			recipientAddress = recipientAddress.substring(1);
		}
		if (recipientAddress.startsWith("00")) {
			recipientAddress = recipientAddress.substring(2);
		}
		if (recipientAddress.startsWith("0")) {
			recipientAddress = recipientAddress.substring(1);
		}
		for (Pattern pattern : prefixList) {
			if (pattern != null) {
				Matcher matcher = null;
				matcher = pattern.matcher(recipientAddress);
				while (matcher != null && matcher.find()) {
					String key = matcher.group();
					if (recipientAddress.startsWith(key)) {
						log.trace(msg, "match cc {}", key);
						result = false;
						if(doContentWhitelistRegex(msg, ""+ssid, key, msg.getTextContent())){
							return true;
						}
					}else{
						continue;
					}											
				}
			}
		}		
		List<Pattern> senderRegex = prefixBlackListPatternForContentWhiteList.get(ssid+"_all");
		if (senderRegex != null) {
			result = false;
			if(doContentWhitelistRegex(msg, ""+ssid, "all", msg.getTextContent())){
				return true;
			}			
		}
		if(result == false){
			return false;
		}else{
			//ssid = -2, default whitelist check
			if(ssid!=-2){
				return doVendorContentWhitelistCheck(-2, msg);
			}
		}
		return result;
	}

	private boolean doContentWhitelistRegex(GmmsMessage msg, String ssid, String cc, String content) {
		log.trace(msg, "do login doContentWhitelistRegex method {}, {}, {}", ssid, cc, content);
		List<Pattern> senderRegex = prefixBlackListPatternForContentWhiteList.get(ssid+"_"+cc);
		if (senderRegex == null) {
			return false;			
		}
		for (Pattern pattern : senderRegex) {
			if (pattern != null) {
				Matcher matcher = null;
				matcher = pattern.matcher(content);
				while (matcher != null && matcher.find()) {
					String key = matcher.group();
					log.info(msg,"msg is policy allow by content whitelist is:{}", key);
					return true;											
				}
			}
		}	
		if(!"all".equalsIgnoreCase(content)){
			return doContentBlacklistRegex(msg, ssid, cc, "all");
		}
		return false;
	}
	
	private boolean doSenderBlacklistRegex(GmmsMessage msg, String ssid, String cc, String sender) {
		log.trace(msg, "do login doSenderBlacklistRegex methon {}, {}, {}", ssid, cc, sender);
		Set<String> senders = senderBlackSets.get(ssid+"_"+cc);
		if (senders == null) {
			return false;			
		}
		// equal to an entry, as written (special characters and spaces included)
		if (sender != null && senders.contains(sender)) {
			log.info(msg,"msg is policy deny by sender blacklist is:{}", sender);
			return true;
		}
		if(!"all".equalsIgnoreCase(sender)){
			return doSenderBlacklistRegex(msg, ssid, cc, "all");
		}
		return false;
	}
	
	private boolean doSenderBlacklistRegexSecondMatch(GmmsMessage msg, Pattern pattern, String matchString, 
			String sender) {
		String senderPatternString = pattern.pattern();
		if (StringUtility.stringIsNotEmpty(senderPatternString)) {
			String newPatString = senderPatternString.replaceAll(matchString, "a-a-a");
			Pattern newPattern = Pattern.compile(newPatString);
			Matcher matcher = newPattern.matcher(sender);
			if (matcher != null && matcher.find()) {
				String key = matcher.group();
				if (sender.equals(key)) {
					log.info(msg,"msg is policy deny by sender blacklist is:{}", key);
					return true;
				}else {
					return doSenderBlacklistRegexSecondMatch(msg, newPattern, key, sender);
				}												
			}								
		}
		return false;
	}
	
	private boolean doSenderWhitelistRegex(GmmsMessage msg, String ssid, String cc, String action, String sender) {
		Map<String, String> senders = senderWhiteSets.get(ssid+"_"+action+"_"+cc);
		if (senders == null) {
			return false;			
		}
		// equal to an entry, as written (special characters and spaces included); rp: the replacement of this list's
		// customer (ssid; -1: every customer's)
		String key = sender+":"+action+":"+cc;
		String rpSender = senders.get(key);
		if (rpSender != null) {
			log.trace(msg, "do login doSenderWhitelistRegex methon {},", key);
			if(action.equalsIgnoreCase("rp")){
				msg.setSenderAddress(rpSender);
			}
			return true;
		}
		if(!"all".equalsIgnoreCase(sender)){
			return doSenderWhitelistRegex(msg, ssid, cc, action, "all");
		}
		return false;
	}
	
	private boolean doSenderWhitelistRegexSecondMatch(GmmsMessage msg, Pattern pattern, String matchString, 
			String sender, String cc, String action) {
		String senderPatternString = pattern.pattern();
		if (StringUtility.stringIsNotEmpty(senderPatternString)) {
			String newPatString = senderPatternString.replaceAll(matchString, "a-a-a");
			Pattern newPattern = Pattern.compile(newPatString);
			Matcher matcher = newPattern.matcher(sender+":"+action+":"+cc);
			if (matcher != null && matcher.find()) {
				String key = matcher.group();
				if (key.equals(sender+":"+action+":"+cc)) {
					if(action.equalsIgnoreCase("rp")){
						msg.setOriginalSenderAddr(msg.getSenderAddress());
						msg.setSenderAddress(prefixWLSenderMappingForSenderWL.get(key));
					}
					return true;
				}else {
					return doSenderWhitelistRegexSecondMatch(msg, newPattern, key, sender, cc, action);
				}												
			}								
		}
		return false;
	}
	
	private boolean doSenderWhitelistCheckSecondMatch(GmmsMessage msg, Pattern pattern, String matchString, 
			String recipientAddress, String ssid, String action) {
		String senderPatternString = pattern.pattern();
		if (StringUtility.stringIsNotEmpty(senderPatternString)) {
			String newPatString = senderPatternString.replaceAll(matchString, "a-a-a");
			Pattern newPattern = Pattern.compile(newPatString);
			Matcher matcher = newPattern.matcher(recipientAddress);
			if (matcher != null && matcher.find()) {
				String key = matcher.group();
				if (recipientAddress.startsWith(key)) {
					if(doSenderWhitelistRegex(msg, ssid, key, action, msg.getSenderAddress())){
						return true;
					}
				}else {
					return doSenderWhitelistCheckSecondMatch(msg, newPattern, key, recipientAddress, ssid, action);
				}												
			}								
		}
		return false;
	}
	
	public boolean doSenderWhitelistCheck(int ssid, GmmsMessage msg) {
		boolean result = true;
		String recipientAddress = msg.getRecipientAddress();
		if (recipientAddress.startsWith("+")) {
			recipientAddress = recipientAddress.substring(1);
		}
		if (recipientAddress.startsWith("00")) {
			recipientAddress = recipientAddress.substring(2);
		}
		if (recipientAddress.startsWith("0")) {
			recipientAddress = recipientAddress.substring(1);
		}
		A2PCustomerInfo cst = getCustomerBySSID(msg.getOSsID());
		
		List<Pattern> prefixList = ssidPrefixListPatternForSenderWLList.get(""+ssid);
		if (prefixList == null || prefixList.isEmpty() ) {
			//NonPA (SMSOptionCustomerTypeCountry, 65 by default): only the customer's own whitelist, none: rejected
			if(cst.isNonPaSenderCheck(recipientAddress)){
				return false;
			}
			//ssid = -1, default whitelist check
			if(ssid!=-1){				
				return doSenderWhitelistCheck(-1, msg);
			}else{
				return true;
			}		    
		}
		
		
		for (Pattern pattern : prefixList) {
			if (pattern != null) {
				Matcher matcher = null;
				matcher = pattern.matcher(recipientAddress);
				while (matcher != null && matcher.find()) {
					String key = matcher.group();
					if (recipientAddress.startsWith(key)) {
						result = false;
						//whitelist check
						log.trace("do the whitelist check {}", key, msg.getSenderAddress());
						if(doSenderWhitelistRegex(msg, ""+ssid, key, "wl", msg.getSenderAddress())){
							return true;
						}else{
							//replace check
							if(doSenderWhitelistRegex(msg, ""+ssid, key, "rp", msg.getSenderAddress())){
								return true;
							}else{
								result = false;
							}
						}
					}else{
						continue;
					}
					/*else {
						if(doSenderWhitelistCheckSecondMatch(msg, pattern, key, recipientAddress, ""+ssid, "wl")){
							return true;
						}
					}	*/											
				}
			}
		}
		//sender not in whitelist, do all country whitelist check.
		List<Pattern> senderRegex = prefixWLListPatternForSenderWLList.get(ssid+"_wl_all");
		if (senderRegex != null) {
			result = false;
			if(doSenderWhitelistRegex(msg, ""+ssid, "all", "wl", msg.getSenderAddress())){
				return true;
			}			
		}
		//if still not in all country whitelist, check replacement logic.
		senderRegex = prefixWLListPatternForSenderWLList.get(ssid+"_rp_all");
		if (senderRegex != null) {
			result = false;
			if(doSenderWhitelistRegex(msg, ""+ssid, "all", "rp", msg.getSenderAddress())){
				return true;
			}			
		}
		//ssid 级别的whitelist 存在，但是没有在whitelist 和替换策略里面，返回失败。
		if(result == false){
			return false;
		}else{
			//ssid = -1, default whitelist check
			if(ssid!=-1){
				if(cst.isNonPaSenderCheck(recipientAddress)){
					return false;
				}
				return doSenderWhitelistCheck(-1, msg);
			}
		}				
		return result;										
	}
	
	public boolean doVendorSenderWhitelistCheck(int ssid, GmmsMessage msg) {
		boolean result = true;
		String recipientAddress = msg.getRecipientAddress();
		if (recipientAddress.startsWith("+")) {
			recipientAddress = recipientAddress.substring(1);
		}
		if (recipientAddress.startsWith("00")) {
			recipientAddress = recipientAddress.substring(2);
		}
		if (recipientAddress.startsWith("0")) {
			recipientAddress = recipientAddress.substring(1);
		}
		List<Pattern> prefixList = ssidPrefixListPatternForSenderWLList.get(""+ssid);
		if (prefixList == null || prefixList.isEmpty() ) {
			
			//ssid = -2, default whitelist check
			if(ssid!=-2){
				return doVendorSenderWhitelistCheck(-2, msg);
			}else{
				return true;
			}		    
		}
		
		for (Pattern pattern : prefixList) {
			if (pattern != null) {
				Matcher matcher = null;
				matcher = pattern.matcher(recipientAddress);
				while (matcher != null && matcher.find()) {
					String key = matcher.group();
					if (recipientAddress.startsWith(key)) {
						result = false;
						//whitelist check
						if(doSenderWhitelistRegex(msg, ""+ssid, key, "wl", msg.getSenderAddress())){
							return true;
						}else{
							//replace check
							if(doSenderWhitelistRegex(msg, ""+ssid, key, "rp", msg.getSenderAddress())){
								return true;
							}else{
								result = false;
							}
						}
					}else{
						continue;
					}
					/*else {
						if(doSenderWhitelistCheckSecondMatch(msg, pattern, key, recipientAddress, ""+ssid, "wl")){
							return true;
						}
					}	*/											
				}
			}
		}
		//sender not in whitelist, do all country whitelist check.
		List<Pattern> senderRegex = prefixWLListPatternForSenderWLList.get(ssid+"_wl_all");
		if (senderRegex != null) {
			result = false;
			if(doSenderWhitelistRegex(msg, ""+ssid, "all", "wl", msg.getSenderAddress())){
				return true;
			}			
		}
		//if still not in all country whitelist, check replacement logic.
		senderRegex = prefixWLListPatternForSenderWLList.get(ssid+"_rp_all");
		if (senderRegex != null) {
			result = false;
			if(doSenderWhitelistRegex(msg, ""+ssid, "all", "rp", msg.getSenderAddress())){
				return true;
			}			
		}
		//ssid 级别的whitelist 存在，但是没有在whitelist 和替换策略里面，返回失败。
		if(result == false){
			return false;
		}else{
			//ssid = -2, default whitelist check
			if(ssid!=-2){
				return doVendorSenderWhitelistCheck(-2, msg);
			}
		}				
		return result;										
	}
	
	
	
	private int loadSsidSenderWhitelist(boolean isInit) {
		String path = GmmsUtility.getInstance().getSenderActionDir();
		
		try {
			if (path != null) {
				File conf = new File(path);		
				//<ssid,<wl_cc,List<<sender:wl:cc:rpsender>>>
				Map<String, Map<String, List<String>>> ssidSenderConfigMap = A2PCustomerConfig.parseWhiteSenderActionDir(conf);
				if(ssidSenderConfigMap!=null && !ssidSenderConfigMap.isEmpty()){
					Map<String, List<Pattern>> tempssidPrefixListPatternForSenderWLList = new ConcurrentHashMap<String, List<Pattern>>();					
					//<ssid_action(wl;rp)_cc,wlsender:action(wl;rp):cc>
					Map<String, List<Pattern>> tempprefixWLListPatternForSenderWLList = new ConcurrentHashMap<String, List<Pattern>>();
					//<wlsender:action(wl;rp):cc, sender>
					Map<String, String> tempprefixWLSenderMappingForSenderWL = new ConcurrentHashMap<String, String>();
					Map<String, Map<String, String>> tempSenderWhiteSets = new HashMap<String, Map<String, String>>();
					for(Map.Entry<String, Map<String, List<String>>> entry: ssidSenderConfigMap.entrySet()){
						String ssid = entry.getKey();
						//<wl_cc,<sender:wl:cc:rpsender>>
						Map<String, List<String>> ccSenders = entry.getValue();
						if(ccSenders!=null && !ccSenders.isEmpty()){
							Set<String> ccSet = new HashSet<> ();
							for(Map.Entry<String, List<String>> ccsenderEntry: ccSenders.entrySet()){
								
								String cc = ccsenderEntry.getKey();
								List<String> senders = ccsenderEntry.getValue();
								if(senders!=null && !senders.isEmpty()){
									List<String> senderWLList = new ArrayList<String> ();
									Map<String, String> whiteSet = new HashMap<String, String>();
									for(String senderEntry: senders){
										String senderKye = senderEntry.substring(0, senderEntry.lastIndexOf(":"));
										String rpValue = senderEntry.substring(senderEntry.lastIndexOf(":")+1);
										senderWLList.add(senderKye);
										tempprefixWLSenderMappingForSenderWL.put(senderKye, rpValue);
										whiteSet.put(senderKye, rpValue);   // this customer's (ssid) replacement, not another's
									}
									tempSenderWhiteSets.put(ssid+"_"+cc, whiteSet);
									Collections.sort(senderWLList,  new Comparator (){
										 @Override
									     public int compare(Object o1, Object o2)
									    {
									           String prefix1= (String )o1;
									           String prefix2= (String )o2;

									           return prefix2.length()-prefix1.length();
									    }
									});
									List<Pattern>  regexs  = new ArrayList<Pattern>();
									constructSenderListPattern(senderWLList, regexs);
									tempprefixWLListPatternForSenderWLList.put(ssid+"_"+cc, regexs);
									
								}
								ccSet.add(cc.split("_")[1]);
							}
							List<String> ccList = new ArrayList<String> ();
							ccList.addAll(ccSet);
							Collections.sort(ccList,  new Comparator (){
								 @Override
							     public int compare(Object o1, Object o2)
							    {
							           String prefix1= (String )o1;
							           String prefix2= (String )o2;

							           return prefix2.length()-prefix1.length();
							    }
							});
							List<Pattern>  regexs  = new ArrayList<Pattern>();
							constructSenderListPattern(ccList, regexs);
							tempssidPrefixListPatternForSenderWLList.put(ssid, regexs);
						}
					}										
					Map<String, List<Pattern>> temp = this.ssidPrefixListPatternForSenderWLList;
					this.ssidPrefixListPatternForSenderWLList = tempssidPrefixListPatternForSenderWLList;
					temp.clear();
					temp = this.prefixWLListPatternForSenderWLList;
					this.prefixWLListPatternForSenderWLList = tempprefixWLListPatternForSenderWLList;
					temp.clear();
					Map<String, String> temp1 = this.prefixWLSenderMappingForSenderWL;
					this.prefixWLSenderMappingForSenderWL = tempprefixWLSenderMappingForSenderWL;
					this.senderWhiteSets = tempSenderWhiteSets;
					temp1.clear();
					if(!isInit){
						String moduleName = System.getProperty("module");
				        if (ModuleManager.getInstance().getRouterModules().contains(moduleName)) {
				        	loadSenderWhitelistToRedis(moduleName);
				        }
					}
				}				
			}
		} catch (Exception e) {
			log.error("load loadSsidSenderWhitelist file failed", e);
		}
		return 0;
	}

	private int loadRoutingInfo() {
		return loadRoutingInfo("-a");
	}

	private int loadRoutingInfo(String action) {
		String path = GmmsUtility.getInstance().getRoutingFilePath();
		boolean startup = "startup".equals(action);
		boolean force = startup || "-f".equalsIgnoreCase(action);
		long begin = System.currentTimeMillis();
		try {
			log.info("Start reload routingInfo. action={}, path={}", action, path);
			Map<String, File> onDisk = path == null ? null : routingFilesOnDisk(new File(path));
			if (onDisk == null || onDisk.isEmpty()) {
				log.error("no routing file found, reload rejected, routing stays as it is. action={}, path={}", action, path);
				ConfigFilePublisher.getInstance().publishFailure("routing", "no routing file");
				return 1;
			}
			// the number routing files, loaded like the others (docs/号码路由单独文件设计.md 4)
			onDisk.putAll(numberRoutingFilesOnDisk(new File(path, Constant.NUMBER_ROUTING_DIR)));
			Map<String, RoutingFile> current = this.routingFiles;
			List<String> changed = new ArrayList<String>();
			Map<String, String> states = new HashMap<String, String>();
			long newest = 0L;
			for (Map.Entry<String, File> e : onDisk.entrySet()) {
				String state = fileState(e.getValue());
				states.put(e.getKey(), state);
				RoutingFile known = current.get(e.getKey());
				if (force || known == null || !String.valueOf(state).equals(known.state)) {
					changed.add(e.getKey());
					newest = Math.max(newest, e.getValue().lastModified());
				}
			}
			List<String> removed = new ArrayList<String>();
			for (String name : current.keySet()) {
				if (!onDisk.containsKey(name)) {
					removed.add(name);
				}
			}
			// the customer files and the number routing files each have their own limit
			String tooMany = tooManyRoutingFilesRemoved(countRoutingFiles(removed, false), countRoutingFiles(current.keySet(), false));
			String tooManyNumbers = tooManyRoutingFilesRemoved(countRoutingFiles(removed, true), countRoutingFiles(current.keySet(), true));
			if (tooMany != null || tooManyNumbers != null) {
				String why = tooMany != null ? tooMany : "number routing files: " + tooManyNumbers;
				log.error("routing reload rejected, routing stays as it is: {}. If this is intended, raise ReloadCustomerMaxRemovePercent and reload", why);
				ConfigFilePublisher.getInstance().publishFailure(tooMany != null ? "routing" : "routingNumber", why);
				return 1;
			}
			if (changed.isEmpty() && removed.isEmpty()) {
				log.info("Reload routingInfo completed, no routing file changed. action={}, files={}", action, onDisk.size());
				Map<String, String> none = new TreeMap<String, String>();
				publishRoutingResult(path, false, false, none, false);
				publishRoutingResult(path, false, false, none, true);
				return 0;
			}
			// a file written just now gets one interval to finish; one still changing fails on its own
			long waitMs = startup ? 0L : stableCheckMs();
			Map<String, String> failed = new TreeMap<String, String>();
			if (waitMs > 0 && System.currentTimeMillis() - newest < waitMs) {
				Thread.sleep(waitMs);
				for (String name : changed) {
					if (!String.valueOf(states.get(name)).equals(fileState(onDisk.get(name)))) {
						failed.put(name, "file still being written");
					}
				}
			}
			Map<String, RoutingFile> next = new HashMap<String, RoutingFile>(current);
			next.keySet().removeAll(removed);
			List<String> loadedNames = new ArrayList<String>();
			for (String name : changed) {
				if (failed.containsKey(name)) {
					continue;
				}
				try {
					File file = onDisk.get(name);
					boolean numbers = name.startsWith(NUMBER_FILE_KEY);
					A2PCustomerConfig block = A2PCustomerConfig.parseRoutingFile(file, routingSetName(name));
					com.king.gmms.routing.rule.RuleSet tables = loadRoutingRules(block, numbers);
					if (!String.valueOf(states.get(name)).equals(fileState(file))) {
						throw new IllegalStateException("file changed while being read");
					}
					next.put(name, new RoutingFile(states.get(name), block, tables));
					loadedNames.add(routingSetName(name));
				} catch (Exception e) {
					failed.put(name, String.valueOf(e.getMessage() == null ? e : e.getMessage()));
				}
			}
			int loaded = loadedNames.size();
			for (Map.Entry<String, String> e : failed.entrySet()) {
				log.error("routing file {} not loaded, it keeps its previous routing: {}", e.getKey(), e.getValue());
			}
			if (startup || loaded > 0 || !removed.isEmpty()) {
				// every table is replaced by one reference: a lookup sees one complete version, and the
				// old tables are left to lookups still using them (never cleared)
				List<com.king.gmms.routing.rule.RuleSet> sets = new ArrayList<com.king.gmms.routing.rule.RuleSet>();
				Map<String, A2PCustomerConfig> blocks = new ConcurrentHashMap<String, A2PCustomerConfig>();
				Map<String, A2PCustomerConfig> numberBlocks = new ConcurrentHashMap<String, A2PCustomerConfig>();
				for (Map.Entry<String, RoutingFile> e : next.entrySet()) {
					sets.add(e.getValue().tables);
					if (e.getKey().startsWith(NUMBER_FILE_KEY)) {
						numberBlocks.put(routingSetName(e.getKey()), e.getValue().block);
					} else {
						blocks.put(e.getKey(), e.getValue().block);
					}
				}
				this.routingFiles = next;
				this.routingInfoMap = blocks;
				this.numberRoutingInfoMap = numberBlocks;
				this.ruleIndex = new com.king.gmms.routing.rule.RuleIndex(sets);
				com.king.message.gmms.MessageStoreManager.recheckRoutingLevelColumn();
				com.king.message.gmms.MessageStoreManager.recheckInSenderAddrColumn();
				String moduleName = System.getProperty("module");
				boolean routerModule = !startup && ModuleManager.getInstance().getRouterModules().contains(moduleName);
				if (routerModule) {
					if (force) {
						loadRoutingInfoToRedis(moduleName);
					} else {
						List<String> removedNames = new ArrayList<String>();
						for (String name : removed) {
							removedNames.add(routingSetName(name));
						}
						loadRoutingInfoToRedis(moduleName, loadedNames, removedNames);
					}
				}
			}
			// each kind published when one of its files was read, removed or failed
			Map<String, String> failedMain = new TreeMap<String, String>(), failedNumbers = new TreeMap<String, String>();
			for (Map.Entry<String, String> e : failed.entrySet()) {
				if (e.getKey().startsWith(NUMBER_FILE_KEY)) {
					failedNumbers.put(routingSetName(e.getKey()), e.getValue());
				} else {
					failedMain.put(e.getKey(), e.getValue());
				}
			}
			List<String> touched = new ArrayList<String>(changed);
			touched.addAll(removed);
			publishRoutingResult(path, startup, countRoutingFiles(touched, false) > 0, failedMain, false);
			publishRoutingResult(path, startup, countRoutingFiles(touched, true) > 0, failedNumbers, true);
			log.info("Reload routingInfo completed. action={}, files={}, loaded={}, removed={}, failed={}, costMs={}", action,
					next.size(), loaded, removed.size(), failed.size(), System.currentTimeMillis() - begin);
			return failed.isEmpty() ? 0 : 1;
		} catch (Exception ex) {
			log.warn("reload routing info error. action=" + action + ", path=" + path, ex);
			ConfigFilePublisher.getInstance().publishFailure("routing", String.valueOf(ex));
			return 1;
		}
	}

	/** the rule set (block) name of a routing file: number/{customer}_num -> {customer}_num */
	private static String routingSetName(String fileKey) {
		return fileKey.startsWith(NUMBER_FILE_KEY) ? fileKey.substring(NUMBER_FILE_KEY.length()) : fileKey;
	}

	private static int countRoutingFiles(java.util.Collection<String> fileKeys, boolean numbers) {
		int n = 0;
		for (String k : fileKeys) {
			if (k.startsWith(NUMBER_FILE_KEY) == numbers) {
				n++;
			}
		}
		return n;
	}

	/**
	 * The result of one reload for the customer files (routing) or the number routing files (routingNumber):
	 * their content published when one of them was read, removed or failed, or when a failure is to be cleared.
	 */
	private void publishRoutingResult(String path, boolean startup, boolean touched, Map<String, String> failed, boolean numbers) {
		boolean hadFailed = numbers ? numberRoutingHasFailed : routingHasFailed;
		if (numbers) {
			numberRoutingHasFailed = !failed.isEmpty();
		} else {
			routingHasFailed = !failed.isEmpty();
		}
		if (startup || touched || hadFailed) {
			// hadFailed: the file that failed was deleted, or now loads
			publishRouting(path, failed, numbers);
		} else {
			ConfigFilePublisher.getInstance().publishResultOk(numbers ? "routingNumber" : "routing");
		}
	}

	/** routing files in the directory: block name -> file; null if it cannot be read */
	private static Map<String, File> routingFilesOnDisk(File dir) {
		File[] files = dir.listFiles();
		if (files == null) {
			return null;
		}
		Map<String, File> out = new HashMap<String, File>();
		for (File f : files) {
			if (f.isFile() && f.getName().endsWith(Constant.ROUTING_SUFFER_FEX)) {
				String name = f.getName().substring(0, f.getName().indexOf(Constant.ROUTING_SUFFER_FEX)).trim();
				if (name.endsWith(Constant.NUMBER_ROUTING_SUFFER)) {
					log.warn("[ROUTING] {} not loaded: a number routing file belongs in {}/", f.getName(), Constant.NUMBER_ROUTING_DIR);
					continue;
				}
				out.put(name, f);
			}
		}
		return out;
	}

	/** the number routing files {customer}_num_routingInfo.cfg in dir: number/{customer}_num -> file; none when no dir */
	private static Map<String, File> numberRoutingFilesOnDisk(File dir) {
		Map<String, File> out = new HashMap<String, File>();
		File[] files = dir.listFiles();
		if (files == null) {
			return out;
		}
		String suffix = Constant.NUMBER_ROUTING_SUFFER + Constant.ROUTING_SUFFER_FEX;
		for (File f : files) {
			if (!f.isFile()) {
				continue;
			}
			if (f.getName().endsWith(suffix) && f.getName().length() > suffix.length()) {
				out.put(NUMBER_FILE_KEY + f.getName().substring(0, f.getName().length() - Constant.ROUTING_SUFFER_FEX.length()).trim(), f);
			} else if (f.getName().endsWith(Constant.ROUTING_SUFFER_FEX)) {
				log.warn("[ROUTING] {}/{} not loaded: a number routing file is named {customer}{}", Constant.NUMBER_ROUTING_DIR,
						f.getName(), suffix);
			}
		}
		return out;
	}

	private String tooManyRoutingFilesRemoved(int removed, int total) {
		int maxPercent = 20;
		try {
			maxPercent = Integer.parseInt(GmmsUtility.getInstance().getCommonProperty("ReloadCustomerMaxRemovePercent", "20").trim());
		} catch (Exception e) {
			log.warn("Invalid ReloadCustomerMaxRemovePercent, using {}", maxPercent);
		}
		if (maxPercent >= 100 || total == 0 || removed * 100L <= (long) maxPercent * total) {
			return null;
		}
		return removed + " of " + total + " routing files would be removed, limit " + maxPercent + "%";
	}

	/**
	 * The rules of one routing file (docs/路由重构设计.md 2.2, 2.5, 2.7). A wrong rule fails the file, which then keeps
	 * its previous routing; the old config names and unknown ones are warned about and not used.
	 */
	private com.king.gmms.routing.rule.RuleSet loadRoutingRules(A2PCustomerConfig block, boolean numbers) throws CustomerConfigurationException {
		Map<String, String> lines = block.getLinesWithOriginalNames();
		if (lines.isEmpty()) {
			throw new CustomerConfigurationException("empty routing file");
		}
		int ssid = -1;
		if (block.isConfigured("CCBSSID")) {
			ssid = block.getMandatoryInt("CCBSSID");
		} else if (!block.getShortName().endsWith(Constant.DEFAULT_ROUTING_SUFFER)) {
			// only {service type}_default files have no ssid; without one the routes of any other file are never found
			throw new CustomerConfigurationException("no CCBSSID");
		}
		block.setSsid(ssid);
		// a channel by its short name; a number that is no name is an ssid (operator and number routes wrote ssids)
		com.king.gmms.routing.rule.RuleSet set = com.king.gmms.routing.rule.RuleSet.parse(block, ssid, n -> {
			int x = getSSidbyCustomerNameshort(getShortNameByValue(n));
			return x <= 0 && n.matches("\\d+") ? Integer.parseInt(n) : x;
		}, numbers);
		for (String w : set.warnings()) {
			log.warn("[ROUTING] {}", w);
		}
		return set;
	}

	/** the channel the main route picks for a new MT of ossid, 0 when it is not routed (tools, tests) */
	public int mainRouteRssid(int ossid, GmmsMessage msg) {
		GmmsMessage m = new GmmsMessage(msg);
		m.setOSsID(ossid);
		com.king.gmms.routing.rule.RuleRouter.Choice c = new com.king.gmms.routing.rule.RuleRouter(this).main(m, false);
		return c.ok() ? c.rssid : 0;
	}

	/** the routing rules now in use */
	public com.king.gmms.routing.rule.RuleIndex routingRules() {
		return ruleIndex;
	}

	/** the channel a rule's channel is sent to after the system routing replacement (vendorRoutingReplacement.cfg) */
	public int replacedChannel(GmmsMessage msg, int rssid) {
		if (systemRoutingReplacementPrefixPattern == null || systemRoutingReplacementPrefixPattern.isEmpty()) {
			return rssid;
		}
		GmmsMessage probe = new GmmsMessage();
		probe.setRecipientAddress(msg.getRecipientAddress());
		probe.setOSsID(msg.getOSsID());
		probe.setRSsID(rssid);
		return doSystemRoutingReplacement(probe) ? probe.getRSsID() : rssid;
	}

	/** a recipient on the routing whitelist (or sent to a blackhole channel lately) takes the first channel of a Relay */
	public boolean routeToFirstChannel(int ossid, GmmsMessage msg) {
		A2PCustomerInfo o = getCustomerBySSID(ossid);
		return whitelist != null && whitelist.allowWhenRouting(msg) || recipientRecentlyBlackholed(o, msg.getRecipientAddress());
	}

	/** Redis key of SMSOptionCheckRecipientNotContinueFilter: one per customer and recipient, for every Core */
	static String notContinueKey(int ossid, String recipient) {
		return "notcontinue:" + ossid + ":" + recipient;
	}

	/**
	 * SMSOptionCheckRecipientNotContinueFilter: whether an MT of this customer to this recipient went to a blackhole
	 * channel within SMSOptionRecipientContinueFilterExpiredTime. This Core's own cache first, then Redis (an MT to the
	 * same recipient may be on another Core: another sender, another long SMS). Redis not answering: not known, routed as usual.
	 */
	public boolean recipientRecentlyBlackholed(A2PCustomerInfo o, String recipient) {
		if (o == null || recipient == null || !o.isSmsOptionRecipientNotContinueFilter()) {
			return false;
		}
		if (o.getReicipientCache() != null && o.getReicipientCache().asMap().containsKey(recipient)) {
			return true;
		}
		com.king.redis.RedisClient redis = GmmsUtility.getInstance().getRedisClient();
		return redis != null && redis.getString(notContinueKey(o.getSSID(), recipient)) != null;
	}

	/** an MT of this customer went to a blackhole channel: its recipient is kept for SMSOptionRecipientContinueFilterExpiredTime */
	public void markRecipientBlackholed(A2PCustomerInfo o, String recipient) {
		if (o == null || recipient == null || !o.isSmsOptionRecipientNotContinueFilter()) {
			return;
		}
		if (o.getReicipientCache() != null) {
			o.getReicipientCache().put(recipient, "true");
		}
		com.king.redis.RedisClient redis = GmmsUtility.getInstance().getRedisClient();
		if (redis != null) {
			redis.setString(notContinueKey(o.getSSID(), recipient), "1", o.getRecipientContinueFilterSeconds());
		}
	}

	public boolean isBlackhole(int ssid) {
		A2PCustomerInfo r = ssid > 0 ? getCustomerBySSID(ssid) : null;
		return r != null && "blackhole".equalsIgnoreCase(r.getRole());
	}

	/** the KeywordId of a routing rule on the content (contentTemplate.cfg) */
	public boolean contentKeywordMatches(GmmsMessage msg, String keywordId) {
		return contentTpl != null && contentTpl.checkContent(msg, keywordId);
	}

	/**
	 * Which customers use each channel, for the portal. index: channel -> [{customer, ssid, routes: count}];
	 * routes: channel|customer -> [{type, attributes of the routing entry}], apart because a channel used
	 * by thousands of customers with many prefixes would otherwise be one value of many megabytes
	 */
	private void buildChannelIndex(Map<String, A2PCustomerConfig> blocks, Map<String, String> index, Map<String, String> routes) {
		Map<String, Map<String, List<Map<String, String>>>> channels = new TreeMap<String, Map<String, List<Map<String, String>>>>();
		for (Map.Entry<String, A2PCustomerConfig> b : blocks.entrySet()) {
			for (String key : b.getValue().getLinesWithOriginalNames().keySet()) {
				if (!com.king.gmms.routing.rule.RuleSet.isRoutingKey(key)) {
					continue;
				}
				A2PCustomerMultiValue relays = b.getValue().parseRoutingMultiValue(key);
				if (relays == null) {
					continue;
				}
				for (Group g : relays.getAllGroups()) {
					if (g.getAttr("Relay") == null || g.getAttr("Relay").getStringValue() == null) {
						continue;
					}
					Map<String, String> route = new TreeMap<String, String>();
					route.put("type", key);
					for (AttrPair attr : g.getAllAttrs()) {
						route.put(attr.getItem(), attr.getStringValue());
					}
					for (String part : g.getAttr("Relay").getStringValue().split("[;,]")) {
						String channel = getShortNameByValue(part.split(":")[0].trim());
						if (channel.length() == 0) {
							continue;
						}
						Map<String, List<Map<String, String>>> users = channels.get(channel);
						if (users == null) {
							users = new TreeMap<String, List<Map<String, String>>>();
							channels.put(channel, users);
						}
						List<Map<String, String>> userRoutes = users.get(b.getKey());
						if (userRoutes == null) {
							userRoutes = new ArrayList<Map<String, String>>();
							users.put(b.getKey(), userRoutes);
						}
						if (!userRoutes.contains(route)) {
							userRoutes.add(route);
						}
					}
				}
			}
		}
		for (Map.Entry<String, Map<String, List<Map<String, String>>>> c : channels.entrySet()) {
			List<Map<String, Object>> users = new ArrayList<Map<String, Object>>();
			for (Map.Entry<String, List<Map<String, String>>> u : c.getValue().entrySet()) {
				Map<String, Object> user = new LinkedHashMap<String, Object>();
				user.put("customer", u.getKey());
				user.put("ssid", blocks.get(u.getKey()).getConfValue("CCBSSID", ""));
				user.put("routes", u.getValue().size());
				users.add(user);
				routes.put(c.getKey() + "|" + u.getKey(), com.alibaba.fastjson.JSON.toJSONString(u.getValue()));
			}
			index.put(c.getKey(), com.alibaba.fastjson.JSON.toJSONString(users));
		}
	}

	/** numbers: the number routing files, as routingNumber (docs/号码路由单独文件设计.md 5.2) */
	private void publishRouting(final String path, final Map<String, String> failed, boolean numbers) {
		final Map<String, A2PCustomerConfig> blocks = numbers ? this.numberRoutingInfoMap : this.routingInfoMap;
		final String name = numbers ? "routingNumber" : "routing";
		final String file = numbers ? new File(path, Constant.NUMBER_ROUTING_DIR).getPath() : path;
		ConfigFilePublisher.getInstance().publishLater(name, new Runnable() {
			public void run() {
				try {
					StringBuilder sb = new StringBuilder();
					for (Map.Entry<String, String> e : failed.entrySet()) {
						sb.append(sb.length() == 0 ? "" : ";").append(e.getKey()).append(':').append(e.getValue());
					}
					Map<String, String> fields = new HashMap<String, String>();
					fields.put(name + ".failed", sb.toString());
					Map<String, String> index = new TreeMap<String, String>();
					Map<String, String> routes = new TreeMap<String, String>();
					buildChannelIndex(blocks, index, routes);
					ConfigFilePublisher.getInstance().publishBlocks(name, file, blocks, failed.isEmpty() ? "ok" : "partial",
							null, fields, index, routes);
				} catch (Exception e) {
					log.warn(name + " content not published to Redis", e);
				}
			}
		});
	}

	/** the routing rules of every file to Redis: hash routingInfo{core}.Rules:{file}, field = layer:level:group:priority */
	public void loadRoutingInfoToRedis(String core){
		final com.king.redis.RedisClient redis = GmmsUtility.getInstance().getRedisClient();
		Set<String> keys = redis.smembers("routingkey");
		final List<String> stale = new ArrayList<String>();
		if (keys != null) {
			for (String key : keys) {
				if (key.contains(core)) {
					stale.add(key);
				}
			}
		}
		final Map<String, Map<String, String>> out = new HashMap<String, Map<String, String>>();
		for (com.king.gmms.routing.rule.RuleSet set : ruleIndex.sets()) {
			out.put("routingInfo" + core + ".Rules:" + set.name(), set.describe());
		}
		redis.getStateRedis().runPipeline(p -> {
			for (String k : stale) {
				p.del(k);
				p.srem("routingkey", k);
			}
			for (Map.Entry<String, Map<String, String>> e : out.entrySet()) {
				if (!e.getValue().isEmpty()) {
					p.hset(e.getKey(), e.getValue());
					p.sadd("routingkey", e.getKey());
				}
			}
		});
	}

	/**
	 * The routing rules of the files one reload read (their Rules key rewritten) or removed (deleted); the other
	 * files' keys stay as they are (docs/号码路由单独文件设计.md 5.1).
	 */
	private void loadRoutingInfoToRedis(String core, final List<String> loaded, final List<String> removed) {
		final com.king.redis.RedisClient redis = GmmsUtility.getInstance().getRedisClient();
		final com.king.gmms.routing.rule.RuleIndex index = this.ruleIndex;
		final String prefix = "routingInfo" + core + ".Rules:";
		redis.getStateRedis().runPipeline(p -> {
			for (String name : removed) {
				p.del(prefix + name);
				p.srem("routingkey", prefix + name);
			}
			for (String name : loaded) {
				com.king.gmms.routing.rule.RuleSet set = index.byName(name);
				Map<String, String> rules = set == null ? null : set.describe();
				p.del(prefix + name);
				if (rules != null && !rules.isEmpty()) {
					p.hset(prefix + name, rules);
					p.sadd("routingkey", prefix + name);
				} else {
					p.srem("routingkey", prefix + name);
				}
			}
		});
	}

	private void loadPhonePrefixInfo(A2PCustomerConfig config){
		A2PCustomerConfig phonePrefixBlock = phonePrefixMap.get(config.getShortName());
		if(phonePrefixBlock != null){
			try {
				//initSsidtoPhonePrefix(phonePrefixBlock);
				initSenderReplacementPrefix(config);
			} catch (Exception e) {
				log.info("Init phonePrefix info error when reload phonePrefix.cfg, ssid={} {} Ignored {}",
								phonePrefixBlock.getSSID(), phonePrefixBlock
										.getShortName(), e);
			}
		}
	}

	private int loadPhonePrefix() {

		try {
			if (this.comparePhonePrefixConfBlocks()) {
				if (!confBlockMap2Remove.isEmpty()
						|| !confBlockMap2Reload.isEmpty()) {
					try {
						this.initPhonePrefixBlocks();
					} catch (CustomerConfigurationException e1) {
						log.error("init PhonePrefixInfoBlocks error when invoke loadPhonePrefix() ",
										e1.getMessage());
					}

					for (A2PCustomerConfig block : this.confBlockMap2Remove.values()) {
						// clear phonePrefix info
						clearSsidtoPhonePrefix(block.getSSID());
						String shortName = block.getShortName();
						//update phone prefix info:
						if (this.confBlockMap2Reload.containsKey(shortName)) {
							A2PCustomerConfig newBlock = confBlockMap2Reload.remove(shortName);
							this.loadPhonePrefixInfo(newBlock);
						}
					}

					//new added or update phone prefix info
					for (A2PCustomerConfig block : this.confBlockMap2Reload.values()) {
						this.loadPhonePrefixInfo(block);
					}
					ConfigFilePublisher.getInstance().publishBlocks("phonePrefix",
							GmmsUtility.getInstance().getPhonePrefixFile(), phonePrefixMap, "ok", null, null);
				}
			}else{
				if(log.isDebugEnabled()){
					log.debug("there is no change for phonePrefix.cfg file, A2P will quit.");
				}
			}

		} catch (Exception ex) {
			log.warn("{} not loaded, the sender replacement rules in use are kept ({} block(s)): {}",
					GmmsUtility.getInstance().getPhonePrefixFile(), phonePrefixMap.size(), ex.getMessage());
			ConfigFilePublisher.getInstance().publishFailure("phonePrefix");
			return 1;
		} finally {
			confBlockMap2Remove.clear();
			confBlockMap2Reload.clear();
		}

		return 0;
	}

	public void init() {
		try {
			a2pIP = GmmsUtility.getInstance().getCommonProperty("ServiceIP");
			if (a2pIP == null || a2pIP.length() == 0) {
				log.error("Missing Mandatory configure item: ServiceIP!");
				return;
			}

			// get routingInfo from cfg
			initRoutingInfoBlocks();

			// get senderReplacement from cfg
			initPhonePrefixBlocks();
			
			//get recipientRuleFile.cfg
			loadRecipientAddressRule();

			initCustomerInfo();
			// the phone prefix tables are built by now; only startup and RELOAD_PHONE_PREFIX write them
			ConfigFilePublisher.getInstance().publishBlocks("phonePrefix",
					GmmsUtility.getInstance().getPhonePrefixFile(), phonePrefixMap, "ok", null, null);

			blacklist = initBlacklistInfo();
			whitelist = initWhitelistInfo();

			contentTpl = initContentTemplate();

			//load senderWhitelist.cfg
			loadSsidSenderWhitelist(true);
			loadSsidSenderBlacklist(true);
			loadSsidRecipientBlacklist(true);
			//content blacklist
			loadSsidContentlist(true, true);
			//content whitelist
			loadSsidContentlist(true, false);
			
			//vendorTemplateReplacement.cfg
			loadVendorTemplateReplacement();
			loadVendorReplacement(true);

			configMonitor = new ConfigMonitor();
			configMonitorThread = new Thread(A2PThreadGroup.getInstance(), configMonitor,
					"OPModeConfigMonitor");
			configMonitorThread.start();
		} catch (CustomerConfigurationException ce) {
			log.error("Failed to initCustomerConfigure!{}", ce.getMessage());
		}
	}

	private void initPhonePrefixBlocks() throws CustomerConfigurationException {
		String path = GmmsUtility.getInstance().getPhonePrefixFile();
		if (path != null) {
			File conf = new File(path);
			this.phonePrefixTime = conf.lastModified();
			this.phonePrefixMap = A2PCustomerConfig.parse(conf);
			if (phonePrefixMap == null) {
				// no senderReplacement.cfg: no sender replacement prefixes
				log.warn("{} not loaded, no sender replacement prefix", path);
				phonePrefixMap = new HashMap<String, A2PCustomerConfig>();
			}
			for (A2PCustomerConfig block : phonePrefixMap.values()) {
				try {

					int ssid = -1;
					ssid = block.getMandatoryInt("CCBSSID");					
					block.setSsid(ssid);
				} catch (Exception e) {
					log.error("Exception ignored:" + e.getMessage(), e);
					continue;
				}
			}
		}
	}

	private void initRoutingInfoBlocks() throws CustomerConfigurationException {
		String path = GmmsUtility.getInstance().getRoutingFilePath();
		if (path != null) {
			File conf = new File(path);

			this.routingInfoMap = A2PCustomerConfig.parseRoutingInfo(conf);
			initRoutingBlockMaps();
		}
	}

	private void initRoutingBlockMaps() throws CustomerConfigurationException {
		for (A2PCustomerConfig block : routingInfoMap.values()) {
			int ssid = -1;
			try {
				ssid = block.getMandatoryInt("CCBSSID");
				log.debug("short name and ssid is {},{}", block.getShortName(), ssid);								
				block.setSsid(ssid);
			} catch (Exception e) {// modified by Jianming in v1.0.1
				log.error("Ignore block error with CCBSSID={},shortName={}",
						ssid, block.getShortName(), e);
				continue;
			}

		}

	}

	private String getFileCheckSum(File file) {
		String md5Sum = null;
		FileInputStream fin = null;
		BufferedReader reader = null;
		try {
			fin = new FileInputStream(file);
			reader = new BufferedReader(new InputStreamReader(fin));
			ByteBuffer buffer = new ByteBuffer();
			String line = null;
			Map<String, String> ssidMap = new HashMap<>();
			while ((line = reader.readLine()) != null) {
				buffer.appendString(line);
				if(line.startsWith("CCBSSID")){
					String[] lines = line.split(":");
					if(ssidMap.get(lines[1].trim()) ==null){
						ssidMap.put(lines[1], lines[1]);
					}else{
						log.error("CCBSSID duplicate, please change it first,{}", lines[1]);
						return null;
					}
				}
			}
			md5Sum = HttpUtils.encrypt(buffer.getBuffer(), "MD5");
			reader.close();
			fin.close();
		} catch (IOException ex) {
			log.error(ex, ex);
		}
		return md5Sum;
	}

	/**
	 * reload customers: build a new snapshot from cm.cfg and publish it in one step.
	 * Runs on reloadExecutor only.
	 *
	 * @return
	 */
	/** size and modification time of a file or of every file under a directory; null if not readable */
	private static String fileState(File file) {
		if (file == null || !file.exists()) {
			return null;
		}
		if (file.isFile()) {
			return file.getName() + ":" + file.length() + ":" + file.lastModified();
		}
		File[] children = file.listFiles();
		if (children == null) {
			return null;
		}
		Arrays.sort(children);
		StringBuilder sb = new StringBuilder();
		for (File child : children) {
			sb.append(fileState(child)).append(';');
		}
		return sb.toString();
	}

	private long stableCheckMs() {
		try {
			return Long.parseLong(GmmsUtility.getInstance().getCommonProperty("ConfigFileStableCheckMs", "500").trim());
		} catch (Exception e) {
			log.warn("Invalid ConfigFileStableCheckMs, using 500");
			return 500L;
		}
	}

	private static long newestModified(File file) {
		long newest = file.lastModified();
		File[] children = file.isDirectory() ? file.listFiles() : null;
		if (children != null) {
			for (File child : children) {
				newest = Math.max(newest, newestModified(child));
			}
		}
		return newest;
	}

	/**
	 * The state of a file that stopped changing (the same for ConfigFileStableCheckMs), so a reload does
	 * not read a file still being written; null if it keeps changing or cannot be read.
	 */
	private String stableFileState(File file) {
		long waitMs = stableCheckMs();
		String state = fileState(file);
		// last written long enough ago: nothing is writing it, no need to wait
		if (waitMs <= 0 || (state != null && System.currentTimeMillis() - newestModified(file) >= waitMs)) {
			return state;
		}
		for (int i = 0; i < CONFIG_FILE_STABLE_ATTEMPTS && state != null; i++) {
			try {
				Thread.sleep(waitMs);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				return null;
			}
			String now = fileState(file);
			if (state.equals(now)) {
				return state;
			}
			state = now;
		}
		return null;
	}

	/**
	 * A half-written or wrong file looks like many customers removed: why it must be rejected, or null.
	 * Limit ReloadCustomerMaxRemovePercent (default 20); 100 allows anything, even an empty file.
	 */
	private String tooManyRemoved(CustomerSnapshot old, Map<String, A2PCustomerConfig> blocks) {
		int total = old.confBlockMap.size();
		if (total == 0) {
			return null;
		}
		int maxPercent = 20;
		try {
			maxPercent = Integer.parseInt(GmmsUtility.getInstance().getCommonProperty("ReloadCustomerMaxRemovePercent", "20").trim());
		} catch (Exception e) {
			log.warn("Invalid ReloadCustomerMaxRemovePercent, using {}", maxPercent);
		}
		if (maxPercent >= 100) {
			return null;
		}
		int removed = 0;
		for (String name : old.confBlockMap.keySet()) {
			if (!blocks.containsKey(name)) {
				removed++;
			}
		}
		if (blocks.isEmpty()) {
			return "no customer in the file";
		}
		if (removed * 100L > (long) maxPercent * total) {
			return removed + " of " + total + " customers would be removed, limit " + maxPercent + "%";
		}
		return null;
	}

	/**
	 * Customers as the snapshot runs them (a customer that failed to load keeps its old block) to
	 * Redis for the portal, with the ssid -> shortName index.
	 */
	private void publishCustomers(CustomerSnapshot snapshot, List<String> failed, List<String> kept) {
		try {
			Map<String, String> ssidIndex = new HashMap<String, String>();
			for (Map.Entry<Integer, A2PCustomerInfo> e : snapshot.ssid_cust_map.entrySet()) {
				ssidIndex.put(String.valueOf(e.getKey()), e.getValue().getShortName());
			}
			Map<String, String> fields = new HashMap<String, String>();
			fields.put("cm.failed", failed == null ? "" : String.join(",", failed));
			fields.put("cm.kept", kept == null ? "" : String.join(",", kept));
			fields.put("cm.fileMd5", snapshot.confFileVersion == null ? "" : snapshot.confFileVersion);
			ConfigFilePublisher.getInstance().publishBlocks("cm", confFile, snapshot.confBlockMap,
					failed == null || failed.isEmpty() ? "ok" : "partial", ssidIndex, fields);
		} catch (Exception e) {
			log.warn("cm.cfg content not published to Redis", e);
		}
	}

	private int loadCustomers() {
		File conf = new File(confFile);
		String confState = stableFileState(conf);
		if (confState == null) {
			log.error("cm.cfg is still being written, reload rejected, every customer keeps its config. Send the reload again when the file is complete");
			ConfigFilePublisher.getInstance().publishFailure("cm", "file still being written");
			return 1;
		}
		String md5Sum = this.getFileCheckSum(conf);
		CustomerSnapshot old = cs();
		if (md5Sum == null) {
			log.error("cm.cfg is empty or cannot be read, reload rejected, every customer keeps its config");
			ConfigFilePublisher.getInstance().publishFailure("cm", "file empty or unreadable");
			return 1;
		}
		if (md5Sum.equals(old.confFileVersion) && old.complete) {
			log.warn("No need to load cm.cfg. confFileVersion={}, md5Sum={}", new Object[] { old.confFileVersion, md5Sum });
			ConfigFilePublisher.getInstance().publishResultOk("cm");    // a rejected reload is over: the file is what runs
			return 1;
		}
		log.info("ConfBlock change, confFileVersion={}, md5Sum={}", new Object[] { old.confFileVersion, md5Sum });
		Map<String, A2PCustomerConfig> blocks;
		try {
			blocks = A2PCustomerConfig.parse(conf);
		} catch (Exception e) {
			// nothing published: every customer keeps its current config
			log.error("parse cm.cfg failed, keep the current customers", e);
			ConfigFilePublisher.getInstance().publishFailure("cm", "parse failed");
			return 1;
		}
		if (!confState.equals(fileState(conf))) {
			log.error("cm.cfg changed while it was being read, reload rejected, every customer keeps its config");
			ConfigFilePublisher.getInstance().publishFailure("cm", "file changed while reading");
			return 1;
		}
		String tooMany = tooManyRemoved(old, blocks);
		if (tooMany != null) {
			log.error("cm.cfg reload rejected, every customer keeps its config: {}. If this is intended, raise ReloadCustomerMaxRemovePercent and reload", tooMany);
			ConfigFilePublisher.getInstance().publishFailure("cm", tooMany);
			return 1;
		}
		// routing files are not re-read here: routing changes only with RELOAD_ROUTING
		// senderReplacement.cfg is not re-read here: RELOAD_PHONE_PREFIX finds its changes by comparing
		// with phonePrefixMap, so replacing the map here would make that command see nothing to do

		CustomerChanges changes = buildSnapshot(old, blocks, md5Sum);
		if (!customers.compareAndSet(old, changes.snapshot.freeze())) {
			// only reloadExecutor publishes, so this means someone bypassed it
			log.error("customer snapshot changed during reload, discard generation {}", changes.snapshot.generation);
			return 1;
		}
		log.info("customer snapshot {} published, changed customers: {}, failed customers: {}",
				new Object[] { changes.snapshot.generation, changes.changed.size(), changes.failed });
		applyCustomerChanges(changes);
		publishCustomers(cs(), changes.failed, changes.kept);
		return changes.failed.isEmpty() ? 0 : 1;
	}

	/** A built snapshot plus the customers that differ from the previous one. */
	private static final class CustomerChanges {
		final CustomerSnapshot snapshot;
		/** {old, new}: old is null for an added customer, new is null for a removed one */
		final List<A2PCustomerInfo[]> changed = new ArrayList<A2PCustomerInfo[]>();
		/** shortNames whose new config could not be loaded; they keep the old config */
		final List<String> failed = new ArrayList<String>();
		/** customers no longer in the file, kept because a new block failed to load (maybe their new name) */
		final List<String> kept = new ArrayList<String>();

		CustomerChanges(CustomerSnapshot snapshot) {
			this.snapshot = snapshot;
		}
	}

	/**
	 * Build a new snapshot from the parsed cm.cfg blocks. Only reads {@code old};
	 * nothing outside the new snapshot is changed, so a failure here leaves the
	 * running customers untouched. Customers whose block did not change reuse
	 * their parsed A2PCustomerInfo.
	 */
	private CustomerChanges buildSnapshot(CustomerSnapshot old, Map<String, A2PCustomerConfig> blocks,
			String version) {
		CustomerSnapshot b = new CustomerSnapshot();
		b.generation = old.generation + 1;
		CustomerChanges changes = new CustomerChanges(b);

		// shortName -> ssid of every customer in the new cm.cfg, used to resolve references between customers
		for (A2PCustomerConfig block : blocks.values()) {
			try {
				int ssid = block.getMandatoryInt("CCBSSID");
				block.setSsid(ssid);
				b.shortName_ssid_map.put(block.getShortNameWithoutService(), ssid);
			} catch (Exception e) {
				log.error("Exception ignored:" + e.getMessage(), e);
			}
		}
		// a parsed A2PCustomerInfo does not depend on other customers (assignValue never resolves
		// shortNames), references between customers are rebuilt below by indexing every customer
		Set<Integer> usedSsids = new HashSet<Integer>();
		Set<String> loadedNames = new HashSet<String>();
		boolean addedBlockFailed = false;
		// pass 0 keeps the unchanged customers, pass 1 loads the changed and added ones, so a
		// changed customer that collides with an unchanged one on CCBSSID is the one that fails
		for (int pass = 0; pass < 2; pass++) {
			for (A2PCustomerConfig block : blocks.values()) {
				String shortName = block.getShortName();
				A2PCustomerConfig oldBlock = old.confBlockMap.get(shortName);
				A2PCustomerInfo oldCust = oldBlock == null ? null : old.ssid_cust_map.get(oldBlock.getSSID());
				boolean unchanged = oldCust != null && block.compareTo(oldBlock) == 0;
				if (unchanged != (pass == 0)) {
					continue;
				}

				A2PCustomerConfig useBlock = block;
				A2PCustomerInfo cust = null;
				if (unchanged) {
					cust = oldCust;
				} else {
					try {
						cust = parseCustomer(block, b.shortName_ssid_map);
						if (!usedSsids.add(cust.getSSID())) {
							throw new CustomerConfigurationException("duplicated CCBSSID " + cust.getSSID());
						}
					} catch (Exception e) {
						log.error("load customer failed, shortName={}, keep its current config", shortName, e);
						changes.failed.add(shortName);
						if (oldCust == null) {
							addedBlockFailed = true;
						}
						if (oldCust == null || !usedSsids.add(oldCust.getSSID())) {
							continue;
						}
						useBlock = oldBlock;
						cust = oldCust;
					}
				}
				if (cust == oldCust) {
					usedSsids.add(cust.getSSID());
				}
				try {
					indexCustomer(b, useBlock, cust);
				} catch (Exception e) {
					log.error("index customer failed, shortName={}", shortName, e);
					changes.failed.add(shortName);
				}
				b.confBlockMap.put(shortName, useBlock);
				loadedNames.add(cust.getShortName());
				if (cust != oldCust) {
					changes.changed.add(new A2PCustomerInfo[] { oldCust, cust });
				}
			}
		}
		for (Map.Entry<String, A2PCustomerConfig> e : old.confBlockMap.entrySet()) {
			if (!blocks.containsKey(e.getKey())) {
				A2PCustomerInfo oldCust = old.ssid_cust_map.get(e.getValue().getSSID());
				if (oldCust != null) {
					// a failed new block may be this customer under a new name: do not lose the channel.
					// The snapshot is incomplete, so the next reload decides again.
					if (addedBlockFailed && usedSsids.add(oldCust.getSSID())) {
						try {
							indexCustomer(b, e.getValue(), oldCust);
							b.confBlockMap.put(e.getKey(), e.getValue());
							b.shortName_ssid_map.put(e.getValue().getShortNameWithoutService(), oldCust.getSSID());
							loadedNames.add(oldCust.getShortName());
							changes.kept.add(e.getKey());
							log.error("customer {} is no longer in cm.cfg but a new customer failed to load ({}), keep it until the next reload",
									e.getKey(), changes.failed);
							continue;
						} catch (Exception ex) {
							log.error("keep customer failed, shortName={}", e.getKey(), ex);
						}
					}
					changes.changed.add(new A2PCustomerInfo[] { oldCust, null });
				}
			}
		}
		// names of customers that failed to load must not resolve
		b.shortName_ssid_map.keySet().retainAll(loadedNames);

		// needs currentA2P, which is known once all customers are indexed
		for (A2PCustomerConfig block : b.confBlockMap.values()) {
			initConnectedRelayInfo(b, block);
		}
		initCurrentA2Ps(b);
		if (b.currentA2P <= 0) {
			log.error("Error getting the SSID of Current A2P by serviceIP:{}", a2pIP);
		}
		b.confFileVersion = version;
		b.complete = changes.failed.isEmpty();
		return changes;
	}

	/**
	 * Side effects of a published snapshot, only for the customers that changed:
	 * connection maps, sessions, retry policy, routing ALLOW, throttling.
	 */
	private void applyCustomerChanges(CustomerChanges changes) {
		StringBuffer cmString = new StringBuffer().append("begin reload cm.cfg on:" + new Date() + "\r\n");
		Set<String> rmShortName = new HashSet<String>();
		Set<Integer> ssids = new HashSet<Integer>();
		Map<Integer, RetryPolicyInfo> retryPolicies = RetryPolicyManager.getInstance().getSsid_policy_map();

		// clean up every old customer first, then build the new ones: a renamed customer (one new, one
		// removed entry with the same ssid) or two customers swapping ssids must not have the new state
		// cleared by the clean-up of the old customer. Only changed customers are in this list.
		for (A2PCustomerInfo[] pair : changes.changed) {
			A2PCustomerInfo oldCust = pair[0];
			A2PCustomerInfo newCust = pair[1];
			if (oldCust != null) {
				int oldSsid = oldCust.getSSID();
				if (newCust == null) {
					rmShortName.add(oldCust.getShortName());
				}
				if (newCust == null || newCust.getSSID() != oldSsid) {
					retryPolicies.remove(oldSsid);
				}
				// each step on its own: one failing must not skip the others or the next customers
				try {
					clearConnectionMap(oldCust);
					int removedServerInfo = clearServerInfoMapBySsid(oldSsid);
					if (removedServerInfo > 0) {
						log.info("clearCustomerInfo removed stale serverInfoMap entries. ssid={}, removed={}",
								oldSsid, removedServerInfo);
					}
					breakCustomerSessions(oldCust);
				} catch (Exception e) {
					log.error("break customer sessions error, ssid={}", oldSsid, e);
				}
				// a factory that failed to clean up must not keep shadowing the new config
				connectionCustomers.remove(oldSsid);
				try {
					ThrottlingControl.getInstance().clearThrottlingControlCache(oldSsid);
					DuplicateMessageCheck.getInstance().clearCache(oldSsid);
				} catch (Exception e) {
					log.error("clear throttling/duplicate cache error, ssid={}", oldSsid, e);
				}
				try {
				} catch (Exception e) {
					log.error("clear connection management error, ssid={}", oldSsid, e);
				}
			}
		}
		for (A2PCustomerInfo[] pair : changes.changed) {
			A2PCustomerInfo oldCust = pair[0];
			A2PCustomerInfo newCust = pair[1];
			if (newCust != null) {
				int ssid = newCust.getSSID();
				ssids.add(ssid);
				if (newCust.getRetryPolicyInfo() != null) {
					retryPolicies.put(ssid, newCust.getRetryPolicyInfo());
				}
				try {
					A2PCustomerConfig routingBlock = routingInfoMap.get(newCust.getShortName());
					if (routingBlock != null) {
						initPolicyInfo(routingBlock);
					}
				} catch (Exception e) {
					log.error("init routing ALLOW policy error, ssid={}", ssid, e);
				}
				try {
					// customer reload runs asynchronously, so the rate is updated here once the new config is published
					DistributedThrottlingManager.getInstance().updateRate(ssid, newCust.getOutgoingThrottlingNum());
					if (oldCust == null || oldCust.getOutgoingThrottlingNumPerBind() != newCust.getOutgoingThrottlingNumPerBind()) {
						log.info("[BIND-RATE] ssid={} SMSOptionOutgoingThrottlingNumPerBind now {} TPS per bind (0: no limit)", ssid, newCust.getOutgoingThrottlingNumPerBind());
					}
				} catch (Exception e) {
					log.error("update dynamic throttling rate error, ssid={}", ssid, e);
				}
				try {
					initConnectionMap(newCust);
					createCustomerSessions(newCust);
				} catch (Exception e) {
					log.error("init customer sessions error, ssid={}", ssid, e);
				}
			}
		}
		if (log.isInfoEnabled()) {

			if (rmShortName.size() == 0) {
				cmString.append("No customers remove!\r\n");
			} else {
				cmString.append("Remove customers shortName list as follows:\r\n");
			}
			for (String shortName : rmShortName) {
				cmString.append(shortName).append("\r\n");
			}
			cmString.append("Add or Modify customers list as follows: \r\n");
			// String fileName =
			// System.getProperty("a2p_home")+"/conf/"+System.getProperty("module")+"_tempCm.cfg";
			writerCust2File(cmString.toString(), ssids, GmmsUtility
					.getInstance().getCmTempFile());
		}
		logServerInfoMapSummary("reload");
	}

	/**
	 * comparePhonePrefixConfBlocks
	 * 
	 * @throws CustomerConfigurationException
	 * 
	 * @throws CustomerConfigurationException
	 */
	private boolean comparePhonePrefixConfBlocks() throws CustomerConfigurationException {
		Map<String, A2PCustomerConfig> phonePrefixConfBlockMap4New = null;
		String path = GmmsUtility.getInstance().getPhonePrefixFile();

		if (path != null) {
			File conf = new File(path);
			long modifiedTime = conf.lastModified();
			if(phonePrefixTime == modifiedTime){
				return false;
			}else{
				phonePrefixTime = modifiedTime;
			}

			phonePrefixConfBlockMap4New = A2PCustomerConfig.parse(conf);
			if (phonePrefixConfBlockMap4New == null) {
				// missing or cannot be read (parse does not throw then): the rules in use are kept
				phonePrefixTime = -1;   // looked at again on the next reload, even if its time is the same then
				throw new CustomerConfigurationException(path + " cannot be read");
			}
		}
		if (phonePrefixConfBlockMap4New == null) {
			return false;
		}
		for (A2PCustomerConfig newCust : phonePrefixConfBlockMap4New.values()) {
			A2PCustomerConfig oldCust = this.phonePrefixMap.remove(newCust.getShortName());// remove
			if (oldCust != null) {
				if (newCust.compareTo(oldCust) != 0) {// changed
					confBlockMap2Reload.put(newCust.getShortName(), newCust);
					confBlockMap2Remove.put(oldCust.getShortName(), oldCust);
				}
			} else {// added
				confBlockMap2Reload.put(newCust.getShortName(), newCust);
			}

			try {
				int ssid = newCust.getMandatoryInt("CCBSSID");
				newCust.setSsid(ssid);
			} catch (Exception e) {
				log.error("invoke comparePhonePrefixConfBlocks() function, the Exception ignored:"
								+ e.getMessage(), e);
				continue;
			}
		}// end of for
		confBlockMap2Remove.putAll(phonePrefixMap);// add removed customers
		phonePrefixMap.clear();
		phonePrefixMap = phonePrefixConfBlockMap4New;
		return true;
	}
	
	private boolean compareVendorTemplateConfBlocks() throws CustomerConfigurationException {
		Map<String, A2PCustomerConfig> phonePrefixConfBlockMap4New = null;
		String path = GmmsUtility.getInstance().getVendorTemplateFile();

		if (path != null) {
			File conf = new File(path);
			long modifiedTime = conf.lastModified();
			if(vendorTemplateTime == modifiedTime){
				return false;
			}else{
				vendorTemplateTime = modifiedTime;
			}
			
			phonePrefixConfBlockMap4New = A2PCustomerConfig.parse(conf);
		}
		for (A2PCustomerConfig newCust : phonePrefixConfBlockMap4New.values()) {
			A2PCustomerConfig oldCust = this.phonePrefixMap.remove(newCust.getShortName());// remove
			if (oldCust != null) {
				if (newCust.compareTo(oldCust) != 0) {// changed
					confBlockMap2Reload.put(newCust.getShortName(), newCust);
					confBlockMap2Remove.put(oldCust.getShortName(), oldCust);
				}
			} else {// added
				confBlockMap2Reload.put(newCust.getShortName(), newCust);
			}

			try {
				int ssid = newCust.getMandatoryInt("CCBSSID");
				newCust.setSsid(ssid);
			} catch (Exception e) {
				log.error("invoke comparePhonePrefixConfBlocks() function, the Exception ignored:"
								+ e.getMessage(), e);
				continue;
			}
		}// end of for
		confBlockMap2Remove.putAll(phonePrefixMap);// add removed customers
		phonePrefixMap.clear();
		phonePrefixMap = phonePrefixConfBlockMap4New;
		return true;
	}

	/**
	 * breakCustomerSessions
	 * 
	 * @param cust
	 */
	private void breakCustomerSessions(A2PCustomerInfo cust) {
		String module = System.getProperty("module");
		String moduleType = ModuleManager.getInstance().getFullModuleType(
				module);
		String protocol = cust.getProtocol();
		if ("SMPP".equalsIgnoreCase(protocol)) {
			if (SystemConstants.MULTISMPPCLIENT_MODULE_TYPE
					.equalsIgnoreCase(moduleType)) {
				MultiSmppClientFactory clientFct = MultiSmppClientFactory
						.getInstance();
				clientFct.clearConnectionFactory(cust);
			} else if (SystemConstants.MULTISMPPSERVER_MODULE_TYPE
					.equalsIgnoreCase(moduleType)) {
				MultiSmppServerFactory serverFct = MultiSmppServerFactory
						.getInstance();
				serverFct.clearConnectionFactory(cust);
			}
		} else if ("SSLSMPP".equalsIgnoreCase(protocol)) {
			if (SystemConstants.SSLSMPPSERVER_MODULE_TYPE
					.equalsIgnoreCase(moduleType)) {
				MultiSmppServerFactory serverFct = MultiSmppServerFactory
						.getInstance();
				serverFct.clearConnectionFactory(cust);
			} else if (SystemConstants.SSLSMPPCLIENT_MODULE_TYPE
					.equalsIgnoreCase(moduleType)) {
				SslSmppClientFactory clientFct = SslSmppClientFactory
						.getInstance();
				clientFct.clearConnectionFactory(cust);
			}

		} else if ("Peering2".equalsIgnoreCase(protocol)) {
			if (SystemConstants.PEERING2CLIENT_MODULE_TYPE
					.equalsIgnoreCase(moduleType)) {
				PeeringTcp2ClientFactory clientFct = PeeringTcp2ClientFactory
						.getInstance();
				clientFct.clearConnectionFactory(cust);
			} else if (SystemConstants.PEERING2SERVER_MODULE_TYPE
					.equalsIgnoreCase(moduleType)) {
				PeeringTcp2ServerFactory serverFct = PeeringTcp2ServerFactory
						.getInstance();
				serverFct.clearConnectionFactory(cust);
			}
		} else {
			int ssid = cust.getSSID();
			if (SystemConstants.COMMONHTTPCLIENT_MODULE_TYPE
					.equalsIgnoreCase(moduleType)
					&& SystemConstants.COMMONHTTPCLIENT_MODULE_TYPE
							.equalsIgnoreCase(cust.getChlQueue())) {
				CommonHttpClientFactory commonFct = CommonHttpClientFactory
						.getInstance();
				if ((((A2PSingleConnectionInfo) cust).isChlInit())
						&& this.inCurrentA2P(this.getConnectedRelay(ssid,
								GmmsMessage.AIC_MSG_TYPE_TEXT))) {
					commonFct.removeOperatorMessageQueue(ssid);
				}
			} else if (SystemConstants.CLICKATELLHTTPCLIENT_MODULE_TYPE
					.equalsIgnoreCase(moduleType)
					&& SystemConstants.CLICKATELLHTTPCLIENT_MODULE_TYPE
							.equalsIgnoreCase(cust.getChlQueue())) {
				ClickatellClientFactory clickFct = ClickatellClientFactory
						.getInstance();
				if ((((A2PSingleConnectionInfo) cust).isChlInit())
						&& this.inCurrentA2P(this.getConnectedRelay(ssid,
								GmmsMessage.AIC_MSG_TYPE_TEXT))) {
					clickFct.removeOperatorMessageQueue(ssid);
				}
			} else if (SystemConstants.SPRINGHTTPCLIENT_MODULE_TYPE
					.equalsIgnoreCase(moduleType)
					&& SystemConstants.SPRINGHTTPCLIENT_MODULE_TYPE
							.equalsIgnoreCase(cust.getChlQueue())) {
				SpringClientFactory sprFct = SpringClientFactory.getInstance();
				if ((((A2PSingleConnectionInfo) cust).isChlInit())
						&& this.inCurrentA2P(this.getConnectedRelay(ssid,
								GmmsMessage.AIC_MSG_TYPE_TEXT))) {
					sprFct.removeOperatorMessageQueue(ssid);
				}
			} else if (SystemConstants.ACCELETHTTPCLIENT_MODULE_TYPE
					.equalsIgnoreCase(moduleType)
					&& SystemConstants.ACCELETHTTPCLIENT_MODULE_TYPE
							.equalsIgnoreCase(cust.getChlQueue())) {
				AcceletClientFactory actFct = AcceletClientFactory
						.getInstance();
				if ((((A2PSingleConnectionInfo) cust).isChlInit())
						&& this.inCurrentA2P(this.getConnectedRelay(ssid,
								GmmsMessage.AIC_MSG_TYPE_TEXT))) {
					actFct.removeOperatorMessageQueue(ssid);
				}
			}
		}
	}

	/**
	 * createCustomerSessions
	 * 
	 * @param custInfo customer of the published snapshot
	 */
	private void createCustomerSessions(A2PCustomerInfo custInfo) {
		String module = System.getProperty("module");
		String moduleType = ModuleManager.getInstance().getFullModuleType(
				module);
		int ssid = custInfo.getSSID();
		if ("SMPP".equalsIgnoreCase(custInfo.getProtocol())) {
			if (SystemConstants.MULTISMPPCLIENT_MODULE_TYPE
					.equalsIgnoreCase(moduleType)) {
				MultiSmppClientFactory clientFct = MultiSmppClientFactory
						.getInstance();
				int connectionType = custInfo.getConnectionType();
				if (custInfo.getConnectionType() == 1) {
					if ((((A2PSingleConnectionInfo) custInfo).isChlInit())
							&& this.inCurrentA2P(this.getConnectedRelay(ssid,
									GmmsMessage.AIC_MSG_TYPE_TEXT))) {
						clientFct.initConnectionFactory(ssid, connectionType);
					}
				} else {
					if (((A2PMultiConnectionInfo) custInfo).isInit()
							&& this.inCurrentA2P(this.getConnectedRelay(ssid,
									GmmsMessage.AIC_MSG_TYPE_TEXT))) {
						clientFct.initConnectionFactory(ssid, connectionType);
					}
				}
				clientFct.initializeSession();
			} else if (SystemConstants.MULTISMPPSERVER_MODULE_TYPE
					.equalsIgnoreCase(moduleType)) {
				MultiSmppServerFactory serverFct = MultiSmppServerFactory
						.getInstance();
				int connectionType = custInfo.getConnectionType();
				serverFct.initConnectionFactory(ssid, connectionType);
			}
		}
		if ("SSLSMPP".equalsIgnoreCase(custInfo.getProtocol())) {
			if (SystemConstants.SSLSMPPSERVER_MODULE_TYPE
					.equalsIgnoreCase(moduleType)) {
				MultiSmppServerFactory serverFct = MultiSmppServerFactory
						.getInstance();
				int connectionType = custInfo.getConnectionType();
				serverFct.initConnectionFactory(ssid, connectionType);
			} else if (SystemConstants.SSLSMPPCLIENT_MODULE_TYPE
					.equalsIgnoreCase(moduleType)) {
				SslSmppClientFactory clientFct = SslSmppClientFactory
						.getInstance();
				int connectionType = custInfo.getConnectionType();
				if (custInfo.getConnectionType() == 1) {
					if ((((A2PSingleConnectionInfo) custInfo).isChlInit())
							&& this.inCurrentA2P(this.getConnectedRelay(ssid,
									GmmsMessage.AIC_MSG_TYPE_TEXT))) {
						clientFct.initConnectionFactory(ssid, connectionType);
					}
				} else {
					if (((A2PMultiConnectionInfo) custInfo).isInit()
							&& this.inCurrentA2P(this.getConnectedRelay(ssid,
									GmmsMessage.AIC_MSG_TYPE_TEXT))) {
						clientFct.initConnectionFactory(ssid, connectionType);
					}
				}
				clientFct.initializeSession();
			}
		} else if ("Peering2".equalsIgnoreCase(custInfo.getProtocol())) {
			if (SystemConstants.PEERING2CLIENT_MODULE_TYPE
					.equalsIgnoreCase(moduleType)) {
				PeeringTcp2ClientFactory clientFct = PeeringTcp2ClientFactory
						.getInstance();
				int connectionType = custInfo.getConnectionType();
				if (custInfo.getConnectionType() == 1) {
					if ((((A2PSingleConnectionInfo) custInfo).isChlInit())) {
						clientFct.initConnectionFactory(ssid, connectionType);
					}
				} else {
					if (((A2PMultiConnectionInfo) custInfo).isInit()) {
						clientFct.initConnectionFactory(ssid, connectionType);
					}
				}
			} else if (SystemConstants.PEERING2SERVER_MODULE_TYPE
					.equalsIgnoreCase(moduleType)) {
				PeeringTcp2ServerFactory serverFct = PeeringTcp2ServerFactory
						.getInstance();
				int connectionType = custInfo.getConnectionType();
				serverFct.initConnectionFactory(ssid, connectionType);
			}
		}
	}

	/**
	 * init all customer blocks: build and publish the first snapshot
	 *
	 * @throws CustomerConfigurationException
	 */
	private void initCustomerInfo() throws CustomerConfigurationException {
		File conf = new File(confFile);
		Map<String, A2PCustomerConfig> blocks = A2PCustomerConfig.parse(conf);
		CustomerChanges changes = buildSnapshot(cs(), blocks, getFileCheckSum(conf));
		customers.set(changes.snapshot.freeze());
		if (!changes.failed.isEmpty()) {
			log.error("customers not loaded at startup: {}", changes.failed);
		}
		publishCustomers(cs(), changes.failed, changes.kept);

		Map<Integer, RetryPolicyInfo> retryPolicies = RetryPolicyManager.getInstance().getSsid_policy_map();
		for (A2PCustomerInfo cust : cs().ssid_cust_map.values()) {
			initConnectionMap(cust);
			if (cust.getRetryPolicyInfo() != null) {
				retryPolicies.put(cust.getSSID(), cust.getRetryPolicyInfo());
			}
		}
		logServerInfoMapSummary("startup");

		for (A2PCustomerConfig block : phonePrefixMap.values()) {
			initSenderReplacementPrefix(block);
		}

		for (A2PCustomerConfig block : routingInfoMap.values()) {
			try {				
				//loadBackupRoutingRelay(block, backupRoutingRelayInfo);
				initPolicyInfo(block);
				initCharsetRelay(block);
				initContentWhiteList(block, null, false);
				initContentRelay(block, null, false);
				initSenderAddrRelay(block, null, false);
				initSenderAddrReplace(block, null, false);
				initRecipientAddrReplace(block, null, false);

				initContentSignature(block, contentSignatureMap);
				initServiceTypeIDRelay(block, serviceTypeIDRelayInfo);
				initContentKeyword(block, contentKeywordMap);
				
				//op routing

			} catch (Exception e) {// added by Jianming
				log.info("Init routingInfo error, ssid={} {} Ignored {}", block
						.getSSID(), block.getShortName(), e);
				continue;
			}
		}
		loadRoutingInfo("startup");
	}

	/**
	 * Parse one cm.cfg block into a customer object. Writes nothing outside the
	 * returned object, so it can run before the snapshot is published.
	 */
	private A2PCustomerInfo parseCustomer(A2PCustomerConfig block, Map<String, Integer> shortNameSsidMap)
			throws CustomerConfigurationException {
		int ssid = block.getMandatoryInt("CCBSSID");
		block.setSsid(ssid);
		String connectionType = block.getString("ConnectionType");
		A2PCustomerInfo cust;
		if ("MN".equalsIgnoreCase(connectionType)) {
			cust = new MultiNodeCustomerInfo();
		} else if ("MC".equalsIgnoreCase(connectionType)) {
			cust = new SingleNodeCustomerInfo();
		} else {
			cust = new A2PSingleConnectionInfo();
		}
		cust.assignValue(block, shortNameSsidMap);
		return cust;
	}

	/**
	 * Add one customer to the indexes of a snapshot that is being built.
	 */
	private void indexCustomer(CustomerSnapshot b, A2PCustomerConfig block, A2PCustomerInfo cust) {
		int ssid = cust.getSSID();
		b.shortName_ssid_map.put(cust.getShortName(), ssid);
		b.shortName_custId_map.put(cust.getShortName(), cust.getCustomerId());
		b.ssid_cust_map.put(ssid, cust);
		b.ssid_serviceType.put(ssid, cust.getService());
		if (cust.getIosmsSsid() > 0) {
			b.iosmsSsid_ssid_map.put(cust.getIosmsSsid(), ssid);
		}
		if (cust.getCustomerId() > 0) {
			b.custId_ssid_map.put(cust.getCustomerId(), ssid);
		}

		// Common init for IO-SMS, GMMS, IO-MMS
		initMCCMNCMap(b, block);

		initRequiredCharsets(b, block);

		// Init role map
		initRoleMap(b, cust);

		String spID = block.getString("SPID");
		if (spID != null)
			b.spid_cust_map.put(spID, cust);

		String serverID = block.getString("ServerID");
		if (serverID != null) {
			b.serverid_cust_map.put(serverID, cust);
			// InitServers: ServerID!=null and ChlInit=true
			if (block.getBool("ChlInit", false))
				b.initServers.add(cust);
		}

		initShortCodeInfo(b, block);
		initSupportSplitMsg(b, cust, block);
		initRMap(b, cust, block);
		initDCNotSupportDR(b, block);
		initVfkkInfo(b, block);
		initDRModeInfo(b, block);
		initCustomerLocalDNSPrefix(b, block);
		initContentScan(b, block);
		initNotSupportUDH(b, block);
		initSupport7Bit(b, block);
		initSupportExpiredDR(b, block);
		initCurrentA2P(b, block);
		initCorePrioritySSIDList(b, block);
		initProtocolSSIDMap(b, block);
		initNoticeInfo(b, cust);
		initRecipientLen(b, ssid);
		initSsidtoPhonePrefix(b, block);
	}

	/** shortName -> ssid inside a snapshot that is being built */
	private int ssidByShortName(CustomerSnapshot b, String customerNameshort) {
		Integer ssid = customerNameshort == null ? null : b.shortName_ssid_map.get(customerNameshort);
		return ssid == null ? -1 : ssid.intValue();
	}

	private void initNoticeInfo(CustomerSnapshot b, A2PCustomerInfo cust) {

		String shortName = cust.getShortName();
		ArrayList<String> prefixes = cust.getNoticePrefix();
		if (prefixes != null) {
			for (int i = 0; i < prefixes.size(); i++) {
				b.noticeInfo.add(shortName + "." + prefixes.get(i).trim());
			}
		}
	}

	public BlackList initBlacklistInfo() {
		BlackList bl = new BlackList();
		GmmsUtility util = GmmsUtility.getInstance();
		String path = util.getBlacklistFilePath();
		if (bl.loadBlacklist(path) != 0) {
			log.error("Parse blacklist error!");// modified by Jianming in
			// v1.0.1
		}
		return bl;
	}
	
	public WhiteList initWhitelistInfo() {
		WhiteList bl = new WhiteList();
		GmmsUtility util = GmmsUtility.getInstance();
		String path = util.getWhitelistFilePath();
		if (bl.loadWhitelist(path) != 0) {
			log.error("Parse whitelist error!");// modified by Jianming in
			// v1.0.1
		}
		return bl;
	}

	/**
	 * init ContentTemplate with configuration file
	 * 
	 * @return ContentTemplate
	 */
	public ContentTemplate initContentTemplate() {
		ContentTemplate contentTpl = new ContentTemplate();
		GmmsUtility util = GmmsUtility.getInstance();
		String path = util.getContentTemplateFile();
		if (contentTpl.loadContentTemplate(path)) {
			if (log.isInfoEnabled()) {
				log.info("Load Content Template success!");
			}

		} else {
			log.error("Load Content Template error!");
		}

		return contentTpl;
	}

	public boolean allowSplit(GmmsMessage msg) {
		return cs().chlSupportSplitMsg.contains(msg.getRSsID())
				&& cs().oOpSupportSplitMsg.contains(msg.getOoperator());
	}

	/**
	 * To get ASCII Length which Roperator support if not configture then return
	 * 0
	 */
	private int getRopSupportAsciiLength(int ssid) {
		int length = 0;
		if (cs().rOpSupportAsciiLength.containsKey(ssid)) {
			try {
				length = Integer.parseInt(cs().rOpSupportAsciiLength.get(ssid));
			} catch (Exception ex) {
				log.warn(ex, ex);
			}
		}
		return length;
	}

	private static final int MSG_SPLIT_LENGTH_MIN = 20;
	private static final int MSG_SPLIT_LENGTH_DEFAULT = 160;
	/** one SMS of an 8-bit charset (data_coding 3, 6, 7): 140 octets */
	private static final int MSG_SPLIT_LENGTH_8BIT = 140;

	/**
	 * this method is to get the length that Roperator support
	 * 
	 * @param msg
	 *            GmmsMessage
	 * @return int added by Sean on 2006,3,15
	 */
	public int getRopSupportLength(GmmsMessage msg) {
		int length = 0;
		try {
			length = Integer.parseInt(GmmsUtility.getInstance()
					.getModuleProperty("ContentLength",
							MSG_SPLIT_LENGTH_DEFAULT + ""));
		} catch (NumberFormatException e) {
			log.warn(e, e);
			length = MSG_SPLIT_LENGTH_DEFAULT;
		}

		int ssid = msg.getRSsID();
		String contentType = msg.getContentType();
		if (msg.isGsm7bit()) {
			contentType = GmmsMessage.AIC_CS_ASCII;
		}
		// get by rssid
		int supportLength = getRopSupportLength(ssid, contentType);
		if (supportLength >= MSG_SPLIT_LENGTH_MIN) {
			return supportLength;
		}

		// get by rop
		ssid = msg.getRoperator();
		supportLength = getRopSupportLength(ssid, contentType);
		if (supportLength >= MSG_SPLIT_LENGTH_MIN) {
			return supportLength;
		}

		// nothing configured: ContentLength (160) is the GSM 7-bit length; an 8-bit ISO text (not 7-bit, which
		// took the ASCII length above) holds 140 bytes in one SMS
		if (GmmsMessage.AIC_CS_ISO8859_1.equalsIgnoreCase(contentType) || GmmsMessage.AIC_CS_ISO8859_5.equalsIgnoreCase(contentType)
				|| GmmsMessage.AIC_CS_ISO8859_8.equalsIgnoreCase(contentType)) {
			return Math.min(length, MSG_SPLIT_LENGTH_8BIT);
		}
		return length;
	}

	private int getRopSupportLength(int ssid, String contentType) {
		if (GmmsMessage.AIC_CS_ASCII.equalsIgnoreCase(contentType)) {
			int msgSupportAsciiLen = this.getRopSupportAsciiLength(ssid);
			if (msgSupportAsciiLen >= MSG_SPLIT_LENGTH_MIN) {
				return msgSupportAsciiLen;
			}
		}

		if (cs().rOpSupportLength.containsKey(ssid)) {
			try {
				int messageSupportedLength = Integer.parseInt(cs().rOpSupportLength
						.get(ssid));
				if (messageSupportedLength >= MSG_SPLIT_LENGTH_MIN) {
					return messageSupportedLength;
				}
			} catch (Exception ex) {
				log.warn(ex, ex);
			}
		}

		return 0;
	}

	public boolean supportSplitSuffix(GmmsMessage msg) {
		int rop = msg.getRSsID();
		if (cs().rOpSplitSuffix.contains(new Integer(rop))) {
			return true;
		} else {
			rop = msg.getRoperator();
			return cs().rOpSplitSuffix.contains(new Integer(rop));
		}
	}

	private void initProtocolSSIDMap(CustomerSnapshot b, A2PCustomerConfig cfg) {
		String protocol = cfg.getString("Protocol");
		if (protocol == null)
			return;

		String key = protocol.trim().toLowerCase();
		List<Integer> ssids = b.protocol_ssid_map.get(key);
		if (ssids == null) {
			ssids = new ArrayList<Integer>();
			b.protocol_ssid_map.put(key, ssids);
		}
		if (!ssids.contains(cfg.getSSID())) {
			ssids.add(cfg.getSSID());
		}
	}

	
	private void initCorePrioritySSIDList(CustomerSnapshot b, A2PCustomerConfig cfg) {
		String queryMsgFlag = cfg.getString(
				"SMSOptionCoreProcessorThrottlingNum", "");
		if ("".equalsIgnoreCase(queryMsgFlag))
			return;
		if (!b.corePriority_ssid_list.contains(cfg.getSSID())) {
			b.corePriority_ssid_list.add(cfg.getSSID());
		}
		log.info("add core priority ssid: {}", cfg.getSSID());
	}
	
	private void initSsidtoPhonePrefix(CustomerSnapshot b, A2PCustomerConfig cfg) {
		List<Pattern> list = new ArrayList<Pattern>();

		int ssid = cfg.getSSID();

		A2PCustomerMultiValue prefixes = cfg.parseMultiValue("PhoneSubPrefix");
		this.constructPhonePrefixPattern(prefixes, list, ssid);

		if (list.size() == 0) {
			prefixes = cfg.parseMultiValue("PhonePrefix");
			this.constructPhonePrefixPattern(prefixes, list, ssid);
		}
		b.ssidToPhonePrefix.put(ssid, list);
	}
	
	/** the SenderReplacement rules of a block of senderReplacement.cfg, added to those of its ssid */
	private void initSenderReplacementPrefix(A2PCustomerConfig cfg) {
		int ssid = cfg.getSSID();
		Map<String, Map<String, List<ReplaceRule>>> table = copyOf(senderReplacementPrefix.get(ssid));
		parseReplaceRules(cfg, "SenderReplacement", "ReplaceTo", table);
		if (!table.isEmpty()) {
			senderReplacementPrefix.put(ssid, table);
		}
	}

	private static Map<String, Map<String, List<ReplaceRule>>> copyOf(Map<String, Map<String, List<ReplaceRule>>> table) {
		Map<String, Map<String, List<ReplaceRule>>> copy = new HashMap<String, Map<String, List<ReplaceRule>>>();
		if (table != null) {
			for (Map.Entry<String, Map<String, List<ReplaceRule>>> e : table.entrySet()) {
				Map<String, List<ReplaceRule>> prefixes = new HashMap<String, List<ReplaceRule>>();
				for (Map.Entry<String, List<ReplaceRule>> p : e.getValue().entrySet()) {
					prefixes.put(p.getKey(), new ArrayList<ReplaceRule>(p.getValue()));
				}
				copy.put(e.getKey(), prefixes);
			}
		}
		return copy;
	}

	/**
	 * A rule of senderReplacement.cfg (SenderReplacement) or vendorTemplateReplacement.cfg (ContentReplacement); see
	 * docs/发送方替换排除客户设计.md 3.
	 */
	static final class ReplaceRule {
		/** null: SenderAddress=all */
		final Set<String> senders;
		/** ReplaceTo / TemplateId */
		final String value;
		final Set<Integer> excludeOssid;
		final Set<String> excludeSenders;
		final String text;
		/** SenderReplacement whose ReplaceTo is a pool (docs/发送方替换sender池设计.md), else null */
		final SenderPool pool;
		/** ContentReplacement (docs/通道模板替换内容透传设计.md): only for a text of one of these keywords (empty: any) */
		Set<String> keywordIds = Collections.emptySet();
		/** ContentReplacement: not for a text of one of these keywords */
		Set<String> excludeKeywordIds = Collections.emptySet();
		/** ContentReplacement: PassThrough=true, the text sent as it is */
		boolean passThrough;
		/** ContentReplacement: NoCodePassThrough=true, the text sent as it is when it has no code (instead of 10503) */
		boolean noCodePassThrough;

		ReplaceRule(Set<String> senders, String value, Set<Integer> excludeOssid, Set<String> excludeSenders, String text, SenderPool pool) {
			this.senders = senders;
			this.value = value;
			this.excludeOssid = excludeOssid;
			this.excludeSenders = excludeSenders;
			this.text = text;
			this.pool = pool;
		}

		boolean sameAs(ReplaceRule o) {
			return java.util.Objects.equals(senders, o.senders) && excludeOssid.equals(o.excludeOssid)
					&& excludeSenders.equals(o.excludeSenders) && keywordIds.equals(o.keywordIds)
					&& excludeKeywordIds.equals(o.excludeKeywordIds);
		}

		/** KeywordId / ExcludeKeywordId on the text (keywords: does the text match this keyword id) */
		boolean keywordsAllow(java.util.function.Predicate<String> keywords) {
			if (keywords == null || keywordIds.isEmpty() && excludeKeywordIds.isEmpty()) {
				return true;
			}
			if (!keywordIds.isEmpty() && keywordIds.stream().noneMatch(keywords)) {
				return false;
			}
			return excludeKeywordIds.stream().noneMatch(keywords);
		}
	}

	/** true / false (any case); anything else false, with a WARN */
	private static boolean bool(String text, String name, String v) {
		if (v == null || "false".equalsIgnoreCase(v)) {
			return false;
		}
		if ("true".equalsIgnoreCase(v)) {
			return true;
		}
		log.warn("{}: {}={} is not true or false, false is used", text, name, v);
		return false;
	}

	private static Set<String> union(Set<String> a, Set<String> b) {
		Set<String> u = new LinkedHashSet<String>(a);
		u.addAll(b);
		return u;
	}

	private static String attr(Group g, String name) {
		AttrPair a = g.getAttr(name);
		String v = a == null ? null : a.getStringValue();
		return v == null || v.trim().isEmpty() ? null : v.trim();
	}

	private static Set<String> items(String value) {
		Set<String> set = new LinkedHashSet<String>();
		if (value != null) {
			for (String v : value.split(A2PCustomerConfig.REGEX_VALUE_SEP)) {
				if (!v.trim().isEmpty()) {
					set.add(v.trim());
				}
			}
		}
		return set;
	}

	/**
	 * The rules of key (SenderReplacement / ContentReplacement) in block cfg into table ("Ossid_Rssid" -> prefix ->
	 * rules in the order written), with the checks of docs/发送方替换排除客户设计.md 3.3: Ossid or Rssid not a number:
	 * the rule dropped; an ExcludeOssid item not a number: the item dropped; ExcludeOssid other than on Ossid=-1 of a
	 * channel's rule, ExcludeSenderAddress other than on SenderAddress=all: ignored; a rule the same as one before it:
	 * kept, never used. Each with a WARN.
	 */
	private void parseReplaceRules(A2PCustomerConfig cfg, String key, String valueName,
			Map<String, Map<String, List<ReplaceRule>>> table) {
		A2PCustomerMultiValue relays = cfg.parseRoutingMultiValue(key);
		if (relays == null) {
			return;
		}
		String block = cfg.getShortName();
		for (Group g : relays.getAllGroups()) {
			StringBuilder t = new StringBuilder("(");
			for (AttrPair a : g.getAllAttrs()) {
				t.append(t.length() > 1 ? "," : "").append(a.getItem()).append('=').append(a.getStringValue());
			}
			String text = "[" + block + "] " + key + ": " + t.append(')');
			String prefixes = attr(g, "PhonePrefix");
			String value = attr(g, valueName);
			String senderAddress = attr(g, "SenderAddress");
			String ossidValue = attr(g, "Ossid");
			String rssidValue = attr(g, "Rssid");
			// the text conditions and the pass-through of a channel's template (docs/通道模板替换内容透传设计.md 2, 4)
			boolean content = "TemplateId".equals(valueName);
			boolean passThrough = content && bool(text, "PassThrough", attr(g, "PassThrough"));
			boolean noCodePassThrough = content && bool(text, "NoCodePassThrough", attr(g, "NoCodePassThrough"));
			Set<String> keywordIds = content ? items(attr(g, "KeywordId")) : Collections.<String>emptySet();
			Set<String> excludeKeywordIds = content ? items(attr(g, "ExcludeKeywordId")) : Collections.<String>emptySet();
			if (!content) {
				for (String only : new String[] { "KeywordId", "ExcludeKeywordId", "PassThrough", "NoCodePassThrough" }) {
					if (attr(g, only) != null) {
						log.warn("{}: {} ignored, it is for ContentReplacement of vendorTemplateReplacement.cfg", text, only);
					}
				}
			}
			if (passThrough && value != null) {
				log.warn("{}: PassThrough=true, the text is sent as it is, TemplateId {} not used", text, value);
			}
			if (passThrough) {
				value = "";
			}
			if (prefixes == null || value == null || senderAddress == null || ossidValue == null || rssidValue == null) {
				log.warn("{} not used: PhonePrefix, {}{}, SenderAddress, Ossid and Rssid are all needed", text, valueName,
						content ? " (or PassThrough=true)" : "");
				continue;
			}
			Set<String> both = new LinkedHashSet<String>(keywordIds);
			both.retainAll(excludeKeywordIds);
			if (!both.isEmpty()) {
				log.warn("{} not used: {} both in KeywordId and in ExcludeKeywordId, it never matches", text, both);
				continue;
			}
			for (String k : keywordIds.isEmpty() && excludeKeywordIds.isEmpty() ? Collections.<String>emptySet() : union(keywordIds, excludeKeywordIds)) {
				if (contentTpl != null && !contentTpl.hasKeyword(k)) {
					log.warn("{}: keyword {} is not in contentTemplate.cfg, a text never matches it", text, k);
				}
			}
			int ossid, rssid;
			try {
				ossid = Integer.parseInt(ossidValue);
				rssid = Integer.parseInt(rssidValue);
			} catch (NumberFormatException e) {
				log.warn("{} not used: Ossid and Rssid are ssids (numbers), not names", text);
				continue;
			}
			Set<Integer> excludeOssid = new HashSet<Integer>();
			Set<String> excludeOssidItems = items(attr(g, "ExcludeOssid"));
			if (!excludeOssidItems.isEmpty()) {
				if (ossid != -1 || rssid == -1) {
					log.warn("{}: ExcludeOssid ignored, it is for a channel's rule of Ossid=-1", text);
				} else {
					for (String o : excludeOssidItems) {
						try {
							excludeOssid.add(Integer.parseInt(o));
						} catch (NumberFormatException e) {
							log.warn("{}: ExcludeOssid {} ignored, not an ssid", text, o);
						}
					}
				}
			}
			Set<String> senders = "all".equalsIgnoreCase(senderAddress) ? null : items(senderAddress);
			Set<String> excludeSenders = items(attr(g, "ExcludeSenderAddress"));
			if (!excludeSenders.isEmpty() && senders != null) {
				log.warn("{}: ExcludeSenderAddress ignored, it is for a rule of SenderAddress=all", text);
				excludeSenders = new HashSet<String>();
			}
			// SenderReplacement: ReplaceTo may be a sender pool (docs/发送方替换sender池设计.md)
			SenderPool pool = "ReplaceTo".equals(valueName) ? SenderPool.parse(value, attr(g, "PoolMode"), text) : null;
			if (pool != null && pool.isEmpty()) {
				continue;
			}
			ReplaceRule rule = new ReplaceRule(senders, value, excludeOssid, excludeSenders, text, pool);
			rule.keywordIds = keywordIds;
			rule.excludeKeywordIds = excludeKeywordIds;
			rule.passThrough = passThrough;
			rule.noCodePassThrough = noCodePassThrough;
			Map<String, List<ReplaceRule>> byPrefix = table.computeIfAbsent(ossid + "_" + rssid, k -> new HashMap<String, List<ReplaceRule>>());
			for (String prefix : items(prefixes)) {
				String p = "all".equalsIgnoreCase(prefix) ? "all" : prefix;
				List<ReplaceRule> rules = byPrefix.computeIfAbsent(p, k -> new ArrayList<ReplaceRule>());
				for (ReplaceRule before : rules) {
					if (before.sameAs(rule)) {
						log.warn("{}: never used for PhonePrefix {}, the same as {} before it", text, p, before.text);
						break;
					}
				}
				rules.add(rule);
			}
			log.info("{} loaded (block ssid {}){}", text, cfg.getSSID(), pool == null ? "" : ", sender pool " + pool);
		}
	}
	
	/**
	 * vendorTemplateReplacement.cfg (vendorContentRP -a, RELOAD_VENDOR_REPLACE): the rules replace the ones in use as a
	 * whole, none left when the file has none; a file that cannot be read keeps the rules in use.
	 */
	private int loadVendorTemplateReplacement() {
		String path = GmmsUtility.getInstance().getVendorTemplateFile();
		if (path == null) {
			return 0;
		}
		Map<String, A2PCustomerConfig> blocks;
		try {
			// null when the file is missing or cannot be read (parse does not throw then)
			blocks = A2PCustomerConfig.parse(new File(path));
		} catch (Exception e) {
			blocks = null;
		}
		if (blocks == null) {
			log.warn("{} not loaded, the vendor template rules in use are kept ({} channel(s))", path, templateReplacementPrefix.size());
			ConfigFilePublisher.getInstance().publishFailure("vendorTemplate");
			return 1;
		}
		ConfigFilePublisher.getInstance().publishBlocks("vendorTemplate", path, blocks, "ok", null, null);
		Map<Integer, Map<String, Map<String, List<ReplaceRule>>>> rules = new HashMap<Integer, Map<String, Map<String, List<ReplaceRule>>>>();
		for (A2PCustomerConfig cfg : blocks.values()) {
			int ssid;
			try {
				ssid = cfg.getMandatoryInt("CCBSSID");
				cfg.setSsid(ssid);
			} catch (Exception e) {
				log.error("vendorTemplateReplacement.cfg: block {} without CCBSSID ignored", cfg.getShortName());
				continue;
			}
			Map<String, Map<String, List<ReplaceRule>>> table = rules.computeIfAbsent(ssid, k -> new HashMap<String, Map<String, List<ReplaceRule>>>());
			parseReplaceRules(cfg, "ContentReplacement", "TemplateId", table);
		}
		this.templateReplacementPrefix = rules;
		return 0;
	}

	private void constructPhonePrefixPattern(A2PCustomerMultiValue prefixes,
			List<Pattern> list, int ssid) {
		StringBuffer buffer = null;
		if (prefixes != null) {
			ArrayList<AttrPair> attrs = prefixes.getAllAttrs();
			for (int i = 0; i < attrs.size(); i++) {
				if (i % 50 == 0) {
					buffer = new StringBuffer();
					buffer.append(attrs.get(i).getStringValue());
					buffer.append("[\\d]+");
				} else if ((i + 1) % 50 == 0 || (i + 1) == attrs.size()) {
					buffer.append("|");
					buffer.append(attrs.get(i).getStringValue());
					buffer.append("[\\d]+");
					String regular = buffer.toString();
					Pattern p = Pattern.compile(regular);
					list.add(p);
					buffer = null;

				} else {
					buffer.append("|");
					buffer.append(attrs.get(i).getStringValue());
					buffer.append("[\\d]+");
				}
			}
			if (buffer != null) {
				String regular = buffer.toString();
				//if (log.isInfoEnabled()) {
					// log.info("ssid:{} create PhonePrefix regular:{}",ssid,regular);
				//}
				Pattern p = Pattern.compile(regular);
				list.add(p);
			}
		}
	}

	// private void clearAllowRoutingInfo(int ssid){
	// allowRoutingInfoMap.remove(ssid);
	// for(List<Integer> list:allowRoutingInfoMap.values()){
	// if(list.contains(ssid)) list.remove(ssid);
	// }
	// }
	
	public boolean doCheckRecipientAddressRule(GmmsMessage msg){
    	String recipientAddr = msg.getRecipientAddress();
        boolean result = false;
		if (recipientRuleRegexs == null || recipientRuleRegexs.isEmpty()) {
			log.trace(msg, "do the recipientRule is null");
		    return false;
		}else {			
			for (Pattern pattern : recipientRuleRegexs) {
				if (pattern != null) {
					Matcher matcher = null;
					matcher = pattern.matcher(msg.getRecipientAddress());
					if (matcher != null && matcher.find()) {
						String key = matcher.group();
						if (msg.getRecipientAddress().startsWith(key)) {
							log.trace("recipientRuleRegexs rule is:{}", key);
						}else{
							continue;
						}
						RecipientAddressRule rule = recipientRuleMap.get(key);
						if(rule!=null){
							List<Integer> lens = rule.getLens();
							if(lens!=null && !lens.isEmpty()){
								if(!lens.contains(recipientAddr.length())){
									log.info(msg, "recipient len is invalid");
									return true;
								}
							}
							String formatRegex = rule.getFormatRegex();
							if(!StringUtils.isEmpty(formatRegex)){
								Pattern p = Pattern.compile(formatRegex);
						        Matcher m = p.matcher(recipientAddr);
						        if(!m.matches()){
						        	log.info(msg, "recipient format regex is invalid");
						        	return true;
						        }
							}
							//black list, contain it will reject.
							List<String> recipientRule = rule.getBlackPrefixList();
							if(recipientRule!=null && !recipientRule.isEmpty()){
								for (String prefix : recipientRule) {
									if(recipientAddr.startsWith(prefix)){
										log.info(msg, "recipient is in black list");
										return true;
									}
								}					
							}
							recipientRule = rule.getAllowPrefixList();
							//allow list, not in will reject.
							if(recipientRule!=null && !recipientRule.isEmpty()){
								for (String prefix : recipientRule) {
									if(recipientAddr.startsWith(prefix)){
										return false;
									}
								}
								log.info(msg, "recipient is not in allow list");
								return true;
							}
						}
					}
				}				
			}
			return result;
		}
    }

	private void clearSsidtoPhonePrefix(int ssid) {
		//cs().ssidToPhonePrefix.remove(ssid);
		senderReplacementPrefix.remove(ssid);
	}

	public boolean checkRecPrefixAndLen(String rec, int ossid) {
		boolean checkLength = false;
		boolean checkPhonePrefix = false;
		int recLength = rec.length();
		try {
			// get Allow Customer SSID
			List<Pattern> listPrefix = cs().ssidToPhonePrefix.get(ossid);
			if (listPrefix != null && listPrefix.size()>0) {
				for (Pattern pattern : listPrefix) {
					if (pattern != null) {
						Matcher matcher = null;
						matcher = pattern.matcher(rec);
						if (matcher != null && matcher.matches()) {
							checkPhonePrefix = true;
							break;
						}
					}
				}// end of listPrefix for loop
			}else {
				return true;
			}

			if (checkPhonePrefix) {
				// check length
				List<Integer> list = cs().recipientLengthMap.get(ossid);
				if (list != null) {
					if (list.contains(recLength)) {
						checkLength = true;
					}
				} else {
					if (recLength >= 6 && recLength <= 15) {
						checkLength = true;
					}
				}
			}
			if (checkPhonePrefix && checkLength) {
				return true;
			} else {
				checkPhonePrefix = false;
			}
			/*List<Integer> allowList = this.allowRoutingInfoMap.get(ossid);
			for (int rssid : allowList) {
				// check phonePrefix
				
			}// end of allowList for loop
*/
		} catch (Exception ex) {
			if (log.isInfoEnabled()) {
				log.info("check recipient number prefix and length exception:{}",
								ex);
			}
		}
		return false;
	}
	
	public Integer getSsidByRecPrefixAndLen(String rec, int ossid) {
		boolean checkLength = false;
		boolean checkPhonePrefix = false;
		int recLength = rec.length();
		int ssid=0;
		try {
			// get Allow Customer SSID
			List<Integer> allowList = this.allowRoutingInfoMap.get(ossid);
			for (int rssid : allowList) {
				// check phonePrefix
				List<Pattern> listPrefix = cs().ssidToPhonePrefix.get(rssid);
				if (listPrefix != null) {
					for (Pattern pattern : listPrefix) {
						if (pattern != null) {
							Matcher matcher = null;
							matcher = pattern.matcher(rec);
							if (matcher != null && matcher.matches()) {
								checkPhonePrefix = true;
								break;
							}
						}
					}// end of listPrefix for loop
				}

				if (checkPhonePrefix) {
					// check length
					List<Integer> list = cs().recipientLengthMap.get(rssid);
					if (list != null) {
						if (list.contains(recLength)) {
							checkLength = true;
						}
					} else {
						if (recLength >= 6 && recLength <= 15) {
							checkLength = true;
						}
					}
				}
				if (checkPhonePrefix && checkLength) {
					return rssid;
				} else {
					checkPhonePrefix = false;
				}
			}// end of allowList for loop

		} catch (Exception ex) {
			if (log.isInfoEnabled()) {
				log.info("check recipient number prefix and length exception:{}",
								ex);
			}
		}
		return ssid;
	}

	private void initConnectionMap(A2PCustomerInfo cust) {
		modifyConnectionMap(cust, false);
	}

	private void clearConnectionMap(A2PCustomerInfo cust) {
		modifyConnectionMap(cust, true);
	}

	private void modifyConnectionMap(A2PCustomerInfo cust, boolean toClear) {
		ArrayList temp = null;

		if (cust instanceof SingleNodeCustomerInfo) {
			SingleNodeCustomerInfo singleCust = (SingleNodeCustomerInfo) cust;

			// incomingConnection
			Map<String, ConnectionInfo> connMap = singleCust
					.getConnectionMap(true);
			if (toClear) {
				cleanConnectionMap(null, connMap);
			} else {
				processConnectionMap(null, connMap);
			}
			// outgoingConnection
			connMap = singleCust.getConnectionMap(false);
			if (toClear) {
				cleanConnectionMap(null, connMap);
			} else {
				processConnectionMap(null, connMap);
			}
		} else if (cust instanceof MultiNodeCustomerInfo) {
			MultiNodeCustomerInfo multi_cust = (MultiNodeCustomerInfo) cust;

			Map nodeMap = multi_cust.getNodeMap();
			if (nodeMap == null)
				return;

			String nodeName;
			NodeInfo nodeInfo;

			temp = new ArrayList(nodeMap.keySet());
			for (int i = 0; i < temp.size(); i++) {
				nodeName = (String) temp.get(i);
				nodeInfo = (NodeInfo) nodeMap.get(nodeName);
				if (nodeInfo == null)
					continue;

				// incomingConnection
				Map<String, ConnectionInfo> connMap = nodeInfo
						.getConnectionMap(true);
				if (toClear) {
					cleanConnectionMap(nodeName, connMap);
				} else {
					processConnectionMap(nodeName, connMap);
				}
				// outgoingConnection
				connMap = nodeInfo.getConnectionMap(false);
				if (toClear) {
					cleanConnectionMap(nodeName, connMap);
				} else {
					processConnectionMap(nodeName, connMap);
				}
			}
		}
	}

	private void processConnectionMap(String nodeName,
			Map<String, ConnectionInfo> connMap) {
		if (connMap == null)
			return;

		Iterator iterator = connMap.entrySet().iterator();
		Map.Entry entry = null;
		String connName;
		ConnectionInfo connInfo;
		while (iterator.hasNext()) {
			entry = (Map.Entry) iterator.next();
			connName = entry.getKey().toString();

			if (connName != null && nodeName != null) {
				this.connectionNodeMap.put(connName, nodeName);
			}

			if (connName != null) {
				connInfo = (ConnectionInfo) entry.getValue();
				if (connInfo != null) {
					connectionIPMap.put(connInfo.getConnectionName(), connInfo
							.getURL());
					addServerInfoMap(connInfo);
				}
			}
		}
	}

	private void cleanConnectionMap(String nodeName,
			Map<String, ConnectionInfo> connMap) {
		if (connMap == null)
			return;

		Iterator iterator = connMap.entrySet().iterator();
		Map.Entry entry = null;
		String connName;
		ConnectionInfo connInfo;
		while (iterator.hasNext()) {
			entry = (Map.Entry) iterator.next();
			connName = entry.getKey().toString();

			if (connName != null && nodeName != null) {
				this.connectionNodeMap.remove(connName);
			}

			if (connName != null) {
				connInfo = (ConnectionInfo) entry.getValue();
				if (connInfo != null) {
					connectionIPMap.remove(connInfo.getConnectionName());
					clearServerInfoMap(connInfo);
				}
			}
		}
	}

	public void addConnNodeMapping(String connName, String nodeName) {
		this.connectionNodeMap.put(connName, nodeName);
	}

	public void addConnIPMapping(String connName, String url) {
		connectionIPMap.put(connName, url);
	}

	public void clearConnNodeMapping(String connName) {
		this.connectionNodeMap.remove(connName);
	}

	public void clearConnIPMapping(String connName) {
		connectionIPMap.remove(connName);
	}

	public int getVFKKssid(String nameshort) {
		try {
			if (cs().vfkkInfo.containsKey(nameshort)) {
				return cs().vfkkInfo.get(nameshort);
			} else {
				return 0;
			}
		} catch (Exception e) {
			if (log.isInfoEnabled()) {
				log.info("Failed to getVFKKssid: {}", nameshort);
			}

			return 0;
		}
	}

	private void loadConnectedRelayInfo(A2PCustomerConfig cfg, Map vp,
			Map smsIp, Map smsSS7, Map smsCon) {
		A2PCustomerMultiValue relays = cfg.parseMultiValue("A2PConnectedRelay");
		if (relays != null) {
			String relay = null;
			ArrayList<AttrPair> attrs = relays.getAllAttrs();
			for (AttrPair attr : attrs) {

				relay = attr.getStringValue(); // Has been trimed off here
				if (relay == null)
					continue;

				int relay_ssid;
				String playerType = null;
				try {
					playerType = this.getCustomerBySSID(cfg.getSSID()).getA2PPlayerType();
				} catch (Exception e) {
					log.warn("there is an exception happened in loadConnectedRelayInfo(), error:"+ e);
				}
				if ("partition".equalsIgnoreCase(playerType)) {
					relay_ssid = this
							.getSSidbyCustomerNameshort(getShortNameByValue(relay));
					if (relay_ssid > 0)
						vp.put(cfg.getSSID(), relay_ssid);
				} else if (relay.endsWith("(IP)")) {
					relay = relay.substring(0, relay.length() - 4);
					relay_ssid = this
							.getSSidbyCustomerNameshort(getShortNameByValue(relay));
					if (relay_ssid > 0)
						smsIp.put(cfg.getSSID(), relay_ssid);
				} else if (relay.endsWith("(SS7)")) {
					relay = relay.substring(0, relay.length() - 5);
					relay_ssid = this
							.getSSidbyCustomerNameshort(getShortNameByValue(relay));
					if (relay_ssid > 0)
						smsSS7.put(cfg.getSSID(), relay_ssid);
				} else {
					relay_ssid = this
							.getSSidbyCustomerNameshort(getShortNameByValue(relay));
					if (relay_ssid > 0)
						smsCon.put(cfg.getSSID(), relay_ssid);
				}
			}
		}
	}

	/**
	 * 1. A2PPlayerType=Partition => vpConnectRelayinfo, else: 2. The value ends
	 * with "(IP)" => smsIPConnectRelayInfo, else 3. The value ends with "(SS7)"
	 * => smsSS7ConnectRelayInfo, else 4. ==> b.smsConnectRelayinfo
	 * 
	 * @param cfg
	 *            A2PCustomerConfig
	 */
	private void initConnectedRelayInfo(CustomerSnapshot b, A2PCustomerConfig cfg) {
		if (!"A2P".equalsIgnoreCase(cfg.getString("A2PPlayerType"))) {
			b.smsConnectRelayinfo.put(cfg.getSSID(), b.currentA2P);
		}
		
	}

	/**
	 * No deny configured?
	 * 
	 * @param cfg
	 *            A2PCustomerConfig
	 */

	private void initMCCMNCMap(CustomerSnapshot b, A2PCustomerConfig cfg) {
		String values = cfg.getString("MCCMNC");
		String service = cfg.getString("Service");
		int ssid = cfg.getSSID();

		if (values != null) {
			String[] mccmncs = values.split(",");
			String mccmnc = null;
			String[] temp = null;

			Map<String, Integer> map = null;
			// if ("IO-SMS".equalsIgnoreCase(service) ||
			// "GMMS".equalsIgnoreCase(service))
			// map = b.smsMncMcc;
			// else
			// map = this.mmsMncMcc;

			map = b.smsMncMcc;

			for (int i = 0; i < mccmncs.length; i++) {
				mccmnc = mccmncs[i];
				if (mccmnc == null || mccmnc.trim().length() != 6) {
					if (log.isInfoEnabled()) {
						log.info("Error mccmnc configure: {} for {}", mccmnc,
								cfg.getShortName());

					}
					continue;
				}

				String mcc = mccmnc.trim().substring(0, 3);
				String mnc = mccmnc.trim().substring(3);

				if (b.ssidOfMncMcc.containsKey(ssid)) { // ssid already in hashmap
					temp = b.ssidOfMncMcc.get(ssid);
					if (!mcc.equalsIgnoreCase(temp[1])) {
						log.warn("Two different MCC values for SSID {}", ssid);
						continue;
					}
				}

				map.put(mnc + "_" + mcc, ssid);

				b.ssidOfMncMcc.put(ssid, new String[] { mnc, mcc });
			}
		}

	}

	/*
	 * Initialize the customer allow info map from routingInfo.cfg file
	 * 
	 * @param cfg A2PCustomerConfig
	 */
	private void initPolicyInfo(A2PCustomerConfig cfg) {
		A2PCustomerMultiValue allows = cfg.parseMultiValue("ALLOW");
		if (allows != null) {
			A2PCustomerInfo info = cs().ssid_cust_map.get(cfg.getSSID());
			if (info == null) {
				log.warn("can not get customer info by ssid:{}", cfg.getSSID());
				return;
			}
			ArrayList<AttrPair> attrs = allows.getAllAttrs();
			int ossid = cfg.getSSID();
			ArrayList<Integer> allowList = new ArrayList<Integer>();
			for (AttrPair attr : attrs) {
				int r_ssid = this.getSSidbyCustomerNameshort(getShortNameByValue(attr.getStringValue()));
				if (r_ssid > 0) {
					this.policyInfo.put(ossid + ":" + r_ssid, true);
					allowList.add(r_ssid);
				}
			}
			this.allowRoutingInfoMap.put(ossid, allowList);
		}
	}

	@SuppressWarnings("unchecked")
	private void initRecipientLen(CustomerSnapshot b, int recSsid) {
		A2PCustomerInfo recinfo = b.ssid_cust_map.get(recSsid);
		if (recinfo == null) {
			return;
		}
		List<Integer> lens = (recinfo.getRecUserPhoneLens() != null ? recinfo
				.getRecUserPhoneLens() : recinfo.getRecNumberLens());

		if (lens == null || lens.isEmpty()) {
			if (!b.recipientLengthMap.containsKey(recSsid)) {
				List<Integer> list = new ArrayList<Integer>();
				for (int i = 6; i <= 15; i++) {
					list.add(i);
				}
				b.recipientLengthMap.put(recSsid, list);
			} else {
				List<Integer> list = b.recipientLengthMap.get(recSsid);
				if (list == null) {
					list = new ArrayList<Integer>();
					b.recipientLengthMap.put(recSsid, list);
				}
				for (int i = 6; i <= 15; i++) {
					if (!list.contains(i)) {
						list.add(i);
					}
				}
			}
		} else {
			List<Integer> newLens = new ArrayList<Integer>(lens);
			List<Integer> oldLens = b.recipientLengthMap.get(recSsid);

			if (oldLens == null) {
				b.recipientLengthMap.put(recSsid, newLens);
			} else {
				for (Integer len : newLens) {
					if (!oldLens.contains(len)) {
						oldLens.add(len);
					}
				}
			}
		}// end of else
	}

	/**
	 * judge if the VP is on the same A2P
	 * 
	 * @param c_A2P
	 *            : int
	 * @param r_A2P
	 *            : int
	 * @return boolean
	 */
	public boolean vpOnSameA2P(int c_A2P, int r_A2P) {
		return (cs().partitionInfo.contains(r_A2P) && c_A2P == getVPConnectingRelaySsid(r_A2P))
				|| (cs().partitionInfo.contains(c_A2P) && r_A2P == getVPConnectingRelaySsid(c_A2P))
				|| (cs().partitionInfo.contains(c_A2P)
						&& cs().partitionInfo.contains(r_A2P) && getVPConnectingRelaySsid(r_A2P) == getVPConnectingRelaySsid(c_A2P));
	}

	private String getShortNameByValue(String value) {
		if (value == null)
			return null;

		int c = value.lastIndexOf("_");
		if (c > 0)
			return value.substring(0, c);
		else
			return value;
	}

	private void loadPolicyInfo(A2PCustomerConfig cfg,
			Map<String, Boolean> policy, Map<Integer, List<Integer>> allowMap) throws Exception {
		A2PCustomerInfo info = cs().ssid_cust_map.get(cfg.getSSID());
		if (info == null) {
			log.warn("can not reload customer info by ssid:{}", cfg.getSSID());
			return;
		}
		A2PCustomerMultiValue allows = cfg.parseMultiValue("ALLOW");
		if (allows != null) {
			ArrayList<AttrPair> attrs = allows.getAllAttrs();
			ArrayList<Integer> allowList = new ArrayList<Integer>();
			for (AttrPair attr : attrs) {
				String shortName = getShortNameByValue(attr.getStringValue());

				int r_ssid = getSSidbyCustomerNameshort(shortName);
				if (r_ssid > 0) {
					policy.put(cfg.getSSID() + ":" + r_ssid, true);
					allowList.add(r_ssid);
				}
			}
			allowMap.put(cfg.getSSID(), allowList);
		}
	}

	private void initRoleMap(CustomerSnapshot b, A2PCustomerInfo cust) {
		if ("A2P".equalsIgnoreCase(cust.getA2PPlayerType())) {
			b.a2pInfo.add(cust.getSSID());
		}
		// else if ("ASG".equalsIgnoreCase(cust.getA2PPlayerType()) ||
		// "KingSMSHub".equalsIgnoreCase(cust.getA2PPlayerType())) {
		// asgInfo.add(cust.getSSID());
		// }
		// else if ("AMR".equalsIgnoreCase(cust.getA2PPlayerType())) {
		// amrInfo.add(cust.getSSID());
		// }
		else if ("operator".equalsIgnoreCase(cust.getA2PPlayerType())) {
			// Note: TransparencyMode default value is set to 0;
			b.operatorInfo.put(cust.getSSID(), cust.getTransparencyMode());
		} else if ("VirtualOperator".equalsIgnoreCase(cust.getA2PPlayerType())) {
			// Note: TransparencyMode default value is set to 0;
			b.operatorInfo.put(cust.getSSID(), cust.getTransparencyMode());
			b.virtualOperatorInfo.add(cust.getSSID());
		} else if ("channel".equalsIgnoreCase(cust.getA2PPlayerType())) {
			b.channelInfo.add(cust.getSSID());
		} else if ("3rdPartyHUB".equalsIgnoreCase(cust.getA2PPlayerType())
				|| "3rdHUB".equalsIgnoreCase(cust.getA2PPlayerType())) {
			// Note: TransparencyMode default value is set to 0;
			b.hubInfo.put(cust.getSSID(), cust.getTransparencyMode());
		} else if ("partition".equalsIgnoreCase(cust.getA2PPlayerType())) {
			b.partitionInfo.add(cust.getSSID());
		}
	}

	private void initShortCodeInfo(CustomerSnapshot b, A2PCustomerConfig cfg) {
		A2PCustomerMultiValue shortCodeValue = cfg.parseMultiValue("ShortCode");
		if (shortCodeValue != null) {
			if (shortCodeValue.getAttr("code") != null) {
				String code = shortCodeValue.getAttr("code").getStringValue();
				if (code != null) {
					b.shortcodeInfo.add(code);
					b.shortcode_ssid_map.put(code, cfg.getSSID());
				}
				if (log.isDebugEnabled()) {
					log.debug("shortcode_ssid_map get ssid:{} by ShortCode:{}",b.shortcode_ssid_map.get(code), code);
				}
			}
		}
	}

	private void initCurrentA2P(CustomerSnapshot b, A2PCustomerConfig cfg) {
		if ("A2P".equalsIgnoreCase(cfg.getString("A2PPlayerType"))) {
			String chlURL = cfg.getString("ChlURL");
			if (a2pIP != null && chlURL != null && chlURL.trim().length() > 0) {
				if (chlURL.indexOf(a2pIP) >= 0) {
					b.currentA2P = cfg.getSSID();
					b.currentA2Ps.add(b.currentA2P);

					String PeeringTcpVersionStr = cfg
							.getString("PeeringTcpVersion");
					if (PeeringTcpVersionStr != null) {
						b.peeringTcpVersion = getPeeringTcpVersionInt(PeeringTcpVersionStr);
					}
				}
			}
		}
	}

	private void initCurrentA2Ps(CustomerSnapshot b) {
		if (b.currentA2P <= 0)
			return;

		ArrayList<Integer> al = new ArrayList<Integer>(this.vpConnectRelayinfo
				.keySet());

		for (Integer self : al) {
			int o_ssid = getVPConnectingRelaySsid(self);
			if (o_ssid == b.currentA2P)
				b.currentA2Ps.add(self);
		}
	}

	private void initSupportSplitMsg(CustomerSnapshot b, A2PCustomerInfo cust, A2PCustomerConfig cfg) {
		String playerType = cust.getA2PPlayerType();
		if ("Operator".equalsIgnoreCase(playerType)
				|| "VirtualOperator".equalsIgnoreCase(playerType)
				|| "3rdpartyhub".equalsIgnoreCase(playerType)) {
			if ("yes".equalsIgnoreCase(cfg.getString("SupportMsgSplit", "yes"))) {
				b.oOpSupportSplitMsg.add(cust.getSSID());
			}
		}
		if ("yes".equalsIgnoreCase(cfg.getString("ChlMsgSplit"))) {
			b.chlSupportSplitMsg.add(cust.getSSID());
		}
	}

	private void initRMap(CustomerSnapshot b, A2PCustomerInfo cust, A2PCustomerConfig cfg) {
		String playerType = cust.getA2PPlayerType();
		if ("Operator".equalsIgnoreCase(playerType)
				|| "OperatorAndChannel".equalsIgnoreCase(playerType)
				|| "3rdpartyhub".equalsIgnoreCase(playerType)) {

			String t = cfg.getString("SplitSuffix", "no");
			if ("yes".equalsIgnoreCase(t)) {
				b.rOpSplitSuffix.add(cfg.getSSID());
			}

			t = cfg.getString("SMSOptionAsciiMsgSplitLen");
			if (t != null)
				b.rOpSupportAsciiLength.put(cfg.getSSID(), t);

			t = cfg.getString("MsgSplitLen");
			if (t != null)
				b.rOpSupportLength.put(cfg.getSSID(), t);
		}

	}

	private void initCharsetRelay(A2PCustomerConfig cfg) {
		A2PCustomerMultiValue relays = cfg.parseMultiValue("A2PCharsetRelay");
		if (relays != null) {
			for (Group g : relays.getAllGroups()) {
				try {
					String rOp = g.getAttr("R_OP").getStringValue();
					int rSsid = this.getSSidbyCustomerNameshort(getShortNameByValue(rOp));
					String relay = g.getAttr("relay").getStringValue();
					int relay_ssid = this.getSSidbyCustomerNameshort(getShortNameByValue(relay));
					String charset = g.getAttr("charset").getStringValue();
					if (rSsid > 0 && relay_ssid > 0 && charset != null) {
						String item = cfg.getSSID() + "_" + rSsid + "_"
								+ charset.trim().toLowerCase();
						this.charsetRelay.put(item, relay_ssid);
					}
				} catch (Exception e) {// modified by Jianming in v1.0.1
					log.error("Exception ignored:{}", g.toString());
					continue;
				}
			}
		}
	}

	private void loadCharsetRelay(A2PCustomerConfig cfg,
			Map<String, Integer> charsetRe) {

		A2PCustomerMultiValue relays = cfg.parseMultiValue("A2PCharsetRelay");
		if (relays != null) {
			for (Group g : relays.getAllGroups()) {
				try {
					String rOp = g.getAttr("R_OP").getStringValue();
					int rSsid = this
							.getSSidbyCustomerNameshort(getShortNameByValue(rOp));
					String relay = g.getAttr("relay").getStringValue();
					int relay_ssid = this
							.getSSidbyCustomerNameshort(getShortNameByValue(relay));
					String charset = g.getAttr("charset").getStringValue();
					if (rSsid > 0 && relay_ssid > 0 && charset != null) {
						String item = cfg.getSSID() + "_" + rSsid + "_"
								+ charset.trim().toLowerCase();
						charsetRe.put(item, relay_ssid);
					}
				} catch (Exception e) {// modified by Jianming in v1.0.1
					log.error("Exception ignored:{}", g.toString());
					continue;
				}
			}
		}
	}

	public String getCurrentA2Ps() {
		String a2ps = cs().currentA2Ps.toString();
		return a2ps.substring(1, a2ps.length() - 1);
	}

	public boolean inCurrentA2P(int ssid) {
		return cs().currentA2Ps.contains(ssid);
	}

	public int getCurrentA2P() {
		return cs().currentA2P;
	}

	private void initDCNotSupportDR(CustomerSnapshot b, A2PCustomerConfig cfg) {
		String t = cfg.getString("ChlIsSupportDeliveryReport");
		if ("No".equalsIgnoreCase(t))
			b.rSsidsNotSupportDR.add(cfg.getSSID());
	}

	private void initNotSupportUDH(CustomerSnapshot b, A2PCustomerConfig cfg) {
		String t = cfg.getString("SmsOptionIsSupportUDH");
		if ("No".equalsIgnoreCase(t))
			b.rSsidNotSupportUDH.add(cfg.getSSID());
	}

	private void initSupport7Bit(CustomerSnapshot b, A2PCustomerConfig cfg) {
		String t = cfg.getString("SmsOptionIsSupport7Bit");
		if ("yes".equalsIgnoreCase(t))
			b.rSsidSupport7Bit.add(cfg.getSSID());
	}

	private void initSupportExpiredDR(CustomerSnapshot b, A2PCustomerConfig cfg) {
		String t = cfg.getString("SmsOptionIsSupportExpiredDR");
		if ("yes".equalsIgnoreCase(t))
			b.isSupportExpiredDR.add(cfg.getSSID());
	}

	private void initVfkkInfo(CustomerSnapshot b, A2PCustomerConfig cfg) {
		String VFKK_2G = "VFKK2G_JP";
		String VFKK_3G = "Jphone_JP";

		if (cfg.getShortName().startsWith(VFKK_2G)
				|| cfg.getShortName().startsWith(VFKK_3G))
			b.vfkkInfo.put(cfg.getShortName(), cfg.getSSID());
	}

	private int getPeeringTcpVersionInt(String peeringTcpVersionStr) {
		int result = 0;
		if (peeringTcpVersionStr == null) {
			return result;
		} else {
			if (!peeringTcpVersionStr.startsWith("V")
					&& !peeringTcpVersionStr.startsWith("v")) {
				return result;
			} else {
				try {
					result = Integer.parseInt(peeringTcpVersionStr.substring(1,
							peeringTcpVersionStr.length()));
					return result;
				} catch (Exception e) {
					return 0;
				}
			}
		}
	}
	
	public boolean getSystemRoutingReplace(GmmsMessage msg) {
		return doSystemRoutingReplacement(msg);
	}
	
	private boolean doSystemRoutingReplacement(GmmsMessage msg) {
		
		if (systemRoutingReplacementPrefixPattern == null || systemRoutingReplacementPrefixPattern.isEmpty()) {
			log.trace(msg, "no configure system routing replacement ,not need to do routing replacement");
		    return false;
		}else {			
			for (Pattern pattern : systemRoutingReplacementPrefixPattern) {
				if (pattern != null) {
					Matcher matcher = null;
					matcher = pattern.matcher(msg.getRecipientAddress());
					if (matcher != null && matcher.find()) {
						String key = matcher.group();
						if (msg.getRecipientAddress().startsWith(key)) {
							log.trace(msg, "system routing key is:{}", key);
							if (systemRoutingReplacementMap.get(key) !=null) {
								Map<String, Integer> vendorMap = systemRoutingReplacementMap.get(key);
								Integer replaceSsid = vendorMap.get(msg.getOSsID()+":"+msg.getRSsID());
								if(replaceSsid != null) {
									log.debug(msg, "get the system replace special routing success, routing ssid is:{}",replaceSsid);
									msg.setRSsID(replaceSsid);
									return true;
								}else {
									Integer defaultSsid = vendorMap.get(-1+":"+msg.getRSsID());
									if(defaultSsid!=null) {
										msg.setRSsID(defaultSsid);
										log.debug(msg, "get the system replace special routing success, routing ssid is:{}",defaultSsid);
										return true;
									}									
								}
								
							}							
						}else {
							String recipit = msg.getRecipientAddress();
							if (recipit.startsWith("+")) {
								recipit = recipit.substring(1);
							}
							if (doVendorReplacementSecondMatch(pattern, key, recipit, msg)){
								return true;
							}							
						}												
					}
				}
			}			
			if (systemRoutingReplacementMap.get("all") !=null) {
				Map<String, Integer> vendorMap = systemRoutingReplacementMap.get("all");
				Integer replaceSsid = vendorMap.get(msg.getOSsID()+":"+msg.getRSsID());
				if(replaceSsid != null) {
					msg.setRSsID(replaceSsid);
					log.debug(msg, "get the system replace special routing success, routing ssid is:{}",replaceSsid);
					return true;
				}else {
					Integer defaultSsid = vendorMap.get(-1+":"+msg.getRSsID());
					if(defaultSsid!=null) {
						msg.setRSsID(defaultSsid);
						log.debug(msg, "get the system replace special routing success, routing ssid is:{}",defaultSsid);
						return true;
					}									
				}
				
			}			
			return false;
		}
	}
	
	private boolean doVendorReplacementSecondMatch(Pattern pattern, String matchString, String recipit, GmmsMessage msg) {
		String prefixString = pattern.pattern();
		int rssid = -1;
		if (StringUtility.stringIsNotEmpty(prefixString)) {
			String newPatString = prefixString.replaceAll(matchString, "aaa");
			Pattern newPattern = Pattern.compile(newPatString);
			Matcher matcher = newPattern.matcher(recipit);
			if (matcher != null && matcher.find()) {
				String key = matcher.group();
				if (recipit.startsWith(key)) {
					log.debug("do system routing second match, then routing key is:{}", key);
					if (systemRoutingReplacementMap.get(key) !=null) {
						Map<String, Integer> vendorMap = systemRoutingReplacementMap.get(key);
						Integer replaceSsid = vendorMap.get(msg.getOSsID()+":"+msg.getRSsID());
						if(replaceSsid != null) {
							msg.setRSsID(replaceSsid);
							log.debug(msg, "get the system replace special routing success, routing ssid is:{}",replaceSsid);
							return true;
						}else {
							Integer defaultSsid = vendorMap.get(-1+":"+msg.getRSsID());
							if(defaultSsid!=null) {
								msg.setRSsID(defaultSsid);
								log.debug(msg, "get the system replace special routing success, routing ssid is:{}",defaultSsid);
								return true;
							}									
						}
					}
					return false;
				}else {
					return doVendorReplacementSecondMatch(newPattern, key, recipit, msg);
				}												
			}								
		}
		return false;
	}
	
	/** senderReplacement.cfg of ssid (the customer, or the channel with SMSOptionAdvancedSenderReplacement) */
	public void doSenderAddressReplace(int ssid, GmmsMessage msg) {
		ReplaceRule r = byLongestPrefix(senderReplacementPrefix.get(ssid), msg, null);
		if (r == null) {
			log.trace(msg, "no sender replacement rule of {}", ssid);
			return;
		}
		String to = r.pool == null ? r.value : r.pool.pick(msg);
		log.debug(msg, "sender {} replaced by {}{}", msg.getSenderAddress(), r.text, r.pool == null ? "" : ": " + to + " of the pool " + r.pool);
		msg.setSenderAddress(to);
	}

	/**
	 * The rule of table (one block ssid of senderReplacement.cfg / vendorTemplateReplacement.cfg) for msg, or null
	 * (docs/发送方替换排除客户设计.md 3.2): the prefixes of the recipient from the longest to the shortest, then all; for
	 * each, the rules of this customer (Ossid) before those of every customer (Ossid=-1); in each, the rules listing the
	 * sender, then those of SenderAddress=all, in the order written; a rule excluding the customer or the sender skipped.
	 * keywords: for the rules of a channel's template, does the text match a keyword (KeywordId / ExcludeKeywordId,
	 * docs/通道模板替换内容透传设计.md); null for the sender replacement.
	 */
	private static ReplaceRule byLongestPrefix(Map<String, Map<String, List<ReplaceRule>>> table, GmmsMessage msg,
			java.util.function.Predicate<String> keywords) {
		if (table == null || table.isEmpty()) {
			return null;
		}
		List<Map<String, List<ReplaceRule>>> groups = new ArrayList<Map<String, List<ReplaceRule>>>(2);
		for (String k : new String[] { msg.getOSsID() + "_" + msg.getRSsID(), "-1_" + msg.getRSsID() }) {
			Map<String, List<ReplaceRule>> m = table.get(k);
			if (m != null) {
				groups.add(m);
			}
		}
		if (groups.isEmpty()) {
			return null;
		}
		int ossid = msg.getOSsID();
		String sender = msg.getSenderAddress() == null ? "" : msg.getSenderAddress().trim();
		String recipient = msg.getRecipientAddress() == null ? "" : msg.getRecipientAddress();
		if (recipient.startsWith("+")) {
			recipient = recipient.substring(1);
		}
		for (int len = recipient.length(); len >= 0; len--) {
			String prefix = len == 0 ? "all" : recipient.substring(0, len);
			for (Map<String, List<ReplaceRule>> m : groups) {
				List<ReplaceRule> rules = m.get(prefix);
				if (rules == null) {
					continue;
				}
				for (ReplaceRule r : rules) {
					if (r.senders != null && r.senders.contains(sender) && !r.excludeOssid.contains(ossid) && r.keywordsAllow(keywords)) {
						return r;
					}
				}
				for (ReplaceRule r : rules) {
					if (r.senders == null && !r.excludeOssid.contains(ossid) && !r.excludeSenders.contains(sender) && r.keywordsAllow(keywords)) {
						return r;
					}
				}
			}
		}
		return null;
	}
	
	/** vendorTemplateReplacement.cfg of channel ssid: the template of the rule found */
	public void doVendorTemplateReplace(int ssid, GmmsMessage msg) {
		ReplaceRule r = byLongestPrefix(templateReplacementPrefix.get(ssid), msg, k -> contentKeywordMatches(msg, k));
		if (r == null) {
			log.trace(msg, "vendor template replace not configuration.");
			return;
		}
		if (r.passThrough) {
			log.info(msg, "[VENDOR-TPL] rssid={} not replaced: pass-through by {}", ssid, r.text);
			return;
		}
		log.debug(msg, "vendor template by {}", r.text);
		doVendorTemplateRepaceByTemplateId(r.value, msg, r.noCodePassThrough ? r.text : null);
	}
	

	

	
	
	/**
	 * get ralay ssid Routing Priority: serviceTypeID > Content > SenderId >
	 * Traditional Routing
	 * 
	 * @param o_op
	 * @param r_op
	 * @param msg
	 * @return
	 */
	public int getRoutingRelay(int o_op, int r_op, GmmsMessage msg) {
		try {
			// serviceTypeID based routing
			String keyStr = o_op + CONF_SEPERATOR + r_op + CONF_SEPERATOR + msg.getServiceTypeID();
			if (serviceTypeIDRelayInfo.containsKey(keyStr)) {
				if (log.isInfoEnabled()) {
					log.info(msg, "Got relay by serviceTypeIDRelayInfo");
				}

				return serviceTypeIDRelayInfo.get(keyStr);
			}

			keyStr = o_op + CONF_SEPERATOR + r_op;

			// content based routing
			if (contentRelayInfo.containsKey(keyStr)) {
				List<RelayMark> contentRelayMarkList = contentRelayInfo
						.get(keyStr);
				for (RelayMark contentRelayMark : contentRelayMarkList) {
					String tplId = contentRelayMark.getContentTplID();
					if (contentTpl.checkContent(msg, tplId)) {
						if (log.isInfoEnabled()) {
							log.info(msg,
									"Got relay by contentRelayInfo, tplName="
											+ tplId);
						}
						return contentRelayMark.getRelay();
					}
				}
			}

			// senderID base routing
			if (senderAddrRelayInfo.containsKey(keyStr)) {
				List<RelayMark> senderIdRelayMarkList = senderAddrRelayInfo
						.get(keyStr);
				if (getCustomerBySSID(msg.getOoperator())
						.isMatchFullWhenRouteReplaceOAddr()
						|| getCustomerBySSID(msg.getOSsID())
								.isMatchFullWhenRouteReplaceOAddr()) {
					// match full
					for (RelayMark senderIdRelayMark : senderIdRelayMarkList) {
						String senderAddr = senderIdRelayMark.getSenderAddr();
						if (msg.getSenderAddress().equals(senderAddr)) {
							if (log.isInfoEnabled()) {
								log.info(msg,
										"Got relay by senderAddrRelayInfo, full match, conf O_Addr="
												+ senderAddr);
							}

							return senderIdRelayMark.getRelay();
						}
					}
				} else {
					// for longest prefix match,
					// e.g.5403_3456_abcde, 5403_3456_abcd, 5403_3456_9879,
					// 5403_3456_987
					Collections.sort(senderIdRelayMarkList);
					for (RelayMark senderIdRelayMark : senderIdRelayMarkList) {
						String senderAddr = senderIdRelayMark.getSenderAddr();
						if (msg.getSenderAddress().startsWith(senderAddr)) {
							if (log.isInfoEnabled()) {
								log.info(msg,
										"Got relay by senderAddrRelayInfo, prefix match, conf O_Addr="
												+ senderAddr);
							}

							return senderIdRelayMark.getRelay();
						}
					}
				}
			}

			// Traditional routing
			if (routingRelayInfo.containsKey(keyStr)) {
				log.info(msg, "Got relay by routingRelayInfo");
				return routingRelayInfo.get(keyStr);
			}
		} catch (Exception e) {
			log.warn(e, e);
		}
		return 0;
	}
	
	public int getBackupRoutingRelay(int o_op, int r_op) {
		String keyStr = o_op + CONF_SEPERATOR + r_op;
		if (backupRoutingRelayInfo.containsKey(keyStr)) {
			return backupRoutingRelayInfo.get(keyStr);
		}
		return 0;
	}
	
	@SuppressWarnings("unchecked")
	
	private void constructPhonePrefixPattern(List<String> prefixes,
			List<Pattern> list) {
		StringBuffer buffer = null;
		if (prefixes != null) {
			for (int i = 0; i < prefixes.size(); i++) {
				if (i % 99 == 0) {
					buffer = new StringBuffer();
					buffer.append(prefixes.get(i));
				} else if ((i + 1) % 99 == 0 || (i + 1) == prefixes.size()) {
					buffer.append("|");
					buffer.append(prefixes.get(i));
					String regular = buffer.toString();
					Pattern p = Pattern.compile(regular, Pattern.CASE_INSENSITIVE);
					list.add(p);
					buffer = null;

				} else {
					buffer.append("|");
					buffer.append(prefixes.get(i));
				}
			}
			if (buffer != null) {
				String regular = buffer.toString();
				//if (log.isInfoEnabled()) {
					// log.info("ssid:{} create PhonePrefix regular:{}",ssid,regular);
				//}
				Pattern p = Pattern.compile(regular, Pattern.CASE_INSENSITIVE);
				list.add(p);
			}
		}
	}
	
	
	private void constructSenderListPattern(List<String> prefixes,
			List<Pattern> list) {
		StringBuffer buffer = null;
		String spString = "$^()[]{}*+?.\\";
		if (prefixes != null) {
			for (int i = 0; i < prefixes.size(); i++) {
				String exp = prefixes.get(i);
				StringBuilder sb = new StringBuilder();
		        for(int j=0; j<exp.length();j++){
		        	String ch = exp.substring(j, j+1);
		        	if(spString.contains(ch)){
		        		sb.append("\\").append(ch);
		        	}else{
		        		sb.append(ch);
		        	}
		        }
				if (i % 50 == 0) {
					buffer = new StringBuffer();
					buffer.append(sb);
				} else if ((i + 1) % 50 == 0 || (i + 1) == prefixes.size()) {
					buffer.append("|");
					buffer.append(sb);
					String regular = buffer.toString();
					Pattern p = Pattern.compile(regular);
					list.add(p);
					buffer = null;

				} else {
					buffer.append("|");
					buffer.append(sb);
				}
			}
			if (buffer != null) {
				String regular = buffer.toString();
				//if (log.isInfoEnabled()) {
					// log.info("ssid:{} create PhonePrefix regular:{}",ssid,regular);
				//}
				Pattern p = Pattern.compile(regular);
				list.add(p);
			}
		}
	}
	private void initServiceTypeIDRelay(A2PCustomerConfig cfg,
			Map<String, Integer> serviceTypeIDRelayMap) throws Exception {
		A2PCustomerMultiValue relays = cfg
				.parseMultiValue("A2PServiceTypeIDRoutingRelay");
		if (relays != null) {
			int o_ssid = cfg.getSSID();
			for (Group g : relays.getAllGroups()) {
				try {
					String rop = g.getAttr("R_OP").getStringValue();
					int rop_ssid = this.getSSidbyCustomerNameshort(getShortNameByValue(rop));

					int serviceTypeID = Integer.parseInt(g.getAttr("ServiceTypeID").getStringValue());

					String relay = g.getAttr("Relay").getStringValue();
					int relay_ssid = this.getSSidbyCustomerNameshort(getShortNameByValue(relay));

					if (rop_ssid > 0 && relay_ssid > 0) {
						String key = o_ssid + CONF_SEPERATOR + rop_ssid + CONF_SEPERATOR + serviceTypeID;
						serviceTypeIDRelayMap.put(key, relay_ssid);
					}

				} catch (Exception e) {// 
					log.warn("Init A2PServiceTypeIDRoutingRelay error, ssid={} {} Ignored {} {}",
									o_ssid, cfg.getShortName(), g.toString(), e);
					continue;
				}
			}
		}
	}

	private void initRequiredCharsets(CustomerSnapshot b, A2PCustomerConfig cfg) {
		A2PCustomerMultiValue value = cfg.parseMultiValue("RequiredCharsets");
		if (value != null) {
			int r_ssid = cfg.getSSID();
			for (Group g : value.getAllGroups()) {
				String r_relay = g.getAttr("R_RELAY").getStringValue();
				int o_ssid = ssidByShortName(b, getShortNameByValue(r_relay));
				String charsets = g.getAttr("Charset").getStringValue();
				if (o_ssid > 0 && charsets != null) {
					b.opRequiredCharsets.put(o_ssid + "_" + r_ssid, Arrays
							.asList(charsets.split(",")));
					if (log.isTraceEnabled()) {
						log.trace("opRequiredCharsets.put: {}_{},{}", o_ssid,
								r_ssid, charsets);
					}

				}
			}
		}
	}

	public int getDRMode(int ssid) {
		try {
			if (cs().deliveryreportMode.containsKey(ssid)) {
				return cs().deliveryreportMode.get(ssid);
			} else {
				return -1;
			}
		} catch (Exception e) {
			log.info("Failed to getDRMode for SSID {}", ssid);
			return -1;
		}
	}

	private void initDRModeInfo(CustomerSnapshot b, A2PCustomerConfig cfg) {
		int t = cfg.getInt("DeliveryReportMode", -1);
		if (t > -1)
			b.deliveryreportMode.put(cfg.getSSID(), t);
	}

	private void initCustomerLocalDNSPrefix(CustomerSnapshot b, A2PCustomerConfig cfg) {
		String dns = cfg.getString("LocalDNSPrefix");
		if (dns != null) {
			String[] prefixes = dns.split(",");
			b.customerLocalDNSPrefix.put(cfg.getSSID(), prefixes);
		}
	}

	private void initContentScan(CustomerSnapshot b, A2PCustomerConfig cfg) {

		int ossid = cfg.getSSID();
		A2PCustomerMultiValue v = cfg.parseMultiValue("ContentScan");
		if (v != null) {
			// build a new list and publish it once: ContentScanMilter iterates the published list
			ArrayList<ContentScan> contentScan = new ArrayList<ContentScan>();
			if (b.contentScanInfo.get(ossid) != null) {
				contentScan.addAll(b.contentScanInfo.get(ossid));
			}
			for (Group g : v.getAllGroups()) {
				String rPrefix = g.getAttr("Prefix").getStringValue();
				String oCharset = g.getAttr("Charset").getStringValue();
				String charset = g.getAttr("Except").getStringValue();
				contentScan.add(new ContentScan(oCharset, rPrefix, charset));
			}
			b.contentScanInfo.put(ossid, contentScan);
		}
	}

	public A2PCustomerInfo getCustomerByServerID(String serverId) {
		return cs().serverid_cust_map.get(serverId);
	}

	public A2PCustomerInfo getCustomerBySSID(int ssid) {
		A2PCustomerInfo cust = connectionCustomers.get(ssid);
		return cust != null ? cust : cs().ssid_cust_map.get(ssid);
	}

	/** the customer snapshot currently published */
	private CustomerSnapshot cs() {
		return customers.get();
	}

	public A2PCustomerInfo getCustomerBySpID(String spid) {
		return cs().spid_cust_map.get(spid);
	}

	public String getIpByConnection(String connectionID) {
		return connectionIPMap.get(connectionID);
	}

	public void addServerInfoMap(ConnectionInfo connInfo) {
		if (connInfo == null)
			return;
		String username = connInfo.getUserName();
		String password = connInfo.getPassword();
		String unionKey = username + "|" + password;
		add2ServerInfoMap(connInfo, username);
		add2ServerInfoMap(connInfo, unionKey);
	}

	// only used by addServerInfoMap()
	private void add2ServerInfoMap(ConnectionInfo connInfo, String key) {
		if (key == null) {
			return;
		}
		synchronized (serverInfoMapLock) {
			ArrayList<ConnectionInfo> list = serverInfoMap.get(key);
			if (list == null) {
				list = new ArrayList<ConnectionInfo>();
				serverInfoMap.put(key, list);
			}
			if (containsServerInfo(list, connInfo)) {
				return;
			}
			list.add(connInfo);
		}
	}

	public void clearServerInfoMap(ConnectionInfo connInfo) {
		if (connInfo == null)
			return;
		String username = connInfo.getUserName();
		String password = connInfo.getPassword();
		String unionKey = username + "|" + password;
		clear4ServerInfoMap(connInfo, username);
		clear4ServerInfoMap(connInfo, unionKey);
	}

	// only used by clearServerInfoMap()
	private void clear4ServerInfoMap(ConnectionInfo connInfo, String key) {
		if (key == null) {
			return;
		}
		synchronized (serverInfoMapLock) {
			ArrayList<ConnectionInfo> list = serverInfoMap.get(key);
			if (list == null) {
				return;
			}
			Iterator<ConnectionInfo> it = list.iterator();
			while (it.hasNext()) {
				ConnectionInfo existing = it.next();
				if (existing == connInfo || sameServerInfo(existing, connInfo)) {
					it.remove();
				}
			}
			if (list.isEmpty()) {
				serverInfoMap.remove(key);
			}
		}
	}

	public int clearServerInfoMapBySsid(int ssid) {
		int removed = 0;
		synchronized (serverInfoMapLock) {
			Iterator<Entry<String, ArrayList<ConnectionInfo>>> mapIt = serverInfoMap.entrySet().iterator();
			while (mapIt.hasNext()) {
				Entry<String, ArrayList<ConnectionInfo>> entry = mapIt.next();
				ArrayList<ConnectionInfo> list = entry.getValue();
				if (list == null) {
					mapIt.remove();
					continue;
				}
				Iterator<ConnectionInfo> listIt = list.iterator();
				while (listIt.hasNext()) {
					ConnectionInfo connInfo = listIt.next();
					if (connInfo != null && connInfo.getSsid() == ssid) {
						listIt.remove();
						removed++;
					}
				}
				if (list.isEmpty()) {
					mapIt.remove();
				}
			}
		}
		return removed;
	}

	private boolean containsServerInfo(ArrayList<ConnectionInfo> list, ConnectionInfo connInfo) {
		for (ConnectionInfo existing : list) {
			if (existing == connInfo || sameServerInfo(existing, connInfo)) {
				return true;
			}
		}
		return false;
	}

	private boolean sameServerInfo(ConnectionInfo left, ConnectionInfo right) {
		if (left == null || right == null) {
			return false;
		}
		return left.getSsid() == right.getSsid()
				&& safeEquals(left.getConnectionName(), right.getConnectionName())
				&& safeEquals(left.getUserName(), right.getUserName())
				&& safeEquals(left.getPassword(), right.getPassword())
				&& safeEquals(left.getURL(), right.getURL())
				&& left.getBindMode() == right.getBindMode();
	}

	private boolean safeEquals(Object left, Object right) {
		if (left == right) {
			return true;
		}
		if (left == null || right == null) {
			return false;
		}
		return left.equals(right);
	}

	private void logServerInfoMapSummary(String reason) {
		int keyCount = 0;
		int entryCount = 0;
		int duplicateUserKeys = 0;
		int duplicateUserWithoutUrl = 0;
		int duplicateUserWithUrl = 0;
		StringBuilder detail = new StringBuilder(512);
		synchronized (serverInfoMapLock) {
			keyCount = serverInfoMap.size();
			for (Entry<String, ArrayList<ConnectionInfo>> entry : serverInfoMap.entrySet()) {
				String key = entry.getKey();
				ArrayList<ConnectionInfo> list = entry.getValue();
				int size = list == null ? 0 : list.size();
				entryCount += size;
				if (key == null || key.indexOf('|') >= 0 || size <= 1) {
					continue;
				}
				duplicateUserKeys++;
				if (allConnectionsHaveUrl(list)) {
					duplicateUserWithUrl++;
					continue;
				}
				duplicateUserWithoutUrl++;
				appendDuplicateServerInfoDetail(detail, key, list);
			}
		}
		log.info("serverInfoMap summary. reason={}, keys={}, entries={}, duplicateUserKeys={}, duplicateUserWithUrl={}, duplicateUserWithoutUrl={}",
				new Object[] {reason, keyCount, entryCount, duplicateUserKeys, duplicateUserWithUrl, duplicateUserWithoutUrl});
		if (duplicateUserWithoutUrl > 0) {
			log.warn("serverInfoMap has duplicate username entries without URL. reason={}, duplicateUserWithoutUrl={}, samples={}",
					new Object[] {reason, duplicateUserWithoutUrl, detail.toString()});
		}
	}

	private boolean allConnectionsHaveUrl(ArrayList<ConnectionInfo> list) {
		if (list == null || list.isEmpty()) {
			return true;
		}
		for (ConnectionInfo connInfo : list) {
			if (connInfo == null || isBlank(connInfo.getURL())) {
				return false;
			}
		}
		return true;
	}

	private void appendDuplicateServerInfoDetail(StringBuilder detail, String username, ArrayList<ConnectionInfo> list) {
		if (detail.length() > 1024) {
			return;
		}
		if (detail.length() > 0) {
			detail.append(";");
		}
		detail.append("user=").append(username).append(",candidates=[");
		int count = 0;
		for (ConnectionInfo connInfo : list) {
			if (connInfo == null) {
				continue;
			}
			if (count > 0) {
				detail.append("|");
			}
			detail.append("{ssid=").append(connInfo.getSsid())
					.append(",conn=").append(connInfo.getConnectionName())
					.append(",url=").append(connInfo.getURL())
					.append(",bind=").append(connInfo.getBindMode())
					.append("}");
			count++;
			if (count >= 5) {
				break;
			}
		}
		detail.append("]");
	}

	private boolean isBlank(String value) {
		return value == null || value.trim().length() == 0;
	}

	// Need implements in cm.cfg, currently not implement it.
	public int getSsidByMmsDomain(String domain) {
		int ssid = -1;
		return ssid;
	}

	// Need implements in cm.cfg, currently not implement it.
	public String getMmsDomainBySsid(int ssid) {
		String domain = null;
		return domain;
	}

	// maybe useless
	public int getSsidByShortcode(String shortCode) {
		return -1;
	}

	public void clearCache() {
		// confBlockList.clear();
		routingInfoMap.clear();
	}

	// Current useless
	private ArrayList<Integer> getAllSsIdForIOMMS() {
		return null;
	}

	public int getVPConnectingRelaySsid(int ssid) {
		try {
			if (this.vpConnectRelayinfo.containsKey(ssid)) {
				return this.vpConnectRelayinfo.get(ssid);
			} else {
				return -1;
			}
		} catch (Exception e) {
			if (log.isInfoEnabled()) {
				log.info("Failed to getVPConnectingRelaySsid({})", ssid);
			}

			return -1;
		}
	}

	public String[] getMncMccbySsid(int ssid) {
		if (cs().ssidOfMncMcc.containsKey(ssid))
			return cs().ssidOfMncMcc.get(ssid);
		return null;
	}

	public int getSmsSsidByMncMcc(String mncmcc) {
		try {
			if (cs().smsMncMcc.containsKey(mncmcc)) {
				return cs().smsMncMcc.get(mncmcc);
			} else {
				return -1;
			}
		} catch (Exception e) {
			log.warn("Can't get the operator for MNC/MCC:{}", mncmcc);
			return -1;
		}
	}

	// Priority
	public int getConnectedRelay(int ssid, String gmmsMsgType) {
		try {
			return cs().smsConnectRelayinfo.get(ssid);
		} catch (Exception e) {
			if (log.isInfoEnabled()) {
				log.info("Failed to get getConnectedRelay by ({},{}", ssid,
						gmmsMsgType);
			}

		}
		return 0;
	}

	public boolean isA2P(int ssid) {
		return cs().a2pInfo.contains(ssid);
	}

	public boolean isChannel(Integer ssid) {
		return cs().channelInfo.contains(ssid);
	}

	public boolean isHub(Integer ssid) {
		return cs().hubInfo.containsKey(ssid);
	}

	public boolean isPartition(Integer ssid) {
		return cs().partitionInfo.contains(ssid);
	}

	public boolean isOperator(Integer ssid) {
		return cs().operatorInfo.containsKey(ssid);
	}

	public boolean isVirtualOperator(Integer ssid) {
		return cs().virtualOperatorInfo.contains(ssid);
	}

	public boolean isNotDRSupport(int ssid) {
		return cs().rSsidsNotSupportDR.contains(ssid);
	}

	public String getNoDRRssidsString() {
		if (cs().rSsidsNotSupportDR == null || cs().rSsidsNotSupportDR.size() == 0)
			return "0";
		String text = cs().rSsidsNotSupportDR.toString();
		return text.substring(1, text.length() - 1);
	}

	public List<String> getNoticeInfo() {
		return cs().noticeInfo;
	}

	public int getPeeringTcpVersion() {
		return cs().peeringTcpVersion;
	}

	public List<String> getRequiredCharsets(int rssid, int rop) {
		return cs().opRequiredCharsets.get(rssid + "_" + rop);
	}

	public boolean isRssidNotSupportDR(int rSsID) {
		return cs().rSsidsNotSupportDR.contains(rSsID);
	}

	public void setBlackList(BlackList bl) {
		this.blacklist = bl;
	}

	public BlackList getBlackList() {
		return this.blacklist;
	}

	public int getTransparency(int ssid) {
		if (this.isHub(ssid)) {
			return cs().hubInfo.get(ssid);
		}
		if (this.isOperator(ssid)) {
			return cs().operatorInfo.get(ssid);
		}
		return 0;
	}

	public boolean checkRecNumberLen(int ssid, int numbLen) {
		A2PCustomerInfo cst = null;
		cst = getCustomerBySSID(ssid);

		if (cst == null) {
			return false;
		}
		ArrayList<Integer> numLen;
		numLen = cst.getRecNumberLens();
		if (numLen == null || numLen.isEmpty() || numLen.contains(numbLen)) {
			return true;
		}
		return false;
	}

	public boolean checkOriNumberLen(int ssid, int numbLen) {
		A2PCustomerInfo cst = null;
		cst = getCustomerBySSID(ssid);

		if (cst == null) {
			return false;
		}
		ArrayList<Integer> numLen;
		numLen = cst.getOriNumberLens();
		if (numLen == null || numLen.isEmpty() || numLen.contains(numbLen)) {
			return true;
		}
		return false;
	}

	public boolean checkNumberLen(int ssid, int numbLen) {
		return checkRecNumberLen(ssid, numbLen);
	}

	public int getCharsetRelay(int oop, int ossid, int rop, String charset) {
		try {
			if (charset != null && !"".equals(charset)) {
				charset = charset.trim().toLowerCase();
				String item = oop + "_" + rop + "_" + charset;
				if (charsetRelay.containsKey(item)) {
					return charsetRelay.get(item);
				}
				item = ossid + "_" + rop + "_" + charset;
				if (charsetRelay.containsKey(item)) {
					return charsetRelay.get(item);
				}
			}
		} catch (Exception e) {
			if (log.isInfoEnabled()) {
				log.info("Failed to getCharsetRelay({},{},{},{}", oop, ossid,
						rop, charset);
			}

		}
		return -1;
	}

	public Map<Integer, String[]> getCustomerLocalDNSPrefix() {
		return cs().customerLocalDNSPrefix;
	}

	public Map<Integer, ArrayList<ContentScan>> getContentScanInfo() {
		return cs().contentScanInfo;
	}

	/**
	 * 
	 * @param CustomerNameshort
	 *            String
	 * @return int added by cassie
	 */
	public int getSSidbyCustomerNameshort(String customerNameshort) {
		try {
			if (cs().shortName_ssid_map.containsKey(customerNameshort)) {
				return cs().shortName_ssid_map.get(customerNameshort).intValue();
			} else {
				return -1;
			}
		} catch (Exception e) {
			log.info("Failed to getSSidbyCustomerNameshort by {}",
					customerNameshort);
			return -1;
		}
	}

	public int getCustIdbyCustomerNameshort(String customerNameshort) {
		try {
			if (cs().shortName_custId_map.containsKey(customerNameshort)) {
				return cs().shortName_custId_map.get(customerNameshort).intValue();
			} else {
				return -1;
			}
		} catch (Exception e) {
			if (log.isInfoEnabled()) {
				log.info("Failed to getCustIdbyCustomerNameshort by {}",
						customerNameshort);
			}

			return -1;
		}
	}

	public String getShortNamebySSID(int ssid) {
		A2PCustomerInfo cst = cs().ssid_cust_map.get(ssid);
		if (cst != null)
			return cst.getShortName();

		if (log.isInfoEnabled()) {
			log.info("Failed to getShortNamebySSID by {}", ssid);
		}

		return null;
	}

	public ArrayList<Integer> getSsidByProtocol(String protocol) {
		if (protocol == null || protocol.trim().length() == 0)
			return null;

		List<Integer> ssids = cs().protocol_ssid_map.get(protocol.trim().toLowerCase());
		return ssids == null ? null : new ArrayList<Integer>(ssids);
	}

	public List<A2PCustomerInfo> getAllCustomerInfos() {
		List<A2PCustomerInfo> all = new ArrayList<A2PCustomerInfo>();
		for (A2PCustomerInfo cust : cs().ssid_cust_map.values()) {
			all.add(getCustomerBySSID(cust.getSSID()));
		}
		return all;
	}

	public String getNodeIDByConnectionID(String connectionID) {
		return connectionNodeMap.get(connectionID);
	}

	public ArrayList getConnectionInfobyServerInfo(String username,
			String password, String ip) {
		if (username == null) {
			return null;
		}

		ArrayList<ConnectionInfo> resultList = null;
		if (password != null) {
			String temp = username + "|" + password;
			resultList = snapshotServerInfoList(temp);
		} else {
			resultList = snapshotServerInfoList(username);
		}

		return checkIPAddress(resultList, ip);
	}

	public int getServerInfoMapSize(String username, String password) {
		if (username == null) {
			return 0;
		}
		String key = password == null ? username : username + "|" + password;
		ArrayList<ConnectionInfo> snapshot = snapshotServerInfoList(key);
		return snapshot == null ? 0 : snapshot.size();
	}

	private ArrayList<ConnectionInfo> snapshotServerInfoList(String key) {
		if (key == null) {
			return null;
		}
		synchronized (serverInfoMapLock) {
			ArrayList<ConnectionInfo> list = serverInfoMap.get(key);
			if (list == null || list.isEmpty()) {
				return null;
			}
			return new ArrayList<ConnectionInfo>(list);
		}
	}

	// check the IP address of incoming connections.
	private ArrayList checkIPAddress(ArrayList<ConnectionInfo> list, String ip) {
		if (list == null || list.size() == 0) {
			return null;
		}
		if ((list != null && list.size() == 1) || (ip == null)) {
			return new ArrayList(list);
		}
		ArrayList connList = new ArrayList();
		for (ConnectionInfo connInfo : list) {
			String url = connInfo.getURL();
			if (ip.equalsIgnoreCase(url)) {
				connList.add(connInfo);
			}
		}
		return connList;
	}

	public boolean isSupportExpiredDR(int ssid) {
		return cs().isSupportExpiredDR.contains(ssid);
	}

	public String getServiceNameBySsid(int oSsid) {
		return cs().ssid_serviceType.get(oSsid);
	}

	public boolean isNotSupportUDH(int ssid) {
		return cs().rSsidNotSupportUDH.contains(ssid);
	}

	public boolean isSupport7Bit(int ssid) {
		return cs().rSsidSupport7Bit.contains(ssid);
	}

	public A2PCustomerInfo[] getInitServers() {
		return (A2PCustomerInfo[]) cs().initServers.toArray(new A2PCustomerInfo[0]);
	}

	public Map<String, Integer> getAllShortcode() {
		return cs().shortcode_ssid_map;
	}

	public boolean isShortcode(String address) {
		for (String shortCode : cs().shortcodeInfo) {
			if (address.startsWith(shortCode)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Used by connection factories to replace a customer with the object they built for
	 * their module. Kept apart from the cm.cfg snapshot, getCustomerBySSID returns it first.
	 */
	public void addCustomerInfoBySsid(int ssid,
			A2PCustomerInfo cusInfo) {
		connectionCustomers.put(ssid, cusInfo);
	}

	/** Drop the object a connection factory put; the cm.cfg customer stays loaded. */
	public void clearCustomerInfoBySsid(int ssid) {
		connectionCustomers.remove(ssid);
	}

	public boolean isPolicyControlPermit(GmmsMessage message) {
		if (!blacklist.allowWhenReceived(message)
				|| !blacklist.allowWhenRouting(message)) {
			return false;
		}

		int oop = message.getOoperator();
		int ossid = message.getOSsID();
		int rop = message.getRoperator();

		if (this.oWhitelistInfo.contains(oop)
				|| this.rWhitelistInfo.contains(rop)) {
			return true;
		}

		boolean permit = false;
		String ossid_rop = ossid + ":" + rop;
		String oop_rop = oop + ":" + rop;
		if (policyInfo.containsKey(ossid_rop)) {
			if (policyInfo.get(ossid_rop)) {
				permit = true;
			} else {
				return false;
			}
		}

		if (policyInfo.containsKey(oop_rop)) {
			return policyInfo.get(oop_rop);
		} else {
			return permit;
		}
	}
	
	public boolean whitleListCheck(GmmsMessage message) {
		if (whitelist.allowWhenRouting(message)) {
			return true;
		}
		return false;
	}
	
	public void test() {
		A2PSingleConnectionInfo cust = (A2PSingleConnectionInfo) this
				.getCustomerBySSID(489);
		System.out.println(cust.getPriorityFlag());

		// int ssid = getSmsSsidByMncMcc("001_321");
		// System.out.println(ssid);
		// System.out.println(cs().opRequiredCharsets.get("1071_1232"));
		// MultiNodeCustomerInfo cust =
		// (MultiNodeCustomerInfo)this.getCustomerBySSID(851);
		// Map m = cust.getNodeMap();
		// NodeInfo nodeInfo = (NodeInfo)m.get("CMCC_BJ");
		// nodeInfo.print();
		//
		// nodeInfo = (NodeInfo)m.get("CMCC_GD");
		// nodeInfo.print();
		//
		// Iterator it = this.serverInfoMap.entrySet().iterator();
		// Map.Entry entry = null;
		// String key = null;
		// ArrayList<ConnectionInfo> conns = null;
		// while(it.hasNext()){
		// entry = (Map.Entry)it.next();
		// key = entry.getKey().toString();
		// conns = (ArrayList)entry.getValue();
		// if(conns == null){
		// System.out.println("No conns for " + key);
		// }
		// String t = null;
		// for(ConnectionInfo conInfo : conns){
		// System.out.println("key:" + key + "; connName:" +
		// conInfo.getConnectionName());
		// }
		// }
	}

	public boolean isInStoreMode(int ssid) {
		return ssidsInStoreMode.contains(ssid);
	}

	public boolean isInRopBusyMode(int ssid) {
		return ssidsInRopBusyMode.contains(ssid);
	}

	public boolean isInRopFailedMode(int ssid) {
		return ssidsInRopFailedMode.contains(ssid);
	}

	public boolean isInDRStoreMode(int ssid) {
		return this.ssidsInDRStoreMode.contains(ssid);
	}

	private ConfigMonitor configMonitor = null;
	private Thread configMonitorThread = null;

	/** The webapp stops without the JVM going down (GmmsUtility.shutdown): OPModeConfigMonitor ends. */
	public void stopConfigMonitor() {
		if (configMonitor != null) {
			configMonitor.running = false;
		}
		if (configMonitorThread != null) {
			configMonitorThread.interrupt();
		}
	}

	class ConfigMonitor implements Runnable {
		String configFileName = System.getProperty("a2p_home")
				+ "conf/OperatorMode.properties";
		public long lastModifiedTime = -1;
		volatile boolean running = true;

		public void run() {
			File aFile = null;
			while (running) {
				aFile = new File(configFileName);
				if (aFile.exists()) {
					if (this.lastModifiedTime != aFile.lastModified()) {
						log
								.info("Operator Mode configuration file changed, reload");
						loadOperatorMode();
						lastModifiedTime = aFile.lastModified();
					}
				} else {
					try {
						log.warn("Operator Mode configuration file not exist!");
						aFile.createNewFile();
						lastModifiedTime = aFile.lastModified();
					} catch (IOException e) {
						log.error(e, e);
					}
				}
				try {
					Thread.sleep(5000);
				} catch (InterruptedException e) {
				}
			}
		}

		private boolean loadOperatorMode() {// modified by Jianming in v1.0.1
			try {
				Properties properties = new Properties();
				FileInputStream fis = new FileInputStream(configFileName);
				properties.load(fis);
				fis.close();
				ssidsInStoreMode.clear();
				String storeModeOp = properties.getProperty("StoreMode");
				trackModeOp(storeModeOp, ssidsInStoreMode);

				ssidsInDRStoreMode.clear();
				String drStoreModeOp = properties.getProperty("DRStoreMode");
				trackModeOp(drStoreModeOp, ssidsInDRStoreMode);

				ssidsInRopBusyMode.clear();
				String ROP_BusyModeOp = properties.getProperty("ROP-BusyMode");
				trackModeOp(ROP_BusyModeOp, ssidsInRopBusyMode);

				ssidsInRopFailedMode.clear();
				String ROP_FailedModeOp = properties
						.getProperty("ROP-FailedMode");
				trackModeOp(ROP_FailedModeOp, ssidsInRopFailedMode);
				ConfigFilePublisher.getInstance().publishProperties("operatorMode", configFileName, properties);
				return true;
			} catch (Exception e) {
				log.error("Load OperatorMode configuration file failed", e);
				ConfigFilePublisher.getInstance().publishFailure("operatorMode");
			}
			return false;
		}
	}

	// added by Jianming in v1.0.1
	private void trackModeOp(String modeOp, Set ssidsSet) {
		if (modeOp != null && !"".equalsIgnoreCase(modeOp)) {
			String[] ops = modeOp.split(",");
			for (String opShortName : ops) {
				if (opShortName != null && !"".equalsIgnoreCase(opShortName)) {
					try {
						int opSsid = Integer.parseInt(opShortName.trim());
						ssidsSet.add(opSsid);
						log.info("add mode: {}", opSsid);
					} catch (Exception e) {
						log.error(
								"Integer parse error for modeOp:{},ignore it.",
								modeOp);
						continue;
					}
				}
			}
		}
	}

	

	public int getIosmsSsidBySsid(int ssid) {
		A2PCustomerInfo cstInfo = getCustomerBySSID(ssid);
		if (cstInfo != null) {
			return cstInfo.getIosmsSsid();
		}
		return -1;
	}

	public int getSsidByIosmsSsid(int iosmsSsid) {
		if (cs().iosmsSsid_ssid_map.containsKey(iosmsSsid)) {
			return cs().iosmsSsid_ssid_map.get(iosmsSsid);
		}

		return -1;
	}

	public int getSsidByCustID(int custID) {
		if (cs().custId_ssid_map.containsKey(custID)) {
			return cs().custId_ssid_map.get(custID);
		}

		return -1;
	}

	public void setContentTpl(ContentTemplate contentTpl) {
		this.contentTpl = contentTpl;
	}

	public ContentTemplate getContentTpl() {
		return contentTpl;
	}

	private void initContentWhiteList(A2PCustomerConfig cfg,
			Map<String, List<String>> tmpWhiteListInfo, boolean isReload) {
		A2PCustomerMultiValue relays = cfg
				.parseMultiValue("A2PSMSContentWhitelist");
		if (relays != null) {
			int o_ssid = cfg.getSSID();
			for (Group g : relays.getAllGroups()) {
				try {
					String o_addr = null;
					if (g.getAttr("O_Addr") != null) {
						o_addr = g.getAttr("O_Addr").getStringValue();
					}

					String contentTplID = g.getAttr("contentTmpl")
							.getStringValue();

					if (contentTplID != null && contentTplID.length() > 0) {
						if (o_addr != null && o_addr.length() > 0) {
							String keyStr = o_ssid + "_" + o_addr;
							initContentWhiteList(tmpWhiteListInfo, isReload,
									contentTplID, keyStr);

						} else {
							String keyStr = o_ssid + "";
							initContentWhiteList(tmpWhiteListInfo, isReload,
									contentTplID, keyStr);
						}
					}
				} catch (Exception e) {
					log
							.warn(
									"Init routingInfo content whitelist error, ssid={} {} Ignored {} {}",
									o_ssid, cfg.getShortName(), g.toString(), e);
					continue;
				}
			}
		}
	}

	private void initContentWhiteList(
			Map<String, List<String>> tmpWhiteListInfo, boolean isReload,
			String contentTplID, String keyStr) {
		List<String> tplList = null;

		if (isReload) {
			if (tmpWhiteListInfo.containsKey(keyStr)) {
				tplList = tmpWhiteListInfo.get(keyStr);
			} else {
				tplList = new ArrayList<String>();
				tmpWhiteListInfo.put(keyStr, tplList);
			}
		} else {
			if (this.contentWhiteListInfo.containsKey(keyStr)) {
				tplList = this.contentWhiteListInfo.get(keyStr);
			} else {
				tplList = new ArrayList<String>();
				this.contentWhiteListInfo.put(keyStr, tplList);
			}
		}
		tplList.add(contentTplID);
	}

	private void initContentRelay(A2PCustomerConfig cfg,
			Map<String, List<RelayMark>> tmpContentRelayInfo, boolean isReload) {
		A2PCustomerMultiValue relays = cfg
				.parseMultiValue("A2PContentRoutingRelay");
		if (relays != null) {
			int o_ssid = cfg.getSSID();
			for (Group g : relays.getAllGroups()) {
				try {
					String r_op = g.getAttr("R_OP").getStringValue();
					int r_ssid = this
							.getSSidbyCustomerNameshort(getShortNameByValue(r_op));

					String relay = g.getAttr("Relay").getStringValue();
					int relay_ssid = this
							.getSSidbyCustomerNameshort(getShortNameByValue(relay));

					String contentTplID = g.getAttr("contentTmpl")
							.getStringValue();

					if (r_ssid > 0 && relay_ssid > 0 && contentTplID != null
							&& contentTplID.length() > 0) {
						String keyStr = o_ssid + "_" + r_ssid;
						List<RelayMark> relayMarkList = null;

						if (isReload) {
							if (tmpContentRelayInfo.containsKey(keyStr)) {
								relayMarkList = tmpContentRelayInfo.get(keyStr);
							} else {
								relayMarkList = new ArrayList<RelayMark>();
								tmpContentRelayInfo.put(keyStr, relayMarkList);
							}
						} else {
							if (this.contentRelayInfo.containsKey(keyStr)) {
								relayMarkList = this.contentRelayInfo
										.get(keyStr);
							} else {
								relayMarkList = new ArrayList<RelayMark>();
								this.contentRelayInfo
										.put(keyStr, relayMarkList);
							}
						}

						RelayMark mark = new RelayMark();
						mark.setRelay(relay_ssid);
						mark.setContentTplID(contentTplID);
						relayMarkList.add(mark);
					}

				} catch (Exception e) {
					log
							.warn(
									"Init routingInfo content relay error, ssid={} {} Ignored {} {}",
									o_ssid, cfg.getShortName(), g.toString(), e);
					continue;
				}
			}
		}
	}

	private void initSenderAddrRelay(A2PCustomerConfig cfg,
			Map<String, List<RelayMark>> tmpSenderAddrRelayInfo,
			boolean isReload) {
		A2PCustomerMultiValue relays = cfg
				.parseMultiValue("A2PSenderAddrRoutingRelay");
		if (relays != null) {
			int o_ssid = cfg.getSSID();
			for (Group g : relays.getAllGroups()) {
				try {
					String r_op = g.getAttr("R_OP").getStringValue();
					int r_ssid = this
							.getSSidbyCustomerNameshort(getShortNameByValue(r_op));

					String relay = g.getAttr("Relay").getStringValue();
					int relay_ssid = this
							.getSSidbyCustomerNameshort(getShortNameByValue(relay));

					String o_addr = g.getAttr("O_Addr").getStringValue();

					if (r_ssid > 0 && relay_ssid > 0 && o_addr != null
							&& o_addr.length() > 0) {
						String keyStr = o_ssid + "_" + r_ssid;
						List<RelayMark> relayMarkList = null;

						if (isReload) {
							if (tmpSenderAddrRelayInfo.containsKey(keyStr)) {
								relayMarkList = tmpSenderAddrRelayInfo
										.get(keyStr);
							} else {
								relayMarkList = new ArrayList<RelayMark>();
								tmpSenderAddrRelayInfo.put(keyStr,
										relayMarkList);
							}
						} else {
							if (this.senderAddrRelayInfo.containsKey(keyStr)) {
								relayMarkList = this.senderAddrRelayInfo
										.get(keyStr);
							} else {
								relayMarkList = new ArrayList<RelayMark>();
								this.senderAddrRelayInfo.put(keyStr,
										relayMarkList);
							}
						}

						RelayMark mark = new RelayMark();
						mark.setRelay(relay_ssid);
						mark.setSenderAddr(o_addr);
						relayMarkList.add(mark);
					}

				} catch (Exception e) {
					log
							.warn(
									"Init routingInfo senderAddr relay error, ssid={} {} Ignored {} {}",
									o_ssid, cfg.getShortName(), g.toString(), e);
					continue;
				}
			}
		}
	}

	private void initSenderAddrReplace(A2PCustomerConfig cfg,
			Map<String, String> tmpSenderAddrReplaceInfo, boolean isReload) {
		A2PCustomerMultiValue relays = cfg
				.parseMultiValue("A2PSenderAddrReplace");
		if (relays != null) {
			int o_ssid = cfg.getSSID();
			for (Group g : relays.getAllGroups()) {
				try {
					String o_addr = null;
					if (g.getAttr("O_Addr") != null) {
						o_addr = g.getAttr("O_Addr").getStringValue();
					}

					int relay_ssid = -1;
					if (g.getAttr("Relay") != null) {
						String relay = g.getAttr("Relay").getStringValue();
						relay_ssid = this.getSSidbyCustomerNameshort(getShortNameByValue(relay));
					}

					int ropSsid = -1;
					if (g.getAttr("Rop") != null) {
						String rop = g.getAttr("Rop").getStringValue();
						ropSsid = this
								.getSSidbyCustomerNameshort(getShortNameByValue(rop));
					}

					String o_addr_replace = g.getAttr("O_AddrReplace").getStringValue();

					if (o_addr_replace != null && o_addr_replace.length() > 0
							&& o_addr != null && o_addr.length() > 0) {
						if (relay_ssid > 0 && ropSsid > 0) {
							if ("All".equalsIgnoreCase(o_addr)) {
								if (isReload) {
									tmpSenderAddrReplaceInfo.put(o_ssid + "_"
											+ relay_ssid + "_" + ropSsid,
											o_addr_replace);
								} else {
									this.senderAddrReplaceInfo.put(o_ssid + "_"
											+ relay_ssid + "_" + ropSsid,
											o_addr_replace);
								}
							} else {
								if (isReload) {
									tmpSenderAddrReplaceInfo.put(o_ssid + "_"
											+ relay_ssid + "_" + ropSsid + "_"
											+ o_addr, o_addr_replace);
								} else {
									this.senderAddrReplaceInfo.put(o_ssid + "_"
											+ relay_ssid + "_" + ropSsid + "_"
											+ o_addr, o_addr_replace);
								}
							}
						} else if (relay_ssid > 0) {
							if ("All".equalsIgnoreCase(o_addr)) {
								if (isReload) {
									tmpSenderAddrReplaceInfo.put(o_ssid + "_"
											+ relay_ssid, o_addr_replace);
								} else {
									this.senderAddrReplaceInfo.put(o_ssid + "_"
											+ relay_ssid, o_addr_replace);
								}
							} else {
								if (isReload) {
									tmpSenderAddrReplaceInfo.put(o_ssid + "_"
											+ relay_ssid + "_" + o_addr,
											o_addr_replace);
								} else {
									this.senderAddrReplaceInfo.put(o_ssid + "_"
											+ relay_ssid + "_" + o_addr,
											o_addr_replace);
								}
							}
						} else if (ropSsid > 0) {
							if ("All".equalsIgnoreCase(o_addr)) {
								if (isReload) {
									tmpSenderAddrReplaceInfo.put(o_ssid + "_"
											+ ropSsid, o_addr_replace);
								} else {
									this.senderAddrReplaceInfo.put(o_ssid + "_"
											+ ropSsid, o_addr_replace);
								}
							} else {
								if (isReload) {
									tmpSenderAddrReplaceInfo.put(o_ssid + "_"
											+ ropSsid + "_" + o_addr,
											o_addr_replace);
								} else {
									this.senderAddrReplaceInfo.put(o_ssid + "_"
											+ ropSsid + "_" + o_addr,
											o_addr_replace);
								}
							}
						}
					}
				} catch (Exception e) {
					log.warn("Init routingInfo senderAddr replace error, o_ssid={} {} Ignored {} {}",
									o_ssid, cfg.getShortName(), g.toString(), e);
					continue;
				}
			}
		}
	}

	private void initRecipientAddrReplace(A2PCustomerConfig cfg,
			Map<String, String> tmpRecipientAddrReplaceInfo, boolean isReload) {
		A2PCustomerMultiValue relays = cfg
				.parseMultiValue("A2PRecipientAddrReplace");
		if (relays != null) {
			int o_ssid = cfg.getSSID();
			for (Group g : relays.getAllGroups()) {
				try {
					String r_addr = null;
					if (g.getAttr("R_Addr") != null) {
						r_addr = g.getAttr("R_Addr").getStringValue();
					}
					String relay = g.getAttr("Relay").getStringValue();
					int relay_ssid = this
							.getSSidbyCustomerNameshort(getShortNameByValue(relay));
					String r_addr_replace = g.getAttr("R_AddrReplace")
							.getStringValue();

					if (relay_ssid > 0 && r_addr_replace != null
							&& r_addr_replace.length() > 0) {
						if (r_addr != null && r_addr.length() > 0) {
							if (isReload) {
								tmpRecipientAddrReplaceInfo.put(o_ssid + "_"
										+ relay_ssid + "_" + r_addr,
										r_addr_replace);
							} else {
								this.recipientAddrReplaceInfo.put(o_ssid + "_"
										+ relay_ssid + "_" + r_addr,
										r_addr_replace);
							}
						} else {
							if (isReload) {
								tmpRecipientAddrReplaceInfo.put(o_ssid + "_"
										+ relay_ssid, r_addr_replace);
							} else {
								this.recipientAddrReplaceInfo.put(o_ssid + "_"
										+ relay_ssid, r_addr_replace);
							}
						}
					}

				} catch (Exception e) {
					log
							.warn(
									"Init routingInfo recipient replace error, ssid={} {} Ignored {} {}",
									o_ssid, cfg.getShortName(), g.toString(), e);
					continue;
				}
			}
		}
	}

	private List<String> getTplIdFromContentWhitelist(int o_op, String o_addr) {
		if (contentWhiteListInfo.containsKey(o_op + "_" + o_addr)) {
			return contentWhiteListInfo.get(o_op + "_" + o_addr);
		} else if (contentWhiteListInfo.containsKey(o_op + "")) {
			return contentWhiteListInfo.get(o_op + "");
		}
		// String searchKey = o_op + "_" + o_addr;
		// // for longest prefix match,
		// // e.g.5403_3456_abcde, 5403_3456_abcd, 5403_3456_9879, 5403_3456_987
		// List<String> keyList = new
		// ArrayList<String>(contentWhiteListInfo.keySet());
		// Collections.sort(keyList);
		// Collections.reverse(keyList);
		//		
		// for (String item : keyList) {
		// if (item.split("_").length > 1 && searchKey.startsWith(item)) {
		// return contentWhiteListInfo.get(item);
		// }
		// }
		//		
		// searchKey = o_op + "";
		// if (contentWhiteListInfo.containsKey(searchKey)){
		// return contentWhiteListInfo.get(searchKey);
		// }
		return null;

	}

	/**
	 * check if message content matches the content whitelist
	 * 
	 * @param msg
	 * @return
	 */
	public boolean isAllowByContentWhiteList(GmmsMessage msg) {
		List<String> tplList = getTplIdFromContentWhitelist(msg.getOoperator(),
				msg.getSenderAddress());
		if (tplList == null || tplList.size() < 1) {
			tplList = getTplIdFromContentWhitelist(msg.getOSsID(), msg
					.getSenderAddress());
		}

		boolean isAscii = false;
		if (GmmsMessage.AIC_CS_ASCII.equalsIgnoreCase(msg.getContentType())) {
			isAscii = true;
		}

		// check valid
		if (tplList != null) {
			for (Iterator<String> it = tplList.iterator(); it.hasNext();) {
				String tplName = (String) it.next();
				if (!isContentTplValid(tplName, isAscii)) {
					it.remove();
					if (log.isTraceEnabled()) {
						log
								.trace(
										msg,
										"Discard ContentWhiteList configuration. tplName={}",
										tplName);
					}
				}
			}
		}

		// no content whitelist defined, no need to check
		if (tplList == null || tplList.size() < 1) {
			return true;
		}

		for (String tplId : tplList) {
			if (this.contentTpl.checkContent(msg, tplId)) {
				return true;
			}
		}

		return false;
	}

	public boolean isContentTplValid(String tplName, boolean isAscii) {

		if (isAscii) {
			// ASCII
			return contentTpl.getRuleAscii().containsKey(tplName);
		} else {
			if (contentTpl.getRuleAscii().containsKey(tplName)) {
				return true;
			}
			// Unicode
			return contentTpl.getRuleUnicode().containsKey(tplName);
		}
	}
	
	/** whether the MT gets a template of its routing rule (ReplaceContentByTemplate) on its way to its channel */
	public boolean isContentReplace(GmmsMessage msg) {
		return routingTemplateId(msg) != null;
	}

	/**
	 * The template of the rule that routed the MT (docs/通道外发处理恢复与替换缺陷修复设计.md 4.4): with its routingRule, that
	 * rule's template or none; without (written before), the longest prefix of the templates for its customer, channel
	 * (and sender).
	 */
	String routingTemplateId(GmmsMessage msg) {
		String rule = msg.getRoutingRule();
		if (rule != null && !rule.isEmpty()) {
			return ruleIndex.templateOfRule(msg.getOSsID(), msg.getRSsID(), rule, msg.getSenderAddress());
		}
		final Map<String, Map<String, String>> templates = ruleIndex.templates();
		Map<String, String> byPrefix = templates.get(msg.getOSsID() + ":" + msg.getRSsID() + ":" + msg.getSenderAddress());
		if (byPrefix == null || byPrefix.isEmpty()) {
			byPrefix = templates.get(msg.getOSsID() + ":" + msg.getRSsID());
		}
		if (byPrefix == null || byPrefix.isEmpty() || msg.getRecipientAddress() == null) {
			return null;
		}
		String best = null;
		for (String prefix : byPrefix.keySet()) {
			if (msg.getRecipientAddress().startsWith(prefix) && (best == null || prefix.length() > best.length())) {
				best = prefix;
			}
		}
		return best == null ? null : byPrefix.get(best);
	}

	/** [content type, text] or [content type, text, sender] of the template of the MT's routing rule, null when none */
	public List<String> getTemplateContent(String code, String contentType, GmmsMessage msg) {
		String templateId = routingTemplateId(msg);
		if (templateId == null) {
			log.error(msg, "templateId is null for {}:{}", msg.getOSsID(), msg.getRSsID());
			return null;
		}
		return getTemplateContent(code, templateId, contentType);
	}

	/**
	 * [content type, text] or [content type, text, sender] of template templateId (or, when there is none of that id,
	 * of one of the templates whose id starts with it, at random); the text of the content type asked for if the template
	 * has it, else its other one; the Sender of the template either way (docs/通道外发处理恢复与替换缺陷修复设计.md 4.3).
	 */
	public List<String> getTemplateContent(String code, String templateId, String contentType) {
		Map<String, String> content = contentTpl.getTemplateContentMaps().get(templateId);
		if (content == null) {
			List<String> templatePool = new ArrayList<String>();
			for (String key : contentTpl.getTemplateContentMaps().keySet()) {
				if (key.startsWith(templateId)) {
					templatePool.add(key);
				}
			}
			if (templatePool.isEmpty()) {
				log.error("content is null by templateId {}", templateId);
				return null;
			}
			content = contentTpl.getTemplateContentMaps().get(templatePool.get((int) (Math.random() * templatePool.size())));
		}
		String type = contentType;
		String text = content.get(contentType);
		if (text == null) {
			String other = GmmsMessage.AIC_CS_UCS2.equalsIgnoreCase(contentType) ? GmmsMessage.AIC_CS_ASCII : GmmsMessage.AIC_CS_UCS2;
			text = content.get(other);
			type = other;
		}
		if (text == null) {
			log.error("content is null by templateId {}", templateId);
			return null;
		}
		String templateSender = content.get("sender");
		code = code.replace("-", "");
		code = code.replace(" ", "");
		//add random value
		text = getRandomValue(text);
		//add replace short code logic
		String replaceCode = replaceShortCode(code, text);
		if(!code.equalsIgnoreCase(replaceCode) && text.indexOf("$srdm$")>-1){
			text = text.substring(0, text.indexOf("$srdm$"));
		}
		text = text.replaceFirst("\\$shortcode\\$", java.util.regex.Matcher.quoteReplacement(replaceCode));
		List<String> response = new ArrayList<String>();
		response.add(type);
		response.add(text);
		if (templateSender!=null) {
			response.add(templateSender);
		}		
		return response;
	}
	
	public void doVendorTemplateRepaceByTemplateId(String templateId, GmmsMessage message) {
		doVendorTemplateRepaceByTemplateId(templateId, message, null);
	}

	/** noCodePassThrough: the rule with NoCodePassThrough=true, the text then sent as it is when it has no code (else null) */
	private void doVendorTemplateRepaceByTemplateId(String templateId, GmmsMessage message, String noCodePassThrough) {
		//do replace Content by TemplateId in routing config	
				try {
					if(templateId!=null){
						A2PCustomerInfo ocustomer = getCustomerBySSID(message.getOSsID());
						// the code for $shortcode$: SMSOptionTemplateCodeRegex, SMSOptionTemplateCodeIndex (docs/模板验证码指定第几次匹配设计.md)
						String code = ocustomer.templateCode(message.getTextContent(), message.getRecipientAddress());
						 if(code != null) {
							 String textContentType = null;
							 if (GmmsMessage.AIC_CS_ASCII.equalsIgnoreCase(message.getContentType())
									 || message.getContentType().startsWith("ISO-8859")) {
								 textContentType = GmmsMessage.AIC_CS_ASCII;
							  }else{
								  textContentType = GmmsMessage.AIC_CS_UCS2;
							  }				 
							 List<String> replaceContent = getTemplateContent(code, templateId, textContentType);
							if (replaceContent!=null) {
								String type = replaceContent.get(0);
								String text = replaceContent.get(1);
								 message.setTextContent(text);
								 message.setContentType(type);
								 //模板替换后，要把7bit的标志去掉
								 if(GmmsMessage.AIC_CS_UCS2.equalsIgnoreCase(type)){
									 message.setGsm7bit(false);
								 }
								 message.setMessageSize(text.getBytes(type).length);
								 if (replaceContent.size()==3) {
									message.setSenderAddress(replaceContent.get(2));							
								 }
							}else {
								log.error(message, "the template Content is null in contentTemplate.cfg");						
								message.setStatus(GmmsStatus.TEMPLATE_FAIL);								
								return;
							}
							 
						 }else if (noCodePassThrough != null) {
							 log.info(message, "[VENDOR-TPL] rssid={} no code in the text, sent as it is by {}", message.getRSsID(), noCodePassThrough);
							 return;
						 }else {
							 log.info(message, "do the replace content template failed, the code can't found in content [{}]", message.getTextContent());
							 message.setStatus(GmmsStatus.TEMPLATE_FAIL);							 					
							 return;
						 }
							
					}
				} catch (Exception e) {
					log.error(message,"do replace content template error", e);
				}
	}
	
	
	
	

	/**
	 * get senderId replacement based on Oop + OAddr + Relay or Oop + Relay
	 * 
	 * @param msg
	 * @return List<O_addr_conf, O_addr_replacement>
	 */
	public List<String> getSenderIdRelace(GmmsMessage msg) {
		boolean isMatchFull = getCustomerBySSID(msg.getOoperator())
				.isMatchFullWhenRouteReplaceOAddr()
				|| getCustomerBySSID(msg.getOSsID())
						.isMatchFullWhenRouteReplaceOAddr();

		// r_op: the channel (as roperator was for every channel), not the operator the routing found (ENUM)
		List<String> replaceInfo = getSenderIdRelace(msg.getOoperator(), msg
				.getSenderAddress(), msg.getRSsID(), msg.getRSsID(),
				isMatchFull);
		if (replaceInfo == null || replaceInfo.size() < 1) {
			replaceInfo = getSenderIdRelace(msg.getOSsID(), msg
					.getSenderAddress(), msg.getRSsID(), msg.getRSsID(),
					isMatchFull);
		}
		return replaceInfo;
	}

	/**
	 * get recpientId replacement based on Oop + RAddr + Relay or Oop + Relay
	 * 
	 * @param msg
	 * @return List<r_addr_conf, r_addr_replacement>
	 */
	public List<String> getRecipientIdRelace(GmmsMessage msg) {
		List<String> replaceInfo = getRecipientIdRelace(msg.getOoperator(), msg
				.getRecipientAddress(), msg.getRSsID());
		if (replaceInfo == null || replaceInfo.size() < 1) {
			replaceInfo = getRecipientIdRelace(msg.getOSsID(), msg
					.getRecipientAddress(), msg.getRSsID());
		}
		return replaceInfo;
	}

	/**
	 * Support full match and longest prefix match
	 * 
	 * @param o_op
	 * @param o_addr
	 * @param relay
	 * @param r_op
	 * @return List<O_addr_conf, O_addr_replacement>
	 * 
	 *         The route priority: OOP->A2P->Relay->R_OP is the highest
	 *         OOP->A2P->Relay is the 2nd OOP->A2P->R_OP is the 3rd
	 */
	private List<String> getSenderIdRelace(int o_op, String o_addr, int relay,
			int r_op, boolean isMatchFull) {
		List<String> ret = new ArrayList<String>();
		// according to priority, define 3 hash map key:
		String searchKey1 = o_op + "_" + relay + "_" + r_op;
		String searchKey2 = o_op + "_" + relay;
		String searchKey3 = o_op + "_" + r_op;

		if (isMatchFull) {
			// full match
			if ((ret = this.getFullMatchSenderIdRelaceList(searchKey1, o_addr)) != null) {
				return ret;
			} else if ((ret = this.getFullMatchSenderIdRelaceList(searchKey2,
					o_addr)) != null) {
				return ret;
			} else if ((ret = this.getFullMatchSenderIdRelaceList(searchKey3,
					o_addr)) != null) {
				return ret;
			}
		} else {
			if ((ret = this.getSenderIdRelaceList(searchKey1, o_addr)) != null) {
				return ret;
			} else if ((ret = this.getSenderIdRelaceList(searchKey2, o_addr)) != null) {
				return ret;
			} else if ((ret = this.getSenderIdRelaceList(searchKey3, o_addr)) != null) {
				return ret;
			}
		}
		return ret;
	}

	private List<String> getFullMatchSenderIdRelaceList(String searchKey,
			String o_addr) {
		List<String> ret = new ArrayList<String>();
		if (senderAddrReplaceInfo.containsKey(searchKey + "_" + o_addr)) {
			// oaddr prefix in conf
			ret.add(o_addr);
			// oaddr replacement
			ret.add(senderAddrReplaceInfo.get(searchKey + "_" + o_addr));
			return ret;
		} else if (senderAddrReplaceInfo.containsKey(searchKey)) {
			// oaddr prefix in conf
			ret.add("All");
			// oaddr replacement
			ret.add(senderAddrReplaceInfo.get(searchKey));
			return ret;
		}
		return null;
	}

	private List<String> getSenderIdRelaceList(String searchKey, String o_addr) {
		List<String> ret = new ArrayList<String>();

		// for longest prefix match,
		// e.g.5403_3456_abcde, 5403_3456_abcd, 5403_3456_9879,
		// 5403_3456_987
		List<String> keyList = new ArrayList<String>(senderAddrReplaceInfo
				.keySet());
		Collections.sort(keyList);
		Collections.reverse(keyList);

		for (String item : keyList) {
			if (item.split("_").length > 3 && searchKey.split("_").length == 3
					&& (searchKey + "_" + o_addr).startsWith(item)) {
				// oaddr prefix in conf
				ret.add(item.split("_")[3]);
				// oaddr replacement
				ret.add(senderAddrReplaceInfo.get(item));
				return ret;
			} else if (item.split("_").length > 2
					&& searchKey.split("_").length == 2
					&& (searchKey + "_" + o_addr).startsWith(item)) {
				// oaddr prefix in conf
				ret.add(item.split("_")[2]);
				// oaddr replacement
				ret.add(senderAddrReplaceInfo.get(item));
				return ret;
			}
		}

		if (senderAddrReplaceInfo.containsKey(searchKey)) {
			// oaddr prefix in conf
			ret.add("All");
			// oaddr replacement
			ret.add(senderAddrReplaceInfo.get(searchKey));
			return ret;
		}

		return null;
	}

	private List<String> getRecipientIdRelace(int o_op, String r_addr, int relay) {
		// if (recipientAddrReplaceInfo.containsKey(o_op + "_" + r_addr + "_" +
		// relay)) {
		// return recipientAddrReplaceInfo.get(o_op + "_" + r_addr + "_" +
		// relay);
		// } else if (recipientAddrReplaceInfo.containsKey(o_op + "_" + relay)){
		// return recipientAddrReplaceInfo.get(o_op + "_" + relay);
		// }
		List<String> ret = new ArrayList<String>();
		String searchKey = o_op + "_" + relay + "_" + r_addr;
		// for longest prefix match,
		// e.g.5403_3456_abcde, 5403_3456_abcd, 5403_3456_9879, 5403_3456_987
		List<String> keyList = new ArrayList<String>(recipientAddrReplaceInfo
				.keySet());
		Collections.sort(keyList);
		Collections.reverse(keyList);

		for (String item : keyList) {
			if (item.split("_").length > 2 && searchKey.startsWith(item)) {
				// raddr prefix in conf
				ret.add(item.split("_")[2]);
				// raddr replacement
				ret.add(recipientAddrReplaceInfo.get(item));
				return ret;
			}
		}

		searchKey = o_op + "_" + relay;
		if (recipientAddrReplaceInfo.containsKey(searchKey)) {
			// oaddr prefix in conf
			ret.add("All");
			// oaddr replacement
			ret.add(recipientAddrReplaceInfo.get(searchKey));
			return ret;
		}
		return ret;
	}

	/**
	 * @param msg
	 * @return Map: key:signature_charset </br> value: signature
	 */
	public Map<String, String> getContentSignatureMap(GmmsMessage msg) {
		int r_ssid = msg.getRSsID();
		Map<String, Map<String, String>> rssidSignatureMap = contentSignatureMap
				.get(r_ssid);
		if (rssidSignatureMap == null || rssidSignatureMap.keySet().size() < 1) {
			return null;
		}

		int o_ssid = msg.getOSsID();
		int r_op = msg.getRSsID();   // A2PContentSignature R_OP: the channel, not the operator the routing found (ENUM)
		String r_charset = msg.getContentType();
		String o_addr = msg.getSenderAddress();

		String key = o_ssid + CONF_SEPERATOR + r_ssid + CONF_SEPERATOR + r_op
				+ CONF_SEPERATOR + r_charset + CONF_SEPERATOR + o_addr;

		// 1) O_SSID + R_SSID + R_OP + O_Addr
		key = o_ssid + CONF_SEPERATOR + r_ssid + CONF_SEPERATOR + r_op
				+ CONF_SEPERATOR + o_addr;
		if (rssidSignatureMap.containsKey(key)) {
			Map<String, String> signatureMap = rssidSignatureMap.get(key);
			if (log.isTraceEnabled()) {
				log.trace(msg, "getContentSignature by key {}", key);
			}
			return signatureMap;
		}

		// 2) O_SSID + R_SSID + R_OP
		key = o_ssid + CONF_SEPERATOR + r_ssid + CONF_SEPERATOR + r_op;
		if (rssidSignatureMap.containsKey(key)) {
			Map<String, String> signatureMap = rssidSignatureMap.get(key);
			if (log.isTraceEnabled()) {
				log.trace(msg, "getContentSignature by key {}", key);
			}
			return signatureMap;
		}

		// 3) O_SSID + R_SSID + O_Addr
		key = o_ssid + CONF_SEPERATOR + r_ssid + CONF_SEPERATOR + o_addr;
		if (rssidSignatureMap.containsKey(key)) {
			Map<String, String> signatureMap = rssidSignatureMap.get(key);
			if (log.isTraceEnabled()) {
				log.trace(msg, "getContentSignature by key {}", key);
			}
			return signatureMap;
		}

		// 4) O_SSID + R_SSID
		key = o_ssid + CONF_SEPERATOR + r_ssid;
		if (rssidSignatureMap.containsKey(key)) {
			Map<String, String> signatureMap = rssidSignatureMap.get(key);
			if (log.isTraceEnabled()) {
				log.trace(msg, "getContentSignature by key {}", key);
			}
			return signatureMap;
		}

		// 5) R_SSID
		key = r_ssid + "";
		if (rssidSignatureMap.containsKey(key)) {
			Map<String, String> signatureMap = rssidSignatureMap.get(key);
			if (log.isTraceEnabled()) {
				log.trace(msg, "getContentSignature by key {}", key);
			}
			return signatureMap;
		}

		return null;
	}

	/**
	 * HashMap: contentKeywordMap key: OSSID value: ConcurrentHashMap<keyword,
	 * ROP_SSID>
	 */
	public Map<String, Integer> getKeywordMap(int oop) {
		if (contentKeywordMap.containsKey(oop)) {
			return contentKeywordMap.get(oop);
		} else {
			return null;
		}
	}

	//old method
	private void initContentKeyword(A2PCustomerConfig cfg,
			Map<Integer, Map<String, Integer>> map) {
		A2PCustomerMultiValue infos = cfg
				.parseMultiValue("A2PContentRouting");
		Map<String, Integer> keywordMap = new ConcurrentHashMap<String, Integer>();
		if (infos != null) {
			int o_ssid = cfg.getSSID();
			String keyword = null;
			for (Group g : infos.getAllGroups()) {
				int r_op = -1;
				if (g.getAttr("ROP") != null) {
					String r_op_str = g.getAttr("ROP").getStringValue();
					r_op = this
							.getSSidbyCustomerNameshort(getShortNameByValue(r_op_str));
				}

				if (g.getAttr("keyword") != null) {
					keyword = g.getAttr("keyword").getStringValue()
							.toLowerCase();
				}
				if (r_op > 0 && keyword != null) {
					keywordMap.put(keyword, Integer.valueOf(r_op));
				}
			}
			if (keywordMap.size() > 0) {
				map.put(Integer.valueOf(o_ssid), keywordMap);
			}
		}
	}

	private void initContentSignature(A2PCustomerConfig cfg,
			Map<Integer, Map<String, Map<String, String>>> contentSignatureMap) {
		A2PCustomerMultiValue infos = cfg
				.parseMultiValue("A2PContentSignature");

		if (infos != null) {
			int r_ssid = cfg.getSSID();
			for (Group g : infos.getAllGroups()) {
				try {
					int o_ssid = -1;
					if (g.getAttr("O_SSID") != null) {
						String o_ssid_str = g.getAttr("O_SSID")
								.getStringValue();
						o_ssid = this
								.getSSidbyCustomerNameshort(getShortNameByValue(o_ssid_str));
					}

					int r_op = -1;
					if (g.getAttr("R_OP") != null) {
						String r_op_str = g.getAttr("R_OP").getStringValue();
						r_op = this
								.getSSidbyCustomerNameshort(getShortNameByValue(r_op_str));
					}

					String o_addr = null;
					if (g.getAttr("O_Addr") != null) {
						o_addr = g.getAttr("O_Addr").getStringValue();
					}

					// Mandatory
					String sig_charset = g.getAttr("Signature_Charset")
							.getStringValue();
					String signature = g.getAttr("Signature").getStringValue();

					if (signature != null
							&& signature.length() > 0
							&& sig_charset != null
							&& sig_charset.length() > 0
							&& (sig_charset
									.equalsIgnoreCase(GmmsMessage.AIC_CS_ASCII) || sig_charset
									.equalsIgnoreCase(GmmsMessage.AIC_CS_UCS2))) {

						Map<String, Map<String, String>> rssidSignatureMap = contentSignatureMap
								.get(r_ssid);
						if (rssidSignatureMap == null) {
							rssidSignatureMap = new ConcurrentHashMap<String, Map<String, String>>();
							contentSignatureMap.put(r_ssid, rssidSignatureMap);
						}

						if (o_ssid > 0 && r_op > 0) {
							// 1) O_SSID + R_SSID + R_OP + O_Addr
							if (o_addr != null && o_addr.length() > 0) {
								String key = o_ssid + CONF_SEPERATOR + r_ssid
										+ CONF_SEPERATOR + r_op
										+ CONF_SEPERATOR + o_addr;
								Map<String, String> signatureMap = rssidSignatureMap
										.get(key);
								if (signatureMap == null) {
									signatureMap = new ConcurrentHashMap<String, String>();
									rssidSignatureMap.put(key, signatureMap);
								}
								signatureMap.put(sig_charset, signature);
								continue;
							}

							// 2) O_SSID + R_SSID + R_OP
							String key = o_ssid + CONF_SEPERATOR + r_ssid
									+ CONF_SEPERATOR + r_op;
							Map<String, String> signatureMap = rssidSignatureMap
									.get(key);
							if (signatureMap == null) {
								signatureMap = new ConcurrentHashMap<String, String>();
								rssidSignatureMap.put(key, signatureMap);
							}
							signatureMap.put(sig_charset, signature);
							continue;
						}

						if (o_ssid > 0) {
							// 3) O_SSID + R_SSID + O_Addr
							if (o_addr != null && o_addr.length() > 0) {
								String key = o_ssid + CONF_SEPERATOR + r_ssid
										+ CONF_SEPERATOR + o_addr;
								Map<String, String> signatureMap = rssidSignatureMap
										.get(key);
								if (signatureMap == null) {
									signatureMap = new ConcurrentHashMap<String, String>();
									rssidSignatureMap.put(key, signatureMap);
								}
								signatureMap.put(sig_charset, signature);
								continue;
							}

							// 4) O_SSID + R_SSID
							String key = o_ssid + CONF_SEPERATOR + r_ssid;
							Map<String, String> signatureMap = rssidSignatureMap
									.get(key);
							if (signatureMap == null) {
								signatureMap = new ConcurrentHashMap<String, String>();
								rssidSignatureMap.put(key, signatureMap);
							}
							signatureMap.put(sig_charset, signature);
							continue;

						}

						// 5) R_SSID
						String key = r_ssid + "";
						Map<String, String> signatureMap = rssidSignatureMap
								.get(key);
						if (signatureMap == null) {
							signatureMap = new ConcurrentHashMap<String, String>();
							rssidSignatureMap.put(key, signatureMap);
						}
						signatureMap.put(sig_charset, signature);
						continue;
					}

				} catch (Exception e) {
					log
							.warn(
									"Init content signature error, ssid={} {} Ignored {} {}",
									r_ssid, cfg.getShortName(), g.toString(), e);
					continue;
				}
			}
		}
	}

	public String getConfFileVersion() {
		return cs().confFileVersion;
	}

	
	public Map<String, A2PCustomerConfig> getPhonePrefixMap() {
		return phonePrefixMap;
	}

	public void setPhonePrefixMap(Map<String, A2PCustomerConfig> phonePrefixMap) {
		this.phonePrefixMap = phonePrefixMap;
	}

	
	public void writerCust2File(String rcm, Set<Integer> ssids, String fileName) {
		File file = new File(fileName);
		FileOutputStream fos = null;
		OutputStreamWriter osw = null;
		BufferedWriter bw = null;
		try {
			if (!file.getParentFile().exists()) {
				if (!file.getParentFile().mkdirs()) {
					log.error("create temp file dir error!");
				}
			}
			if (!file.exists()) {
				file.createNewFile();
			}
			fos = new FileOutputStream(file, true);
			osw = new OutputStreamWriter(fos, "UTF-8");
			bw = new BufferedWriter(osw);
			bw.write(rcm);
			bw.flush();
			for (int ssid : ssids) {
				A2PCustomerInfo info = cs().ssid_cust_map.get(ssid);
				if (info == null) {
					continue;
				}
				bw.write(new StringBuffer().append("[").append(
						info.getShortName()).append("] \r\n").append(info)
						.append("\r\n").toString());
				bw.flush();
			}
			bw.flush();
		} catch (IOException e) {
			log.error("write cm info to temp file error!");
		} finally {
			try {
				bw.close();
				osw.close();
				fos.close();
			} catch (IOException e) {
				log.error("write cm info to temp file error!");
			}

		}

	}

	public List<Integer> getCorePriority_ssid_list() {
		return cs().corePriority_ssid_list;
	}

	
	public String getRandomValue(String text){	
		try {
			if(!text.contains("$rdm$")){
				return text;
			}
			Pattern p = Pattern.compile("\\$rdm\\$");
		    Matcher m = p.matcher(text);
		    List<Integer> indexs  = new ArrayList<Integer>();
		    while (m.find()) {
		        indexs.add(m.start());
		    }

		    List<String> replace = new ArrayList<>();
		    for(int i = 0; i<indexs.size()-1; i=i+2){
		    	String numbers = text.substring(indexs.get(i)+5, indexs.get(i+1));
		    	int len = 1;
		    	String [] lens = numbers.split(",");
		    	if(lens.length>1){
		    		len = Integer.parseInt(lens[1].trim());
		    	}
		    	int start = Integer.parseInt((lens[0].split("-"))[0].trim());
		    	int end = Integer.parseInt((lens[0].split("-"))[1].trim());
		    	StringBuilder builder = new StringBuilder();
		    	for(int t = 0; t<len; t++){
		    		builder.append((char)((int)(Math.random()*(end-start)+start)));
		    	}
		    	replace.add(builder.toString());
		    	builder.trimToSize();
		    }
		    List<String> remainText = new ArrayList<>();
		    remainText.add(text.substring(0, indexs.get(0)));
		    for(int i = 1; i<indexs.size()-1; i=i+2){
		    	remainText.add(text.substring(indexs.get(i)+5, indexs.get(i+1)));
		    }
		    remainText.add(text.substring(indexs.get(indexs.size()-1)+5));
		    StringBuilder value = new StringBuilder();
		    for(int i = 0; i<remainText.size(); i++){
		    	value.append(remainText.get(i));
		    	if(i<replace.size()){
		    		value.append(replace.get(i));
		    	}
		    }
			//return (int)(Math.random()*(end-start)+start);
		    return value.toString();
		} catch (Exception e) {
			log.error("replace randmo value failed, {}", text, e);
			return text;
		}
		
	}
	
	private String replaceShortCode(String code, String text){
		try {
			Pattern p = Pattern.compile("\\$srdm\\$");
		    Matcher m = p.matcher(text);
		    List<Integer> indexs  = new ArrayList<Integer>();
		    while (m.find()) {
		        indexs.add(m.start());
		    }
		    if(indexs.size()<2){
		    	return code;
		    }
		    StringBuilder builder = new StringBuilder();
		    for(int i = 0; i<indexs.size()-1; i=i+2){
		    	String numbers = text.substring(indexs.get(i)+6, indexs.get(i+1));
		    	int len = 1;
		    	String [] lens = numbers.split(",");
		    	if(lens.length>1){
		    		len = Integer.parseInt(lens[1].trim());
		    	}
		    	int start = Integer.parseInt((lens[0].split("-"))[0].trim());
		    	int end = Integer.parseInt((lens[0].split("-"))[1].trim());	    	
		    	for(int t = 0; t<len; t++){
		    		builder.append((char)((int)(Math.random()*(end-start)+start)));
		    	}	    	
		    }
		    
		    StringBuilder value = new StringBuilder();
		    
		    for(int i = 0; i<code.length(); i++){
		    	value.append(code.charAt(i));
		    	if(i<builder.length()){
		    		value.append(builder.charAt(i));
		    	}else{
		    		value.append(builder.charAt(builder.length()-1));
		    	}	    	
		    }
		    String firstMergeValue = value.substring(0, value.length()-1);
		    int vLen = firstMergeValue.length();
		    int length = builder.length()-code.length()+2;
		    int start =0;
		    StringBuilder mergeValue = new StringBuilder();
		    for(int i = 0; i < vLen; i++){
		    	mergeValue.append(firstMergeValue.charAt(i));
		    	if(length-start>=0 && i%2==0){
		    		int end = (int)(Math.random()*(length-start));
		    		System.out.println("start:"+start+", end:"+end);
		    		mergeValue.append(builder.subSequence(start, start+end));
			    	start = end;
			    	length = length -start;
		    	}	    	
		    } 		    
			return mergeValue.toString();
		} catch (Exception e) {
			log.error("replace shortcode value failed, {}", text, e);
			return code;
		}
		
	}
	
	
	
	private void doLoadCustomerOPContentKeywordRoutingRelay(A2PCustomerConfig cfg, String contentRelayKey,			
			HashBasedTable<String,Integer,HashBasedTable<String,Integer,String>> customeropContentKeywordRoutingInfo
			) {
		A2PCustomerMultiValue relays = cfg.parseRoutingMultiValue(contentRelayKey);
		if (relays != null) {
			int o_ssid = cfg.getSSID();
			
			List<String> prefixLists = new ArrayList<String>();
			for (Group g : relays.getAllGroups()) {
				try {
					String operatorIdString = g.getAttr("Opid").getStringValue();
					String keywordString = g.getAttr("KeywordId").getStringValue();
					String relay = g.getAttr("Relay").getStringValue();
					int priority = g.getAttr("Priority").getIntValue();
					if(operatorIdString!= null) {
						String [] opIdList = operatorIdString.split(A2PCustomerConfig.SUB_VALUE_SEP);						
						for(String opId: opIdList) {
							if(relay != null) {								
								HashBasedTable<String, Integer, String> opContentMap = customeropContentKeywordRoutingInfo.get(contentRelayKey+"_"+o_ssid, Integer.parseInt(opId.trim()));
                                if(opContentMap == null) { 
                                	opContentMap = HashBasedTable.create();
                                }                                
								opContentMap.put(keywordString, priority, relay);	
								customeropContentKeywordRoutingInfo.put(contentRelayKey+"_"+o_ssid, Integer.parseInt(opId.trim()), opContentMap);
							}
														
						}
					}
					
				} catch (Exception e) {
					log.error("initOPContentKeywordRoutingRelay Exception ignored:{}", g.getAllAttrs());
					continue;
				}
			}					
		}
	}
	
	private void doLoadOPSenderRoutingRelay(A2PCustomerConfig cfg, String sendRoutingKey,
			HashBasedTable<String,Integer,HashBasedTable<String,Integer,String>> customeropSenderRoutingRelayInfo) throws Exception {
		A2PCustomerMultiValue relays = cfg.parseRoutingMultiValue(sendRoutingKey);
		if (relays != null) {
			int o_ssid = cfg.getSSID();
			Map<String, String> msaterPrefixMap = new HashMap<String, String>();
			List<String> prefixLists = new ArrayList<String>();
			for (Group g : relays.getAllGroups()) {
				try {
					String operatorIdString = g.getAttr("Opid").getStringValue();
					String senderString = g.getAttr("Sender").getStringValue();
					String relay = g.getAttr("Relay").getStringValue();
					int priority = g.getAttr("Priority").getIntValue();
					if(operatorIdString!= null) {
						String [] opIdList = operatorIdString.split(A2PCustomerConfig.SUB_VALUE_SEP);						
						String [] senderList = senderString.split(A2PCustomerConfig.SUB_VALUE_SEP);						
						for(String opId: opIdList) {
							for(String sender: senderList) {
								if(relay != null) {
									HashBasedTable<String, Integer, String> senderContentMap = customeropSenderRoutingRelayInfo.get(sendRoutingKey+"_"+o_ssid, Integer.parseInt(opId.trim()));
	                                if(senderContentMap == null) { 
	                                	senderContentMap = HashBasedTable.create();
	                                }
									senderContentMap.put(sender, priority, relay);	
									customeropSenderRoutingRelayInfo.put(sendRoutingKey+"_"+o_ssid, Integer.parseInt(opId.trim()), senderContentMap);
								}
															
							}							
						}
					}
				} catch (Exception e) {
					log.error("doLoadOPSenderRoutingRelay Exception ignored:{}", g.toString());
					continue;
				}
			}			
		}

	}
	public static void main(String[] args) {
		/*String text = "D:$rdm$5-13,10$rdm$$srdm$32-32,10$srdm$";
		String code ="1234556";
		Pattern p = Pattern.compile("\\$rdm\\$");
	    Matcher m = p.matcher(text);
	    List<Integer> indexs  = new ArrayList<Integer>();
	    while (m.find()) {
	        indexs.add(m.start());
	    }

	    if(indexs.size()<2){
	    	return;
	    }
	    StringBuilder builder = new StringBuilder();
	    for(int i = 0; i<indexs.size()-1; i=i+2){
	    	String numbers = text.substring(indexs.get(i)+6, indexs.get(i+1));
	    	int len = 1;
	    	String [] lens = numbers.split(",");
	    	if(lens.length>1){
	    		len = Integer.parseInt(lens[1].trim());
	    	}
	    	int start = Integer.parseInt((lens[0].split("-"))[0].trim());
	    	int end = Integer.parseInt((lens[0].split("-"))[1].trim());	    	
	    	for(int t = 0; t<len; t++){
	    		builder.append((char)((int)(Math.random()*(end-start)+start)));
	    	}	    	
	    }
	    
	    StringBuilder value = new StringBuilder();
	    
	    for(int i = 0; i<code.length(); i++){
	    	value.append(code.charAt(i));
	    	if(i<builder.length()){
	    		value.append(builder.charAt(i));
	    	}else{
	    		value.append(builder.charAt(builder.length()-1));
	    	}	    	
	    }
	    String firstMergeValue = value.substring(0, value.length()-1);
	    int vLen = firstMergeValue.length();
	    int length = builder.length()-code.length()+2;
	    int start =0;
	    StringBuilder mergeValue = new StringBuilder();
	    for(int i = 0; i < vLen; i++){
	    	mergeValue.append(firstMergeValue.charAt(i));
	    	if(length-start>=0 && i%2==0){
	    		int end = (int)(Math.random()*(length-start));
	    		System.out.println("start:"+start+", end:"+end);
	    		mergeValue.append(builder.subSequence(start, start+end));
		    	start = end;
		    	length = length -start;
	    	}	    	
	    }
	    
	    System.out.println(mergeValue);
	    text = text.substring(0, text.indexOf("$srdm$"));
	    System.out.println(text);*/
		String text = "D:$rdm$8-8,10$rdm$$srdm$32-32,10$srdm$";
		if(!text.contains("$rdm$")){
			//return text;
		}
		Pattern p = Pattern.compile("\\$rdm\\$");
	    Matcher m = p.matcher(text);
	    List<Integer> indexs  = new ArrayList<Integer>();
	    while (m.find()) {
	        indexs.add(m.start());
	    }

	    List<String> replace = new ArrayList<>();
	    for(int i = 0; i<indexs.size()-1; i=i+2){
	    	String numbers = text.substring(indexs.get(i)+5, indexs.get(i+1));
	    	int len = 1;
	    	String [] lens = numbers.split(",");
	    	if(lens.length>1){
	    		len = Integer.parseInt(lens[1].trim());
	    	}
	    	int start = Integer.parseInt((lens[0].split("-"))[0].trim());
	    	int end = Integer.parseInt((lens[0].split("-"))[1].trim());
	    	StringBuilder builder = new StringBuilder();
	    	for(int t = 0; t<len; t++){
	    		builder.append((char)((int)(Math.random()*(end-start)+start)));
	    	}
	    	replace.add(builder.toString());
	    	builder.trimToSize();
	    }
	    List<String> remainText = new ArrayList<>();
	    remainText.add(text.substring(0, indexs.get(0)));
	    for(int i = 1; i<indexs.size()-1; i=i+2){
	    	remainText.add(text.substring(indexs.get(i)+5, indexs.get(i+1)));
	    }
	    remainText.add(text.substring(indexs.get(indexs.size()-1)+5));
	    StringBuilder value = new StringBuilder();
	    for(int i = 0; i<remainText.size(); i++){
	    	value.append(remainText.get(i));
	    	if(i<replace.size()){
	    		value.append(replace.get(i));
	    	}
	    }
		//return (int)(Math.random()*(end-start)+start);
	    System.out.println(value.toString()) ;
	    String spString = "$^()[]{}*+?.\\";
	    //String exp = "\\^Hello\\.21yi\\$";
	    String exp = "876|26";
        String input = "26876";
        StringBuilder sb = new StringBuilder();
        for(int i=0; i<exp.length();i++){
        	String ch = exp.substring(i, i+1);
        	if(spString.contains(ch)){
        		sb.append("\\").append(ch);
        	}else{
        		sb.append(ch);
        	}
        }
        /* StringBuilder isb = new StringBuilder();
        for(int i=0; i<input.length();i++){
        	String ch = input.substring(i, i+1);
        	if(spString.contains(ch)){
        		isb.append("\\").append(ch);
        	}else{
        		isb.append(ch);
        	}
        }
        System.out.println(sb);
        System.out.println(isb);*/
        Pattern pattern = Pattern.compile(sb.toString());
        Matcher matcher = pattern.matcher(input);
        while(matcher!=null && matcher.find()){
        	System.out.println("匹配: " + matcher.group());
        }
        String senderEntry = "abc:123:456";
        String senderKye = senderEntry.substring(0, senderEntry.lastIndexOf(":"));
		String rpValue = senderEntry.substring(senderEntry.lastIndexOf(":"));
        System.out.println("sn "+senderKye+" "+rpValue);
        
        //Cache<Object, Object> cache  =CacheBuilder.newBuilder().expireAfterWrite(3,TimeUnit.SECONDS).build();
        String rssids=",111,,8,";
        int oldLen = rssids.length();
		int newLen = rssids.replaceAll(",", "").length();
		System.out.println(oldLen-newLen);
		
	}
}
