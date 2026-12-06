package com.lab.cms.service;

import com.lab.cms.common.result.PageQuery;
import com.lab.cms.common.result.PageResult;
import com.lab.cms.entity.SysLoginLog;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 登录日志服务（认证审计）。
 *
 * <h3>与"登录失败锁定"的分工</h3>
 * <p>{@code LoginAttemptService} 负责"拦"（内存计数、锁账号），
 * 本服务负责"记"（落库、可查）。两者必须同时存在：
 * 只拦不记，事后查不到攻击痕迹；只记不拦，账号会被一直试。
 */
public interface LoginLogService {

    /**
     * 写一条登录日志。
     *
     * <p>⚠️ 独立事务（{@code REQUIRES_NEW}）：登录失败时业务会抛异常，
     * 若共用事务，这条"失败记录"会被一起回滚 —— 而失败的记录恰恰是最需要留的。
     */
    void record(String username, Long userId, String ip, String userAgent,
                int status, String message);

    /** 分页查询（用户名前缀 / 结果 / 时间范围） */
    PageResult<SysLoginLog> page(PageQuery query, String username, Integer loginStatus,
                                 LocalDateTime beginTime, LocalDateTime endTime);

    /** 最近若干条（运维面板） */
    List<SysLoginLog> recent(int limit);
}
