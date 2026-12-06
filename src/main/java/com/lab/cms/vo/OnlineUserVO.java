package com.lab.cms.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 在线会话视图对象。
 *
 * <p>用来回答运维最常问的两个问题："现在谁在线"和"把这个人的会话踢掉"。
 * 字段刻意只暴露"够用"的信息：sessionId 用于下线操作，IP 与时间用于判断异常会话。
 */
@Data
public class OnlineUserVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 会话ID（前端下线时回传这个值，不要用 userId —— 一个用户可能开了多个会话） */
    private String sessionId;

    private Long userId;
    private String username;
    private String nickname;
    private String deptName;

    /** 登录 IP */
    private String loginIp;

    /** 登录时间 */
    private LocalDateTime loginTime;

    /** 最后一次请求时间（拦截器每次请求更新） */
    private LocalDateTime lastAccessTime;

    /** 已在线时长（分钟，便于快速识别"开了就没动过"的会话） */
    private Long onlineMinutes;

    /** 是否当前请求发起者自己（前端用来禁用"踢自己"按钮） */
    private Boolean current;
}
