package com.liugh.service.impl;

import java.util.List;
import java.util.concurrent.TimeUnit;

import javax.annotation.Resource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.stereotype.Service;

@Service
public class RedisService {
	@Autowired
    @Qualifier("redisTemplate")
	private RedisTemplate<String, Object> stringRedisTemplate;
	//private StringRedisTemplate stringRedisTemplate;
	public void setString(String key, String value){
		ValueOperations<String, Object> valueOperations = stringRedisTemplate.opsForValue();
		valueOperations.set(key, value);
	}
	
	public long setList(String key, String value){
		ListOperations<String, Object> listOperations = stringRedisTemplate.opsForList();
		return listOperations.leftPush(key, value);
	}
	/**
	* get redis:list类型
	* @param key key
	* @param start start
	* @param end end
	* @return
	*/
	public String rightPop(String key){
		return (String)stringRedisTemplate.opsForList().rightPop(key, 1, TimeUnit.SECONDS);
	}

	public Long incrementForHash(String key, String HashKey){
		return stringRedisTemplate.opsForHash().increment(key, HashKey, 1);
	}
	
	public Long incrementForHash(String key, String HashKey, long num){		
		return stringRedisTemplate.opsForHash().increment(key, HashKey, num);
	}
	
	public Object getHashNum(String key, String HashKey){		
		return stringRedisTemplate.opsForHash().get(key, HashKey);
	}
}
