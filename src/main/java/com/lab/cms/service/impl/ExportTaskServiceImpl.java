package com.lab.cms.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lab.cms.common.constant.LoginUser;
import com.lab.cms.common.constant.SessionConstant;
import com.lab.cms.common.enums.ExportTaskStatus;
import com.lab.cms.common.enums.ExportTaskType;
import com.lab.cms.common.exception.BusinessException;
import com.lab.cms.common.exception.ErrorCode;
import com.lab.cms.common.result.PageQuery;
import com.lab.cms.common.result.PageResult;
import com.lab.cms.config.CurrentUserArgumentResolver;
import com.lab.cms.dto.ExportTaskSubmitDTO;
import com.lab.cms.dto.UserQueryDTO;
import com.lab.cms.entity.SysExportTask;
import com.lab.cms.entity.SysOperLog;
import com.lab.cms.entity.SysUser;
import com.lab.cms.mapper.SysExportTaskMapper;
import com.lab.cms.mapper.SysUserMapper;
import com.lab.cms.service.ExportTaskService;
import com.lab.cms.service.OperLogService;
import com.lab.cms.service.PermissionCacheService;
import com.lab.cms.service.UserService;
import com.lab.cms.support.LoginUserContext;
import com.lab.cms.vo.ExportTaskVO;
import com.lab.cms.vo.UserVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 异步导出任务中心实现。
 *
 * <h3>执行模型</h3>
 * <pre>
 *   提交线程：校验权限 → 落任务（排队）→ 丢进线程池 → 立即返回任务号
 *   工作线程：置执行中 → 按发起人身份快照查询 → 边写文件边更新进度 → 置成功/失败
 * </pre>
 *
 * <h3>四个容易做错的点（本类逐一处理）</h3>
 * <ol>
 *   <li><b>异步线程没有登录态</b>：用 {@link LoginUserContext} 注入发起人快照，
 *       否则数据权限失效、导出内容会多出别人的数据；</li>
 *   <li><b>进度必须真实</b>：按"已写行数 / 总行数"推进，而不是每 10% 睡一下；</li>
 *   <li><b>文件名不能来自用户输入</b>：用 {@code 前缀 + 任务号}，杜绝路径穿越；</li>
 *   <li><b>文件要能清理</b>：任务表记 {@code expire_time}，到点由清理任务删文件并置"已过期"。</li>
 * </ol>
 *
 * <h3>⚠️ 线程池为什么不用 Spring 的 @Async</h3>
 * <p>{@code @Async} 依赖 {@code TaskExecutor} 与自身代理调用，出错时异常会被吞进
 * {@code AsyncUncaughtExceptionHandler}，任务状态很难更新准确。
 * 这里显式建一个<b>有界队列 + 拒绝策略</b>的池：队列满时直接告诉用户"稍后再试"，
 * 比默默堆积到 OOM 好得多。
 */
@Service
public class ExportTaskServiceImpl implements ExportTaskService, org.springframework.beans.factory.DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(ExportTaskServiceImpl.class);

    private static final DateTimeFormatter NO_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 每写多少行更新一次进度（避免每行一次 UPDATE） */
    private static final int PROGRESS_STEP = 200;

    @Value("${export.dir:./export}")
    private String exportDir;

    @Value("${export.keep-hours:24}")
    private int keepHours;

    @Value("${export.pool-size:2}")
    private int poolSize;

    @Value("${export.queue-capacity:100}")
    private int queueCapacity;

    @Value("${export.max-rows:10000}")
    private int maxRows;

    @Autowired
    private SysExportTaskMapper taskMapper;

    @Autowired
    private SysUserMapper sysUserMapper;

    @Autowired
    private UserService userService;

    @Autowired
    private OperLogService operLogService;


    @Autowired
    private PermissionCacheService permissionCacheService;

    @Autowired
    private ObjectMapper objectMapper;

    /** 工作线程池（有界队列 + 拒绝策略；用完显式关闭） */
    private ThreadPoolExecutor executor;

    /** 任务号里的简单自增，避免同一秒内撞号 */
    private final AtomicInteger seq = new AtomicInteger(0);

    // ==================== 提交 ====================

    /**
     * ⚠️ 这里<b>故意不标</b> {@code @Transactional}：
     * 若在事务里提交任务并立刻丢进线程池，工作线程可能在事务提交前就 select，
     * 读到 null 后直接返回 —— 任务永远停在"排队中"。单条 insert 本身就是原子的，
     * 去掉事务反而正确（提交即可见，再派发）。
     */
    @Override
    public String submit(ExportTaskSubmitDTO dto) {
        LoginUser current = CurrentUserArgumentResolver.getCurrentUser();
        if (current == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        ExportTaskType type = ExportTaskType.of(dto.getTaskType());
        if (type == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "导出类型只能是 1 或 2");
        }
        // 按类型校验权限：用户导出要 system:user:export，日志导出要 system:log:list
        String required = type == ExportTaskType.USER ? "system:user:export" : "system:log:list";
        boolean allowed = permissionCacheService.hasAllPermissions(
                current.getUserId(), Boolean.TRUE.equals(current.getSuperAdmin()), required);
        if (!allowed) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "没有导出权限，需要：" + required);
        }

        SysExportTask task = new SysExportTask();
        task.setTaskNo(nextTaskNo());
        task.setTaskType(type.getCode());
        task.setTaskName(resolveTaskName(dto, type, current));
        task.setParamsJson(writeParams(dto.getParams()));
        task.setStatus(ExportTaskStatus.QUEUED.getCode());
        task.setProgress(0);
        task.setRequesterId(current.getUserId());
        task.setRequesterName(current.getNickname());
        taskMapper.insert(task);

        log.info("提交导出任务 | taskNo={} | type={} | 发起人={} | 条件={}",
                task.getTaskNo(), type.getDesc(), current.getUsername(), task.getParamsJson());

        // 丢线程池；队列满直接抛错（并在任务上留痕）
        try {
            executor().execute(() -> execute(task.getId()));
        } catch (RejectedExecutionException e) {
            markFailed(task.getId(), "导出任务队列已满，请稍后再试");
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "导出任务队列已满，请稍后再试");
        }
        return task.getTaskNo();
    }

    // ==================== 执行 ====================

    /**
     * 在<b>工作线程</b>里执行任务。
     * <p>注意：本方法不能标 {@code @Transactional} —— 写文件是耗时操作，
     * 把长事务拖在数据库连接上会耗尽连接池。状态更新各自走短事务。
     */
    private void execute(Long taskId) {
        SysExportTask task = taskMapper.selectById(taskId);
        if (task == null) {
            return;
        }
        Path file = null;
        try {
            ExportTaskStatus currentStatus = ExportTaskStatus.of(task.getStatus());
            if (currentStatus == null || !currentStatus.canTransitTo(ExportTaskStatus.RUNNING)) {
                log.warn("任务状态不允许执行 | id={} | status={}", taskId, task.getStatus());
                return;
            }
            updateStatus(taskId, ExportTaskStatus.RUNNING, 0, null, null, null);

            // ★ 还原发起人身份：没有这一步，异步导出的数据范围会失效
            LoginUser requester = loadRequesterSnapshot(task.getRequesterId());
            LoginUserContext.set(requester);
            Long startMs = System.currentTimeMillis();

            ExportTaskType type = ExportTaskType.of(task.getTaskType());
            Map<String, String> params = readParams(task.getParamsJson());
            Path dir = prepareDir();
            String fileName = type.getFilePrefix() + "-" + task.getTaskNo() + ".csv";
            file = dir.resolve(fileName);

            int rows = type == ExportTaskType.USER
                    ? writeUsers(file, params, taskId)
                    : writeOperLogs(file, params, taskId);

            long size = Files.size(file);
            long cost = System.currentTimeMillis() - startMs;
            finishSuccess(taskId, fileName, file.toAbsolutePath().toString(), size, rows);
            log.info("导出任务完成 | taskNo={} | 行数={} | 字节={} | 耗时={}ms",
                    task.getTaskNo(), rows, size, cost);
        } catch (Exception e) {
            log.error("导出任务失败 | taskNo={}", task.getTaskNo(), e);
            markFailed(taskId, truncate(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), 480));
            // 失败时删掉半成品文件，避免"失败但有文件"的歧义
            deleteQuietly(file);
        } finally {
            // ⚠️ 必须清：线程池复用，不清会把上一个任务的身份带给下一个任务
            LoginUserContext.clear();
        }
    }

    /** 写用户表 CSV，返回行数 */
    private int writeUsers(Path file, Map<String, String> params, Long taskId) throws IOException {
        UserQueryDTO query = new UserQueryDTO();
        query.setUsername(params.get("username"));
        query.setNickname(params.get("nickname"));
        query.setPhone(params.get("phone"));
        query.setStatus(parseInt(params.get("status")));
        query.setDeptId(parseLong(params.get("deptId")));
        query.setRoleId(parseLong(params.get("roleId")));

        List<UserVO> rows = userService.listForExport(query, maxRows);
        List<String> headers = Arrays.asList(
                "用户ID", "用户名", "昵称", "部门", "角色", "手机号", "邮箱", "状态", "最后登录时间", "创建时间");
        try (BufferedWriter writer = openWriter(file)) {
            writeHeader(writer, headers);
            int done = 0;
            for (UserVO vo : rows) {
                writer.write(joinRow(Arrays.asList(
                        str(vo.getId()), vo.getUsername(), vo.getNickname(), vo.getDeptName(),
                        vo.getRoleNames(), vo.getPhone(), vo.getEmail(),
                        vo.getStatus() == null ? "" : (vo.getStatus() == 1 ? "正常" : "禁用"),
                        vo.getLastLoginTime() == null ? "" : vo.getLastLoginTime().toString(),
                        vo.getCreateTime() == null ? "" : vo.getCreateTime().toString())));
                writer.write("\r\n");
                done++;
                if (done % PROGRESS_STEP == 0) {
                    updateProgress(taskId, rows.size(), done);
                }
            }
            writer.flush();
            updateProgress(taskId, rows.size(), rows.size());
            return rows.size();
        }
    }

    /** 写操作日志 CSV，返回行数 */
    private int writeOperLogs(Path file, Map<String, String> params, Long taskId) throws IOException {
        LocalDateTime begin = parseTime(params.get("beginTime"));
        LocalDateTime end = parseTime(params.get("endTime"));
        List<SysOperLog> rows = operLogService.listForExport(
                params.get("module"), params.get("operName"), begin, end, maxRows);
        List<String> headers = Arrays.asList(
                "ID", "模块", "操作类型", "操作描述", "请求方法", "请求地址",
                "操作人", "操作IP", "耗时(ms)", "结果", "失败原因", "操作时间");
        try (BufferedWriter writer = openWriter(file)) {
            writeHeader(writer, headers);
            int done = 0;
            for (SysOperLog row : rows) {
                // ⚠️ 列名/属性名全部换成合并后的口径：
                //    operType→action / requestUrl→requestUri / operName→userName
                //    operIp→clientIp / costTime→costMs / status→resultStatus / operTime→createTime
                writer.write(joinRow(Arrays.asList(
                        str(row.getId()), row.getModule(), row.getAction(), row.getOperDesc(),
                        row.getRequestMethod(), row.getRequestUri(), row.getUserName(), row.getClientIp(),
                        row.getCostMs() == null ? "" : String.valueOf(row.getCostMs()),
                        row.getResultStatus() == null ? "" : (row.getResultStatus() == 1 ? "成功" : "失败"),
                        row.getErrorMsg(),
                        row.getCreateTime() == null ? "" : row.getCreateTime().toString())));
                writer.write("\r\n");
                done++;
                if (done % PROGRESS_STEP == 0) {
                    updateProgress(taskId, rows.size(), done);
                }
            }
            writer.flush();
            updateProgress(taskId, rows.size(), rows.size());
            return rows.size();
        }
    }

    // ==================== 查询 ====================

    @Override
    public PageResult<ExportTaskVO> page(PageQuery query, boolean onlyMine) {
        query.normalize();
        LoginUser current = CurrentUserArgumentResolver.getCurrentUser();
        if (current == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        QueryWrapper<SysExportTask> wrapper = new QueryWrapper<>();
        if (onlyMine || !Boolean.TRUE.equals(current.getSuperAdmin())) {
            // 非超管只能看自己的任务（防"任务号遍历"看到别人的导出记录）
            wrapper.eq("requester_id", current.getUserId());
        }
        wrapper.orderByDesc("id");
        Page<SysExportTask> page = new Page<>(query.getPage(), query.getSize());
        IPage<SysExportTask> result = taskMapper.selectPage(page, wrapper);
        List<ExportTaskVO> vos = new ArrayList<>();
        for (SysExportTask task : result.getRecords()) {
            vos.add(toVO(task));
        }
        return new PageResult<>(vos, result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Override
    public ExportTaskVO detail(Long id) {
        return toVO(requireOwnedTask(id));
    }

    @Override
    public Object[] readFile(Long id) {
        SysExportTask task = requireOwnedTask(id);
        ExportTaskStatus status = ExportTaskStatus.of(task.getStatus());
        if (status != ExportTaskStatus.SUCCESS) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "任务当前状态为「" + (status == null ? "未知" : status.getDesc()) + "」，无可下载文件");
        }
        if (task.getExpireTime() != null && task.getExpireTime().isBefore(LocalDateTime.now())) {
            throw new BusinessException(ErrorCode.DATA_NOT_EXIST, "文件已过期，请重新提交导出任务");
        }
        Path path = task.getFilePath() == null ? null : Paths.get(task.getFilePath());
        if (path == null || !Files.exists(path)) {
            throw new BusinessException(ErrorCode.DATA_NOT_EXIST, "导出文件不存在，可能已被清理");
        }
        try {
            return new Object[]{task.getFileName(), Files.readAllBytes(path)};
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "读取导出文件失败");
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        SysExportTask task = requireOwnedTask(id);
        deleteQuietly(task.getFilePath() == null ? null : Paths.get(task.getFilePath()));
        taskMapper.deleteById(id);
        log.info("删除导出任务 | taskNo={}", task.getTaskNo());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int cleanupExpired() {
        LocalDateTime now = LocalDateTime.now();
        List<SysExportTask> expired = taskMapper.selectList(new QueryWrapper<SysExportTask>()
                .in("status", ExportTaskStatus.SUCCESS.getCode(), ExportTaskStatus.FAILED.getCode())
                .isNotNull("expire_time")
                .le("expire_time", now)
                .last("LIMIT 200"));
        int count = 0;
        for (SysExportTask task : expired) {
            deleteQuietly(task.getFilePath() == null ? null : Paths.get(task.getFilePath()));
            SysExportTask update = new SysExportTask();
            update.setId(task.getId());
            update.setStatus(ExportTaskStatus.EXPIRED.getCode());
            update.setFilePath(null);
            update.setFileSize(null);
            taskMapper.updateById(update);
            count++;
        }
        int orphans = cleanupOrphanFiles();
        if (count > 0 || orphans > 0) {
            log.info("清理导出文件 | 过期任务 {} 条 | 孤儿文件 {} 个", count, orphans);
        }
        return count + orphans;
    }

    /**
     * 清理"孤儿文件"：磁盘上有、任务表里已经没有（或任务已被删除/已过期）的文件。
     *
     * <h3>为什么必须有这一步（实测踩到）</h3>
     * <p>重建库（DROP DATABASE）或手工删任务行之后，导出文件会留在磁盘上 ——
     * 接口查不到它，但文件仍在，既是磁盘泄漏，也是"旧数据仍在服务器上"的隐患。
     * 实测：重建库后 `export/` 里残留了一个 845 字节的旧 CSV。
     *
     * <h3>安全边界</h3>
     * <p>只删<b>符合本系统命名规则</b>的文件（`users-EXxxx.csv` / `oper-logs-EXxxx.csv`）；
     * 目录里其他文件一律不动 —— 万一有人把 export.dir 配到了别处，不能误删。
     */
    private int cleanupOrphanFiles() {
        Path dir = Paths.get(exportDir).toAbsolutePath().normalize();
        if (!Files.isDirectory(dir)) {
            return 0;
        }
        int count = 0;
        try (java.nio.file.DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*.csv")) {
            for (Path file : stream) {
                String taskNo = parseTaskNo(file.getFileName().toString());
                if (taskNo == null) {
                    continue;
                }
                SysExportTask task = taskMapper.selectOne(new QueryWrapper<SysExportTask>()
                        .eq("task_no", taskNo).last("LIMIT 1"));
                // MP 的逻辑删除会自动过滤 deleted=0，所以"任务已被删除"时这里就是 null
                boolean orphan = task == null
                        || ExportTaskStatus.EXPIRED.getCode().equals(task.getStatus());
                if (orphan) {
                    Files.deleteIfExists(file);
                    count++;
                    log.info("清理孤儿导出文件 | file={} | 原因={}", file.getFileName(),
                            task == null ? "任务不存在或已删除" : "任务已过期");
                }
            }
        } catch (IOException e) {
            log.warn("清理孤儿导出文件失败 | dir={} | 原因={}", dir, e.getMessage());
        }
        return count;
    }

    /**
     * 从文件名解析任务号；不符合本系统命名规则时返回 null（调用方据此跳过）。
     * <p>可见性设为 default：单测直接验证解析规则，不必启动 Spring。
     */
    public static String parseTaskNo(String fileName) {
        if (fileName == null) {
            return null;
        }
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("^(users|oper-logs)-(EX[0-9A-Z]+)\\.csv$").matcher(fileName);
        return m.matches() ? m.group(2) : null;
    }

    // ==================== 私有：状态更新 ====================

    private void updateStatus(Long taskId, ExportTaskStatus status, Integer progress,
                              Integer totalRows, SysExportTask patch, String errorMsg) {
        SysExportTask update = new SysExportTask();
        update.setId(taskId);
        update.setStatus(status.getCode());
        if (progress != null) {
            update.setProgress(progress);
        }
        if (totalRows != null) {
            update.setTotalRows(totalRows);
        }
        if (errorMsg != null) {
            update.setErrorMsg(errorMsg);
        }
        if (status == ExportTaskStatus.RUNNING) {
            update.setStartTime(LocalDateTime.now());
        }
        if (status == ExportTaskStatus.SUCCESS || status == ExportTaskStatus.FAILED) {
            update.setEndTime(LocalDateTime.now());
        }
        taskMapper.updateById(update);
    }

    private void updateProgress(Long taskId, int total, int done) {
        SysExportTask update = new SysExportTask();
        update.setId(taskId);
        update.setTotalRows(total);
        update.setProgress(total <= 0 ? 100 : Math.min(99, (int) (done * 100L / total)));
        taskMapper.updateById(update);
    }

    private void finishSuccess(Long taskId, String fileName, String filePath, long size, int rows) {
        SysExportTask update = new SysExportTask();
        update.setId(taskId);
        update.setStatus(ExportTaskStatus.SUCCESS.getCode());
        update.setProgress(100);
        update.setTotalRows(rows);
        update.setFileName(fileName);
        update.setFilePath(filePath);
        update.setFileSize(size);
        update.setEndTime(LocalDateTime.now());
        update.setExpireTime(LocalDateTime.now().plusHours(keepHours));
        taskMapper.updateById(update);
    }

    /**
     * 标记失败。
     *
     * <p>⚠️ 这里不标 {@code @Transactional}：本方法是<b>同类内部调用</b>，Spring 的代理不会拦截，
     * 加了注解也不会真的开新事务（这是自调用失效的经典坑）。好在 {@code execute()} 本身没有外层事务，
     * 这条 update 会以自动提交的方式立刻生效 —— 满足"失败必须留痕"的要求。
     * 若将来 execute() 被包进事务，需要把本方法拆到独立 Bean 里。
     */
    public void markFailed(Long taskId, String errorMsg) {
        try {
            SysExportTask update = new SysExportTask();
            update.setId(taskId);
            update.setStatus(ExportTaskStatus.FAILED.getCode());
            update.setErrorMsg(errorMsg);
            update.setEndTime(LocalDateTime.now());
            taskMapper.updateById(update);
        } catch (Exception e) {
            log.warn("标记导出任务失败时出错 | taskId={} | 原因={}", taskId, e.getMessage());
        }
    }

    // ==================== 私有：工具 ====================

    private ThreadPoolExecutor executor() {
        if (executor == null) {
            synchronized (this) {
                if (executor == null) {
                    executor = new ThreadPoolExecutor(
                            Math.max(1, poolSize), Math.max(1, poolSize),
                            60L, TimeUnit.SECONDS,
                            new ArrayBlockingQueue<>(Math.max(1, queueCapacity)),
                            r -> {
                                Thread t = new Thread(r, "export-task-" + seq.incrementAndGet());
                                t.setDaemon(true);
                                return t;
                            },
                            new ThreadPoolExecutor.AbortPolicy());
                }
            }
        }
        return executor;
    }

    /**
     * 容器关闭时停线程池。
     *
     * <p>用 Spring 的 {@link org.springframework.beans.factory.DisposableBean} 而不是
     * {@code @PreDestroy}：JDK 11 起 {@code javax.annotation} 已不在 JDK 内，
     * 用它会多引一个 jsr250-api 依赖，而 Spring 的接口本来就在 classpath 上。
     */
    @Override
    public void destroy() {
        if (executor != null) {
            executor.shutdown();
            log.info("导出线程池已关闭");
        }
    }

    private Path prepareDir() throws IOException {
        Path dir = Paths.get(exportDir).toAbsolutePath().normalize();
        if (!Files.exists(dir)) {
            Files.createDirectories(dir);
        }
        return dir;
    }

    private BufferedWriter openWriter(Path file) throws IOException {
        // UTF-8 + BOM：Excel 双击打开不乱码（与 CsvUtil 的口径一致）
        java.io.OutputStream os = Files.newOutputStream(file);
        os.write(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF});
        return new BufferedWriter(new java.io.OutputStreamWriter(os, StandardCharsets.UTF_8));
    }

    private void writeHeader(BufferedWriter writer, List<String> headers) throws IOException {
        writer.write(joinRow(headers));
        writer.write("\r\n");
    }

    /** 逐格转义（与 CsvUtil 同一套规则：引号包裹 + 内部引号翻倍 + 公式注入前置单引号） */
    private String joinRow(List<String> cells) {
        StringBuilder sb = new StringBuilder(128);
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            String value = cells.get(i);
            if (value == null || value.isEmpty()) {
                sb.append("");
                continue;
            }
            String text = value;
            if (text.startsWith("=") || text.startsWith("+") || text.startsWith("-") || text.startsWith("@")) {
                text = "'" + text;
            }
            sb.append('"').append(text.replace("\"", "\"\"")).append('"');
        }
        return sb.toString();
    }

    private String nextTaskNo() {
        return "EX" + LocalDateTime.now().format(NO_FMT)
                + String.format("%02d", seq.incrementAndGet() % 100)
                + Integer.toHexString(Thread.currentThread().hashCode() % 0xFFFF).toUpperCase();
    }

    private String resolveTaskName(ExportTaskSubmitDTO dto, ExportTaskType type, LoginUser current) {
        if (dto.getTaskName() != null && !dto.getTaskName().trim().isEmpty()) {
            return truncate(dto.getTaskName().trim(), 100);
        }
        return type.getDesc() + "（" + current.getNickname() + " " + LocalDate.now() + "）";
    }

    private String writeParams(Map<String, String> params) {
        if (params == null || params.isEmpty()) {
            return null;
        }
        try {
            return truncate(objectMapper.writeValueAsString(params), 990);
        } catch (Exception e) {
            return null;
        }
    }

    private Map<String, String> readParams(String json) {
        if (json == null || json.trim().isEmpty()) {
            return Collections.emptyMap();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, String>>() {
            });
        } catch (Exception e) {
            log.warn("导出任务条件解析失败，按无条件处理 | json={}", json);
            return Collections.emptyMap();
        }
    }

    /**
     * 还原发起人身份快照（异步线程没有请求上下文）。
     *
     * <p>若发起人已被删除/禁用，任务直接失败并给出可读原因 —— 不能"以已禁用账号的身份"导数据。
     */
    private LoginUser loadRequesterSnapshot(Long userId) {
        SysUser user = userId == null ? null : sysUserMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(ErrorCode.USER_NOT_FOUND, "发起人账号已不存在，无法执行导出");
        }
        if (user.getStatus() == null || user.getStatus() != 1) {
            throw new BusinessException(ErrorCode.USER_DISABLED, "发起人账号已禁用，无法执行导出");
        }
        LoginUser snapshot = new LoginUser();
        snapshot.setUserId(user.getId());
        snapshot.setUsername(user.getUsername());
        snapshot.setNickname(user.getNickname());
        snapshot.setDeptId(user.getDeptId());
        snapshot.setRoles(permissionCacheService.getRoles(user.getId()));
        snapshot.setPermissions(permissionCacheService.getPermissions(user.getId()));
        snapshot.setDataScope(permissionCacheService.getDataScope(user.getId()));
        snapshot.setSuperAdmin(snapshot.getRoles().contains(SessionConstant.ROLE_ADMIN));
        return snapshot;
    }

    private SysExportTask requireOwnedTask(Long id) {
        LoginUser current = CurrentUserArgumentResolver.getCurrentUser();
        if (current == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        SysExportTask task = id == null ? null : taskMapper.selectById(id);
        if (task == null) {
            throw new BusinessException(ErrorCode.DATA_NOT_EXIST, "导出任务不存在");
        }
        boolean owner = current.getUserId().equals(task.getRequesterId());
        if (!owner && !Boolean.TRUE.equals(current.getSuperAdmin())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "只能操作自己提交的导出任务");
        }
        return task;
    }

    private ExportTaskVO toVO(SysExportTask task) {
        ExportTaskVO vo = new ExportTaskVO();
        vo.setId(task.getId());
        vo.setTaskNo(task.getTaskNo());
        vo.setTaskType(task.getTaskType());
        ExportTaskType type = ExportTaskType.of(task.getTaskType());
        vo.setTaskTypeDesc(type == null ? "未知" : type.getDesc());
        vo.setTaskName(task.getTaskName());
        vo.setStatus(task.getStatus());
        ExportTaskStatus status = ExportTaskStatus.of(task.getStatus());
        vo.setStatusDesc(status == null ? "未知" : status.getDesc());
        vo.setProgress(task.getProgress());
        vo.setTotalRows(task.getTotalRows());
        vo.setFileName(task.getFileName());
        vo.setFileSize(task.getFileSize());
        vo.setErrorMsg(task.getErrorMsg());
        vo.setRequesterId(task.getRequesterId());
        vo.setRequesterName(task.getRequesterName());
        vo.setStartTime(task.getStartTime());
        vo.setEndTime(task.getEndTime());
        vo.setExpireTime(task.getExpireTime());
        vo.setCreateTime(task.getCreateTime());
        boolean downloadable = status == ExportTaskStatus.SUCCESS
                && (task.getExpireTime() == null || task.getExpireTime().isAfter(LocalDateTime.now()));
        vo.setDownloadable(downloadable);
        vo.setDownloadUrl(downloadable ? "/api/v1/export-tasks/" + task.getId() + "/download" : null);
        return vo;
    }

    private void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            log.warn("删除导出文件失败 | path={} | 原因={}", path, e.getMessage());
        }
    }

    private String str(Long v) {
        return v == null ? "" : String.valueOf(v);
    }

    private Integer parseInt(String v) {
        try {
            return (v == null || v.trim().isEmpty()) ? null : Integer.valueOf(v.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Long parseLong(String v) {
        try {
            return (v == null || v.trim().isEmpty()) ? null : Long.valueOf(v.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private LocalDateTime parseTime(String v) {
        if (v == null || v.trim().isEmpty()) {
            return null;
        }
        try {
            return LocalDateTime.parse(v.trim(), TIME_FMT);
        } catch (Exception e) {
            return null;
        }
    }

    private String truncate(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max);
    }
}
