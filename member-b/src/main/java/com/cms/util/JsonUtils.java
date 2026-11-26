package com.cms.util;

import com.cms.common.exception.BusinessException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.text.SimpleDateFormat;

/**
 * JSON 工具（Jackson ObjectMapper 单例）。
 *
 * <p>用于审批快照的序列化与反序列化，统一日期格式、忽略未知属性，
 * 避免在各处重复创建 ObjectMapper。</p>
 */
public final class JsonUtils {

    private static final String DATE_PATTERN = "yyyy-MM-dd HH:mm:ss";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    static {
        MAPPER.configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        MAPPER.setDateFormat(new SimpleDateFormat(DATE_PATTERN));
    }

    private JsonUtils() {
    }

    /** 对象序列化为 JSON 字符串 */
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

    /** JSON 字符串反序列化为指定类型 */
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
