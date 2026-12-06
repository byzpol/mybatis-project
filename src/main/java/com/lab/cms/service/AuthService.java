package com.lab.cms.service;

import com.lab.cms.common.constant.LoginUser;
import com.lab.cms.dto.LoginDTO;
import com.lab.cms.dto.PasswordChangeDTO;
import com.lab.cms.dto.RegisterDTO;
import com.lab.cms.vo.CurrentUserVO;
import com.lab.cms.vo.LoginVO;

import javax.servlet.http.HttpServletRequest;

/**
 * 认证服务（公共基础设施：注册 / 登录 / 退出 / 当前用户 / 改密）。
 *
 * <p>四个业务域共用这套接口。虽然任务书把它列在"公共基础设施"里不计入 C 的模块分，
 * 但它是本域其他功能的入口（没有登录态就无法演示越权拦截），所以完整实现了。
 */
public interface AuthService {

    /** 登录，成功后写入 Session 并返回用户与权限集 */
    LoginVO login(LoginDTO dto, HttpServletRequest request);

    /** 退出：销毁 Session（不是 removeAttribute，防会话固定攻击） */
    void logout(HttpServletRequest request);

    /** 注册：创建账号并分配默认角色（ROLE_AUTHOR） */
    LoginVO register(RegisterDTO dto);

    /** 当前登录用户 + 菜单树 */
    CurrentUserVO currentUser(LoginUser user);

    /** 自助修改密码 */
    void changePassword(LoginUser user, PasswordChangeDTO dto);

    /** 用户名是否可用（注册页实时校验，免登录） */
    boolean isUsernameAvailable(String username);
}
