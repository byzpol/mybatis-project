package com.lab.cms.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 报表统计专用 Mapper —— <b>只放聚合 SQL，不绑定任何实体</b>。
 *
 * <h3>为什么单独一个 Mapper，而不是塞进 {@code CmsArticleMapper}</h3>
 * <p>与 {@code LogStatsMapper} 同一个理由：聚合查询是<b>报表域的读模型</b>，
 * 它的读者是报表接口，不是文章业务。放在 {@code CmsArticleMapper} 里，
 * 会让"文章增删改"的 Mapper 慢慢长出一堆只被报表调用的 {@code COUNT/SUM}，
 * 最后没人说得清哪些方法是业务必需、哪些只是统计顺手加的。
 *
 * <p>本接口不继承 {@code BaseMapper}，因为它<b>没有对应的单一实体</b> ——
 * 一个方法读 {@code cms_article}，另一个读 {@code sys_login_log}。
 * 强行绑定 {@code SysReport} 会让"读登录日志"这件事看起来像在操作报表表。
 *
 * <h3>⚠️ 每条 SQL 都自己写 {@code deleted = 0}</h3>
 * <p>这些是手写 SQL，MyBatis-Plus 的逻辑删除拦截器<b>不会</b>替它们加条件。
 * 漏写就会把已删除的文章/日志算进报表，而报表是给人看总数的 ——
 * 多出来的数字没人能一眼发现，属于最难查的一类脏数据。
 * 因此每条聚合都显式带 {@code deleted = 0}，宁可啰嗦。
 */
@Mapper
public interface ReportStatsMapper {

    /** 按状态统计文章数（不含已逻辑删除）。 */
    @Select("SELECT COUNT(*) FROM cms_article WHERE deleted = 0 AND status = #{status}")
    long countArticleByStatus(@Param("status") int status);

    /** 全部有效文章的浏览量之和。 */
    @Select("SELECT IFNULL(SUM(view_count), 0) FROM cms_article WHERE deleted = 0")
    long sumArticleViewCount();

    /** 审核流水总条数（含通过与驳回，即"发生过多少次审核动作"）。 */
    @Select("SELECT COUNT(*) FROM cms_article_audit_log WHERE deleted = 0")
    long countAuditTotal();

    /** 按审核结果统计审核流水条数（1 通过 / 2 驳回）。 */
    @Select("SELECT COUNT(*) FROM cms_article_audit_log WHERE deleted = 0 AND result = #{result}")
    long countAuditByResult(@Param("result") int result);

    /** 按登录结果统计登录日志条数（1 成功 / 2 失败）。 */
    @Select("SELECT COUNT(*) FROM sys_login_log WHERE deleted = 0 AND login_status = #{loginStatus}")
    long countLoginByStatus(@Param("loginStatus") int loginStatus);

    /** 操作日志总条数。 */
    @Select("SELECT COUNT(*) FROM sys_oper_log WHERE deleted = 0")
    long countOperTotal();
}
