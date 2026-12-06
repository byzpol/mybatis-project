package com.lab.cms.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lab.cms.common.result.PageQuery;
import com.lab.cms.common.result.PageResult;
import com.lab.cms.entity.SysLoginLog;
import com.lab.cms.mapper.SysLoginLogMapper;
import com.lab.cms.service.LoginLogService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

/**
 * 登录日志服务实现。
 *
 * <h3>⚠️ 三个必须做对的细节</h3>
 * <ol>
 *   <li><b>独立事务</b>：登录失败路径是"写日志 → 抛异常"，共用事务会把日志一起回滚。</li>
 *   <li><b>写库失败不影响登录</b>：日志是辅助功能，写不进去只降级为文件日志。</li>
 *   <li><b>UA 截断</b>：User-Agent 可能很长（客户端可任意构造），列宽 255，
 *       超长会导致"日志写不进去"，这里先截断。</li>
 * </ol>
 */
@Service
public class LoginLogServiceImpl implements LoginLogService {

    private static final Logger log = LoggerFactory.getLogger(LoginLogServiceImpl.class);

    /** User-Agent 列宽 */
    private static final int MAX_UA_LENGTH = 255;

    @Autowired
    private SysLoginLogMapper sysLoginLogMapper;

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void record(String username, Long userId, String ip, String userAgent,
                       int status, String message) {
        try {
            SysLoginLog entry = new SysLoginLog();
            entry.setUsername(username);
            entry.setUserId(userId);
            entry.setIp(ip);
            entry.setUserAgent(truncate(userAgent, MAX_UA_LENGTH));
            entry.setLoginStatus(status);
            entry.setMessage(truncate(message, 200));
            entry.setLoginTime(LocalDateTime.now());
            sysLoginLogMapper.insert(entry);
        } catch (Exception e) {
            // 日志写库失败绝不能影响登录本身（用户登录成功却因日志表满而报错，体验极差）
            log.warn("登录日志写库失败（已降级为文件日志）| username={} | 原因={}", username, e.getMessage());
        }
    }

    @Override
    public PageResult<SysLoginLog> page(PageQuery query, String username, Integer loginStatus,
                                        LocalDateTime beginTime, LocalDateTime endTime) {
        query.normalize();
        Page<SysLoginLog> page = new Page<>(query.getPage(), query.getSize());
        IPage<SysLoginLog> result = sysLoginLogMapper.selectLoginLogPage(
                page, trimToNull(username), loginStatus, beginTime, endTime);
        return PageResult.of(result);
    }

    @Override
    public List<SysLoginLog> recent(int limit) {
        int safeLimit = limit <= 0 ? 10 : Math.min(limit, 200);
        List<SysLoginLog> list = sysLoginLogMapper.selectRecent(safeLimit);
        return list == null ? Collections.emptyList() : list;
    }

    private String trimToNull(String s) {
        return (s == null || s.trim().isEmpty()) ? null : s.trim();
    }

    private String truncate(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max);
    }
}
