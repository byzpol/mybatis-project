package com.lab.cms.controller;

import com.lab.cms.annotation.OperLog;
import com.lab.cms.annotation.RequirePermission;
import com.lab.cms.annotation.RepeatSubmit;
import com.lab.cms.common.enums.OperType;
import com.lab.cms.common.exception.BusinessException;
import com.lab.cms.common.result.PageQuery;
import com.lab.cms.common.result.PageResult;
import com.lab.cms.common.result.Result;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.lab.cms.dto.ExportTaskSubmitDTO;
import com.lab.cms.service.ExportTaskService;
import com.lab.cms.util.CsvUtil;
import com.lab.cms.vo.ExportTaskVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;

/**
 * 异步导出任务接口。
 *
 * <h3>为什么单独一个 Controller 而不是塞进 SystemController</h3>
 * <p>它是"任务"资源（提交、列表、详情、下载、删除），有自己的一条完整生命周期；
 * 放在系统运维里会让那个类继续膨胀，也不利于前端按资源组织 api 模块。
 *
 * <h3>四个接口的权限口径</h3>
 * <ul>
 *   <li><b>提交</b>：不在这里挂固定权限码 —— 用户导出与日志导出要求的权限不同，
 *       由 Service 按 {@code taskType} 逐个校验（{@code system:user:export} / {@code system:log:list}）；</li>
 *   <li><b>列表/详情/下载/删除</b>：登录即可，但只能看到/操作<b>自己</b>的任务（超管例外）。</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/export-tasks")
public class ExportTaskController {

    private static final Logger log = LoggerFactory.getLogger(ExportTaskController.class);

    @Autowired
    private ExportTaskService exportTaskService;



    /** 提交导出任务（立即返回任务号，实际导出在后台线程） */
    @PostMapping
    @RepeatSubmit(interval = 2000)
    @OperLog(module = "导出任务", type = OperType.EXPORT, desc = "提交异步导出任务")
    public Result<String> submit(@Valid @RequestBody ExportTaskSubmitDTO dto) {
        String taskNo = exportTaskService.submit(dto);
        return Result.success("导出任务已提交，任务号 " + taskNo, taskNo);
    }

    /** 我的任务列表（超管默认看全部） */
    @GetMapping
    public Result<PageResult<ExportTaskVO>> page(PageQuery query,
                                                 @RequestParam(value = "onlyMine", required = false,
                                                         defaultValue = "true") Boolean onlyMine) {
        return Result.success(exportTaskService.page(query, Boolean.TRUE.equals(onlyMine)));
    }

    /** 任务详情（前端轮询这个接口拿进度） */
    @GetMapping("/{id}")
    public Result<ExportTaskVO> detail(@PathVariable("id") Long id) {
        return Result.success(exportTaskService.detail(id));
    }

    /**
     * 下载导出文件。
     *
     * <p>与同步导出一样返回 {@code text/csv} 二进制流；区别是这里从磁盘读已生成好的文件，
     * 不再现场查询 —— 下载耗时与数据量无关。
     */
    @GetMapping("/{id}/download")
    @OperLog(module = "导出任务", type = OperType.EXPORT, desc = "下载导出文件")
    public ResponseEntity<Object> download(@PathVariable("id") Long id) {
        try {
            Object[] file = exportTaskService.readFile(id);
            String fileName = String.valueOf(file[0]);
            byte[] bytes = (byte[]) file[1];
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION,
                            "attachment; filename=\"" + fileName + "\"; filename*=UTF-8''"
                                    + CsvUtil.encodeFileName(fileName))
                    .contentType(new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8))
                    .body(bytes);
        } catch (BusinessException e) {
            // ⚠️ 下载类接口必须用"非 2xx"表达失败。
            // 若沿用全局策略（业务码 10003 → HTTP 200 + JSON），前端 <a download> 或 blob 下载
            // 会把这段 JSON 存成 xxx.csv —— 用户打开是乱码，还以为是导出坏了。
            // 这里显式返回 400 + JSON，让前端能落进 catch 分支弹出提示。
            log.warn("下载导出文件失败 | id={} | code={} | msg={}", id, e.getCode(), e.getMessage());
            // 返回 Result 对象（而不是 byte[]），让 Jackson 正常序列化、Content-Type 与内容一致
            Result<Void> body = Result.fail(e.getCode(), e.getMessage());
            // 状态码按业务语义区分：401 未登录、403 无权限、其余（文件不存在/已过期/参数问题）用 400。
            // ⚠️ 一开始把这里统一写成 400，结果"下别人的任务"从 403 变成 400 —— 语义就错了。
            org.springframework.http.HttpStatus status = org.springframework.http.HttpStatus.BAD_REQUEST;
            if (e.getCode() != null && e.getCode() == 401) {
                status = org.springframework.http.HttpStatus.UNAUTHORIZED;
            } else if (e.getCode() != null && e.getCode() == 403) {
                status = org.springframework.http.HttpStatus.FORBIDDEN;
            }
            return ResponseEntity.status(status)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body);
        }
    }

    /**
     * 手动触发一次清理（过期文件 + 孤儿文件）。
     *
     * <p>定时任务每 30 分钟跑一次；这里给运维一个"立刻清"的入口，
     * 也方便自测（否则要等半小时）。
     */
    @PostMapping("/cleanup")
    @RequirePermission("system:export:manage")
    @OperLog(module = "导出任务", type = OperType.DELETE, desc = "清理过期导出文件")
    public Result<Integer> cleanup() {
        int count = exportTaskService.cleanupExpired();
        return Result.success("本次清理 " + count + " 项（过期任务 + 孤儿文件）", count);
    }

    /** 删除任务（同时删文件） */
    @DeleteMapping("/{id}")
    @OperLog(module = "导出任务", type = OperType.DELETE, desc = "删除导出任务")
    public Result<Void> delete(@PathVariable("id") Long id) {
        exportTaskService.delete(id);
        return Result.success("已删除", null);
    }
}
