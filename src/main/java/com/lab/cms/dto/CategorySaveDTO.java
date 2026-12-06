package com.lab.cms.dto;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.io.Serializable;

/**
 * 分类新增 / 编辑入参。
 *
 * <h3>为什么新增与编辑共用一个 DTO</h3>
 * <p>两者要填的字段完全相同（编码、名称、父级、排序、描述），差别只在"有没有 id"——
 * 而那是<b>路径变量</b>，不是请求体字段。
 * 拆成两个类会产生两份几乎一样的校验注解，改一处忘一处就出现
 * "新增校验了长度、编辑没校验"的漏洞。
 *
 * <h3>⚠️ 请求体里刻意<b>没有</b> {@code id}</h3>
 * <p>id 走 URL 路径（{@code PUT /categories/{id}}）。若两处都能传 id，
 * 就必须定义"以哪个为准"，而这条规则本身是 bug 的温床。
 *
 * <h3>⚠️ 刻意<b>没有</b> {@code level} / {@code status} / {@code isLeaf} 字段</h3>
 * <p>这三个是"派生字段"，由 Service 计算，不接受入参 —— 防批量赋值（Mass Assignment）：
 * <ul>
 *   <li>{@code level}：由 {@code parentId} 决定（父级为 0 则 1，否则父级层 +1）。</li>
 *   <li>{@code status}：新建一律为 <b>已启用(2)</b>；要改走
 *       {@code PUT /categories/{id}/status}，那是一个显式的、会被记进操作日志的动作。</li>
 *   <li>{@code isLeaf}：由"有没有子分类"决定，Service 在增删时维护。</li>
 * </ul>
 * 与 {@code CmsArticleSaveDTO} 不让前端传 {@code status} / {@code authorId} 是同一条原则。
 *
 * <h3>⚠️ {@code categoryCode} 可以不传</h3>
 * <p>库表 {@code category_code} 是业务唯一列，但要求每个前端表单都手填编码
 * 是把内部约束转嫁给用户。所以：<b>不传时由 Service 自动生成</b>
 * （基于名称拼音不可靠，改为 {@code CAT_} + 时间戳后缀，保证唯一且可读）；
 * 传了就按传入值做唯一性校验。这样旧前端不改也能用。
 */
@Data
public class CategorySaveDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 分类编码，业务唯一，可选。
     * <p>长度 ≤ 50（与库表 {@code category_code VARCHAR(50)} 对齐）。
     * <p>字符集限定为大写字母、数字、下划线 —— 编码要能安全出现在 URL 参数、
     * 日志、导出文件名里，放开中文和空格会在这三个地方各炸一次。
     */
    @Size(max = 50, message = "分类编码不能超过 50 个字符")
    @Pattern(regexp = "^[A-Z0-9_]*$", message = "分类编码只能包含大写字母、数字和下划线")
    private String categoryCode;

    /**
     * 分类名称。
     * <p>校验：非空 + 长度 ≤ 50（与库表 {@code category_name VARCHAR(50)} 对齐）。
     * <p>⚠️ 长度必须在这里卡住：传 51 个字符在严格模式下会报
     * {@code Data too long for column}，那是 <b>500</b> 而不是 400 ——
     * 属于"把用户的输入错误报成服务端故障"。
     */
    @NotBlank(message = "分类名称不能为空")
    @Size(max = 50, message = "分类名称不能超过 50 个字符")
    private String categoryName;

    /**
     * 父分类 ID。不传或传 {@code null} 视为 {@code 0}（顶级分类）。
     * <p>本项目分类<b>最多三级</b>（库表 {@code level} 支持 1/2/3），
     * 给三级分类再挂子级会返回 400。
     */
    private Long parentId;

    /** 同级排序号，越小越靠前。不传视为 0。字段名已随库表改为 {@code sortNo}。 */
    private Integer sortNo;

    /** 分类描述，长度 ≤ 255（与库表 {@code description VARCHAR(255)} 对齐）。 */
    @Size(max = 255, message = "分类描述不能超过 255 个字符")
    private String description;
}
