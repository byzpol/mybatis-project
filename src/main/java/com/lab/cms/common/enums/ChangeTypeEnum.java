package com.lab.cms.common.enums;

import lombok.Getter;

/**
 * 分类变更类型枚举（对应 {@code cms_category_audit_log.change_type}）。
 *
 * <p>来源：B 的 {@code com.cms.enums.ChangeTypeEnum}，迁包而来。
 *
 * <h3>⚠️ 取值与建表注释不一致，以<b>本枚举</b>为准</h3>
 * <p>{@code 01-schema.sql} 里 {@code change_type} 的注释写的是
 * "1=新增 2=编辑 3=启停用 4=删除"（4 种），而 B 的代码是 5 种
 * （启用、停用分开记）。两处必须统一，否则审批时
 * {@code ChangeTypeEnum.getByCode(4)} 会把"删除"错认成"停用"——
 * <b>这是会把分类误删/误停的级别</b>。
 *
 * <p>取舍：<b>以 B 的代码为准（5 种）</b>，改的只是 DDL 与库里的注释文字（零数据风险，
 * 该表当时是 0 行）。为什么不是反过来改代码：
 * <ol>
 *   <li>启停用合并成一种后，{@code approve()} 里就没法判断"这次申请是要开还是要关"，
 *       必须再去快照里翻 {@code after.status} —— 多一次推断就多一个出错点；</li>
 *   <li>B 的 {@code approve/reject} 两处 switch 都按 5 种写，改代码要动 B 的核心逻辑，
 *       违背"B 尽量不大改"。</li>
 * </ol>
 *
 * <p>⚠️ 将来若有人从"表注释"反推代码，会再次踩这个坑 ——
 * 所以注释已经同步改过，两边现在是同一套说法。
 */
@Getter
public enum ChangeTypeEnum {

    CREATE(1, "新增"),
    UPDATE(2, "编辑"),
    ENABLE(3, "启用"),
    DISABLE(4, "停用"),
    DELETE(5, "删除");

    /** 数据库存储值 */
    private final Integer code;

    /** 中文描述 */
    private final String desc;

    ChangeTypeEnum(Integer code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    /**
     * 按 code 解析枚举。
     *
     * @param code 数据库类型值
     * @return 对应枚举；code 为空或无匹配时返回 null
     */
    public static ChangeTypeEnum getByCode(Integer code) {
        if (code == null) {
            return null;
        }
        for (ChangeTypeEnum e : values()) {
            if (e.code.equals(code)) {
                return e;
            }
        }
        return null;
    }

    /**
     * 中文描述；未知 code 返回"未知"而不是 null。
     * <p>列表页要直接展示，返回 null 会让前端显示 "null"。
     */
    public static String descOf(Integer code) {
        ChangeTypeEnum e = getByCode(code);
        return e == null ? "未知" : e.getDesc();
    }
}
