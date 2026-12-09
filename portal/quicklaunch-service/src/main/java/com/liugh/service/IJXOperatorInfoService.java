package com.liugh.service;

import java.util.List;

import com.liugh.base.OperatorInfoResponse;
import com.liugh.base.TexterJsonResult;
import com.liugh.base.TexterResponse;
import com.liugh.entity.JXOperatorInfo;
import com.liugh.entity.OperatorInfo;
import com.liugh.entity.SmsCdrInfo;
import com.liugh.entity.TexterMsgInfo;
import com.baomidou.mybatisplus.plugins.Page;
import com.baomidou.mybatisplus.service.IService;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author liugh123
 * @since 2019-04-30
 */
public interface IJXOperatorInfoService extends IService<JXOperatorInfo> {

	public List<OperatorInfoResponse> queryMccMncList();
	public void doLoadJXOPInfo();
	public TexterResponse queryTexter(String mccmnc, String duration);
	public Page<TexterMsgInfo> queryTexterResult(Page<TexterMsgInfo> page, String messageKey);
}
