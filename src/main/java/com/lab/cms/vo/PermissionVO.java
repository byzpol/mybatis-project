package com.lab.cms.vo;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 权限（菜单/按钮/接口）视图对象，同时充当树节点。
 *
 * <p>{@code children} 让同一个类既能表达扁平列表，也能表达树：
 * 菜单树靠它递归渲染，授权面板靠它三级勾选。
 */
@Data
public class PermissionVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;
    private String permissionCode;
    private String permissionName;
    /** 类型：1=菜单 2=按钮 3=接口 */
    private Integer permType;
    private String permTypeDesc;
    private Long parentId;
    private String path;
    private String httpMethod;
    private String icon;
    private Integer sort;
    private Integer status;

    /** 子节点（树形结构用；扁平返回时为 null） */
    private List<PermissionVO> children;
}
