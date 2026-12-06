package com.lab.cms.vo;

import lombok.Data;

import java.io.Serializable;

/**
 * "用户 → 角色名" 的联表结果（一页用户只查一次，避免 N+1）。
 */
@Data
public class UserRolePairVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long userId;

    /** 角色名，逗号分隔 */
    private String roleNames;
}
