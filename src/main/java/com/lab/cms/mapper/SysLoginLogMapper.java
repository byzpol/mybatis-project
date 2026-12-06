package com.lab.cms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.lab.cms.entity.SysLoginLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 登录日志 Mapper。
 */
@Mapper
public interface SysLoginLogMapper extends BaseMapper<SysLoginLog> {

    /**
     * 分页查询登录日志（条件：用户名前缀、结果、时间范围）。
     * <p>时间范围用 {@code begin <= login_time < end}，避免"当天最后一秒"的边界歧义。
     */
    IPage<SysLoginLog> selectLoginLogPage(IPage<SysLoginLog> page,
                                          @Param("username") String username,
                                          @Param("loginStatus") Integer loginStatus,
                                          @Param("beginTime") LocalDateTime beginTime,
                                          @Param("endTime") LocalDateTime endTime);

    /** 统计某账号最近的失败次数（排查"是不是还在被爆破"） */
    Long countRecentFailures(@Param("username") String username, @Param("since") LocalDateTime since);

    /** 最近 N 条登录记录（首页/运维面板用） */
    List<SysLoginLog> selectRecent(@Param("limit") int limit);
}
