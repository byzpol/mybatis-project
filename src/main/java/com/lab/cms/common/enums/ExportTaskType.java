package com.lab.cms.common.enums;

import lombok.Getter;

/**
 * 导出任务类型。
 *
 * <p>每新增一种导出，只需在这里加一个枚举 + 在任务执行器里加一个分支；
 * 任务表、进度、下载、清理都不用改 —— 这是"任务中心"相对"每个导出接口各写一遍"的价值。
 */
@Getter
public enum ExportTaskType {

    /** 用户列表导出（受数据权限约束） */
    USER(1, "用户导出", "users"),

    /** 操作日志导出（需要日志查询权限） */
    OPER_LOG(2, "操作日志导出", "oper-logs");

    private final Integer code;
    private final String desc;

    /** 文件名前缀 */
    private final String filePrefix;

    ExportTaskType(Integer code, String desc, String filePrefix) {
        this.code = code;
        this.desc = desc;
        this.filePrefix = filePrefix;
    }

    public static ExportTaskType of(Integer code) {
        if (code == null) {
            return null;
        }
        for (ExportTaskType t : values()) {
            if (t.code.equals(code)) {
                return t;
            }
        }
        return null;
    }
}
