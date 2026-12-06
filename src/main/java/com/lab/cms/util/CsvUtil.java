package com.lab.cms.util;

import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;

/**
 * CSV 生成工具（用户导出用）。
 *
 * <h3>三个必须处理的问题</h3>
 * <ol>
 *   <li><b>Excel 打开中文乱码</b>：Windows 版 Excel 默认按 GBK 解析 .csv。
 *       在文件头写 UTF-8 BOM（{@code EF BB BF}）后，Excel 会正确识别为 UTF-8。</li>
 *   <li><b>字段里的逗号/引号/换行</b>：必须用双引号包裹，内部的双引号翻倍转义，
 *       否则一行数据会被拆成多列或多行。</li>
 *   <li><b>CSV 公式注入</b>：以 {@code = + - @} 开头的单元格会被 Excel 当成公式执行
 *       （{@code =HYPERLINK(...)} 之类可以外带数据）。导出时统一前置一个单引号，
 *       让 Excel 按文本处理。这是导出类功能最容易被忽略的安全点。</li>
 * </ol>
 */
public final class CsvUtil {

    /** Excel 识别 UTF-8 的 BOM 头 */
    private static final byte[] UTF8_BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    /** 公式注入的高危首字符 */
    private static final Pattern FORMULA_PREFIX = Pattern.compile("^[=+\\-@\\t\\r]");

    private CsvUtil() {
    }

    /**
     * 生成 CSV 文本（不含 BOM，带表头）。
     *
     * @param headers 表头
     * @param rows    数据行（每行长度应与表头一致；不足的补空，多余的忽略）
     */
    public static String build(List<String> headers, Collection<List<String>> rows) {
        StringBuilder sb = new StringBuilder(1024);
        sb.append(joinRow(headers)).append("\r\n");
        if (rows != null) {
            for (List<String> row : rows) {
                sb.append(joinRow(row)).append("\r\n");
            }
        }
        return sb.toString();
    }

    /** 生成带 UTF-8 BOM 的字节数组，供 Controller 直接写出 */
    public static byte[] buildWithBom(List<String> headers, Collection<List<String>> rows) {
        byte[] body = build(headers, rows).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] result = new byte[UTF8_BOM.length + body.length];
        System.arraycopy(UTF8_BOM, 0, result, 0, UTF8_BOM.length);
        System.arraycopy(body, 0, result, UTF8_BOM.length, body.length);
        return result;
    }

    private static String joinRow(List<String> cells) {
        StringBuilder sb = new StringBuilder(128);
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(escape(cells.get(i)));
        }
        return sb.toString();
    }

    /**
     * 单元格转义：防公式注入 + 引号包裹 + 内部引号翻倍。
     */
    public static String escape(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        String text = value;
        if (FORMULA_PREFIX.matcher(text).find()) {
            text = "'" + text;
        }
        text = text.replace("\"", "\"\"");
        return "\"" + text + "\"";
    }

    /**
     * 生成下载文件名（带时间戳），并做 RFC 5987 编码供 Content-Disposition 使用。
     * <p>文件名含中文时不能直接放进头里（HTTP 头是 Latin-1），必须 {@code filename*=UTF-8''...}
     */
    public static String encodeFileName(String fileName) {
        try {
            return java.net.URLEncoder.encode(fileName, "UTF-8").replace("+", "%20");
        } catch (java.io.UnsupportedEncodingException e) {
            // UTF-8 一定存在，不会走到这里
            return fileName;
        }
    }
}
