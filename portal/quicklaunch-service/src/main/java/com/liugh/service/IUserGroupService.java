package com.liugh.service;

import com.liugh.entity.Message;
import com.liugh.entity.UserGroup;
import com.liugh.entity.UserInfo;
import com.liugh.service.entity.ClientMessageResponse;

import java.util.List;

import com.baomidou.mybatisplus.service.IService;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author liugh123
 * @since 2019-01-04
 */
public interface IUserGroupService extends IService<UserGroup> {
	/*
	 * isHistorical: 是否历史消息
	 */
	List<ClientMessageResponse> filterClientMessage(List<Message> list, UserInfo user);

}
