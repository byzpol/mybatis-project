package com.lab.cms.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 导出任务视图对象（列表与详情共用）。
 *
 * <p>刻意<b>不返回</b> {@code filePath}：服务端绝对路径泄漏出去没有任何好处，
 * 反而给了路径探测的入口。前端只需要 {@code fileName} 与 {@code downloadUrl}。
 */
@Data
public class ExportTaskVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    /** 任务号（对外主键） */
    private String taskNo;

    /** 类型：1=用户导出 2=操作日志导出 */
    private Integer taskType;
    private String taskTypeDesc;

    private String taskName;

    /** 状态：0=排队 1=执行中 2=成功 3=失败 4=已过期 */
    private Integer status;
    private String statusDesc;

    /** 进度 0~100 */
    private Integer progress;

    private Integer totalRows;

    private String fileName;
    private Long fileSize;

    private String errorMsg;

    private Long requesterId;
    private String requesterName;

    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private LocalDateTime expireTime;
    private LocalDateTime createTime;

    /** 是否可下载（成功且文件未过期） */
    private Boolean downloadable;

    /** 下载地址（成功后前端直接用，避免自己拼路由） */
    private String downloadUrl;
}
