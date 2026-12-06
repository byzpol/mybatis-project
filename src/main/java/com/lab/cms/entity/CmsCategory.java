package com.lab.cms.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.lab.cms.base.BaseEntity;
import com.lab.cms.common.enums.CategoryStatusEnum;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 分类实体，对应表 {@code cms_category}。
 *
 * <h3>⚠️ 合并后本类的字段口径来自 B（分类域），不是 A</h3>
 * <p>A 原来的分类实体是"最小可用"设计：只有 {@code categoryName / level / sort /
 * description / status(2态) / audit_status}，只为满足文章列表"按 id 取分类名"。
 * B 的分类域接管这张表后，字段变成
 * {@code categoryCode / categoryName / parentId / level / sortNo / status(5态) / isLeaf / description}。
 *
 * <p><b>两个关键变化</b>：
 * <ol>
 *   <li>{@code sort} → {@code sortNo}（库表列 {@code sort_no}）。
 *       沿用旧名会在运行时报 {@code Unknown column 'sort'}，
 *       而编译期完全看不出来。</li>
 *   <li>{@code audit_status} <b>整列取消</b>。审批语义并进了 {@code status} 的 5 态
 *       （{@link CategoryStatusEnum#PENDING} / {@link CategoryStatusEnum#REJECTED}），
 *       不再是"启用状态 + 审批状态"两个正交字段 —— 两个字段会让"已停用且待审批"
 *       这种矛盾组合变得可以表达。</li>
 * </ol>
 *
 * <h3>为什么继承 BaseEntity</h3>
 * <p>{@code cms_category} 带齐了
 * {@code create_by / create_time / update_by / update_time / deleted} 五列，
 * 直接继承。这与 {@link CmsArticleVersion} 不继承形成对照。
 *
 * <h3>⚠️ 库表列名是 {@code category_name} 不是 {@code name}</h3>
 * <p>这是本项目记录过的一处"想当然"陷阱：{@code sys_user} 用 {@code nickname}、
 * {@code cms_tag} 用 {@code tag_name}，很容易顺手把分类写成 {@code name}。
 * 写错不会报编译错，只会在运行时报 {@code Unknown column 'name'}。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("cms_category")
public class CmsCategory extends BaseEntity {

    private static final long serialVersionUID = 1L;

    /** 父分类 ID，一级分类为 0。 */
    @TableField("parent_id")
    private Long parentId;

    /**
     * 分类编码，业务唯一，便于跨系统对接（库表 {@code category_code VARCHAR(50)}）。
     *
     * <p>⚠️ 与 {@code id} 的分工：{@code id} 是库内自增主键，导入导出、跨环境迁移时会变；
     * {@code categoryCode} 是给人看、给外部系统引用的稳定标识（如 {@code TECH_BE}）。
     * 已有数据都要有值，新建时不传则由 Service 自动生成。
     */
    @TableField("category_code")
    private String categoryCode;

    /** 分类名称（库表列名 {@code category_name}）。 */
    @TableField("category_name")
    private String categoryName;

    /** 层级：1 一级 / 2 二级 / 3 三级（库表上限 3，B 的分类域按 3 级设计）。 */
    @TableField("level")
    private Integer level;

    /**
     * 同级排序号，越小越靠前（库表列 {@code sort_no}）。
     * <p>⚠️ 不是 {@code sort} —— 沿用它会在运行时报 {@code Unknown column}。
     */
    @TableField("sort_no")
    private Integer sortNo;

    /**
     * 状态：0 草稿 / 1 待审批 / 2 已启用 / 3 已驳回 / 4 已停用。
     *
     * <p>⚠️ <b>本字段是本次合并最危险的语义变更点</b>：
     * A 原来是 {@code 0=停用 / 1=启用} 两态，改成 5 态后 {@code 1} 的含义
     * 从"启用"变成"待审批"。所有 {@code status == 1} 的旧判断必须改为
     * {@link CategoryStatusEnum#isEnabled(Integer)}，否则不报错、只是查不到数据。
     *
     * @see CategoryStatusEnum
     */
    @TableField("status")
    private Integer status;

    /**
     * 是否末级：0 否 / 1 是。
     * <p>业务约定文章原则上只挂末级分类；本字段由 Service 在增删子分类时维护。
     * <p>用 {@code Integer} 而不是 {@code Boolean}：与 B 的原始实体保持一致，
     * B 的业务代码里有 {@code setIsLeaf(0/1)} 的直接调用，改类型会连带改业务代码。
     */
    @TableField("is_leaf")
    private Integer isLeaf;

    /** 分类描述。 */
    @TableField("description")
    private String description;
}
