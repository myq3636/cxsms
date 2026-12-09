package com.liugh.controller;


import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.alibaba.fastjson.JSONObject;
import com.liugh.annotation.CurrentUser;
import com.liugh.annotation.Log;
import com.liugh.annotation.Pass;
import com.liugh.annotation.ValidationParam;
import com.liugh.config.ResponseHelper;
import com.liugh.config.ResponseModel;
import com.liugh.entity.Message;
import com.liugh.entity.UserInfo;
import com.liugh.service.IAppInfoService;
import com.liugh.service.IMessageService;
import com.liugh.service.IUserGroupService;
import com.liugh.service.IUserService;
import com.liugh.service.IVersionInfoService;
import com.liugh.service.entity.ClientMessageResponse;
import com.liugh.util.ComUtil;

import io.swagger.annotations.Api;
import io.swagger.annotations.ApiImplicitParam;
import io.swagger.annotations.ApiImplicitParams;
import io.swagger.annotations.ApiOperation;

/**
 * <p>
 *  前端控制器
 * </p>
 *
 * @author liugh123
 * @since 2019-01-02
 */
@RestController
@Api(description="客户端消息模块")
@RequestMapping(value = "/client")
public class ClientController {
	@Autowired
    IMessageService messageService;
	
	@Autowired
    IUserGroupService userGroupService;
	
	@Autowired
    IUserService userService;
    
    @Autowired
    IAppInfoService appInfoService;
    
    @Autowired
	IVersionInfoService versionService;
    
	@ApiOperation(value="添加消息黑名单", notes="",produces = "application/json")
    @ApiImplicitParams({
            @ApiImplicitParam(name = "requestJson", value = "{\"messageId\":\"1\"}"
                    , required = true, dataType = "String",paramType="body")
    })
    @PostMapping("/message/blacklist")
    @Log(action="添加用户到消息黑名单",modelName= "客户端消息展示模块",description="添加用户到消息黑名单接口")
    public ResponseModel<Map<String, Object>> blacklist(@CurrentUser UserInfo user, @RequestBody JSONObject requestJson) throws Exception{
		messageService.addBlacklist(requestJson, user);
        return ResponseHelper.successSimpleResponse("添加消息黑名单成功！");
    }
	
	@ApiOperation(value="查询消息", notes="",produces = "application/json")
    @ApiImplicitParams({
            @ApiImplicitParam(name = "requestJson", value = "{\"clientVersion\":\"1.0\"}"
                    , required = true, dataType = "String",paramType="body")
    })
    @PostMapping("/message/query")
    @Log(action="客户端非历史消息查询",modelName= "客户端消息展示模块",description="客户端非历史消息查询接口")
    public ResponseModel<Map<String, Object>> queryMessage(@CurrentUser UserInfo user, @RequestBody JSONObject requestJson) throws Exception{
		// 系统消息
		List<Message> systemList = messageService.queryNonHistoricalSystemMessage(requestJson);
		List<ClientMessageResponse> sysMsgFilterResult = new ArrayList<ClientMessageResponse>();
		if (!ComUtil.isNull(systemList)){
			sysMsgFilterResult = userGroupService.filterClientMessage(systemList, user);
		}
		
		List<Message> commonList = messageService.queryNonHistoricalCommonMessage(requestJson);
		List<ClientMessageResponse> comMsgFilterResult = new ArrayList<ClientMessageResponse>();
		if (!ComUtil.isNull(commonList)){
			comMsgFilterResult = userGroupService.filterClientMessage(commonList, user);
		}
		Map<String, Object> result = new HashMap<>();
		// 替换消息内容中的 #pwd# ， username(0,3) + pwd
		result.put("systemMessages", sysMsgFilterResult);
		result.put("commonMessages", comMsgFilterResult);
        return ResponseHelper.buildSuccessfulResponseModel(result);
    }
	
	@ApiOperation(value="查询历史消息", notes="",produces = "application/json")
    @ApiImplicitParams({
            @ApiImplicitParam(name = "requestJson", value = "{\"clientVersion\":\"1.0\"}"
                    , required = true, dataType = "String",paramType="body")
    })
    @PostMapping("/message/queryhistory")
    @Log(action="客户端历史消息查询",modelName= "客户端消息展示模块",description="客户端历史消息查询接口")
    public ResponseModel<Map<String, Object>> queryHistoricalMessage(@CurrentUser UserInfo user, @RequestBody JSONObject requestJson) throws Exception{
		// 非历史系统消息
		List<Message> nonHisSystemList = messageService.queryNonHistoricalSystemMessage(requestJson);
		List<ClientMessageResponse> nonHisSysMsgFilterResult = new ArrayList<ClientMessageResponse>();
		if (!ComUtil.isNull(nonHisSystemList)){
			nonHisSysMsgFilterResult = userGroupService.filterClientMessage(nonHisSystemList, user);
		}
		// 非历史普通消息
		List<Message> nonHisCommonList = messageService.queryNonHistoricalCommonMessage(requestJson);
		List<ClientMessageResponse> nonHisComMsgFilterResult = new ArrayList<ClientMessageResponse>();
		if (!ComUtil.isNull(nonHisCommonList)){
			nonHisComMsgFilterResult = userGroupService.filterClientMessage(nonHisCommonList, user);
		}
		
		// 历史系统消息
		List<Message> hisSystemList = messageService.queryHistoricalSystemMessage(requestJson);
		List<ClientMessageResponse> hisSysMsgFilterResult = new ArrayList<ClientMessageResponse>();
		if (!ComUtil.isNull(hisSystemList)){
			hisSysMsgFilterResult = userGroupService.filterClientMessage(hisSystemList, user);
		}
		// 历史普通消息
		List<Message> hisCommonList = messageService.queryHistoricalCommonMessage(requestJson);
		List<ClientMessageResponse> hisComMsgFilterResult = new ArrayList<ClientMessageResponse>();
		if (!ComUtil.isNull(hisCommonList)){
			hisComMsgFilterResult = userGroupService.filterClientMessage(hisCommonList, user);
		}
		
		List<ClientMessageResponse> sysList = new ArrayList<ClientMessageResponse>();
		if (null != nonHisSysMsgFilterResult && !nonHisSysMsgFilterResult.isEmpty()){
			sysList.addAll(nonHisSysMsgFilterResult);
		}
		if (null != hisSysMsgFilterResult && !hisSysMsgFilterResult.isEmpty()){
			sysList.addAll(hisSysMsgFilterResult);
		}
		
		List<ClientMessageResponse> comList = new ArrayList<ClientMessageResponse>();
		if (null != nonHisComMsgFilterResult && !nonHisComMsgFilterResult.isEmpty()){
			comList.addAll(nonHisComMsgFilterResult);
		}
		if (null != hisComMsgFilterResult && !hisComMsgFilterResult.isEmpty()){
			comList.addAll(hisComMsgFilterResult);
		}
		
		Map<String, Object> result = new HashMap<>();
		result.put("systemMessages", sysList);
		result.put("commonMessages", comList);
        return ResponseHelper.buildSuccessfulResponseModel(result);
    }
	
    @ApiOperation(value="用户点击上报", notes="",produces = "application/json")
    @ApiImplicitParams({
            @ApiImplicitParam(name = "requestJson", value = "{\"appName\":\"Wechat\",\"clientVersion\":1.0}"
                    , required = true, dataType = "String",paramType="body")
    })
    @PostMapping("/app/report")
    @Log(action="用户点击上报",modelName= "客户端APP应用模块",description="用户点击上报接口")
    public ResponseModel<Map<String, Object>> report(@CurrentUser UserInfo user, @RequestBody JSONObject requestJson) throws Exception{
    	appInfoService.addUserAppClickNumber(requestJson, user);
        return ResponseHelper.successSimpleResponse("用户点击刷新成功！");
    }
    
    @ApiOperation(value="客户端用户注册", notes="",produces = "application/json")
    @ApiImplicitParams({
            @ApiImplicitParam(name = "requestJson", value = "{\"username\":\"user1@163.com\",\"password\":\"123456\",\"mac\":\"12:23:32:12\",\"clientVersion\":1.0}"
                    , required = true, dataType = "String",paramType="body")
    })
    @PostMapping("/user/register")
    @Log(action="客户端用户注册",modelName= "客户端用户模块",description="客户端用户注册接口")
    @Pass
    public ResponseModel<Map<String, Object>> register(
            @ValidationParam("mac")@RequestBody JSONObject requestJson) throws Exception{
    	try{
    		userService.register(requestJson);
    	}catch(Exception e){
	    		return ResponseHelper.errorSimpleResponse("用户名已存在");
    	}
        return ResponseHelper.successSimpleResponse("用户注册成功！");
    }

    @ApiOperation(value="客户端用户忘记密码", notes="body体参数,不需要Authorization",produces = "application/json")
    @ApiImplicitParams({
        @ApiImplicitParam(name = "requestJson", value = "{\"username\":\"user1@163.com\"}"
                , required = true, dataType = "String",paramType="body")
    })
    @PostMapping("/user/forgetpassword")
    @Log(action="客户端用户忘记密码",modelName= "客户端用户模块",description="客户端用户忘记密码接口")
    @Pass
    public ResponseModel<Map<String, Object>> forgetPassword(@RequestBody JSONObject requestJson){
    	try{
    		userService.forgetPassword(requestJson);}
    	catch(Exception e){
    		return ResponseHelper.errorSimpleResponse("发送验证码链接到邮箱失败");
    	}
        return ResponseHelper.successSimpleResponse("发送验证码链接到邮箱成功！");
    }
    
    @ApiOperation(value="邮箱密码登录", notes="body体参数,不需要Authorization",produces = "application/json")
    @ApiImplicitParams({
            @ApiImplicitParam(name = "requestJson", value = "{\"username\":\"user100@163.com\",\"password\":\"123456\",\"mac\":\"12:23:32:12\",\"clientVersion\":1.0}"
                    , required = true, dataType = "String",paramType="body")
    })
    @PostMapping("/user/login")
    @Log(action="客户端用户登录",modelName= "客户端用户身份认证模块",description="客户端用户名密码登录接口")
    @Pass
    public ResponseModel<Map<String, Object>> login(
            @ValidationParam("mac")@RequestBody JSONObject requestJson) throws Exception{
	        return ResponseHelper.buildSuccessfulResponseModel(userService.checkAccountAndPasswd(requestJson));
    }
    
    @ApiImplicitParams({
        @ApiImplicitParam(name = "requestJson", value = "{\"clientVersion\":1.0}"
                , required = true, dataType = "String",paramType="body")
    })
    @PostMapping("/version/query")
    @Log(action="客户端版本查询",modelName= "客户端版本查询模块",description="客户端版本查询接口")
    @Pass
    public ResponseModel<Map<String, Object>> queryVersion(@RequestBody JSONObject requestJson) throws Exception{
        return ResponseHelper.buildSuccessfulResponseModel(versionService.queryVersion(requestJson));
    }
    
    @ApiImplicitParams({
        @ApiImplicitParam(name = "requestJson", value = "{\"clientVersion\":1.0}"
                , required = true, dataType = "String",paramType="body")
	})
	@PostMapping("/update")
	@Log(action="客户端版本升级查询",modelName= "客户端版本查询模块",description="客户端版本升级查询接口")
	@Pass
    public ResponseModel<Map<String, Object>> update(@RequestBody JSONObject requestJson) throws Exception{
    	Map<String, Object> result = versionService.update(requestJson);
    	if (null == result){
    		return ResponseHelper.successSimpleResponse("客户端已经是最新版本！");
    	}else{
    		return ResponseHelper.buildSuccessfulResponseModel(result);
    	}
    }
}

