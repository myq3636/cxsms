package com.liugh.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Param;

import com.liugh.entity.CountryInfo;
import com.liugh.entity.JXOperatorInfo;
import com.liugh.entity.OperatorInfo;
import com.baomidou.mybatisplus.mapper.BaseMapper;

/**
 * <p>
 *  Mapper 接口
 * </p>
 *
 * @author liugh123
 * @since 2019-04-30
 */
public interface JXOperatorInfoMapper extends BaseMapper<JXOperatorInfo> {

	public JXOperatorInfo selectOperatorByMccmnc(@Param("mccmnc")String mccmnc);
	
}
