package com.lab.cms.dto;

import lombok.Data;

import javax.validation.constraints.NotNull;
import java.io.Serializable;

/**
 * 分类启用 / 停用<b>申请</b>入参。
 *
 * <p>来源：B 的 {@code com.cms.dto.CategoryStatusDTO}，阶段 3-F 并入。
 *
 * <h3>⚠️ 这是一次<b>同名不同构</b>的替换</h3>
 * <p>本类在阶段 3-F 之前是 A 的形状：{@code {status}}（2 / 4），
 * 配合 {@code PUT /{id}/status} <b>直接改状态</b>。
 * B 的形状是 {@code {id, changeType}}（3 启用 / 4 停用），配合
 * {@code POST /status} <b>提交审批申请</b>。
 * <p>两个字段都保留了 B 的写法：{@code changeType} 而不是 {@code status}，
 * 因为它的取值域是 {@code ChangeTypeEnum}（1 新增 / 2 编辑 / 3 启用 / 4 停用 / 5 删除），
 * <b>不是</b> {@code CategoryStatusEnum}（0~4）。叫 {@code status} 会让人拿 2 当"启用"传进来。
 *
 * <h3>⚠️ {@code id} 在 body 里而不是路径上</h3>
 * <p>{@code POST /categories/status} 没有 {@code {id}} 段。B 的原始设计如此，
 * 保持它：这个端点表达的是"提交一次变更申请"，申请单本身是资源，
 * 被申请的分类只是它的一个字段。
 * <p>（对比 {@code PUT /categories/{id}}：那个表达的是"这个分类的目标状态"，
 * 分类才是资源，所以 id 在路径上。两个端点的 URL 形状差异是有含义的。）
 *
 * <h3>为什么不做 {@code @Min/@Max}</h3>
 * <p>3 和 4 不连续，用范围注解会把 1/2/5 也放进来。改为 Service 里做白名单判断，
 * 报错信息能直接说"启停申请只接受 3 或 4，当前传入：2"，比"状态值必须在 0~4 之间"有用。
 */
@Data
public class CategoryStatusDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 分类 ID。 */
    @NotNull(message = "分类ID不能为空")
    private Long id;

    /**
     * 变更类型：<b>3 启用 / 4 停用</b>（见 {@code ChangeTypeEnum}）。
     * <p>⚠️ 不是 {@code CategoryStatusEnum} 的 2/4 —— 传 2 会被拒绝并提示。
     */
    @NotNull(message = "变更类型不能为空")
    private Integer changeType;
}
