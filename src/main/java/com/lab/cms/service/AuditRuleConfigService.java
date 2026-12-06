package com.lab.cms.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 审计规则的开关与阈值配置。
 *
 * <h3>⚠️ 为什么不用 D 原来的 {@code sys_config} 表</h3>
 * <p>D 的实现是 {@code @Autowired JdbcTemplate} + {@code SELECT ... FROM sys_config}。
 * 这在合并工程里有<b>两个独立的致命问题</b>：
 * <ol>
 *   <li><b>21 张表的冻结契约里没有 {@code sys_config}</b>。
 *       为了几条阈值加第 22 张表，等于让"表结构已冻结"这个前提失效一次 ——
 *       这次能为审计域加，下次就能为别的域加，冻结就名存实亡。</li>
 *   <li><b>本工程生产配置里没有 {@code JdbcTemplate} Bean</b>
 *       （{@code MpPluginIntegrationTest} 的注释写明"业务代码完全不需要 JdbcTemplate"）。
 *       照原样并入会在启动时直接 {@code NoSuchBeanDefinitionException}。</li>
 * </ol>
 *
 * <h3>替代方案与它的代价</h3>
 * <p>改成读 {@code db.properties} 的 {@code audit.rule.*}。
 * 代价是<b>改阈值必须重启</b>（D 的注释里"改配置不重启"这个卖点没了）。
 * 收益是零新增表、零新增依赖、零启动风险。
 *
 * <p>这个取舍是可逆的：将来真要热更新，加一张 {@code sys_config} 把这个类换成
 * 查库实现即可，规则引擎一行都不用动 —— 因为它只依赖本类的
 * {@link #isEnabled} / {@link #getInt} 两个方法。
 *
 * <h3>为什么用 {@link Environment} 而不是十几个 {@code @Value}</h3>
 * <p>阈值是"按名字取"的（{@code getInt("highFreq.threshold", 20)}），
 * 规则引擎里拼名字。用 {@code @Value} 就得把每个值都声明成字段再手工映射，
 * 加一条规则要改三处。{@code Environment} 天然支持"按 key 取 + 默认值"。
 */
@Service
public class AuditRuleConfigService {

    private static final Logger log = LoggerFactory.getLogger(AuditRuleConfigService.class);

    /** 配置 key 前缀。改这里就能整体换命名空间。 */
    public static final String PREFIX = "audit.rule.";

    /**
     * 规则编号 → 告警等级（1 低 / 2 中 / 3 高）。
     *
     * <p>等级决定处置方式：<b>1 级只记录不告警</b>（观察项），2/3 级进告警池等人工认领。
     * 这个映射是"规则语义"的一部分，不是可配置项 —— 所以放在代码里。
     */
    private static final Map<String, Integer> LEVELS;

    static {
        Map<String, Integer> m = new LinkedHashMap<>();
        m.put("R1", 2); // 高频操作
        m.put("R2", 3); // 高频删除
        m.put("R3", 3); // 越权尝试
        m.put("R4", 3); // 登录爆破
        m.put("R5", 2); // 异地登录
        m.put("R6", 1); // 异常时段
        m.put("R7", 2); // 敏感变更
        m.put("R8", 2); // 大批量导出
        m.put("R9", 3); // 日志断流
        LEVELS = Collections.unmodifiableMap(m);
    }

    private final Environment environment;

    public AuditRuleConfigService(Environment environment) {
        this.environment = environment;
    }

    /** 规则编号对应的告警等级；未知编号按 2 处理（宁可多告警，不要漏）。 */
    public static int levelOf(String ruleCode) {
        Integer level = LEVELS.get(ruleCode);
        return level == null ? 2 : level;
    }

    /** 规则是否启用。默认全部启用 —— 关规则必须是显式操作。 */
    public boolean isEnabled(String name) {
        return Boolean.parseBoolean(
                environment.getProperty(PREFIX + name + ".enable", "true"));
    }

    /**
     * 取整型阈值。
     *
     * @param name         规则名，如 {@code highFreq.threshold}
     * @param defaultValue 配置缺失或格式非法时的兜底值
     */
    public int getInt(String name, int defaultValue) {
        String raw = environment.getProperty(PREFIX + name);
        if (raw == null || raw.trim().isEmpty()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            // 配错了不能让规则引擎崩，退回默认值并留痕
            log.warn("审计规则配置 {}={} 不是合法整数，使用默认值 {}", name, raw, defaultValue);
            return defaultValue;
        }
    }

    /** 取字符串配置（如白名单、夜间时段）。 */
    public String getString(String name, String defaultValue) {
        return environment.getProperty(PREFIX + name, defaultValue);
    }

    /**
     * 扫描任务是否启用。
     *
     * <p><b>默认关闭</b>，与规则本身的默认值相反 —— 因为这是"定时任务"开关，不是"规则"开关：
     * 单元测试环境里每 5 分钟扫一次全表会让测试结果依赖"什么时候跑的"，非常难复现。
     * 生产环境在 {@code db.properties} 里显式打开。
     */
    public boolean isSchedulerEnabled() {
        return Boolean.parseBoolean(
                environment.getProperty("audit.scheduler.enabled", "false"));
    }
}
