package com.lab.cms.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 防重复提交注解。
 *
 * <p>加在 Controller 的写接口上，由 {@code RepeatSubmitAspect} 拦截：
 * 同一用户 + 同一接口 + 同一请求体，在时间窗内只允许成功提交一次，重复的直接返回
 * {@code 13028 请勿重复提交}。
 *
 * <h3>为什么"状态机 + 唯一索引"还不够</h3>
 * <p>本工程已有两道防线：状态机（13012）与"同类待处理工单唯一"（13014）。
 * 但它们都是<b>业务语义</b>上的去重，只能挡住"业务上重复"的请求。
 * 真正的高频场景是：
 * <ul>
 *   <li>用户手抖双击（两个请求几乎同时到达，都通过了业务校验，然后一起写库）；</li>
 *   <li>前端网络抖动自动重试；</li>
 *   <li>返回慢，用户以为没点上又点了一次。</li>
 * </ul>
 * <p>这些情况用"提交时间窗"拦截最直接 —— 这是若依等框架的 {@code @RepeatSubmit} 思路。
 *
 * <h3>⚠️ 与"幂等键"的区别</h3>
 * <p>幂等键（idempotency-key）是客户端生成、服务端持久化，能保证"跨进程、跨重启"不重复；
 * 本注解只保证<b>单机进程内</b>的时间窗去重，重启或多实例会失效。
 * 课程项目用前者性价比更高；生产环境对"资金/审批"这类动作应上幂等键。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RepeatSubmit {

    /**
     * 时间窗（毫秒）：窗口内的重复请求视为"重复提交"。
     * <p>取值要考虑接口耗时：太短挡不住手抖，太长会误伤"改完立刻再改一次"的正常操作。
     * 默认 3 秒，对本工程的写接口够用。
     */
    long interval() default 3000;

    /** 命中重复时的提示语（前端直接弹） */
    String message() default "请勿重复提交，请稍后再试";
}
