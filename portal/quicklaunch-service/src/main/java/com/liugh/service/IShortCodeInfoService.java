package com.liugh.service;

import com.liugh.entity.ShortCodeInfo;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.service.IService;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author liugh123
 * @since 2019-01-18
 */
public interface IShortCodeInfoService extends IService<ShortCodeInfo> {

	ShortCodeInfo checkShortcode(JSONObject requestJson);

	public void deleteShortcode(String shortcode, String username);
}
