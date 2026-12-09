package com.liugh.mapper;

import java.util.List;
import java.util.Map;

import javax.annotation.ParametersAreNonnullByDefault;

import org.apache.ibatis.annotations.Param;

import com.liugh.entity.Cdr;
import com.liugh.entity.GroupCdrType;
import com.liugh.entity.GroupStatusCode;
import com.liugh.entity.UserInfo;
import com.baomidou.mybatisplus.mapper.BaseMapper;
import com.baomidou.mybatisplus.plugins.Page;

/**
 * <p>
 *  Mapper 接口
 * </p>
 *
 * @author liugh123
 * @since 2019-03-05
 */
public interface CdrMapper extends BaseMapper<Cdr> {

	//等同于编写一个普通 list 查询，mybatis-plus 自动替你分页
    List<Cdr> selectPageByConditionCdr(Page<Cdr> page,
                                         @Param("statusCode") Integer statusCode, 
                                         @Param("cdrType") String cdrType, 
                                         @Param("effectiveStartTime")String effectiveStartTime,
                                         @Param("order")int order,
                                         @Param("effectiveEndTime")String effectiveEndTime);
    
    List<Cdr> selectCdrByReciptAddr(Page<Cdr> page, 
            @Param("RecipientAddresses") String addr);
    
    List<String> selectCodes();
    List<GroupStatusCode> groupByCodes();
    List<GroupStatusCode> groupByCodesBetweenTimeStamp(@Param("effectiveStartTime")String effectiveStartTime,
    		                                              @Param("effectiveEndTime")String effectiveEndTime,
    		                                              @Param("ssid") int ssid, @Param("batch")int batch);
    List<GroupCdrType> groupByCdrType();
    List<Map<String, Object>> groupByOSSIDAndStatus();
    List<Map<String, Object>> groupByRSSIDAndStatus();
    
    List<Map<String, Object>> groupByOSSIDAndStatusPreHour();
    List<Map<String, Object>> groupByRSSIDAndStatusPreHour();
    
    int existTable(String tableName);
    
    int dropTable(@Param("tableName")String tableName);
    int renameTable(@Param("tableName")String tableName);
    
    int createNewTable(@Param("tableName")String tableName);
    
    int insertCdr(@Param("tableName")String tableName,@Param("cdr") Cdr cdr);

    /** ID, InMsgID, StatusCode of the CDRs of a type for the InMsgIDs given (in no order) */
    List<Cdr> selectByInMsgIds(@Param("type") String type, @Param("ids") java.util.Collection<String> ids);

    /** deletes at most limit rows of cdr with CDRTime &lt; before (ms); the number deleted */
    int deleteBefore(@Param("before") long before, @Param("limit") int limit);
}
