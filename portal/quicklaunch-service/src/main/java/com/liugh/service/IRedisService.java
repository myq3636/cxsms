package com.liugh.service;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * @author liugh
 * @since on 2018/5/11.
 */
public interface IRedisService {
	
	  boolean set(String key, String value) throws Exception;
	  
	  String get(String key) throws Exception;
	  
	  boolean expire(String key, long expire) throws Exception;
	  
	  <T> boolean setList(String key, List<T> list) throws Exception;
	  
	  <T> List<T> getList(String key, Class<T> clz) throws Exception;
	  
	  long lpush(String key, Object obj) throws Exception;
	  
	  long rpush(String key, Object obj) throws Exception;
	  
	  void hmset(String key, Object obj) throws Exception;
	  
	  
	  
	  
	  void del(String key) throws Exception;
	  
	  String lpop(String key) throws Exception;
	  
	  
	 
	  Set<Object> smemberGetAll(String key) throws Exception;
	  <T> List<T> hmGetAll(String key, Class<T> clz) throws Exception; 
	  public List<Map<String,Object>> hmGetAll(String key) throws Exception;
	  String hget(String key, String hash) throws Exception;
	  
	  Set<Object> smemberGetAll2(String key) throws Exception;
	  public List<Map<String,Object>> hmGetAll2(String key) throws Exception;
	  String hget2(String key, String hash) throws Exception;
}
