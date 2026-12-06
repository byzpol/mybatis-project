package com.lab.cms.dto;

import lombok.Data;

import javax.validation.constraints.Email;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.io.Serializable;
import java.util.List;

/**
 * 修改用户入参。
 *
 * <p>刻意<b>不含</b> {@code username}：登录名是账号身份，改它等于换一个账号，
 * 会让所有审计记录（oper_log、apply 表里的人名）指向失联。
 * 确需改名请走"新建 + 禁用旧账号"，历史可追溯。
 */
@Data
public class UserUpdateDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotBlank(message = "昵称不能为空")
    @Size(max = 50, message = "昵称长度不能超过 50")
    private String nickname;

    @Pattern(regexp = "^$|^1[3-9]\\d{9}$", message = "手机号格式不正确")
    private String phone;

    @Email(message = "邮箱格式不正确")
    @Size(max = 100, message = "邮箱长度不能超过 100")
    private String email;

    private Long deptId;

    /** 状态：0=禁用 1=正常 */
    private Integer status;

    /** 角色ID列表；传 null 表示"不改角色"，传空数组表示"清空角色" */
    private List<Long> roleIds;
}
