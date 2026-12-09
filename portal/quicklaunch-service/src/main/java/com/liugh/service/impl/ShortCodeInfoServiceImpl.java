package com.liugh.service.impl;

import com.liugh.entity.AdminInfo;
import com.liugh.entity.ShortCodeInfo;
import com.liugh.mapper.ShortCodeInfoMapper;
import com.liugh.service.IShortCodeInfoService;
import com.alibaba.fastjson.JSONObject;
import com.baomidou.mybatisplus.mapper.EntityWrapper;
import com.baomidou.mybatisplus.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author liugh123
 * @since 2019-01-18
 */
@Service
public class ShortCodeInfoServiceImpl extends ServiceImpl<ShortCodeInfoMapper, ShortCodeInfo> implements IShortCodeInfoService {
	@Override
	public ShortCodeInfo checkShortcode(JSONObject requestJson){
		String shortcode = requestJson.getString("verificationCode");
		String username = requestJson.getString("username");
		if (null == shortcode || shortcode.trim().isEmpty()){
			return null;
		}
		if (null == username || username.trim().isEmpty()){
			return null;
		}
		
		ShortCodeInfo code = this.selectOne(new EntityWrapper<ShortCodeInfo>().where("short_code = {0}", shortcode).and("username={0}", username));
		if (null == code){
			return null;
		}
		long currentTimes = System.currentTimeMillis();
		if (currentTimes >= code.getEffectiveStartTime() && currentTimes < code.getEffectiveEndTime()){
			return code;
		}else{
			return null;
		}
	}
	
	public void deleteShortcode(String shortcode, String username){
		if (null == shortcode || null == username
				|| shortcode.trim().isEmpty() || username.trim().isEmpty()){
			return;
		}
		this.delete(new EntityWrapper<ShortCodeInfo>().where("short_code = {0}", shortcode).and("username={0}", username));
	}
}
