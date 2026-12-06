package com.lab.cms.controller;

import com.lab.cms.annotation.CurrentUser;
import com.lab.cms.annotation.OperLog;
import com.lab.cms.common.constant.LoginUser;
import com.lab.cms.common.enums.OperType;
import com.lab.cms.common.result.Result;
import com.lab.cms.dto.LoginDTO;
import com.lab.cms.dto.PasswordChangeDTO;
import com.lab.cms.dto.RegisterDTO;
import com.lab.cms.service.AuthService;
import com.lab.cms.vo.CurrentUserVO;
import com.lab.cms.vo.LoginVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import javax.validation.Valid;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 认证接口：注册 / 登录 / 退出 / 当前用户 / 改密 / 用户名可用性。
 *
 * <p>这四个接口由四个业务域共用（公共基础设施），因此放在本域实现。
 * 除 {@code /login}、{@code /register}、{@code /check-username} 外都需要登录态。
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    @Autowired
    private AuthService authService;

    /**
     * 注册。
     * <p>{@code @OperLog(saveParams = false)}：入参含明文密码，绝不能进日志表。
     */
    @PostMapping("/register")
    @OperLog(module = "认证", type = OperType.CREATE, desc = "用户注册", saveParams = false)
    public Result<LoginVO> register(@Valid @RequestBody RegisterDTO dto) {
        LoginVO vo = authService.register(dto);
        return Result.success("注册成功，请使用新账号登录", vo);
    }

    /**
     * 登录。
     * <p>成功后 Session 里写入登录用户，响应带 Cookie（JSESSIONID）。
     */
    @PostMapping("/login")
    public Result<LoginVO> login(@Valid @RequestBody LoginDTO dto, HttpServletRequest request) {
        LoginVO vo = authService.login(dto, request);
        return Result.success("登录成功", vo);
    }

    /** 退出：销毁 Session，并按用户失效鉴权缓存 */
    @PostMapping("/logout")
    public Result<Void> logout(HttpServletRequest request) {
        authService.logout(request);
        return Result.success("已退出登录", null);
    }

    /**
     * 主工程前端约定的路径：{@code GET /api/v1/auth/me}。
     *
     * <p>与 {@code /current} 同一实现。合并到主工程时这条路径必须保留——
     * 主工程前端（F02 axios 封装）刷新页面就是打这个口子恢复用户态，
     * 换了路径前端会静默拿不到权限集，菜单全空。
     */
    @GetMapping("/me")
    public Result<CurrentUserVO> me(@CurrentUser LoginUser user) {
        return Result.success(authService.currentUser(user));
    }
    /** 当前登录用户 + 角色 + 权限集 + 菜单树（前端刷新页面后重建状态用） */
    @GetMapping("/current")
    public Result<CurrentUserVO> current(@CurrentUser LoginUser user) {
        return Result.success(authService.currentUser(user));
    }

    /** 自助修改密码 */
    @PutMapping("/password")
    @OperLog(module = "认证", type = OperType.UPDATE, desc = "修改本人密码", saveParams = false)
    public Result<Void> changePassword(@CurrentUser LoginUser user,
                                       @Valid @RequestBody PasswordChangeDTO dto) {
        authService.changePassword(user, dto);
        return Result.success("密码修改成功，请重新登录", null);
    }

    /** 用户名可用性（注册页实时校验，免登录） */
    @GetMapping("/check-username")
    public Result<Map<String, Object>> checkUsername(@RequestParam("username") String username) {
        boolean available = authService.isUsernameAvailable(username);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("username", username);
        data.put("available", available);
        return Result.success(available ? "用户名可用" : "用户名已被占用", data);
    }
}
