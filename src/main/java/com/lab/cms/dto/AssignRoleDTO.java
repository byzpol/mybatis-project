package com.lab.cms.dto;

import lombok.Data;

import javax.validation.constraints.NotNull;
import java.io.Serializable;
import java.util.List;

/**
 * 分配角色入参。
 *
 * <p>语义是"全量覆盖"：传什么就是什么，传空数组即清空该用户的全部角色。
 * 不用"增量 add/remove"两个接口，是因为前端勾选框天然表达全量，
 * 且一次覆盖天然幂等（重复提交结果一致）。
 */
@Data
public class AssignRoleDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotNull(message = "角色列表不能为 null（清空请传空数组）")
    private List<Long> roleIds;
}
