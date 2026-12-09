package com.liugh.mapper;

import java.util.List;

import com.liugh.entity.CustomerInfo;
import com.baomidou.mybatisplus.mapper.BaseMapper;

/**
 * <p>
 *  Mapper 接口
 * </p>
 *
 * @author liugh123
 * @since 2019-04-30
 */
public interface CustomerInfoMapper extends BaseMapper<CustomerInfo> {

	public List<CustomerInfo> selectCustomerList();
	public List<CustomerInfo> selectCustomerListBySite(String site);
}
