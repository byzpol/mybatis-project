package com.lab.cms.vo;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 部门视图对象，同时充当树节点。
 */
@Data
public class DeptVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;
    private Long parentId;
    private String ancestors;
    private String deptName;
    private Integer orderNum;
    private String leader;
    private String phone;
    private String email;
    private Integer status;
    /** 该部门下用户数（列表/删除前校验展示用） */
    private Long userCount;

    private List<DeptVO> children;
}
