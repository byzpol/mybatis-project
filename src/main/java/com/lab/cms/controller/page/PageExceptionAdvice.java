package com.lab.cms.controller.page;

import com.lab.cms.common.exception.BusinessException;
import com.lab.cms.common.exception.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;

import javax.servlet.http.HttpServletResponse;

/**
 * 页面异常处理器（只作用于 {@code controller.page} 包）。
 *
 * <p><b>为什么必须有这个类</b></p>
 * <p>项目原有的 {@code GlobalExceptionHandler} 是 {@code @RestControllerAdvice}，
 * 它把所有异常转成 <b>JSON</b> 返回 —— 这对 {@code /api/**} 接口是正确的，
 * 但对浏览器访问的页面是灾难：用户点了一个没权限的按钮，
 * 屏幕上出现的是一段 {@code {"code":403,"message":"没有该操作权限"}} 的原始 JSON。
 *
 * <p>所以这里补一个只在页面包生效的 advice，把异常翻译成<b>错误页面</b>：
 * <pre>
 *   BusinessException(403)  → error/403.jsp   没有权限
 *   BusinessException(其他) → error/biz.jsp   业务规则不满足（带具体原因 + 返回按钮）
 *   其他任何异常            → error/500.jsp   系统错误（带日志，不暴露堆栈给用户）
 * </pre>
 *
 * <p><b>⚠️ 为什么用 basePackages 限定，而不是全局</b></p>
 * <p>若不加限定，这个 advice 会和 {@code GlobalExceptionHandler} 抢所有异常，
 * 包括 {@code /api/**} 的接口异常 —— 接口就会返回 HTML 错误页，
 * 前端 {@code JSON.parse} 直接抛异常，联调彻底失败。
 * <p>{@code basePackages = "com.lab.cms.controller.page"} 让 Spring 只在
 * "由该包下的 Controller 抛出的异常"上使用本类，接口侧的 Controller
 * （{@code com.lab.cms.controller} 包）不受影响。
 *
 * <p><b>⚠️ 为什么 @Order 要设成最高优先级</b></p>
 * <p>两个 advice 都能处理 {@code BusinessException} 时，
 * {@code ExceptionHandlerExceptionResolver} 按 advice 的 Order 从小到大试，
 * 第一个能处理该异常类型的就赢。不设 Order 时默认 {@code LOWEST_PRECEDENCE}，
 * 会输给同样默认值的 {@code GlobalExceptionHandler}（先注册者胜），
 * 结果页面又变回 JSON。
 * 设 {@code HIGHEST_PRECEDENCE} 明确表达"页面优先"。
 *
 * <p><b>⚠️ 本类要被 SpringMVC 子容器扫到</b></p>
 * <p>{@code SpringMvcConfig} 的 {@code @ComponentScan} 只扫 {@code @Controller}
 * （{@code useDefaultFilters = false}），{@code @ControllerAdvice} 不会被扫进来。
 * 因此在 {@code SpringMvcConfig} 的 {@code @Import} 里显式导入了本类 ——
 * 这与已有的 {@code WebLogAspect} / {@code PermissionAspect} 是同一处理方式。
 */
@ControllerAdvice(basePackages = "com.lab.cms.controller.page")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class PageExceptionAdvice {

    private static final Logger log = LoggerFactory.getLogger(PageExceptionAdvice.class);

    /**
     * 业务异常 → 403 页 或 业务提示页。
     *
     * <p>⚠️ HTTP 状态码要跟着改：403 必须真的返回 403，
     * 否则浏览器、监控、以及答辩时 F12 看到的都是 200，
     * "这个页面到底有没有做权限控制"就说不清了。
     */
    @ExceptionHandler(BusinessException.class)
    public String handleBusiness(BusinessException e, Model model, HttpServletResponse response) {
        log.warn("页面业务异常：code={}, message={}", e.getCode(), e.getMessage());

        // 未登录：拦截器已经处理过一次（302），能走到这里说明 Session 在使用中过期了
        if (ErrorCode.UNAUTHORIZED.getCode().equals(e.getCode())) {
            return "redirect:/login";
        }

        if (ErrorCode.FORBIDDEN.getCode().equals(e.getCode())) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            model.addAttribute("errorMessage", e.getMessage());
            return "error/403";
        }

        model.addAttribute("errorCode", e.getCode());
        model.addAttribute("errorMessage", e.getMessage());
        return "error/biz";
    }

    /**
     * 兜底：任何未预期的异常 → 500 页。
     *
     * <p>⚠️ 堆栈只写日志，<b>绝不</b>放进 Model 传给页面 ——
     * 页面上出现 {@code java.sql.SQLException: Table 'cms_db.xxx' doesn't exist}
     * 这类信息，等于把数据库结构告诉了访问者。
     */
    @ExceptionHandler(Exception.class)
    public String handleOther(Exception e, Model model, HttpServletResponse response) {
        log.error("页面请求发生未预期异常", e);
        response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        model.addAttribute("errorMessage", "系统内部错误，请联系管理员");
        return "error/500";
    }
}
