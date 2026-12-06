package com.lab.cms.service;

import com.lab.cms.common.result.PageQuery;
import com.lab.cms.common.result.PageResult;
import com.lab.cms.dto.ExportTaskSubmitDTO;
import com.lab.cms.vo.ExportTaskVO;

/**
 * 异步导出任务中心。
 *
 * <h3>为什么要有"任务"这一层</h3>
 * <p>同步导出把"查询 + 写文件"都压在请求线程里：数据一多，前端超时、网关 504、用户重复点。
 * 任务中心把它拆成四步，每一步都可观测：
 * <pre>
 *   提交（毫秒返回任务号） → 后台线程分段写文件（进度可查） → 成功（可下载） → 过期（自动清理）
 * </pre>
 *
 * <h3>关键设计</h3>
 * <ul>
 *   <li><b>任务与文件解耦</b>：任务表记文件路径与过期时间，文件放磁盘，库不被 BLOB 撑大；</li>
 *   <li><b>权限在提交时校验一次、执行时复用快照</b>：数据范围由发起人身份决定，
 *       后台线程通过 {@code LoginUserContext} 还原身份 —— 异步结果与同步结果<b>行数必须一致</b>；</li>
 *   <li><b>下载鉴权独立于提交</b>：只有发起人本人或超管能下载，任务号不能当"共享链接"用。</li>
 * </ul>
 */
public interface ExportTaskService {

    /**
     * 提交任务（立即返回，实际执行在线程池里）。
     *
     * @return 任务号
     */
    String submit(ExportTaskSubmitDTO dto);

    /** 我的任务分页（超管可看全部） */
    PageResult<ExportTaskVO> page(PageQuery query, boolean onlyMine);

    /** 任务详情（含进度） */
    ExportTaskVO detail(Long id);

    /**
     * 读取任务文件（下载）。
     *
     * @return {@code [0]=文件名, [1]=文件字节}
     * @throws com.lab.cms.common.exception.BusinessException 任务不属于自己、未成功、文件已过期
     */
    Object[] readFile(Long id);

    /** 删除任务（同时删文件；只能删自己的或超管删） */
    void delete(Long id);

    /**
     * 清理过期任务：把超过保留期的成功/失败任务标记为"已过期"并删文件。
     *
     * @return 本次清理条数
     */
    int cleanupExpired();
}
