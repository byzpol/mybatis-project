package com.cms.common;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableLogic;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 公共字段基类。
 *
 * <p>需要逻辑删除与审计字段的业务表实体继承本类，由 MyBatis-Plus 的
 * MetaObjectHandler 在插入/更新时自动填充，业务代码无需手动 set 这些字段。</p>
 *
 * <ul>
 *   <li>{@code createBy / createTime}：插入时填充</li>
 *   <li>{@code updateBy / updateTime}：插入和更新时都填充</li>
 *   <li>{@code deleted}：逻辑删除标记，配 {@link TableLogic}，查询自动过滤已删除数据</li>
 * </ul>
 */
@Data
public class BaseEntity implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 创建人ID（sys_user.id），插入时自动填充 */
    @TableField(fill = FieldFill.INSERT)
    private Long createBy;

    /** 创建时间，插入时自动填充 */
    @TableField(fill = FieldFill.INSERT)
    private Date createTime;

    /** 更新人ID，插入/更新时自动填充 */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updateBy;

    /** 更新时间，插入/更新时自动填充 */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Date updateTime;

    /** 逻辑删除：0 正常 1 已删除，查询自动拼接 deleted = 0 */
    @TableLogic
    @TableField(fill = FieldFill.INSERT)
    private Integer deleted;
}
