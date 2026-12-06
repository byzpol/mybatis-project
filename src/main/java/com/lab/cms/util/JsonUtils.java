package com.lab.cms.util;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.fasterxml.jackson.datatype.jsr310.deser.LocalDateTimeDeserializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateTimeSerializer;
import com.lab.cms.common.exception.BusinessException;

import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * JSON 工具（Jackson ObjectMapper 单例）。
 *
 * <p>来源：B 的 {@code com.cms.util.JsonUtils}，迁包而来（方法签名一字未改）。
 * 唯一用途是审批快照 {@code change_snapshot} 的序列化 / 反序列化。
 *
 * <h3>为什么不用 Spring 容器里的那个 {@code ObjectMapper}</h3>
 * <p>容器里的 ObjectMapper 由 {@code JacksonConfig} 配置，全局用的是
 * {@code yyyy-MM-dd HH:mm:ss} + {@code NON_NULL}，与本类一致。
 * 但本类被静态方法调用（{@code CategoryAuditServiceImpl} 里没有注入点），
 * 又要能在单元测试里脱离 Spring 容器跑，所以自持一个单例。
 *
 * <h3>⚠️ 快照里的日期格式必须是固定的</h3>
 * <p>{@code change_snapshot} 写进去时是什么格式，审批时读出来就必须是什么格式。
 * 若跟着系统默认走（{@code UNIX 时间戳} 或 ISO 带 T），
 * 出现"申请人写入、审批人读不出来"的问题只在跨时区或改配置时才暴露。
 * 这里把格式写死，两边一致。
 *
 * <h3>⚠️ 必须 {@code FAIL_ON_UNKNOWN_PROPERTIES = false}</h3>
 * <p>快照里存的是整个分类对象的 JSON。将来分类实体加减字段后，
 * 老快照会多出/缺少键 —— 严格模式会直接抛异常，导致<b>历史审批记录永远批不了</b>。
 * 关闭它，老快照仍能反序列化成"字段少几个"的对象。
 */
public final class JsonUtils {

    private static final String DATE_PATTERN = "yyyy-MM-dd HH:mm:ss";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    static {
        MAPPER.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        MAPPER.setDateFormat(new SimpleDateFormat(DATE_PATTERN));

        // ⚠️ 合并工程必须补这一段：B 的原 JsonUtils 只处理了 java.util.Date，
        //    而本工程的实体时间字段是 LocalDateTime（BaseEntity 里就是）。
        //    不注册 JavaTimeModule，序列化 CmsCategory 会直接抛
        //    "Java 8 date/time type not supported by default"。
        //    这里同时把格式钉成和 Date 一样的 yyyy-MM-dd HH:mm:ss，
        //    避免快照里出现两种风格的时间字符串（读的时候要按写的时候解）。
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern(DATE_PATTERN);
        JavaTimeModule javaTimeModule = new JavaTimeModule();
        javaTimeModule.addSerializer(LocalDateTime.class, new LocalDateTimeSerializer(formatter));
        javaTimeModule.addDeserializer(LocalDateTime.class, new LocalDateTimeDeserializer(formatter));
        MAPPER.registerModule(javaTimeModule);
        MAPPER.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    private JsonUtils() {
    }

    /**
     * 对象序列化为 JSON 字符串；入参为 null 时返回 null。
     */
    public static String toJson(Object obj) {
        if (obj == null) {
            return null;
        }
        try {
            return MAPPER.writeValueAsString(obj);
        } catch (Exception e) {
            throw new BusinessException("JSON序列化失败：" + e.getMessage());
        }
    }

    /**
     * JSON 字符串反序列化为指定类型；入参为空时返回 null。
     */
    public static <T> T fromJson(String json, Class<T> clazz) {
        if (json == null || json.isEmpty()) {
            return null;
        }
        try {
            return MAPPER.readValue(json, clazz);
        } catch (Exception e) {
            throw new BusinessException("JSON反序列化失败：" + e.getMessage());
        }
    }
}
