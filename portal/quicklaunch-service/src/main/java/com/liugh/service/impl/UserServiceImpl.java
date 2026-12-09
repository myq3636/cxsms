package com.liugh.service.impl;

import com.liugh.base.BusinessException;
import com.liugh.base.Constant;
import com.liugh.base.PublicResultConstant;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.AppInfo;
import com.liugh.entity.GroupInfo;
import com.liugh.entity.ShortCodeInfo;
import com.liugh.entity.UserGroup;
import com.liugh.entity.UserInfo;
import com.liugh.mapper.UserInfoMapper;
import com.liugh.service.IGroupInfoService;
import com.liugh.service.IShortCodeInfoService;
import com.liugh.service.IUserGroupService;
import com.liugh.service.IUserService;
import com.liugh.util.ComUtil;
import com.liugh.util.PasswordUtil;
import com.liugh.util.ExcelUtil;
import com.liugh.util.JWTUtil;
import com.liugh.util.ShortCodeUtil;
import com.liugh.util.StringUtil;

import lombok.extern.slf4j.Slf4j;
import scala.inline;
import scala.collection.generic.BitOperations.Int;

import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.plugins.Page;
import com.baomidou.mybatisplus.service.impl.ServiceImpl;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

/**
 * <p>
 * 用户表 服务实现类
 * </p>
 *
 * @author liugh123
 * @since 2018-12-26
 */
@Service
@Slf4j
public class UserServiceImpl extends ServiceImpl<UserInfoMapper, UserInfo> implements IUserService {
	@Value("${project.url}")
	private String projectURL;
	
	@Value("${excel.head}")
	private String header;

	@Value("${excel.path}")
	private String downloadExcelPath;
	
	@Value("${spring.mail.username}")
	private String mailFromAdd;

	@Autowired
	private UserInfoMapper mapper;

	@Autowired
	private IGroupInfoService groupInfoService;

	@Autowired
	private IUserGroupService userGroupService;
	
	@Autowired
	private IShortCodeInfoService shortCodeService;
	
	@Autowired
	private MailServiceImpl mailService;
	
	@Override
	public Page<UserInfo> selectPageByConditionUser(Page<UserInfo> page, String userGroupIds, int isRegister,
			String startTime, String endTime, int order) {
		// 注意！！ 分页 total 是经过插件自动 回写 到传入 page 对象
		List<UserInfo> userInfos = selectUserList(page, userGroupIds, isRegister, startTime, endTime, order);

		return page.setRecords(userInfos);
	}

	private List<UserInfo> selectUserList(Page<UserInfo> page, String groupIds, int isRegister, String startTime,
			String endTime, int order) {
		List<UserInfo> userInfos = null;
		int register = 1;
		List<Integer> userGroupIds = null;
		if (StringUtils.isNotBlank(groupIds)) {
			String[] gIds = groupIds.split(Constant.COMMA_SEPARATOR);
			userGroupIds = new ArrayList<>();
			for (int i = 0; i < gIds.length; i++) {
				userGroupIds.add(Integer.parseInt(gIds[i]));
			}
		}

		if (userGroupIds != null) {
			if (userGroupIds.size() == 1) {
				if (userGroupIds.get(0) == Constant.GROUP_ALL) {
					if (page == null) {
						userInfos = mapper.selectAllByAllGroupUser(isRegister, startTime, order, endTime);
					} else {
						userInfos = mapper.selectUsersByAllGroupUser(page, isRegister, startTime, order, endTime);
					}
				} else if (userGroupIds.get(0) == Constant.GROUP_NO) {
					if (page == null) {
						userInfos = mapper.selectAllByNoGroupUser(isRegister, startTime, order, endTime);
					} else {
						userInfos = mapper.selectUsersByNoGroupUser(page, isRegister, startTime, order, endTime);
					}
				} else {
					if (page == null) {
						userInfos = mapper.selectAllByConditionUser(userGroupIds, register, startTime, order, endTime);
					} else {
						userInfos = mapper.selectPageByConditionUser(page, userGroupIds, register, startTime, order, endTime);
					}
				}
			} else {
				if (page == null) {
					userInfos = mapper.selectAllByConditionUser(userGroupIds, register, startTime, order, endTime);
				} else {
					userInfos = mapper.selectPageByConditionUser(page, userGroupIds, register, startTime, order, endTime);
				}
			} // end userGroupIds!=null
		} else {
			//
			if (page == null) {
				userInfos = mapper.selectAllByAllGroupUser(isRegister, startTime, order, endTime);
			} else {
				userInfos = mapper.selectUsersByAllGroupUser(page, isRegister, startTime, order, endTime);
			}
		}
		if (userInfos != null) {
			for (UserInfo userInfo : userInfos) {
				List<AppInfo> appInfos = userInfo.getAppInfos();
				if (appInfos != null) {
					for (AppInfo appInfo : appInfos) {
						if ("zoom".equalsIgnoreCase(appInfo.getAppName())) {
							//userInfo.setZoomCount(appInfo.getTotalClickNumber());
							userInfo.setZoomPwd(appInfo.getAppDesc());
							break;
						}
					}
				}
			}
		}
		/*if (order == -1) {
			Collections.sort(userInfos);
		} else {
			Collections.sort(userInfos);
			Collections.reverse(userInfos);
		}*/
		return userInfos;
	}

	@Override
	public Map<String, Object> checkAccountAndPasswd(JSONObject requestJson) throws Exception {
		String username = requestJson.getString("username");
		String mac = requestJson.getString("mac");
		String pwd = requestJson.getString("password");
		UserInfo info = null;
		if (ComUtil.isEmpty(username)) {
			if (ComUtil.isEmpty(mac)) {
				throw new BusinessException(PublicResultConstant.PARAM_ERROR);
			} else {
				username = mac;
				pwd = mac;
				info = this.selectOne(new EntityWrapper<UserInfo>().where("username = {0}", username));
				if (ComUtil.isNull(info)) {
					info = new UserInfo();
					info.setMacInfo(mac);
					info.setUsername(mac);
					info.setPassword(PasswordUtil.forStorage(mac));
					info.setEffectiveStartTime(System.currentTimeMillis());
					this.insert(info);
				}
			}
		} else {
			info = this.selectOne(new EntityWrapper<UserInfo>().where("username = {0}", username));
			// 比较密码
			if (ComUtil.isNull(info) || !PasswordUtil.matches(pwd, info.getPassword())) {
				throw new BusinessException(PublicResultConstant.INVALID_USERNAME_PASSWORD);
			}
			if (PasswordUtil.isHashing() && !PasswordUtil.isHashed(info.getPassword())) {
				info.setPassword(PasswordUtil.hash(pwd));   // a plain text password of before: a hash from now on (S3)
				this.updateById(info);
			}
			// delete username=mac
			this.delete(new EntityWrapper<UserInfo>().where("username = {0}", mac));

			// append new mac info
			if (info.getMacInfo().indexOf(mac) < 0) {
				String newMacStr = info.getMacInfo();
				if (ComUtil.isNull(info.getMacInfo()) || info.getMacInfo().trim().isEmpty()) {
					newMacStr = mac;
				} else {
					newMacStr = newMacStr + "," + mac;
				}
				info.setMacInfo(newMacStr);
				this.insertOrUpdate(info);
			}
		}

		Map<String, Object> result = new HashMap<>();
		result.put("token", JWTUtil.sign(info.getId() + "", info.getUsername()));
		return result;
	}

	@Override
	public Map<String, Object> register(JSONObject requestJson) throws Exception {
		String username = requestJson.getString("username");
		String mac = requestJson.getString("mac");
		String pwd = requestJson.getString("password");
		UserInfo info = null;
		if (ComUtil.isEmpty(username)) {
			throw new BusinessException(PublicResultConstant.PARAM_ERROR);
		} else {
			info = this.selectOne(new EntityWrapper<UserInfo>().where("username = {0}", username));
		}

		if (null != info) {
			throw new BusinessException(PublicResultConstant.EXISTED_USERNAME_PASSWORD);
		} else {
			info = new UserInfo();
			info.setMacInfo(mac);
			info.setUsername(username);
			info.setPassword(PasswordUtil.forStorage(pwd));
			info.setEffectiveStartTime(System.currentTimeMillis());
			this.insert(info);

			// delete username=mac
			this.delete(new EntityWrapper<UserInfo>().where("username = {0}", mac));

			Map<String, Object> result = new HashMap<>();
			return result;
		}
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
		String content = projectURL + "?" + "username=" + username + "&" + "shortcode=" + targetStr + "&" + "type=" + 1;
		StringBuilder newText = new StringBuilder("");
        newText.append("重置密码请点击连接，有效期5分钟 : ");
        newText.append(content);
        mailService.sendSimpleMail(username, "Quicklaunch密码重置邮件", newText.toString());
	}
	
	@Override
	public boolean groupUser(String userIds, String groupName, String groupId, int isRegitser, String startTime,
			String endTime, int order) throws Exception {
		// check groupName is existed or not?
		GroupInfo groupInfo = groupInfoService
				.selectOne(new EntityWrapper<GroupInfo>().where("group_name={0}", groupName));
		if (groupInfo == null || groupInfo.getId() == null) {
			groupInfo = new GroupInfo();
			groupInfo.setGroupName(groupName);
			if (groupInfoService.insert(groupInfo)) {
				groupInfo = groupInfoService
						.selectOne(new EntityWrapper<GroupInfo>().where("2=2 and group_name={0}", groupName));
			} else {
				throw new BusinessException("分组失败");
			}
		}

		List<UserInfo> userInfos = null;
		if (StringUtils.isBlank(userIds)) {
			userInfos = selectUserList(null, groupId, isRegitser, startTime, endTime, order);
		} else {
			String[] uIds = userIds.split(Constant.COMMA_SEPARATOR);
			List<Long> idList = new ArrayList<>();
			for (int i = 0; i < uIds.length; i++) {
				idList.add(Long.parseLong(uIds[i]));
			}
			userInfos = selectBatchIds(idList);
		}

		if (userInfos != null) {
			for (UserInfo userInfo : userInfos) {
				try {
					UserGroup userGroup = new UserGroup();
					userGroup.setGroupId(groupInfo.getId());
					userGroup.setUserGroupName(groupInfo.getGroupName());
					userGroup.setUserId(userInfo.getId());
					userGroupService.insert(userGroup);
				} catch (Exception e) {
					log.error("insert into userGroup table failed, userId:" + userInfo.getId() + ", groupName:"
							+ groupInfo.getGroupName());
				}
			}
		}
		return true;
	}

	public void resetPassword(JSONObject requestJson) throws Exception {
		String username = requestJson.getString("username");
		String newPassword = requestJson.getString("newPassword");
		UserInfo info = this.selectOne(new EntityWrapper<UserInfo>().where("username = {0}", username));
		if (!ComUtil.isNull(info)) {
			info.setPassword(PasswordUtil.forStorage(newPassword));
			this.insertOrUpdate(info);
		} else {
			throw new BusinessException(PublicResultConstant.INVALID_USER);
		}
		// 删除shortcode
		String shortcode = requestJson.getString("verificationCode");
		shortCodeService.deleteShortcode(shortcode, username);
	}

	@Override
	public String excel(AdminInfo admin, int statusCode, String startTime, String endTime, int order)
			throws Exception {		
		return null;
	}

	@Override
	public boolean updatePwd(long userId, String pwd) throws Exception {
		UserInfo info = this.selectOne(new EntityWrapper<UserInfo>().where("id = {0}", userId));
		if (info != null) {
			info.setPassword(PasswordUtil.forStorage(pwd));
			return updateById(info);
		}
		return false;
	}

}
