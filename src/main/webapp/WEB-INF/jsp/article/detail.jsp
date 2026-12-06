<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/common/taglib.jsp" %>
<%--
  ============================================================================
   文章详情  article/detail.jsp
  ----------------------------------------------------------------------------
   入口：GET /article/detail/{id}
   数据（ArticlePageController#detail）：
     article    CmsArticleDetailVO（继承 CmsArticleVO：id/title/status/statusDesc/
                categoryName/authorName/createTime/updateTime/publishTime + 正文/rejectReason）
     auditLogs  List<ArticleAuditLogVO>（stageDesc / auditorName / result / opinion / auditTime）
     按钮开关：canEdit / canSubmit / canAudit / canPublish / canWithdraw /
               canOffline / canArchive / canDelete

   ⚠️ 按钮是"服务端算好、按能力渲染"，不是"前端判断权限再隐藏"：
      前者即使有人手工构造 POST 请求，Service 与 PermissionAspect 还会再拦一道；
      后者一旦前端被绕过就全线失守。

   ⚠️ 下架必须填原因：Service 会把 reason 写进 sys_oper_log，
      这是"为什么下架"的唯一留档通道，所以输入框做成必填。
  ============================================================================
--%>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>
<c:set var="pageTitle" value="文章详情" scope="request"/>
<%@ include file="/WEB-INF/jsp/common/head.jsp" %>
<%@ include file="/WEB-INF/jsp/common/sidebar.jsp" %>

<div class="layout-main">

    <div class="page-header">
        <h2>${fn:escapeXml(article.title)}</h2>
        <div class="actions">
            <a class="btn" href="${ctx}/article/list">返回列表</a>
            <c:if test="${canEdit}">
                <a class="btn btn-primary" href="${ctx}/article/edit/${article.id}">编辑</a>
            </c:if>
        </div>
    </div>

    <c:if test="${not empty success}">
        <div class="alert alert-success" data-auto-hide>${fn:escapeXml(success)}</div>
    </c:if>

    <%-- ---------- 基本信息 ---------- --%>
    <div class="card">
        <div class="card-title">基本信息</div>

        <div class="meta-grid">
            <div class="meta-item">
                <span>文章 ID</span>
                <b>${article.id}</b>
            </div>
            <div class="meta-item">
                <span>当前状态</span>
                <div class="meta-value">
                    <c:choose>
                        <c:when test="${article.statusColor eq 'success'}">
                            <span class="badge badge-green">${article.statusDesc}</span>
                        </c:when>
                        <c:when test="${article.statusColor eq 'warning'}">
                            <span class="badge badge-orange">${article.statusDesc}</span>
                        </c:when>
                        <c:when test="${article.statusColor eq 'danger'}">
                            <span class="badge badge-red">${article.statusDesc}</span>
                        </c:when>
                        <c:when test="${article.statusColor eq 'primary'}">
                            <span class="badge badge-blue">${article.statusDesc}</span>
                        </c:when>
                        <c:otherwise>
                            <span class="badge badge-gray">${article.statusDesc}</span>
                        </c:otherwise>
                    </c:choose>
                </div>
            </div>
            <div class="meta-item">
                <span>分类</span>
                <b>${fn:escapeXml(article.categoryName)}</b>
            </div>
            <div class="meta-item">
                <span>作者</span>
                <b>${fn:escapeXml(article.authorName)}</b>
            </div>
            <div class="meta-item">
                <span>创建时间</span>
                <b>${fn:replace(article.createTime, 'T', ' ')}</b>
            </div>
            <div class="meta-item">
                <span>更新时间</span>
                <b>${fn:replace(article.updateTime, 'T', ' ')}</b>
            </div>
            <c:if test="${not empty article.publishTime}">
                <div class="meta-item">
                    <span>发布时间</span>
                    <b>${fn:replace(article.publishTime, 'T', ' ')}</b>
                </div>
            </c:if>
            <c:if test="${article.isTop == 1}">
                <div class="meta-item">
                    <span>置顶</span>
                    <div class="meta-value"><span class="badge badge-red">置顶</span></div>
                </div>
            </c:if>
        </div>

        <%-- 状态流程：把 10 态压缩成 5 个关键节点，只标记"已走过"和"当前在哪" --%>
        <div class="flow" style="margin-top:14px;">
            <span class="step ${article.status >= 0 ? 'done' : ''}">草稿</span>
            <span class="arrow">→</span>
            <span class="step ${article.status >= 1 ? 'done' : ''} ${article.status == 1 ? 'now' : ''}">编辑初审</span>
            <span class="arrow">→</span>
            <span class="step ${article.status >= 2 ? 'done' : ''} ${article.status == 2 ? 'now' : ''}">主编终审</span>
            <span class="arrow">→</span>
            <span class="step ${article.status >= 3 ? 'done' : ''} ${article.status == 3 ? 'now' : ''}">审核通过</span>
            <span class="arrow">→</span>
            <span class="step ${article.status >= 5 ? 'done' : ''} ${article.status == 5 ? 'now' : ''}">已发布</span>
            <c:if test="${article.status == 4}">
                <span class="arrow">｜</span><span class="step now" style="background:#fef0f0;border-color:#fde2e2;color:#c45656;">已驳回</span>
            </c:if>
        </div>
    </div>

    <%-- ---------- 驳回意见 ---------- --%>
    <c:if test="${not empty article.rejectReason}">
        <div class="alert alert-error">
            <b>驳回意见：</b>${fn:escapeXml(article.rejectReason)}
        </div>
    </c:if>

    <%-- ---------- 摘要与正文 ---------- --%>
    <div class="card">
        <div class="card-title">内容</div>

        <c:if test="${not empty article.summary}">
            <p class="text-muted" style="margin-bottom:12px;">
                <b>摘要：</b>${fn:escapeXml(article.summary)}
            </p>
        </c:if>

        <div class="article-body">${fn:escapeXml(article.content)}</div>
    </div>

    <%-- ---------- 审核流水 ---------- --%>
    <div class="card">
        <div class="card-title">审核流水</div>

        <c:choose>
            <c:when test="${empty auditLogs}">
                <div class="empty" style="padding:24px 0;">暂无审核记录</div>
            </c:when>
            <c:otherwise>
                <table class="table">
                    <thead>
                    <tr>
                        <th>环节</th>
                        <th>审核人</th>
                        <th>结论</th>
                        <th>意见</th>
                        <th>时间</th>
                    </tr>
                    </thead>
                    <tbody>
                    <c:forEach items="${auditLogs}" var="log">
                        <tr>
                            <td>${log.auditStageDesc}</td>
                            <td>${fn:escapeXml(log.auditorName)}</td>
                            <td>
                                <c:choose>
                                    <c:when test="${log.result == 1}">
                                        <span class="badge badge-green">${log.resultDesc}</span>
                                    </c:when>
                                    <c:otherwise>
                                        <span class="badge badge-red">${log.resultDesc}</span>
                                    </c:otherwise>
                                </c:choose>
                            </td>
                            <td>${fn:escapeXml(log.opinion)}</td>
                            <td class="nowrap">${fn:replace(log.auditTime, 'T', ' ')}</td>
                        </tr>
                    </c:forEach>
                    </tbody>
                </table>
            </c:otherwise>
        </c:choose>
    </div>

    <%-- ---------- 审核表单（仅审核环节 + 有权限 + 非本人） ---------- --%>
    <c:if test="${canAudit}">
        <div class="card">
            <div class="card-title">审核操作</div>

            <form method="post" action="${ctx}/article/audit/${article.id}" data-guard>
                <div class="form-item">
                    <label>审核结论</label>
                    <div class="check-group">
                        <label><input type="radio" name="auditAction" value="1" checked
                                      onclick="document.getElementById('opinionBox').style.display='none'">
                            通过</label>
                        <label><input type="radio" name="auditAction" value="2"
                                      onclick="document.getElementById('opinionBox').style.display='block'">
                            驳回</label>
                    </div>
                </div>

                <div class="form-item" id="opinionBox" style="display:none;">
                    <label for="auditOpinion"><span class="req">*</span>驳回意见</label>
                    <textarea class="textarea" id="auditOpinion" name="auditOpinion"
                              maxlength="500" style="min-height:80px"
                              placeholder="驳回时必须说明原因，作者会看到这段文字"></textarea>
                    <div class="form-tip">选择「驳回」后此项必填，Service 会校验并返回 11014。</div>
                </div>

                <div class="form-actions">
                    <button class="btn btn-primary" type="submit">提交审核</button>
                </div>
            </form>
        </div>
    </c:if>

    <%-- ---------- 其它状态流转动作 ---------- --%>
    <c:if test="${canSubmit or canPublish or canWithdraw or canOffline or canArchive or canDelete}">
        <div class="card">
            <div class="card-title">状态操作</div>

            <c:if test="${canSubmit}">
                <form method="post" action="${ctx}/article/submit/${article.id}" style="display:inline"
                      onsubmit="return confirm('确定提交初审吗？提交后不能再修改正文。')">
                    <button class="btn btn-primary" type="submit">提交初审</button>
                </form>
            </c:if>

            <c:if test="${canPublish}">
                <form method="post" action="${ctx}/article/publish/${article.id}" style="display:inline"
                      onsubmit="return confirm('确定立即发布这篇文章吗？')">
                    <button class="btn btn-success" type="submit">立即发布</button>
                </form>
            </c:if>

            <c:if test="${canWithdraw}">
                <form method="post" action="${ctx}/article/withdraw/${article.id}" style="display:inline"
                      onsubmit="return confirm('确定撤回这篇文章吗？撤回后读者将看不到它。')">
                    <button class="btn btn-warning" type="submit">撤回</button>
                </form>
            </c:if>

            <c:if test="${canArchive}">
                <form method="post" action="${ctx}/article/archive/${article.id}" style="display:inline"
                      onsubmit="return confirm('归档后不可再编辑或发布，确定吗？')">
                    <button class="btn btn-danger" type="submit">归档</button>
                </form>
            </c:if>

            <c:if test="${canDelete}">
                <form method="post" action="${ctx}/article/delete/${article.id}" style="display:inline"
                      onsubmit="return confirm('确定删除这篇文章吗？删除后不可恢复。')">
                    <button class="btn btn-danger" type="submit">删除</button>
                </form>
            </c:if>

            <%-- 下架要填原因，单独一行 --%>
            <c:if test="${canOffline}">
                <form method="post" action="${ctx}/article/offline/${article.id}" data-guard
                      style="margin-top:16px;"
                      onsubmit="return confirm('确定下架这篇文章吗？')">
                    <div class="form-row">
                        <div class="form-item" style="max-width:420px;">
                            <label for="reason"><span class="req">*</span>下架原因</label>
                            <input class="input" type="text" id="reason" name="reason" maxlength="200"
                                   placeholder="例如：内容涉及侵权，应版权方要求下架" required>
                        </div>
                        <div class="form-item" style="flex:0;">
                            <label>&nbsp;</label>
                            <button class="btn btn-danger" type="submit">下架</button>
                        </div>
                    </div>
                </form>
            </c:if>
        </div>
    </c:if>

    <%-- ---------- 版本历史 ---------- --%>
    <div class="card">
        <div class="card-title">版本历史（${fn:length(versions)} 条）</div>

        <c:choose>
            <c:when test="${empty versions}">
                <div class="empty" style="padding:24px 0;">
                    还没有历史版本 —— 每次保存草稿都会留一份快照
                </div>
            </c:when>
            <c:otherwise>
                <table class="table">
                    <thead>
                    <tr>
                        <th class="col-id">版本</th>
                        <th>标题快照</th>
                        <th>修改人</th>
                        <th>备注</th>
                        <th>时间</th>
                        <th class="col-ops">操作</th>
                    </tr>
                    </thead>
                    <tbody>
                    <c:forEach items="${versions}" var="v">
                        <tr>
                            <td class="col-id">
                                v${v.versionNo}
                                <c:if test="${v.isCurrent}">
                                    <span class="badge badge-green">当前</span>
                                </c:if>
                            </td>
                            <td>${fn:escapeXml(v.titleSnapshot)}</td>
                            <td>${empty v.modifierName ? '—' : fn:escapeXml(v.modifierName)}</td>
                            <td>${empty v.modifyRemark ? '—' : fn:escapeXml(v.modifyRemark)}</td>
                            <td class="nowrap">
                                ${fn:substring(fn:replace(v.createTime, 'T', ' '), 0, 16)}
                            </td>
                            <td class="col-ops">
                                <%-- 回滚只在"可编辑"状态下给（草稿/已驳回 + 本人）：
                                     已发布文章回滚等于直接改线上内容，不在本期范围 --%>
                                <c:if test="${canEdit and not v.isCurrent}">
                                    <form method="post"
                                          action="${ctx}/article/rollback/${article.id}"
                                          style="display:inline">
                                        <input type="hidden" name="versionNo" value="${v.versionNo}">
                                        <button class="btn btn-sm" type="submit"
                                                data-confirm="回滚会用第 ${v.versionNo} 版的标题与正文覆盖当前内容，确定吗？">
                                            回滚到此版
                                        </button>
                                    </form>
                                </c:if>
                            </td>
                        </tr>
                    </c:forEach>
                    </tbody>
                </table>
            </c:otherwise>
        </c:choose>
    </div>

</div>

<%@ include file="/WEB-INF/jsp/common/footer.jsp" %>
