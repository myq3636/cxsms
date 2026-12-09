package com.liugh.service.routing2;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.jedis.JedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.springframework.stereotype.Component;

/**
 * 网关的 state Redis（docs/Portal新版路由页面设计.md 4.1）：读在用的规则、加载结果、文件内容，发 reload 命令。
 * routing.v2.redis：primary（默认，spring.redis.primary.*）或 secondary，取连着网关 state Redis 的那个。
 */
@Component
public class GatewayRedis {

    @Autowired
    @Qualifier("redisTemplate")
    private RedisTemplate<String, Object> primary;

    @Autowired
    @Qualifier("secondaryRedisTemplate")
    private RedisTemplate<String, Object> secondary;

    @Value("${routing.v2.redis:primary}")
    private String which;

    /** one more gateway on Portal's primary or secondary connection (docs/Portal路由页面多网关设计.md 2.1) */
    public GatewayRedis using(String which) {
        GatewayRedis g = new GatewayRedis();
        g.primary = primary;
        g.secondary = secondary;
        g.which = which;
        return g;
    }

    /** one more gateway on its own state Redis (docs/Portal路由页面多网关设计.md 2.1) */
    public static GatewayRedis connect(String host, int port, String password, int database) {
        JedisConnectionFactory factory = new JedisConnectionFactory();
        factory.setHostName(host);
        factory.setPort(port);
        if (password != null && !password.isEmpty()) factory.setPassword(password);
        factory.setDatabase(database);
        factory.afterPropertiesSet();
        RedisTemplate<String, Object> template = new RedisTemplate<String, Object>();
        template.setConnectionFactory(factory);
        StringRedisSerializer s = new StringRedisSerializer();
        template.setKeySerializer(s);
        template.setValueSerializer(s);
        template.setHashKeySerializer(s);
        template.setHashValueSerializer(s);
        template.afterPropertiesSet();
        GatewayRedis g = new GatewayRedis();
        g.primary = template;
        g.which = "primary";
        return g;
    }

    private RedisTemplate<String, Object> t() {
        return "secondary".equalsIgnoreCase(which) ? secondary : primary;
    }

    public Map<String, String> hgetAll(String key) {
        Map<Object, Object> m = t().opsForHash().entries(key);
        Map<String, String> out = new HashMap<String, String>();
        if (m != null) {
            for (Map.Entry<Object, Object> e : m.entrySet()) {
                out.put(String.valueOf(e.getKey()), e.getValue() == null ? null : String.valueOf(e.getValue()));
            }
        }
        return out;
    }

    public String hget(String key, String field) {
        Object v = t().opsForHash().get(key, field);
        return v == null ? null : String.valueOf(v);
    }

    /** 和 fields 一一对应，没有的是 null */
    public List<String> hmget(String key, Collection<String> fields) {
        List<Object> f = new ArrayList<Object>(fields);
        List<Object> v = f.isEmpty() ? Collections.emptyList() : t().opsForHash().multiGet(key, f);
        List<String> out = new ArrayList<String>();
        for (Object o : v) {
            out.add(o == null ? null : String.valueOf(o));
        }
        return out;
    }

    public Set<String> smembers(String key) {
        Set<Object> m = t().opsForSet().members(key);
        Set<String> out = new LinkedHashSet<String>();
        if (m != null) {
            for (Object o : m) out.add(String.valueOf(o));
        }
        return out;
    }

    public void publish(String channel, String message) {
        t().convertAndSend(channel, message);
    }
}
