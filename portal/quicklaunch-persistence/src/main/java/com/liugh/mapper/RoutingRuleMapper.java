package com.liugh.mapper;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import org.apache.ibatis.annotations.Param;

import com.baomidou.mybatisplus.mapper.BaseMapper;
import com.liugh.entity.RoutingRule;

/** 新版路由规则（db/2026-12-01-routing-v2.sql）；号码层的号码在 routing_rule_number */
public interface RoutingRuleMapper extends BaseMapper<RoutingRule> {

    /** 每条规则的号码个数：rule_id -> n */
    List<Map<String, Object>> countNumbers(@Param("fileName") String fileName);

    List<String> selectNumbers(@Param("ruleId") int ruleId);

    /** 一条规则的号码，分页；q：号码前缀，可为空 */
    List<String> pageNumbers(@Param("ruleId") int ruleId, @Param("q") String q, @Param("offset") int offset, @Param("limit") int limit);

    int countNumbersLike(@Param("ruleId") int ruleId, @Param("q") String q);

    /** 包含这个号码的规则 id（同一文件） */
    List<Integer> rulesOfNumber(@Param("fileName") String fileName, @Param("number") String number);

    /** 同一文件里其他规则已用的号码（查同号码同优先级冲突用）：number -> rule_id */
    List<Map<String, Object>> numbersOfOtherRules(@Param("fileName") String fileName, @Param("ruleId") int ruleId,
            @Param("priority") int priority, @Param("numbers") Collection<String> numbers);

    /** 调用方每次不超过 1000 个 */
    int insertNumbers(@Param("ruleId") int ruleId, @Param("fileName") String fileName, @Param("numbers") Collection<String> numbers);

    int deleteNumbers(@Param("ruleId") int ruleId, @Param("numbers") Collection<String> numbers);

    int deleteAllNumbers(@Param("ruleId") int ruleId);

    int deleteNumbersOfFile(@Param("fileName") String fileName);

    /** 文件的号码总数 */
    int countNumbersOfFile(@Param("fileName") String fileName);

    /** 有规则的文件：file_name, ossid, 待发布条数 */
    /** gateway: docs/Portal路由页面多网关设计.md 2.3 */
    List<Map<String, Object>> files(@Param("gateway") String gateway);
}
