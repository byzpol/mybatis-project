package com.cms.enums;

import lombok.Getter;

/**
 * 分类变更类型枚举（对应 cms_category_audit_log.change_type）。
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
}
