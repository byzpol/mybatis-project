package com.lab.cms.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 异步导出任务实体，对应表 {@code sys_export_task}。
 *
 * <h3>为什么需要"异步导出"</h3>
 * <p>同步导出有个硬伤：**请求线程要一直等着**。数据量一大（几千行 + 慢查询），
 * 前端会超时、Nginx 会 504、用户会重复点。任务中心把这个过程拆成：
 * 提交（毫秒级返回任务号）→ 后台线程写文件 → 前端轮询进度 → 下载。
 *
 * <h3>为什么文件落磁盘而不是数据库</h3>
 * <p>CSV 放 BLOB 会把审计库撑大、备份变慢、读的时候还要占缓存。
 * 落磁盘 + 任务表记路径与过期时间，是更常见的做法（对象存储则是它的升级版）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_export_task")
public class SysExportTask extends com.lab.cms.base.BaseEntity {

    private static final long serialVersionUID = 1L;

    /** 任务号（唯一），对外只暴露它，不暴露自增 id 与文件路径 */
    @TableField("task_no")
    private String taskNo;

    /** 类型：1=用户导出 2=操作日志导出 */
    @TableField("task_type")
    private Integer taskType;

    /** 任务名称（列表展示，如"用户导出（admin）"） */
    @TableField("task_name")
    private String taskName;

    /** 筛选条件快照（JSON）：出问题时能复现"当时按什么条件导的" */
    @TableField("params_json")
    private String paramsJson;

    /** 状态：0=排队 1=执行中 2=成功 3=失败 4=已过期 */
    @TableField("status")
    private Integer status;

    /** 进度 0~100 */
    @TableField("progress")
    private Integer progress;

    /** 总行数（执行中逐步逼近） */
    @TableField("total_rows")
    private Integer totalRows;

    /** 文件名字（展示与下载用） */
    @TableField("file_name")
    private String fileName;

    /** 文件绝对路径（服务端内部使用，不返回给前端） */
    @TableField("file_path")
    private String filePath;

    /** 文件字节数 */
    @TableField("file_size")
    private Long fileSize;

    /** 失败原因 */
    @TableField("error_msg")
    private String errorMsg;

    /** 发起人ID */
    @TableField("requester_id")
    private Long requesterId;

    /** 发起人昵称（冗余，列表不必再 join 用户表） */
    @TableField("requester_name")
    private String requesterName;

    /** 开始执行时间 */
    @TableField("start_time")
    private LocalDateTime startTime;

    /** 结束时间 */
    @TableField("end_time")
    private LocalDateTime endTime;

    /** 文件过期时间（到期由清理任务删文件并置为"已过期"） */
    @TableField("expire_time")
    private LocalDateTime expireTime;
}
