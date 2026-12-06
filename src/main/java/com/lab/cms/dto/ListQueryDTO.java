package com.lab.cms.dto;

import lombok.Data;

import java.io.Serializable;

/**
 * 权限/部门列表查询入参（数据量小，不分页，只做条件过滤）。
 */
@Data
public class ListQueryDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 关键字：权限名/编码、部门名，模糊匹配 */
    private String keyword;

    /** 权限类型：1=菜单 2=按钮 3=接口（仅权限列表用） */
    private Integer permType;

    /** 状态：0=停用 1=启用 */
    private Integer status;
}
