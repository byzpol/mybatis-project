package com.lab.cms.aspect;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lab.cms.annotation.RepeatSubmit;
import com.lab.cms.common.constant.LoginUser;
import com.lab.cms.common.exception.BusinessException;
import com.lab.cms.common.exception.ErrorCode;
import com.lab.cms.config.CurrentUserArgumentResolver;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;

import javax.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 防重复提交切面。
 *
 * <h3>去重键怎么定</h3>
 * <pre>
 *   key = userId + ":" + HTTP方法 + ":" + 请求路径 + ":" + 参数指纹
 * </pre>
 * <ul>
 *   <li>带 <b>userId</b>：不同用户的同参数请求不该互相影响；</li>
 *   <li>带 <b>方法 + 路径</b>：同一用户在同一秒点了"新增用户"和"新增角色"，不能算重复；</li>
 *   <li>带 <b>参数指纹</b>：同一接口改不同内容提交（编辑 A 又编辑 B）不该被拦。</li>
 * </ul>
 * <p>参数指纹用 {@code hashCode} 而不是原文，避免把大请求体整段塞进内存。
 *
 * <h3>⚠️ 三个必须做对的细节</h3>
 * <ol>
 *   <li><b>key 必须在方法执行前登记</b>：否则两个并发请求都能通过检查再一起执行 ——
 *       "检查—登记"必须在同一把锁内完成（这里用 {@code Map.putIfAbsent} 的原子性）。</li>
 *   <li><b>业务失败要回滚登记</b>：参数校验失败（400）、业务规则失败（409 等）时，
 *       用户改一下就能重试，若把失败也当成"已提交"，会把正常重试拦掉。
 *       因此只在"成功"或"业务异常"时保留/删除要有明确取舍 ——
 *       本实现在抛出异常时<b>移除登记</b>，允许用户立即修正后重试。</li>
 *   <li><b>过期条目要清</b>：否则 Map 会随访问量无限增长。这里在每次进入时惰性清理，
 *       不额外起线程（课程项目不值得为它引入调度器）。</li>
 * </ol>
 */
@Aspect
@Component
public class RepeatSubmitAspect {

    private static final Logger log = LoggerFactory.getLogger(RepeatSubmitAspect.class);

    /** key → 上次成功登记的时间戳（毫秒） */
    private final ConcurrentHashMap<String, Long> lastSubmit = new ConcurrentHashMap<>();

    /** 惰性清理阈值：超过这个数量才触发一次全量清理，避免每次请求都遍历 */
    private static final int CLEANUP_THRESHOLD = 2000;

    @Autowired
    private ObjectMapper objectMapper;

    @Pointcut("@annotation(com.lab.cms.annotation.RepeatSubmit)")
    public void repeatSubmitPointcut() {
        // 切点声明，无需实现
    }

    @Around(value = "repeatSubmitPointcut() && @annotation(repeatSubmit)", argNames = "pjp,repeatSubmit")
    public Object around(ProceedingJoinPoint pjp, RepeatSubmit repeatSubmit) throws Throwable {
        String key = buildKey(pjp, repeatSubmit);
        long now = System.currentTimeMillis();

        if (key != null) {
            Long previous = lastSubmit.get(key);
            if (previous != null && now - previous < repeatSubmit.interval()) {
                log.warn("拦截重复提交 | key={} | 距上次 {} ms | 窗口 {} ms",
                        key, now - previous, repeatSubmit.interval());
                throw new BusinessException(ErrorCode.REPEAT_SUBMIT, repeatSubmit.message());
            }
            // putIfAbsent 保证并发下只有一个请求能"占位"成功
            Long existing = lastSubmit.putIfAbsent(key, now);
            if (existing != null && now - existing < repeatSubmit.interval()) {
                log.warn("拦截并发重复提交 | key={} | 距上次 {} ms", key, now - existing);
                throw new BusinessException(ErrorCode.REPEAT_SUBMIT, repeatSubmit.message());
            }
            lastSubmit.put(key, now);
            cleanupIfNeeded(repeatSubmit.interval());
        }

        try {
            Object result = pjp.proceed();
            return result;
        } catch (BusinessException e) {
            // 业务/参数失败：允许用户修正后立刻重试 —— 去掉登记，不当成"已提交"
            if (key != null) {
                lastSubmit.remove(key);
            }
            throw e;
        }
    }

    /**
     * 构造去重键。拿不到请求上下文（如单测直接调用）时返回 null，表示不做去重。
     */
    private String buildKey(ProceedingJoinPoint pjp, RepeatSubmit repeatSubmit) {
        ServletRequestAttributes attributes =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return null;
        }
        HttpServletRequest request = attributes.getRequest();
        LoginUser user = CurrentUserArgumentResolver.getCurrentUser();
        String userPart = user == null ? "anon" : String.valueOf(user.getUserId());

        MethodSignature signature = (MethodSignature) pjp.getSignature();
        String methodPart = signature.getDeclaringType().getSimpleName() + "#" + signature.getName();

        return userPart + ":" + request.getMethod() + ":" + request.getRequestURI()
                + ":" + methodPart + ":" + fingerprint(pjp.getArgs());
    }

    /**
     * 参数指纹：序列化后取 hashCode。
     * <p>跳过文件与 Request 对象（序列化它们既慢又无意义），用占位符代替。
     */
    private int fingerprint(Object[] args) {
        if (args == null || args.length == 0) {
            return 0;
        }
        Object[] safe = Arrays.stream(args)
                .map(arg -> arg instanceof MultipartFile ? "<file>"
                        : (arg instanceof HttpServletRequest ? "<request>" : arg))
                .toArray();
        try {
            return objectMapper.writeValueAsString(safe).hashCode();
        } catch (Exception e) {
            // 序列化失败时退化为"不区分参数"（宁可多拦，也不放过重复）
            return 0;
        }
    }

    /** 惰性清理过期条目 */
    private void cleanupIfNeeded(long interval) {
        if (lastSubmit.size() < CLEANUP_THRESHOLD) {
            return;
        }
        long now = System.currentTimeMillis();
        int before = lastSubmit.size();
        for (Map.Entry<String, Long> entry : lastSubmit.entrySet()) {
            if (now - entry.getValue() > Math.max(interval, 10_000L)) {
                lastSubmit.remove(entry.getKey());
            }
        }
        log.debug("防重复提交登记表清理 | {} → {}", before, lastSubmit.size());
    }
}
