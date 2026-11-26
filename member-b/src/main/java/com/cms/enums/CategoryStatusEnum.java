package com.cms.enums;

import lombok.Getter;

/**
 * 分类状态枚举（对应 cms_category.status）。
 *
 * <p>状态机：草稿 / 待审批 / 已启用 / 已驳回 / 已停用。
 * 实体中以 Integer 存储 code，业务层通过本枚举做语义判断与转换。</p>
 */
@Getter
public enum CategoryStatusEnum {

    DRAFT(0, "草稿"),
    PENDING(1, "待审批"),
    ENABLED(2, "已启用"),
    REJECTED(3, "已驳回"),
    DISABLED(4, "已停用");

    /** 数据库存储值 */
    private final Integer code;

    /** 中文描述 */
    private final String desc;

    CategoryStatusEnum(Integer code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    /**
     * 按 code 解析枚举。
     *
     * @param code 数据库状态值
     * @return 对应枚举；code 为空或无匹配时返回 null
     */
    public static CategoryStatusEnum getByCode(Integer code) {
        if (code == null) {
            return null;
        }
        for (CategoryStatusEnum e : values()) {
            if (e.code.equals(code)) {
                return e;
            }
        }
        return null;
    }
}
