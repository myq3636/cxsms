package com.liugh.service.impl;

import com.liugh.base.BusinessException;
import com.liugh.base.ChargeResponse;
import com.liugh.base.Charges;
import com.liugh.base.Constant;
import com.liugh.base.PublicResultConstant;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.CountryInfo;
import com.liugh.entity.CustomerInfo;
import com.liugh.entity.JXOperatorInfo;
import com.liugh.entity.OperatorInfo;
import com.liugh.entity.ShortCodeInfo;
import com.liugh.entity.UserInfo;
import com.liugh.entity.VersionInfo;
import com.liugh.mapper.AdminInfoMapper;
import com.liugh.mapper.CountryInfoMapper;
import com.liugh.mapper.CustomerInfoMapper;
import com.liugh.mapper.OperatorInfoMapper;
import com.liugh.service.IAdminInfoService;
import com.liugh.service.ICreditService;
import com.liugh.service.IMessageService;
import com.liugh.service.IShortCodeInfoService;
import com.liugh.service.entity.AdminResponse;
import com.liugh.service.entity.CountryResponse;
import com.liugh.service.entity.CustomerResponse;
import com.liugh.service.entity.VersionResponse;
import com.liugh.service.util.AdminInfoSSIDDictCacheManager;
import com.liugh.service.util.CountryInfoDictCacheManager;
import com.liugh.service.util.CustomerSSIDDictCacheManager;
import com.liugh.service.util.ThirdPartyLoginHelper;
import com.liugh.util.ComUtil;
import com.liugh.util.PasswordUtil;
import com.liugh.util.FileUtil;
import com.liugh.util.JWTUtil;
import com.liugh.util.QuotaManagerUtil;
import com.liugh.util.ShortCodeUtil;

import lombok.extern.slf4j.Slf4j;

import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.plugins.Page;
import com.baomidou.mybatisplus.service.impl.ServiceImpl;

import java.io.File;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import javax.annotation.PostConstruct;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * <p>
 * 用户表 服务实现类
 * </p>
 *
 * @author liugh123
 * @since 2019-01-04
 */
@Service
@Slf4j
public class AdminInfoServiceImpl extends ServiceImpl<AdminInfoMapper, AdminInfo> implements IAdminInfoService {
	@Value("${project.image.path}")
	private String imagePath;
	@Value("${project.url}")
	private String projectURL;
			
	@Value("${billing.system.url}")
	private String billingURl;
	
	@Autowired
	private AdminInfoMapper adminMapper;
	
	@Autowired
	private CountryInfoMapper countryMapper;
	
	@Autowired
	private OperatorInfoMapper operatorMapper;
	
	@Autowired
	private CustomerInfoMapper customerMapper;
	
	@Autowired
	private ICreditService creditService;
	
	@Autowired
	private IShortCodeInfoService shortCodeService;
	
	@Autowired
	private MailServiceImpl mailService;

	@Autowired
	private AdminLoginMfaService adminLoginMfaService;

	/** false: admins log in with the password only, no mail code (test environments only), docs/designs/2026-11-10-admin-email-login-mfa-design.md “开关” */
	@Value("${admin.login.mfa.enabled:true}")
	private boolean mfaEnabled;

	@PostConstruct
	public void warnIfMfaOff() {
		if (!mfaEnabled) {
			log.warn("admin.login.mfa.enabled=false: admins log in with the password only, no mail code. Test environments only");
		}
	}
	
	@Autowired
    IMessageService messageService;
	
	@Override
	public Map<String, Object> register(JSONObject requestJson) throws Exception{
		String username = requestJson.getString("username");
		String password = requestJson.getString("password");
		String nickname = requestJson.getString("nickname");
		String imgBase64 = requestJson.getString("imgBase64");
		String descrption = requestJson.getString("descrption");
		String verifyCode = requestJson.getString("verifycode");
		String phoneNumber = requestJson.getString("phoneNumber");
		AdminInfo info = null;
		if (ComUtil.isEmpty(username)) {
			throw new BusinessException(PublicResultConstant.PARAM_ERROR);
		}else {
			info = this.selectOne(new EntityWrapper<AdminInfo>().where("username = {0}",username));
			if (null != info) {
				if(!PasswordUtil.matches(verifyCode, info.getPassword())) {
					throw new BusinessException(PublicResultConstant.VERIFY_PARAM_ERROR);
				}
	        }else {
	        	throw new BusinessException(PublicResultConstant.VERIFY_PARAM_ERROR);
	        }
			/*// 检查昵称
			if (null == info){
				info = this.selectOne(new EntityWrapper<AdminInfo>().where("nickname = {0}",nickname));
				if (null != info) {
		            throw new BusinessException(PublicResultConstant.EXISTED_NICKNAME_PASSWORD);
		        }
			}*/
		}
        
		// get image url
		String imgUrlFilename = username + ".jpg";
    	//info = new AdminInfo();
    	info.setUsername(username);
    	info.setPassword(PasswordUtil.forStorage(password));
    	info.setNickname(nickname);
    	info.setImgBase64(imgUrlFilename);
    	info.setDescrption(descrption);
    	info.setPhoneNumber(phoneNumber);
    	info.setStatus(0);
    	info.setRole(0);
    	//TODO call billing system for ssid
    	/*int ssid = ThirdPartyLoginHelper.rigster2BillingSystem(nickname, username, billingURl+"/customer/add");
    	if (ssid==0) {
			throw new BusinessException(PublicResultConstant.USER_RIGESTER_FAILED);
		}
    	info.setSsid(ssid);*/
		this.insert(info);
		
		// store admin header image
		File folder = new File(imagePath);
		if (!folder.exists()){
			folder.mkdirs();
		}
		String imageFilePath = imagePath + imgUrlFilename;
		FileUtil.generateImage(imgBase64, imageFilePath);
		
		Map<String, Object> result = new HashMap<>();
        return result;
	}
	
	@Override
	public boolean sendsms(JSONObject requestJson) throws Exception{
		String username = requestJson.getString("username");
		String phoneNumber = requestJson.getString("phoneNumber");
		AdminInfo info = null;
		if (ComUtil.isEmpty(username)) {
			throw new BusinessException(PublicResultConstant.PARAM_ERROR);
		}else if(ComUtil.equals(username, Constant.RoleType.ADMIN)){
			throw new BusinessException(PublicResultConstant.USER_NO_PERMITION);
		}else {
			Random random = new Random();
			String verificationCode = String.valueOf(random.nextInt(9) + 1);
			for (int i = 0; i < 5; i++) {
				verificationCode += random.nextInt(10);
			}
			
			info = this.selectOne(new EntityWrapper<AdminInfo>().where("username = {0}",username));
			// an account already registered: no new code (it was written over its password: anyone could take over a
			// username with a code sent to a phone of theirs), docs/Portal安全与性能改造说明.md S10
			if (null != info && (!ComUtil.isEmpty(info.getImgBase64()) || !ComUtil.isEmpty(info.getNickname())
					|| !Integer.valueOf(0).equals(info.getStatus()) || !Integer.valueOf(0).equals(info.getRole()))) {
				throw new BusinessException(PublicResultConstant.EXISTED_USERNAME_PASSWORD);
			}
			if (null != info) {
				info.setPassword(PasswordUtil.forStorage(verificationCode));
				if (!this.updateById(info)) {
					throw new BusinessException("验证码保存失败");
				}
	        }else {
	        	info = new AdminInfo();
	        	info.setUsername(username);
	        	info.setPassword(PasswordUtil.forStorage(verificationCode));
	        	info.setPhoneNumber(phoneNumber);
	        	info.setStatus(0);
	        	info.setRole(0);
				if (!this.insert(info)) {
					throw new BusinessException("验证码保存失败");
				}
	        }	
			AdminInfo admin = new AdminInfo();
			admin.setSsid(130);			
			messageService.sendMessageForPostpay(admin, null, verificationCode, "all", phoneNumber, null, null);			
	        
		}  	
		return true;
	}
	

	
	@Override
	public Map<String, Object> checkAccountAndPasswd(JSONObject requestJson) throws Exception{
		String username = requestJson.getString("username");
		String pwd = requestJson.getString("password");
		AdminInfo info = null;
		Map<String, Object> result = new HashMap<>();
		if (ComUtil.isEmpty(username)) {
			throw new BusinessException(PublicResultConstant.PARAM_ERROR);
		}else {
			info = this.selectOne(new EntityWrapper<AdminInfo>().where("username = {0}",username));
			// 比较密码
			if (ComUtil.isNull(info) || !PasswordUtil.matches(pwd, info.getPassword())) {
	            throw new BusinessException(PublicResultConstant.INVALID_USERNAME_PASSWORD);
	        }
			upgradePassword(info, pwd);
			if (0 == info.getRole() && 0 == info.getStatus()){
				// 返回空结果
				return result;
			}
		}
		
		if (!mfaEnabled) {
			// the second step turned off (test environments): what login/verify answers, at once
			result.put("token", JWTUtil.sign(info.getId() + "", info.getUsername()));
			info.setPassword(null);
			result.put("adminInfo", info);
			return result;
		}
		return adminLoginMfaService.startChallenge(info.getId(), info.getNickname());
	}

	@Override
	public Map<String, Object> verifyAdminLogin(JSONObject requestJson) throws Exception {
		String challengeId = requestJson.getString("challengeId");
		String code = requestJson.getString("code");
		Long userId = adminLoginMfaService.verifyChallenge(challengeId, code);
		AdminInfo info = this.selectById(userId);
		if (ComUtil.isNull(info) || (0 == info.getRole() && 0 == info.getStatus())) {
			throw new BusinessException(PublicResultConstant.INVALID_USER);
		}
		Map<String, Object> result = new HashMap<String, Object>();
		result.put("token", JWTUtil.sign(info.getId() + "", info.getUsername()));
		info.setPassword(null);   // not in the answer (S4)
		result.put("adminInfo", info);
		return result;
	}

	@Override
	public Map<String, Object> resendAdminLoginCode(JSONObject requestJson) throws Exception {
		return adminLoginMfaService.resendChallenge(requestJson.getString("challengeId"));
	}
	
	@Override
	public Map<String, Object> logout(AdminInfo admin) throws Exception{
		String username = admin.getUsername();
		AdminInfo info = null;
		if (ComUtil.isEmpty(username)) {
			throw new BusinessException(PublicResultConstant.UNAUTHORIZED);
		}else {
			info = this.selectOne(new EntityWrapper<AdminInfo>().where("username = {0}",username));
			if (null == info){
				// 返回空结果
				throw new BusinessException(PublicResultConstant.INVALID_USER);
			}
		}
		
		Map<String, Object> result = new HashMap<>();
        return result;		
	}
	
	@Override
	public void forgetPassword(JSONObject requestJson) throws Exception {
		// short code format:
		// http://xxxxx:xxx/yyyy?username={username}&shortcode={shortcode}
		String username = requestJson.getString("username");
		long currentTimes = System.currentTimeMillis();
		String sourceStr = username + currentTimes;
		String targetStr = ShortCodeUtil.shortText(sourceStr, 6);
		ShortCodeInfo shortCodeInfo = new ShortCodeInfo();
		shortCodeInfo.setUsername(username);
		shortCodeInfo.setShortCode(targetStr);
		shortCodeInfo.setEffectiveStartTime(currentTimes);
		shortCodeInfo.setEffectiveEndTime(currentTimes+5*60*1000);
		shortCodeService.insert(shortCodeInfo);

		// send mail to user
		String content = projectURL + "?" + "username=" + username + "&" + "shortcode=" + targetStr + "&" + "type=" + 2;
		StringBuilder newText = new StringBuilder("");
        newText.append("重置密码请点击连接，有效期5分钟 : ");
        newText.append(content);
        mailService.sendSimpleMail(username, "Quicklaunch密码重置邮件", newText.toString());
	}
	
	@Override
	public Map<String, Object> showAdminList(AdminInfo admin) throws Exception{
		if (null == admin){
			// 返回空结果
			throw new BusinessException(PublicResultConstant.INVALID_USER);
		}
		Map<String, Object> result = new HashMap<>();
		if (admin.getRole() == 0){
			// 普通管理员没有权限查看其他管理员信息
			List<AdminResponse> userList = new ArrayList<AdminResponse>();
			result.put("adminInfo", userList);
	        return result;
		}else{
			// 返回所有普通管理员的信息
			List<AdminInfo> userList = new ArrayList<AdminInfo>();
			userList = this.selectList(new EntityWrapper<AdminInfo>());
			List<AdminResponse> responseList = new ArrayList<AdminResponse>();
			if (null != userList && !userList.isEmpty()){
				for(AdminInfo user : userList){
					if (0 == user.getRole()){
						// 返回普通管理员列表
						AdminResponse res = new AdminResponse();
						res.setId(user.getId());
						res.setUsername(user.getUsername());
						res.setNickname(user.getNickname());
						
						// 设置图片url
						String newImageURL = projectURL + "images/" + user.getImgBase64();
						res.setImgBase64(newImageURL);
						res.setDescrption(user.getDescrption());
						res.setPhoneNumber(user.getPhoneNumber());
						res.setStatus(user.getStatus());
						if (1==user.getSource()) {
							res.setCredit(ThirdPartyLoginHelper.queryCredit(user.getSsid(), billingURl));
						}else {
							res.setCredit(user.getCredit());
						}
						responseList.add(res);
					}
				}
			}
			result.put("adminInfo", responseList);
			return result;
		}
	}
	
	@Override
	public Map<String, Object> showAdminInfo(AdminInfo admin) throws Exception{
		if (null == admin){
			// 返回空结果
			throw new BusinessException(PublicResultConstant.INVALID_USER);
		}
		Map<String, Object> result = new HashMap<>();
		AdminInfo user = this.selectOne(new EntityWrapper<AdminInfo>().where("username = {0}", admin.getUsername()));
		if (null != user){
			AdminResponse res = new AdminResponse();
			res.setId(user.getId());
			res.setUsername(user.getUsername());
			res.setNickname(user.getNickname());
			// 设置图片url
			String newImageURL = projectURL + "images/" + user.getImgBase64();
			res.setImgBase64(newImageURL);
			//for gateway account query credit from billing, 
			//for portal account query credit from db
			if (1==user.getSource()) {
				res.setDescrption(ThirdPartyLoginHelper.queryCredit(user.getSsid(), billingURl));
			}else {
				res.setDescrption(user.getCredit());
			}
			
			res.setPhoneNumber(user.getPhoneNumber());
			res.setStatus(user.getStatus());
			result.put("adminInfo", res);
		}
		return result;
	}
	
	@Override
	public Map<String, Object> save(AdminInfo admin, JSONObject requestJson) throws Exception{
		if (null == admin){
			// 返回空结果
			throw new BusinessException(PublicResultConstant.INVALID_USER);
		}
		AdminInfo user = this.selectOne(new EntityWrapper<AdminInfo>().where("username = {0}", admin.getUsername()));
		Map<String, Object> result = new HashMap<>();
		if (null != user){
			String imgFilename = admin.getUsername() + ".jpg";
			user.setNickname(requestJson.getString("nickname"));
			user.setImgBase64(imgFilename);
			user.setPhoneNumber(requestJson.getString("phoneNumber"));
			this.insertOrUpdate(user);
			
			// 更新头像图片
			File folder = new File(imagePath);
			if (!folder.exists()){
				folder.mkdirs();
			}
			String imageFilePath = imagePath + imgFilename;
			FileUtil.generateImage(requestJson.getString("imgBase64"), imageFilePath);
			
			AdminResponse res = new AdminResponse();
			res.setId(user.getId());
			res.setUsername(user.getUsername());
			res.setNickname(user.getNickname());
			// 设置图片url
			String newImageURL = projectURL + "images/" + user.getImgBase64();
			res.setImgBase64(newImageURL);
			res.setDescrption(user.getDescrption());
			res.setPhoneNumber(user.getPhoneNumber());
			res.setStatus(user.getStatus());
			result.put("adminInfo", res);
		}
        return result;	
	}
	
	@Override
	public void confirm(JSONObject requestJson) throws Exception{
		String userName = requestJson.getString("username");
		AdminInfo user = this.selectOne(new EntityWrapper<AdminInfo>().where("username = {0}", userName));
		if (null != user){
			user.setStatus(1);
			//TODO add ssid account for user.
			this.insertOrUpdate(user);
		}else{
			throw new BusinessException(PublicResultConstant.INVALID_USER);
		}
	}
	
	@Override
	public void delete(JSONObject requestJson) throws Exception{
		String userName = requestJson.getString("username");
		this.delete(new EntityWrapper<AdminInfo>().where("username = {0}", userName));
	}
	
	public void resetPassword(JSONObject requestJson) throws Exception{
		String username = requestJson.getString("username");
		String newPassword = requestJson.getString("newPassword");
		AdminInfo info = this.selectOne(new EntityWrapper<AdminInfo>().where("username = {0}",username));
		if (!ComUtil.isNull(info)) {
			info.setPassword(PasswordUtil.forStorage(newPassword));
			this.insertOrUpdate(info);
		}else{
			throw new BusinessException(PublicResultConstant.INVALID_USER);
		}
		
		// 删除shortcode
		String shortcode = requestJson.getString("verificationCode");
		shortCodeService.deleteShortcode(shortcode, username);
	}

	@Override
	public boolean credit(AdminInfo admin, JSONObject requestJson)
			throws Exception {
		String userName = requestJson.getString("username");
		String credit = requestJson.getString("credit");
		AdminInfo user = this.selectOne(new EntityWrapper<AdminInfo>().where("username = {0}", userName));
		if (admin.getStatus()!=1) {
			throw new BusinessException(PublicResultConstant.USER_NO_PERMITION);
		}
		if (null != user && user.getSsid() !=0){			
			//TODO add ssid account for user.
			if(ThirdPartyLoginHelper.addQuota(user.getSsid(), billingURl+"/customer/attribute/quota/add", credit)){
				BigDecimal bcredit = new BigDecimal(user.getCredit());
				BigDecimal bprepaid = new BigDecimal(credit);			
				BigDecimal balance = bcredit.add(bprepaid);
				user.setCredit(""+balance);
				this.updateById(user);
			}else {
				throw new BusinessException(PublicResultConstant.TOPUP_FAILED);
			}			
		}else{
			throw new BusinessException(PublicResultConstant.INVALID_USER);
		}
		return false;
	}
	
	@Override
	public Page<AdminInfo> selectPageWithCondition(Page<AdminInfo> page, AdminInfo admin) throws Exception {
		if (null == admin){
			// 返回空结果
			throw new BusinessException(PublicResultConstant.INVALID_USER);
		}
		if (admin.getRole() == 0){
			// 普通管理员没有权限查看其他管理员信息
			throw new BusinessException(PublicResultConstant.USER_NO_PERMITION);
		}
		// 注意！！ 分页 total 是经过插件自动 回写 到传入 page 对象
		List<AdminInfo> adminInfos = selectAdminInfoList(page, admin);
		return page.setRecords(adminInfos);
	}
	
	private List<AdminInfo> selectAdminInfoList(Page<AdminInfo> page, AdminInfo admin) {
		// 返回所有普通管理员的信息
		List<AdminInfo> userList = adminMapper.selectAdminList(page);
		if (null != userList && !userList.isEmpty()){
			Collections.sort(userList);
			for(AdminInfo adminInfo : userList){
				// 返回普通管理员列表
				// 设置图片url
				String newImageURL = projectURL+"/" + adminInfo.getImgBase64();	
				adminInfo.setImgBase64(newImageURL);
				if (1==adminInfo.getSource()) {
					adminInfo.setCredit(ThirdPartyLoginHelper.queryCredit(adminInfo.getSsid(), billingURl));
				}
			}
		}
		return userList;
	}

	@Override
	public Page<ChargeResponse> selectChargeRecord(Page<ChargeResponse> page,
			AdminInfo admin) throws Exception {
		Charges data = ThirdPartyLoginHelper.queryCharge(admin.getSsid(), billingURl+"quota/query/recharge_record", page.getCurrent(), page.getSize());
		if (data == null || data.getRecords() == null || data.getRecords().size() ==0) {
			return page;
		}
		page.setRecords(data.getRecords());
		page.setTotal(data.getTotal());
		return page;
	}

	@Override
	public CustomerResponse selectCustomerList() {
		List<CustomerInfo> infos = customerMapper.selectCustomerList();
		CustomerResponse response = new CustomerResponse();
		List<CustomerInfo> customers = new ArrayList<CustomerInfo>(); 
		List<CustomerInfo> dcs = new ArrayList<CustomerInfo>(); 
		response.setCustomer(customers);
		response.setDc(dcs);
		for (CustomerInfo customerInfo : infos) {
			if (CustomerInfo.isChannelRole(customerInfo.getRole())) {   // vendor or blackhole
				dcs.add(customerInfo);
			}else {
				customers.add(customerInfo);
			}
		}
		Collections.sort(customers);
		Collections.sort(dcs);
		return response;
	}
	
	@Override
	public CustomerResponse selectCustomerPOPList(String site) {
		List<CustomerInfo> infos = null;
		if("all".equalsIgnoreCase(site)) {
			infos = customerMapper.selectCustomerList();
		}else {
			infos = customerMapper.selectCustomerListBySite(site);
		}		 
		CustomerResponse response = new CustomerResponse();
		List<CustomerInfo> customers = new ArrayList<CustomerInfo>(); 
		List<CustomerInfo> dcs = new ArrayList<CustomerInfo>(); 
		response.setCustomer(customers);
		response.setDc(dcs);
		for (CustomerInfo customerInfo : infos) {
			if (CustomerInfo.isChannelRole(customerInfo.getRole())) {   // vendor or blackhole
				dcs.add(customerInfo);
			}else {
				customers.add(customerInfo);
			}
		}
		Collections.sort(customers);
		Collections.sort(dcs);
		return response;
	}
	
	@Override
	public CustomerResponse selectMOCustomerList() {
		List<CustomerInfo> infos = customerMapper.selectCustomerList();
		CustomerResponse response = new CustomerResponse();
		List<CustomerInfo> customers = new ArrayList<CustomerInfo>(); 
		List<CustomerInfo> dcs = new ArrayList<CustomerInfo>(); 
		response.setCustomer(customers);
		response.setDc(dcs);
		for (CustomerInfo customerInfo : infos) {
			if (CustomerInfo.isChannelRole(customerInfo.getRole())) {   // vendor or blackhole
				if (customerInfo.getMo() ==1) {
					dcs.add(customerInfo);
				}				
			}else {
				customers.add(customerInfo);
			}
		}
		Collections.sort(customers);
		Collections.sort(dcs);
		return response;
	}

	@Override
	public CountryResponse selectCountryList() {
		List<CountryInfo> infos = countryMapper.selectCountryList();
		List<CountryInfo> countrys = new ArrayList<CountryInfo>();
		if (infos!= null) {
			Collections.sort(infos);			
			for (int i = 0; i < infos.size(); i++) {
				CountryInfo country = infos.get(i);
				//List<OperatorInfo> opList = operatorMapper.selectList(new EntityWrapper<OperatorInfo>().where("sn = {0}", country.getSn()));
				try {
					Set<JXOperatorInfo> opSet = (Set)CountryInfoDictCacheManager.getInstance().get("opInfo_"+country.getSn());
					List<JXOperatorInfo> opList = new ArrayList<>();	
					if(opSet!=null) {
						opList.addAll(opSet);
					}					
					country.setOpList(opList);
				} catch (Exception e) {
					log.error("get op list throw exception", e);
				}
				
				if (i>0) {					
					if (!countrys.get(countrys.size()-1).getName().equals(country.getName())) {
						countrys.add(country);
					}
				}else{
					countrys.add(country);
				}
				
			}
		}
		
		CountryResponse response = new CountryResponse();
		response.setCountry(countrys);
		return response;
	}

	@Override
	public void doLoadAdminInfo() {
		 try {
	        	AdminInfoSSIDDictCacheManager<Integer, AdminInfo> customerSSIDDictCacheManager = AdminInfoSSIDDictCacheManager.getInstance();
				List<AdminInfo> infos = this.selectList(new EntityWrapper<AdminInfo>());
				
				for (AdminInfo info : infos) {
					customerSSIDDictCacheManager.put(info.getSsid(), info);
				}
				
			} catch (Exception e) {
			}
		
	}

	/** a plain text password of before that matched: stored as a hash from now on (when hashing is on), S3 */
	private void upgradePassword(AdminInfo info, String raw) {
		if (PasswordUtil.isHashing() && !PasswordUtil.isHashed(info.getPassword())) {
			info.setPassword(PasswordUtil.hash(raw));
			this.updateById(info);
		}
	}
}
