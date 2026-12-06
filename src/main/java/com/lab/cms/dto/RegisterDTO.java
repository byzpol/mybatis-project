package com.lab.cms.dto;

import lombok.Data;

import javax.validation.constraints.Email;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.io.Serializable;

/**
 * 注册入参（公共基础设施：注册 / 登录 / 退出 由四人共用，本域实现）。
 *
 * <h3>校验规则为什么写在这里而不是只写在 Service</h3>
 * <p>DTO 上的 JSR-303 注解由 {@code @Valid} 在进入 Controller 时执行，
 * 失败会被 {@code GlobalExceptionHandler} 统一转成 400 + 逐字段提示。
 * Service 只保留"业务规则"校验（用户名是否已被占用），
 * 两层分工清楚：格式错误 400，业务冲突 409。
 */
@Data
public class RegisterDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotBlank(message = "用户名不能为空")
    @Pattern(regexp = "^[a-zA-Z][a-zA-Z0-9_]{3,19}$",
            message = "用户名必须字母开头，仅含字母/数字/下划线，长度 4~20")
    private String username;

    @NotBlank(message = "密码不能为空")
    @Size(min = 8, max = 32, message = "密码长度必须在 8~32 之间")
    private String password;

    @NotBlank(message = "昵称不能为空")
    @Size(max = 50, message = "昵称长度不能超过 50")
    private String nickname;

    @Pattern(regexp = "^$|^1[3-9]\\d{9}$", message = "手机号格式不正确")
    private String phone;

    @Email(message = "邮箱格式不正确")
    @Size(max = 100, message = "邮箱长度不能超过 100")
    private String email;
}
