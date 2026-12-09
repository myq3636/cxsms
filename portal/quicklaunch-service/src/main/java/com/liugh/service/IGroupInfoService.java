package com.liugh.service;

import com.liugh.entity.GroupInfo;

import java.util.Map;

import com.baomidou.mybatisplus.service.IService;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author liugh123
 * @since 2019-01-11
 */
public interface IGroupInfoService extends IService<GroupInfo> {
	public Map<String, Object> queryGroupList();
}
