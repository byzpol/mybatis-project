package com.lab.cms.controller.page;

import com.lab.cms.common.constant.LoginUser;
import com.lab.cms.common.constant.SessionConstant;
import com.lab.cms.common.exception.BusinessException;
import com.lab.cms.dto.LoginDTO;
import com.lab.cms.service.AuthService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpSession;

/**
 * 认证页面控制器（服务端渲染）。
 *
 * <p>负责三个页面级入口：登录页展示、登录表单提交、退出登录。
 * 对应的 JSON 接口 {@code /api/v1/auth/*} 由 {@code AuthController} 保留，
 * 两者共用同一个 {@link AuthService} —— 业务逻辑只有一份，
 * 页面与接口只是"入口形态"不同，不是两套实现。
 *
 * <p><b>为什么登录失败不跳错误页，而是回显在登录页</b></p>
 * <p>登录失败是高频、可预期的操作（输错密码），
 * 跳到独立错误页会让用户必须点"返回"才能重试。
 * 直接把提示渲染回登录页，输入框保留已填的用户名，
 * 用户只需要改密码 —— 这是表单类页面的通用做法。
 *
 * <p><b>⚠️ 为什么本类的 {@code @PostMapping("/login")} 不用 {@code @Valid}</b></p>
 * <p>{@code @Valid} 校验失败会抛 {@code MethodArgumentNotValidException}，
 * 而全局处理器 {@code GlobalExceptionHandler} 是 {@code @RestControllerAdvice}，
 * 会把异常转成 JSON 返回 —— 用户在浏览器里看到的是一段 JSON，
 * 而不是"密码不能为空"的红色提示。
 * 因此页面表单的参数校验在这里手写，失败时塞进 Model 返回视图。
 * 接口侧（{@code /api/v1/auth/login}）仍然用 {@code @Valid} + JSON 错误体，两者互不影响。
 */
@Controller
public class AuthPageController {

    @Autowired
    private AuthService authService;

    /**
     * 展示登录页。
     *
     * <p>已登录用户直接送回首页：否则登录后再点浏览器"后退"回到登录页，
     * 会看到一个"已经登录却还在让你登录"的怪异界面。
     */
    @GetMapping("/login")
    public String loginPage(HttpSession session) {
        if (session.getAttribute(SessionConstant.LOGIN_USER) instanceof LoginUser) {
            return "redirect:/";
        }
        return "login/login";
    }

    /**
     * 处理登录表单提交。
     *
     * <p>表单以 {@code application/x-www-form-urlencoded} 提交，
     * 由 SpringMVC 的 {@code @RequestParam} 直接绑定，不经过 Jackson。
     *
     * @param username 用户名（回显用）
     * @param password 明文密码（只在内存中比对，不落日志）
     */
    @PostMapping("/login")
    public String doLogin(@RequestParam("username") String username,
                          @RequestParam("password") String password,
                          HttpServletRequest request,
                          Model model) {
        // 手写非空校验：理由见类注释
        if (username == null || username.trim().isEmpty()
                || password == null || password.isEmpty()) {
            model.addAttribute("error", "用户名和密码不能为空");
            model.addAttribute("username", username);
            return "login/login";
        }

        try {
            LoginDTO dto = new LoginDTO();
            dto.setUsername(username.trim());
            dto.setPassword(password);

            // 复用与 JSON 接口完全相同的登录逻辑：
            // 查用户 → 校验状态 → BCrypt 比对 → 写 Session → 记登录日志
            authService.login(dto, request);
            return "redirect:/";

        } catch (BusinessException e) {
            // 业务异常（用户名或密码错误 / 账号被禁用）→ 回显在登录页
            model.addAttribute("error", e.getMessage());
            model.addAttribute("username", username);
            return "login/login";
        }
    }

    /**
     * 退出登录。
     *
     * <p>用 GET 而不是 POST：退出是"幂等且无副作用"的操作
     * （重复点两次结果一样，都是清 Session），
     * 允许直接用链接跳转，页面上不必为它写一个表单。
     *
     * <p>⚠️ 严格的安全规范要求"改变状态的操作必须用 POST"（防 CSRF）。
     * 退出的 CSRF 危害仅限于"强制用户下线"，风险等级低，
     * 课程项目接受这个取舍。生产系统应改为 POST + CSRF Token。
     */
    @GetMapping("/logout")
    public String logout(HttpServletRequest request) {
        authService.logout(request);
        return "redirect:/login";
    }
}
