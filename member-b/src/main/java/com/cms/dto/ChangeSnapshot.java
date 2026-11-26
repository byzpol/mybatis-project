package com.cms.dto;

import com.cms.entity.Category;
import lombok.Data;

import java.io.Serializable;

/**
 * 分类变更快照（前后值）。
 *
 * <p>序列化为 JSON 存入 cms_category_audit_log.change_snapshot：
 * before 为变更前分类，after 为待生效分类；新增时 before 为空，
 * 删除时 after 为空。审批通过据此执行，驳回据此恢复。</p>
 */
@Data
public class ChangeSnapshot implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 变更前分类，新增时为 null */
    private Category before;

    /** 待生效分类，删除时为 null */
    private Category after;
}
