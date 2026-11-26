package com.cms.dto;

import lombok.Data;

import java.io.Serializable;

/**
 * 分类多维筛选查询 DTO。
 *
 * <p>所有条件均为可选，为空则不参与拼接；默认按层级、排序号、ID 排序，
 * 支持后台分类列表的组合查询。</p>
 */
@Data
public class CategoryQueryDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 分类名称（模糊匹配） */
    private String categoryName;

    /** 分类编码（模糊匹配） */
    private String categoryCode;

    /** 状态筛选 */
    private Integer status;

    /** 层级筛选 */
    private Integer level;

    /** 父级筛选 */
    private Long parentId;
}
