package com.lab.cms.dto;

import lombok.Getter;
import lombok.Setter;

/**
 * 日志归档参数。
 *
 * <p>两个字段都可不传：不传走 {@code LogArchiveService} 的默认值（保留 6 个月、上限 1 万条）。
 *
 * <p>⚠️ {@code keepMonths} 的合法区间是 {@code [1, 120]}，传 0 会被拒（400）——
 * "保留 0 个月"等于"把主表清空"，这不是一个应该被接受的输入，所以不做归一化，直接拒。
 */
@Getter
@Setter
public class LogArchiveDTO {

    /** 保留最近几个月。null → 6。 */
    private Integer keepMonths;

    /** 单次最多搬多少条。null → 10000。超过上限会中止（409），一行都不动。 */
    private Integer maxRows;
}
