package com.liugh.service.impl;

import com.liugh.service.IRedisService;
import com.liugh.util.JsonUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * @author liugh
 * @since on 2018/5/11.
 */
@Service
public class RedisServiceImpl implements IRedisService {
    
    @Autowired
    @Qualifier("redisTemplate")
    private RedisTemplate<String, Object> primaryRedisTemplate;

    @Autowired
    @Qualifier("secondaryRedisTemplate")
    private RedisTemplate<String, Object> secondaryRedisTemplate;

    @Override
    public boolean set(final String key, final String value) throws Exception {
        Assert.hasText(key,"Key is not empty.");
        boolean result = primaryRedisTemplate.execute(new RedisCallback<Boolean>() {
            @Override
            public Boolean doInRedis(RedisConnection connection) throws DataAccessException {
                RedisSerializer<String> serializer = primaryRedisTemplate.getStringSerializer();
                connection.set(serializer.serialize(key), serializer.serialize(value));
                return true;
            }
        });
        return result;
    }
    @Override
    public String get(final String key) throws Exception {
        Assert.hasText(key,"Key is not empty.");
        String result = primaryRedisTemplate.execute(new RedisCallback<String>() {
            @Override
            public String doInRedis(RedisConnection connection) throws DataAccessException {
                RedisSerializer<String> serializer = primaryRedisTemplate.getStringSerializer();
                byte[] value =  connection.get(serializer.serialize(key));
                return serializer.deserialize(value);
            }
        });
        return result;
    }
    @Override
    public void del(final String key) throws Exception {
        Assert.hasText(key,"Key is not empty.");

        primaryRedisTemplate.execute(new RedisCallback<Long>() {
            @Override
            public Long doInRedis(RedisConnection conn) throws DataAccessException {
                RedisSerializer<String> serializer = primaryRedisTemplate.getStringSerializer();
                return conn.del(serializer.serialize(key));
            }
        });
    }



    @Override
    public boolean expire(final String key, long expire) {
        return primaryRedisTemplate.expire(key, expire, TimeUnit.SECONDS);
    }

    @Override
    public <T> boolean setList(String key, List<T> list) throws Exception {
        Assert.hasText(key,"Key is not empty.");

        String value = JsonUtil.getJsonString(list);
        return set(key,value);
    }

    @Override
    public <T> List<T> getList(String key,Class<T> clz)  throws Exception{

        Assert.hasText(key,"Key is not empty.");

        String json = get(key);
        if(json!=null){
            List<T> list = JsonUtil.readJson2Array(json,clz);
            return list;
        }
        return null;
    }

    @Override
    public long lpush(final String key, Object obj)throws Exception {
        Assert.hasText(key,"Key is not empty.");

        final String value = JsonUtil.getJsonString(obj);
        long result = primaryRedisTemplate.execute(new RedisCallback<Long>() {
            @Override
            public Long doInRedis(RedisConnection connection) throws DataAccessException {
                RedisSerializer<String> serializer = primaryRedisTemplate.getStringSerializer();
                long count = connection.lPush(serializer.serialize(key), serializer.serialize(value));
                return count;
            }
        });
        return result;
    }

    @Override
    public long rpush(final String key, Object obj) throws Exception{
        Assert.hasText(key,"Key is not empty.");

        final String value = JsonUtil.getJsonString(obj);
        long result = primaryRedisTemplate.execute(new RedisCallback<Long>() {
            @Override
            public Long doInRedis(RedisConnection connection) throws DataAccessException {
                RedisSerializer<String> serializer = primaryRedisTemplate.getStringSerializer();
                long count = connection.rPush(serializer.serialize(key), serializer.serialize(value));
                return count;
            }
        });
        return result;
    }

    @Override
    public void hmset(String key, Object obj)  throws Exception{
        Assert.hasText(key,"Key is not empty.");

        Map<byte[], byte[]> data=JsonUtil.readJsonByteMap(JsonUtil.getJsonString(obj));
        primaryRedisTemplate.execute(new RedisCallback<String>() {
            @Override
            public String doInRedis(RedisConnection connection) throws DataAccessException {
                RedisSerializer<String> serializer = primaryRedisTemplate.getStringSerializer();
                connection.hMSet(serializer.serialize(key),data);
                return "";
            }
        });
    }

    @Override
    public String hget(String key, String hashKey)  throws Exception{
        Assert.hasText(key,"Key is not empty.");

        return (String)primaryRedisTemplate.opsForHash().get(key, hashKey);
    }

    @Override
    public<T> List<T>  hmGetAll(String key,Class<T> clz) throws Exception{
        Assert.hasText(key,"Key is not empty.");

        List<Map<String,Object>> dataList= new ArrayList<>();
        return primaryRedisTemplate.execute(new RedisCallback<List<T>>() {
            @Override
            public List<T> doInRedis(RedisConnection connection) throws DataAccessException {
                RedisSerializer<String> serializer = primaryRedisTemplate.getStringSerializer();

                Set<String> keysSet=primaryRedisTemplate.keys(key);
                Map<byte[],byte[]> data;
                Map<String,Object> result;
                for(String newKey:keysSet) {
                    data=connection.hGetAll(serializer.serialize(newKey));
                    result= new HashMap<>();
                    for (Map.Entry<byte[], byte[]> entry: data.entrySet()) {
                        result.put(serializer.deserialize(entry.getKey()),serializer.deserialize(entry.getValue()));
                    }
                    dataList.add(result);
                }
                return JsonUtil.readJson2Array(JsonUtil.getJsonString(dataList),clz);
                //return dataList;
            }
        });
    }
    
    @Override
    public List<Map<String,Object>>  hmGetAll(String key) throws Exception{
        Assert.hasText(key,"Key is not empty.");

        List<Map<String,Object>> dataList= new ArrayList<>();
        return primaryRedisTemplate.execute(new RedisCallback<List<Map<String,Object>>>() {
            @Override
            public List<Map<String,Object>> doInRedis(RedisConnection connection) throws DataAccessException {
                RedisSerializer<String> serializer = primaryRedisTemplate.getStringSerializer();

                Set<String> keysSet=primaryRedisTemplate.keys(key);
                Map<byte[],byte[]> data;
                Map<String,Object> result;
                for(String newKey:keysSet) {
                    data=connection.hGetAll(serializer.serialize(newKey));
                    result= new HashMap<>();
                    for (Map.Entry<byte[], byte[]> entry: data.entrySet()) {
                        result.put(serializer.deserialize(entry.getKey()),serializer.deserialize(entry.getValue()));
                    }
                    dataList.add(result);
                }
                return dataList;
            }
        });
    }

    @Override
    public String lpop(final String key) throws Exception{
        Assert.hasText(key,"Key is not empty.");

        String result = primaryRedisTemplate.execute(new RedisCallback<String>() {
            @Override
            public String doInRedis(RedisConnection connection) throws DataAccessException {
                RedisSerializer<String> serializer = primaryRedisTemplate.getStringSerializer();
                byte[] res =  connection.lPop(serializer.serialize(key));
                return serializer.deserialize(res);
            }
        });
        return result;
    }
	@Override
	public Set<Object> smemberGetAll(String key) throws Exception {
        return primaryRedisTemplate.execute(new RedisCallback<Set<Object>>() {
            @Override
            public Set<Object> doInRedis(RedisConnection connection) throws DataAccessException {
                RedisSerializer<String> serializer = primaryRedisTemplate.getStringSerializer();
                Set<byte[]> data=connection.sMembers(serializer.serialize(key)); 
                Set<Object> set = new HashSet<>();
                for (byte[] tt: data) {
                	set.add(serializer.deserialize(tt));              
                }
                return set;
            }
        });
	}
	
	@Override
	public Set<Object> smemberGetAll2(String key) throws Exception {
        return secondaryRedisTemplate.execute(new RedisCallback<Set<Object>>() {
            @Override
            public Set<Object> doInRedis(RedisConnection connection) throws DataAccessException {
                RedisSerializer<String> serializer = secondaryRedisTemplate.getStringSerializer();
                Set<byte[]> data=connection.sMembers(serializer.serialize(key)); 
                Set<Object> set = new HashSet<>();
                for (byte[] tt: data) {
                	set.add(serializer.deserialize(tt));              
                }
                return set;
            }
        });
	}
	
	@Override
    public List<Map<String,Object>>  hmGetAll2(String key) throws Exception{
        Assert.hasText(key,"Key is not empty.");

        List<Map<String,Object>> dataList= new ArrayList<>();
        return secondaryRedisTemplate.execute(new RedisCallback<List<Map<String,Object>>>() {
            @Override
            public List<Map<String,Object>> doInRedis(RedisConnection connection) throws DataAccessException {
                RedisSerializer<String> serializer = secondaryRedisTemplate.getStringSerializer();

                Set<String> keysSet=secondaryRedisTemplate.keys(key);
                Map<byte[],byte[]> data;
                Map<String,Object> result;
                for(String newKey:keysSet) {
                    data=connection.hGetAll(serializer.serialize(newKey));
                    result= new HashMap<>();
                    for (Map.Entry<byte[], byte[]> entry: data.entrySet()) {
                        result.put(serializer.deserialize(entry.getKey()),serializer.deserialize(entry.getValue()));
                    }
                    dataList.add(result);
                }
                return dataList;
            }
        });
    }
	
	 @Override
	    public String hget2(String key, String hashKey)  throws Exception{
	        Assert.hasText(key,"Key is not empty.");

	        return (String)secondaryRedisTemplate.opsForHash().get(key, hashKey);
	    }
}
