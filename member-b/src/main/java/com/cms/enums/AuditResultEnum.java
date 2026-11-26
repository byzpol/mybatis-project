package com.cms.enums;

import lombok.Getter;

/**
 * 审批结论枚举（对应 cms_category_audit_log.audit_result）。
 */
@Getter
public enum AuditResultEnum {

    PENDING(0, "待审批"),
    APPROVED(1, "通过"),
    REJECTED(2, "驳回");

    /** 数据库存储值 */
    private final Integer code;

    /** 中文描述 */
    private final String desc;

    AuditResultEnum(Integer code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    /**
     * 按 code 解析枚举。
     *
     * @param code 数据库结论值
     * @return 对应枚举；code 为空或无匹配时返回 null
     */
    public static AuditResultEnum getByCode(Integer code) {
        if (code == null) {
            return null;
        }
        for (AuditResultEnum e : values()) {
            if (e.code.equals(code)) {
                return e;
            }
        }
        return null;
    }
}
