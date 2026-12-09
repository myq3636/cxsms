package com.liugh.service;

import java.util.List;
import java.util.Map;

import org.apache.ibatis.annotations.Param;

import com.liugh.entity.Cdr;
import com.liugh.entity.GroupStatusCode;
import com.liugh.entity.UserInfo;
import com.baomidou.mybatisplus.plugins.Page;
import com.baomidou.mybatisplus.service.IService;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author liugh123
 * @since 2019-03-05
 */
public interface ICdrService extends IService<Cdr> {

	public Map<String, Object> getCdrStatus();
	public Page<Cdr> selectPageByConditionUser(Page<Cdr> page, Integer statusCode, String cdrType, String effectiveStartTime,
            int order, String effectiveEndTime);
	
	public Page<Cdr> selectCdrByAddr(Page<Cdr> page, Integer statusCode, String cdrType, String effectiveStartTime,
            int order, String effectiveEndTime, String addr);
	
	public Map<String, Object> selectCodes();
	
	public int existTable(String tableName);
    
	public int dropTable(String tableName);
	
	public int renameTable(String tableName);
    
	public int createNewTable(String tableName);

	/**
	 * deletes the cdr rows of CDRTime before (ms), batch rows at a time with pauseMs between, at most maxBatches batches
	 * (the rest at the next run); the number of rows deleted. Each batch commits on its own: the name is in the
	 * NOT_SUPPORTED list of TransactionalConfig (a delete* name would make all the batches one transaction)
	 */
	public long purgeCdrBefore(long before, int batch, long pauseMs, int maxBatches);

	/**
	 * InMsgID -> its CDR of the type (the lowest ID when several), for many InMsgIDs in a few queries (500 a query);
	 * the InMsgIDs without one are not in the map (docs/Portal安全与性能改造说明.md P1)
	 */
	public Map<String, Cdr> findByInMsgIds(String type, java.util.Collection<String> ids);
    
	public int insert(String tableName,Cdr cdr);
	
	public Map<String, Object> groupByOSSIDAndStatus();
	
	public List<GroupStatusCode> groupByStatus(String effectiveStartTime,
            String effectiveEndTime,
             int ssid, int batch);
	
	
}
