package com.lab.cms.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 部门实体，对应表 {@code sys_dept}（扩展表，数据权限的载体）。
 *
 * <h3>为什么需要祖先串 ancestors</h3>
 * <p>"本部门及以下"这种数据范围，如果只存 parent_id，查子树必须递归 N 次。
 * 存一份 {@code "0,100,101"} 的祖先串后，一次 {@code FIND_IN_SET(100, ancestors)}
 * 就能捞出整棵子树 —— 这是若依（RuoYi）等主流后台框架的通用做法，
 * 代价是部门移动时要级联更新子节点的 ancestors（见 {@code DeptServiceImpl#moveChildren}）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_dept")
public class SysDept extends com.lab.cms.base.BaseEntity {

    private static final long serialVersionUID = 1L;

    /** 父部门ID，0=顶级 */
    @TableField("parent_id")
    private Long parentId;

    /** 祖级列表，逗号分隔，如 "0,100,101" */
    @TableField("ancestors")
    private String ancestors;

    /** 部门名称 */
    @TableField("dept_name")
    private String deptName;

    /** 显示顺序 */
    @TableField("order_num")
    private Integer orderNum;

    /** 负责人 */
    @TableField("leader")
    private String leader;

    /** 联系电话 */
    @TableField("phone")
    private String phone;

    /** 邮箱 */
    @TableField("email")
    private String email;

    /** 状态：0=停用 1=启用 */
    @TableField("status")
    private Integer status;
}
