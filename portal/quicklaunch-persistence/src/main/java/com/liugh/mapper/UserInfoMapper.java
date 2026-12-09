package com.liugh.mapper;

import com.liugh.entity.UserInfo;

import java.util.List;

import org.apache.ibatis.annotations.Param;

import com.baomidou.mybatisplus.mapper.BaseMapper;
import com.baomidou.mybatisplus.plugins.Page;

/**
 * <p>
 * 用户表 Mapper 接口
 * </p>
 *
 * @author liugh123
 * @since 2018-12-26
 */
public interface UserInfoMapper extends BaseMapper<UserInfo> {
	
	//等同于编写一个普通 list 查询，mybatis-plus 自动替你分页
    List<UserInfo> selectPageByConditionUser(Page<UserInfo> page,
                                         @Param("userGroupID") List<Integer> userGroupID, 
                                         @Param("isRegister") Integer isRegister, 
                                         @Param("effectiveStartTime")String effectiveStartTime,
                                         @Param("order")int order,
                                         @Param("effectiveEndTime")String effectiveEndTime);
    List<UserInfo> selectUsersByAllGroupUser(Page<UserInfo> page,
								            @Param("isRegister") Integer isRegister, 
								            @Param("effectiveStartTime")String effectiveStartTime,
								            @Param("order")int order,
								            @Param("effectiveEndTime")String effectiveEndTime);
    List<UserInfo> selectUsersByNoGroupUser(Page<UserInfo> page,
								            @Param("isRegister") Integer isRegister, 
								            @Param("effectiveStartTime")String effectiveStartTime,
								            @Param("order")int order,
								            @Param("effectiveEndTime")String effectiveEndTime);

    List<UserInfo> selectAllByConditionUser(@Param("userGroupID") List<Integer> userGroupID, 
								            @Param("isRegister") Integer isRegister, 
								            @Param("effectiveStartTime")String effectiveStartTime,
								            @Param("order")int order,
								            @Param("effectiveEndTime")String effectiveEndTime);
	List<UserInfo> selectAllByAllGroupUser(@Param("isRegister") Integer isRegister, 
											@Param("effectiveStartTime")String effectiveStartTime,
											@Param("order")int order,
											@Param("effectiveEndTime")String effectiveEndTime);
	List<UserInfo> selectAllByNoGroupUser(@Param("isRegister") Integer isRegister, 
											@Param("effectiveStartTime")String effectiveStartTime,
											@Param("order")int order,
											@Param("effectiveEndTime")String effectiveEndTime);
}
