package com.lab.cms.dto;

import lombok.Data;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Size;
import java.io.Serializable;
import java.util.List;

/**
 * 提交申请入参（角色申请 / 权限变更 / 权限回收三类共用一个 DTO）。
 *
 * <p>用同一个 DTO 是因为三类工单的"申请动作"字段高度重合，
 * 差异只在 {@code applyType} 与"带哪个清单"：
 * <ul>
 *   <li>角色申请（1）：{@code targetRoleId}（也可用 {@code roleIds} 一次申多个）</li>
 *   <li>权限变更（2）：{@code targetRoleId} + {@code permissionIds}（目标角色的新权限清单）</li>
 *   <li>权限回收（3）：{@code targetUserId} + {@code roleIds}（要收回的角色）</li>
 * </ul>
 * Service 里按类型分别校验，校验不通过直接 400，不做"猜你想干什么"。
 */
@Data
public class ApplySubmitDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 类型：1=角色申请 2=权限变更 3=权限回收 */
    @NotNull(message = "申请类型不能为空")
    @Min(value = 1, message = "申请类型取值为 1~4")
    @Max(value = 4, message = "申请类型取值为 1~4")
    private Integer applyType;

    /** 目标用户ID（回收时必填；角色申请缺省=申请人自己） */
    private Long targetUserId;

    /** 目标角色ID（角色申请与权限变更是必填） */
    private Long targetRoleId;

    /** 角色申请/回收：角色ID列表 */
    private List<Long> roleIds;

    /** 权限变更：目标角色最终应拥有的权限ID列表 */
    private List<Long> permissionIds;

    /** 临时授权的生效时间（为空表示"审批通过即生效"） */
    @com.fasterxml.jackson.annotation.JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private java.time.LocalDateTime startTime;

    /** 临时授权的到期时间（临时授权必填；为空表示永久授权，走角色申请） */
    @com.fasterxml.jackson.annotation.JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private java.time.LocalDateTime endTime;

    @NotBlank(message = "申请理由不能为空")
    @Size(max = 500, message = "申请理由长度不能超过 500")
    private String reason;
}
