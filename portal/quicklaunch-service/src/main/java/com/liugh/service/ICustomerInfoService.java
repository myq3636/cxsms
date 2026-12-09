package com.liugh.service;

import com.liugh.entity.CustomerInfo;
import com.baomidou.mybatisplus.service.IService;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author liugh123
 * @since 2019-04-30
 */
public interface ICustomerInfoService extends IService<CustomerInfo> {

	public void doLoadCustomerInfo();
}
