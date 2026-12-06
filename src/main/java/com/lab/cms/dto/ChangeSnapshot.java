package com.lab.cms.dto;

import com.lab.cms.entity.CmsCategory;
import lombok.Data;

import java.io.Serializable;

/**
 * 分类变更快照（变更前 / 待生效）。
 *
 * <p>来源：B 的 {@code com.cms.dto.ChangeSnapshot}，迁包并把 {@code Category}
 * 换成合并后的 {@link CmsCategory}（同名同义的类只能留一个）。
 *
 * <h3>它在审批流里的位置</h3>
 * <p>申请人提交变更时，<b>不直接改 {@code cms_category}</b>，而是把
 * "改之前长什么样、改之后该长什么样"序列化成 JSON 存进
 * {@code cms_category_audit_log.change_snapshot}。审批通过时按 {@code after} 落地，
 * 驳回时按 {@code before} 恢复。
 *
 * <h3>为什么用"快照"而不是"再查一次库"</h3>
 * <p>审批可能隔几个小时才发生。这期间分类可能被别人改过 ——
 * 若审批时现查库，批下去的就是"最新值 + 我的改动"的混合物，
 * 与申请人提交时看到的完全不是一回事，出了错也说不清谁改的。
 * 快照把"申请人当时看到的世界"固定下来，审批的就是那一份。
 *
 * <h3>三种变更类型的空值约定</h3>
 * <pre>
 *   CREATE : before = null      after = 新建的分类（status=待审批）
 *   UPDATE : before = 原值       after = 目标值
 *   DELETE : before = 原值       after = null
 * </pre>
 */
@Data
public class ChangeSnapshot implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 变更前分类，新增时为 {@code null} */
    private CmsCategory before;

    /** 待生效分类，删除时为 {@code null} */
    private CmsCategory after;
}
