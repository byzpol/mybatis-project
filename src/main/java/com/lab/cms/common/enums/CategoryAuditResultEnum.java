package com.lab.cms.common.enums;

import lombok.Getter;

/**
 * 分类审批结论枚举（3 态），对应 {@code cms_category_audit_log.audit_result}。
 *
 * <h2>⚠️ 为什么不复用 {@link AuditResultEnum}</h2>
 * <p>合并工程里出现了<b>两个都叫"审核结论"但内容不同</b>的东西：
 * <table border="1">
 *   <tr><th>枚举</th><th>对应列</th><th>取值</th></tr>
 *   <tr><td>{@link AuditResultEnum}（文章域，A/C 已有）</td>
 *       <td>{@code cms_article_audit_log.result}</td><td>1通过 / 2驳回（<b>无 0</b>）</td></tr>
 *   <tr><td>{@code 本枚举}（分类域，来自 B）</td>
 *       <td>{@code cms_category_audit_log.audit_result}</td><td><b>0待审批</b> / 1通过 / 2驳回</td></tr>
 * </table>
 *
 * <p>硬把两者合成一个会出两个问题：
 * <ol>
 *   <li>文章流水表 {@code result} 是 {@code NOT NULL} 且只有 1/2，
 *       多一个 {@code PENDING(0)} 会让人以为文章也能"待审批"，而实际上
 *       "待审核"是 {@code cms_article.status} 的语义，不是流水行的语义；</li>
 *   <li>分类这边<b>必须</b>有 0：{@code pagePending} 就是按
 *       {@code audit_result = 0} 筛的。没有 0 就无法区分"还没人批"和"批过了"。</li>
 * </ol>
 *
 * <p>结论：<b>同名不同义的两个枚举各自保留</b>，名字上靠前缀区分
 * （{@code CategoryAuditResultEnum} vs {@code AuditResultEnum}）。
 * 这正是"一表一权威"的反面用法：同一张表只能有一个口径，
 * 不同表哪怕概念相近也不许共用枚举。
 */
@Getter
public enum CategoryAuditResultEnum {

    /** 待审批：申请已提交，还没人处理；这是"待办列表"的筛选条件 */
    PENDING(0, "待审批", "warning"),

    /** 通过：变更已按快照落地 */
    APPROVED(1, "通过", "success"),

    /** 驳回：变更未生效，需按快照恢复 */
    REJECTED(2, "驳回", "danger");

    /** 数据库存储值 */
    private final Integer code;

    /** 中文描述 */
    private final String desc;

    /** 前端标签颜色（与其它状态枚举保持同一套色名） */
    private final String color;

    CategoryAuditResultEnum(Integer code, String desc, String color) {
        this.code = code;
        this.desc = desc;
        this.color = color;
    }

    /**
     * 按 code 解析；查不到返回 {@code null}。
     */
    public static CategoryAuditResultEnum ofNullable(Integer code) {
        if (code == null) {
            return null;
        }
        for (CategoryAuditResultEnum e : values()) {
            if (e.code.equals(code)) {
                return e;
            }
        }
        return null;
    }

    /**
     * 中文描述；未知 code 返回"未知"，避免前端显示 null。
     */
    public static String descOf(Integer code) {
        CategoryAuditResultEnum e = ofNullable(code);
        return e == null ? "未知" : e.getDesc();
    }

    /**
     * 是否为"待审批"。
     * <p>⚠️ 用 {@code PENDING.getCode().equals(code)} 而不是 {@code code == 0}：
     * 传进来的是 {@code Integer}，用 {@code ==} 比较的是引用，
     * 超过 127 的缓存范围就会失效 —— 这里 0 恰好在缓存内所以"看起来没问题"，
     * 但换个码值就是隐性 bug。
     */
    public static boolean isPending(Integer code) {
        return PENDING.code.equals(code);
    }
}
