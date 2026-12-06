package com.lab.cms.dto;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Size;
import java.io.Serializable;

/**
 * 管理员重置他人密码入参（不需要原密码，但需要 {@code system:user:resetPwd} 权限）。
 */
@Data
public class PasswordResetDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotBlank(message = "新密码不能为空")
    @Size(min = 8, max = 32, message = "新密码长度必须在 8~32 之间")
    private String newPassword;
}
