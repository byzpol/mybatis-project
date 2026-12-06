package com.lab.cms.vo;

import lombok.Data;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 批量导入结果。
 *
 * <h3>为什么不是"成功返回 200 / 失败返回 400"</h3>
 * <p>导入是<b>逐行</b>操作：100 行里 97 行成功、3 行失败是很正常的结果。
 * 若因 3 行失败整体返回 400，用户不知道该改哪一行；若整体成功又掩盖了失败。
 * 因此统一返回"成功了哪些、失败的是第几行、为什么"，前端直接渲染成表格。
 */
@Data
public class UserImportResultVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 解析出的数据行数（不含表头、不含空行） */
    private Integer total;

    /** 成功条数 */
    private Integer success;

    /** 失败条数 */
    private Integer failed;

    /** 失败明细（成功时为空列表，不是 null） */
    private List<RowError> errors = new ArrayList<>();

    public void addError(int line, String username, String reason) {
        RowError error = new RowError();
        error.setLine(line);
        error.setUsername(username);
        error.setReason(reason);
        errors.add(error);
        failed = errors.size();
    }

    /** 单行失败原因 */
    @Data
    public static class RowError implements Serializable {

        private static final long serialVersionUID = 1L;

        /** 行号（从 1 开始，含表头行；便于用户在 Excel 里定位） */
        private Integer line;

        /** 该行的用户名（解析不出来时为空） */
        private String username;

        /** 失败原因（来自 Service 的校验提示，可直接展示） */
        private String reason;
    }
}
