package com.lab.cms.common.enums;

import lombok.Getter;

import java.util.Arrays;

/**
 * 分类状态枚举（5 态），对应 {@code cms_category.status}。
 *
 * <h3>这是四域合并里最容易被忽略的一处语义变更</h3>
 * <p>A（内容域）原来把 {@code cms_category.status} 设计成 <b>2 态</b>：
 * {@code 0=停用 / 1=启用}；B（分类域）接管这张表后改成 <b>5 态</b>，
 * 并且 {@code 2} 才是"已启用"。
 *
 * <p>后果非常隐蔽：所有 {@code status == 1} 的判断从"启用"变成了"待审批"，
 * <b>不报错、不抛异常，只是查不到数据、建不了子分类</b>。
 * 这类问题靠编译和启动都发现不了，所以本类存在的第一个目的就是
 * <b>让所有状态判断都经过枚举，禁止在业务代码里再写裸数字</b>。
 *
 * <h3>状态机</h3>
 * <pre>
 *   DRAFT(0) ──提交──▶ PENDING(1) ──通过──▶ ENABLED(2) ──停用──▶ DISABLED(4)
 *                          │                                        │
 *                          └──驳回──▶ REJECTED(3)              ──启用──▶ ENABLED(2)
 *                                          │
 *                                          └──重新提交──▶ PENDING(1)
 * </pre>
 *
 * <h3>为什么类名带 Enum 后缀</h3>
 * <p>B 的原始代码里就叫 {@code CategoryStatusEnum}（包 {@code com.cms.enums}）。
 * 合并时只迁包不改名，B 那边 {@code import} 换一行就能编过，不用动业务代码。
 * A 侧的 {@code ArticleStatus} 没有后缀，两套命名并存是历史事实，
 * 这里优先保证"迁移成本最低"，而不是"命名统一"。
 */
@Getter
public enum CategoryStatusEnum {

    /** 草稿：刚建、还没提交审批。 */
    DRAFT(0, "草稿", "info"),

    /** 待审批：已提交，等管理员审批。 */
    PENDING(1, "待审批", "warning"),

    /** 已启用：可被文章选用。**业务代码判断"可用"只认这一个值。** */
    ENABLED(2, "已启用", "success"),

    /** 已驳回：审批未通过，可修改后重新提交。 */
    REJECTED(3, "已驳回", "danger"),

    /** 已停用：不再可被选用，但历史文章仍指向它。 */
    DISABLED(4, "已停用", "info");

    /** 状态码，与数据库 {@code cms_category.status} 严格一致。 */
    private final Integer code;

    /** 中文描述。 */
    private final String description;

    /** 前端 Element Plus {@code el-tag} 的 type：info/warning/success/danger。 */
    private final String color;

    CategoryStatusEnum(Integer code, String description, String color) {
        this.code = code;
        this.description = description;
        this.color = color;
    }

    /**
     * 按 code 反查，查不到抛异常。
     * <p>用于"这条数据的 status 必须合法"的场景（如审批流转前）。
     */
    public static CategoryStatusEnum of(Integer code) {
        if (code == null) {
            throw new IllegalArgumentException("分类状态码不能为 null");
        }
        return Arrays.stream(values())
                .filter(s -> s.code.equals(code))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "未知的分类状态码：" + code + "（合法值 0~4）"));
    }

    /**
     * 按 code 反查，查不到返回 {@code null}。
     * <p>用于"从库里读出来的历史脏数据"：一条脏数据不该让整个分类列表 500。
     */
    public static CategoryStatusEnum ofNullable(Integer code) {
        if (code == null) {
            return null;
        }
        return Arrays.stream(values())
                .filter(s -> s.code.equals(code))
                .findFirst()
                .orElse(null);
    }

    /**
     * 取中文描述，未知码返回"未知"。
     *
     * <p>⚠️ 兜底给"未知"而不是抛异常：展示层遇到脏数据只应影响这一个字段，
     * 不能让整个列表接口挂掉。
     */
    public static String descOf(Integer code) {
        CategoryStatusEnum e = ofNullable(code);
        return e == null ? "未知" : e.description;
    }

    /**
     * 取前端标签颜色，未知码返回 {@code info}。
     */
    public static String colorOf(Integer code) {
        CategoryStatusEnum e = ofNullable(code);
        return e == null ? "info" : e.color;
    }

    /**
     * 判断是否为"已启用"——<b>全项目判断分类可用性的唯一入口</b>。
     *
     * <p>⚠️ 绝对不要写成 {@code status == 1}：那是 A 的旧 2 态口径，
     * 在新 5 态里 {@code 1} 是"待审批"，语义完全相反。
     */
    public static boolean isEnabled(Integer code) {
        return ENABLED.code.equals(code);
    }

    /** 实例版 {@link #isEnabled(Integer)}，用于已有枚举对象的场景。 */
    public boolean isEnabled() {
        return this == ENABLED;
    }

    /**
     * 判断是否为"待审批"。
     *
     * <p>存在意义：{@code changeStatus} 要挡住"绕过审批直接把待审批分类改成已启用"，
     * 判据就是这一条。写成 {@code status == 1} 一样能跑，
     * 但下一个人读到时得回去翻枚举才知道 1 是什么 —— 而 1 在 A 的旧口径里是"启用"，
     * 恰好是最容易读反的那个值。
     */
    public static boolean isPending(Integer code) {
        return PENDING.code.equals(code);
    }
}
