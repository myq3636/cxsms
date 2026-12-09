package com.liugh.shiro;

import com.liugh.entity.AdminInfo;
import com.liugh.entity.UserInfo;
import com.liugh.exception.UnauthorizedException;
import com.liugh.service.*;
import com.liugh.util.JWTUtil;
import org.apache.shiro.authc.AuthenticationInfo;
import org.apache.shiro.authc.AuthenticationToken;
import org.apache.shiro.authc.SimpleAuthenticationInfo;
import org.apache.shiro.authz.AuthorizationInfo;
import org.apache.shiro.authz.SimpleAuthorizationInfo;
import org.apache.shiro.realm.AuthorizingRealm;
import org.apache.shiro.subject.PrincipalCollection;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

import javax.servlet.http.HttpServletRequest;
 
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * @author liugh
 * @since 2018-05-03
 */
public class MyRealm extends AuthorizingRealm {
    private IUserService userService;
    
    private IAdminInfoService adminService;
    
    /**
     * 大坑！，必须重写此方法，不然Shiro会报错
     */
    @Override
    public boolean supports(AuthenticationToken token) {
        return token instanceof JWTToken;
    }

    /**
     * 只有当需要检测用户权限的时候才会调用此方法，例如checkRole,checkPermission之类的
     */
    @Override
    protected AuthorizationInfo doGetAuthorizationInfo(PrincipalCollection principals) {

    	HttpServletRequest request = ((ServletRequestAttributes) RequestContextHolder.getRequestAttributes()).getRequest();

    	String requestURL = request.getRequestURL().toString();
        String userNo = JWTUtil.getUserNo(principals.toString());
        if (requestURL.indexOf("/admin/") > 0){
        	AdminInfo user = adminService.selectById(userNo);
        }else if (requestURL.indexOf("/client/") > 0){
        	UserInfo user = userService.selectById(userNo);
        }
        //UserToRole userToRole = userToRoleService.selectByUserNo(user.getUserNo());

        SimpleAuthorizationInfo simpleAuthorizationInfo = new SimpleAuthorizationInfo();
        /*
        Role role = roleService.selectOne(new EntityWrapper<Role>().eq("role_code", userToRole.getRoleCode()));
        //添加控制角色级别的权限
        Set<String> roleNameSet = new HashSet<>();
        roleNameSet.add(role.getRoleName());
        simpleAuthorizationInfo.addRoles(roleNameSet);
        */
        //控制菜单级别按钮  类中用@RequiresPermissions("user:list") 对应数据库中code字段来控制controller
        ArrayList<String> pers = new ArrayList<>();
        /*List<Menu> menuList = menuService.findMenuByRoleCode(userToRole.getRoleCode());
        for (Menu per : menuList) {
             if (!ComUtil.isEmpty(per.getCode())) {
                  pers.add(String.valueOf(per.getCode()));
              }
        }*/
        Set<String> permission = new HashSet<>(pers);
        simpleAuthorizationInfo.addStringPermissions(permission);
        return simpleAuthorizationInfo;
    }

    /**
     * 默认使用此方法进行用户名正确与否验证，错误抛出异常即可。
     */
    @Override
    protected AuthenticationInfo doGetAuthenticationInfo(AuthenticationToken auth) throws UnauthorizedException {
        if (userService == null) {
            this.userService = SpringContextBeanService.getBean(IUserService.class);
        }
        if (adminService == null) {
            this.adminService = SpringContextBeanService.getBean(IAdminInfoService.class);
        }
        String token = (String) auth.getCredentials();
        // checked on a @Pass URL too: a token there was taken as it was, and JWTFilter took the user out of it (anyone
        // could be any admin on /admin/admin/save), docs/Portal安全与性能改造说明.md S11
        // 解密获得username，用于和数据库进行对比
        String userNo = JWTUtil.getUserNo(token);
        if (userNo == null) {
            throw new UnauthorizedException("token invalid");
        }
        
        HttpServletRequest request = ((ServletRequestAttributes) RequestContextHolder.getRequestAttributes()).getRequest();

    	String requestURL = request.getRequestURL().toString();
        AdminInfo admin = null;
        UserInfo user = null;
        String username = null;
        // a client user under /client/, an admin anywhere else (no user was looked up for /resource and the like, S11)
        if (requestURL.indexOf("/client/") > 0){
        	user = userService.selectById(userNo);
        	username = user == null ? null : user.getUsername();
        }else {
        	admin = adminService.selectById(userNo);
        	username = admin == null ? null : admin.getUsername();
        }
                
        if (username == null) {
            throw new UnauthorizedException("User didn't existed!");
        }
        if (!JWTUtil.verify(token, userNo, username)) {
            throw new UnauthorizedException("Username or password error");
        }
        return new SimpleAuthenticationInfo(token, token, this.getName());
    }
}
