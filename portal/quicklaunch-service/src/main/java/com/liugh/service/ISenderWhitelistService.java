package com.liugh.service;


import java.util.List;

import org.springframework.web.multipart.MultipartFile;

import com.liugh.entity.AdminInfo;
import com.liugh.entity.SenderWhiteFilelist;
import com.liugh.entity.SenderWhitelist;
import com.liugh.entity.ssir.SsirPaList;
import com.liugh.entity.ssir.SsirSenderRegistry;
import com.liugh.entity.ssir.SsirSyncLog;
import com.liugh.entity.ssir.SsirSyncResult;
import com.liugh.service.entity.QuotationRequest;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.service.IService;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author liugh123
 * @since 2019-04-30
 */
public interface ISenderWhitelistService extends IService<SenderWhitelist> {

	public List<SenderWhitelist> findList(JSONObject request);
	public List<SenderWhiteFilelist> findFileList(JSONObject request);
	public boolean insertWhitelist(AdminInfo admin, MultipartFile file, String sender, int ssid, String action, String country, String comment, String pa) throws Exception;
	public boolean updateWhitelist(JSONObject request);
	public boolean delWhitelist(JSONObject request);
	public boolean batchInsert(List<QuotationRequest> quotations);
	public boolean uploadWhitelistFile(AdminInfo admin, MultipartFile file, String country)throws Exception;
	public String exportWhitelistFile(Integer ssid);

	/**
	 * 从 ComReg SSIR API 拉取并同步 Sender ID 白名单/黑名单
	 *
	 * @param country  国家代码，如 "IE"（爱尔兰）
	 * @param opaSsid  当前 OPA 的 ssid；若非 OPA 角色传入 -999 跳过 Endpoint1 调用
	 * @return 本次同步的统计结果
	 * @throws Exception API 调用或数据库操作异常
	 */
	SsirSyncResult syncFromSsirApi(String country, int opaSsid) throws Exception;

	/**
	 * 手动触发 SSIR 同步（使用配置文件中的默认参数）
	 * 供 Controller 和定时任务统一调用
	 *
	 * @return 本次同步的统计结果
	 * @throws Exception API 调用或数据库操作异常
	 */
	SsirSyncResult triggerSsirSync() throws Exception;

	/**
	 * 触发 SSIR 同步（附带触发方式信息，用于日志记录）
	 *
	 * @param triggerType 触发方式: "AUTO" / "MANUAL"
	 * @param triggerUser 触发用户名(AUTO 时为 null)
	 * @return 本次同步的统计结果
	 * @throws Exception API 调用或数据库操作异常
	 */
	SsirSyncResult triggerSsirSync(String triggerType, String triggerUser) throws Exception;

	/**
	 * 查询 SSIR 同步日志列表（按时间倒序）
	 */
	List<SsirSyncLog> findSyncLogList();

	/**
	 * 查询 SSIR Sender 注册列表
	 * @param request 可选过滤条件：senderId, sidoName, complianceStatus
	 */
	List<SsirSenderRegistry> findSenderRegistryList(JSONObject request);

	/**
	 * 查询 SSIR PA/MSP 列表
	 */
	List<SsirPaList> findPaList();
}

