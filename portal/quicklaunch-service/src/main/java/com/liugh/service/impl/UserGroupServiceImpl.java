package com.liugh.service.impl;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.service.impl.ServiceImpl;
import com.liugh.entity.Message;
import com.liugh.entity.UserGroup;
import com.liugh.entity.UserInfo;
import com.liugh.mapper.UserGroupMapper;
import com.liugh.service.IUserGroupService;
import com.liugh.service.entity.ClientMessageResponse;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author liugh123
 * @since 2019-01-04
 */
@Service
public class UserGroupServiceImpl extends ServiceImpl<UserGroupMapper, UserGroup> implements IUserGroupService {
	public List<ClientMessageResponse> filterClientMessage(List<Message> list, UserInfo user){
		if(null == list || list.isEmpty()){
			return null;
		}
		List<ClientMessageResponse> result = new ArrayList<ClientMessageResponse>();
		for (Message msg : list){
			if ("-1".equals(msg.getMessageReceiver()) || null == msg.getMessageReceiver() || msg.getMessageReceiver().trim().isEmpty()){
				if (!checkUserIsBlackList(msg, user.getId())){
					ClientMessageResponse res = new ClientMessageResponse();
					res.setId(msg.getId());
					res.setMessageType(1==msg.getMessageType()?BusinessConstants.SYSTEM_MESSAGE_STR:BusinessConstants.COMMON_MESSAGE_STR);
					String msgText = msg.getMessageText();
					if (null == msgText || msgText.trim().isEmpty()){
						msgText = "";
					}
					String newMsgText = msgText;
					if (msgText.indexOf(BusinessConstants.DEFAULT_ZOOM_PASSWORD_KEYWORD) > 0){
						newMsgText = msgText.replace(BusinessConstants.DEFAULT_ZOOM_PASSWORD_KEYWORD, user.getUsername().substring(0, 3)+BusinessConstants.DEFAULT_ZOOM_PASSWORD_SUFFIX);
					}
					if (msgText.indexOf(BusinessConstants.DEFAULT_ZOOM_USERNAME_KEYWORD) > 0){
						newMsgText = msgText.replace(BusinessConstants.DEFAULT_ZOOM_USERNAME_KEYWORD, user.getUsername());
					}
					res.setMessageText(newMsgText);
					result.add(res);
				}
			}else{
				String msgGroupIds = msg.getMessageReceiver();
				String[] gIdArray = msgGroupIds.split(",", -1);
				boolean addToResult = false;
				for (String gid : gIdArray){
					// 检查消息接收组是否有当前用户信息，有才返回
					UserGroup ug = this.selectOne(new EntityWrapper<UserGroup>().where("user_id={0}", user.getId()).and("group_id={0}", gid));
					if (null != ug){
						addToResult = true;
						break;
					}
				}
				if (addToResult && !checkUserIsBlackList(msg, user.getId())){
					ClientMessageResponse res = new ClientMessageResponse();
					res.setId(msg.getId());
					res.setMessageType(1==msg.getMessageType()?BusinessConstants.SYSTEM_MESSAGE_STR:BusinessConstants.COMMON_MESSAGE_STR);
					String msgText = msg.getMessageText();
					if (null == msgText || msgText.trim().isEmpty()){
						msgText = "";
					}
					String newMsgText = msgText;
					if (msgText.indexOf(BusinessConstants.DEFAULT_ZOOM_PASSWORD_KEYWORD) > 0){
						newMsgText = msgText.replace(BusinessConstants.DEFAULT_ZOOM_PASSWORD_KEYWORD, user.getUsername().substring(0, 3)+BusinessConstants.DEFAULT_ZOOM_PASSWORD_SUFFIX);
					}
					if (msgText.indexOf(BusinessConstants.DEFAULT_ZOOM_USERNAME_KEYWORD) > 0){
						newMsgText = msgText.replace(BusinessConstants.DEFAULT_ZOOM_USERNAME_KEYWORD, user.getUsername());
					}
					res.setMessageText(newMsgText);
					result.add(res);
				}
			}
		}
		
		return result;
	}
	
	private boolean checkUserIsBlackList(Message msg, Long userId){
		String msgBlacklist = msg.getBlacklistUserId();
		// check black uer id list
		if (null != msgBlacklist && !msgBlacklist.trim().isEmpty()){
			String[] array = msgBlacklist.split(",");
			for (String uid : array){
				if (null == uid || uid.trim().isEmpty()){
					continue;
				}
				if (uid.equals(String.valueOf(userId))){
					return true;
				}
			}
		}
		// check black group id list
		String msgGroupBlacklist = msg.getBlacklistGroupId();
		if (null != msgGroupBlacklist && !msgGroupBlacklist.trim().isEmpty()){
			String[] array = msgGroupBlacklist.split(",");
			for(String groupId : array){
				if (null == groupId || groupId.trim().isEmpty()){
					continue;
				}
				UserGroup ug = this.selectOne(new EntityWrapper<UserGroup>().where("user_id={0}", userId).and("group_id={0}", groupId));
				if (null != ug){
					return true;
				}
			}
		}
		return false;
	}
}
