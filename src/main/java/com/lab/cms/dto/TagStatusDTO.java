package com.lab.cms.dto;

import lombok.Data;

import javax.validation.constraints.NotNull;
import java.io.Serializable;

/**
 * 标签启用 / 停用入参。
 *
 * <p>来源：B 的 {@code com.cms.dto.TagStatusDTO}，阶段 3-F 并入。
 *
 * <h3>⚠️ {@code status} 是 <b>0 停用 / 1 启用</b>（2 态）</h3>
 * <p>和 {@link CategoryStatusDTO} 完全不是一套：分类那个的 {@code changeType}
 * 取 {@code ChangeTypeEnum}（3 启用 / 4 停用），分类状态本身是 5 态。
 * 两个类一个叫 {@code StatusDTO}、一个也带 status，但取值域不同 ——
 * 这是合并里最容易写错的一处，所以两边都写死了"只接受哪两个值"。
 *
 * <h3>⚠️ 为什么同名的 {@code status} 字段在标签这里是对的</h3>
 * <p>标签状态就是"开 / 关"两个值，{@code status} 直接表达目标状态，没有歧义。
 * 分类之所以用 {@code changeType}，是因为它的 5 态里 {@code 1} 是"待审批"，
 * 直接叫 {@code status} 会让 {@code 2}（已启用）和 {@code 3}（启用操作）
 * 这种错位被掩盖。
 *
 * <h3>与 {@code TagSaveDTO} 的分工</h3>
 * <p>{@code TagSaveDTO} 刻意不含 {@code status}（新建一律启用）。
 * 停用是独立动作、独立端点、独立操作日志 —— 这样"建一个停用的标签"
 * 在 API 上不可表达，少一种状态组合要测。
 */
@Data
public class TagStatusDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 标签 ID。 */
    @NotNull(message = "标签ID不能为空")
    private Long id;

    /**
     * 目标状态：<b>0 停用 / 1 启用</b>。
     * <p>⚠️ 不做 {@code @Min/@Max}：0 和 1 连续，范围注解等价于"非空且合法"，
     * 但报错信息会变成"状态值必须在 0~1 之间"，不如 Service 里的
     * "标签状态只接受 0（停用）或 1（启用），当前传入：2"。
     */
    @NotNull(message = "状态不能为空")
    private Integer status;
}
