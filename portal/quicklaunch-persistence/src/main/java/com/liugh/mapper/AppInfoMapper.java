package com.liugh.mapper;

import com.liugh.entity.AppInfo;

import java.util.List;

import com.baomidou.mybatisplus.mapper.BaseMapper;

/**
 * <p>
 *  Mapper 接口
 * </p>
 *
 * @author liugh123
 * @since 2018-12-31
 */
public interface AppInfoMapper extends BaseMapper<AppInfo> {
	public List<AppInfo> selectAppClickNumber();
}
