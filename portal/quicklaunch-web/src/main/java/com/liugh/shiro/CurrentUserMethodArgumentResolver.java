package com.liugh.shiro;

import com.liugh.annotation.CurrentUser;
import com.liugh.exception.UnauthorizedException;
import com.liugh.entity.AdminInfo;
import com.liugh.entity.UserInfo;

import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 *  增加方法注入，将含有 @CurrentUser 注解的方法参数注入当前登录用户
 * @author liugh
 * @since 2018-05-03
 */
public class CurrentUserMethodArgumentResolver implements HandlerMethodArgumentResolver {
    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return  parameter.hasParameterAnnotation(CurrentUser.class);
    }

    @Override
    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer, NativeWebRequest webRequest, WebDataBinderFactory binderFactory) throws Exception {
    	Object obj = webRequest.getAttribute("currentUser", RequestAttributes.SCOPE_REQUEST);
    	if (obj == null) {
            throw new UnauthorizedException("获取用户信息失败");
        }
    	if (obj instanceof UserInfo){
    		UserInfo user = (UserInfo)obj;
    		return user;
    	}else{
    		AdminInfo admin = (AdminInfo)obj;
    		return admin;
    	}
    }
}
