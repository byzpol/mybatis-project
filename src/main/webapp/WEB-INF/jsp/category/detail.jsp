<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/common/taglib.jsp" %>
<%--
  ============================================================================
   分类详情 + 审批  category/detail.jsp（V2-JSP）
  ----------------------------------------------------------------------------
   数据（CategoryPageController#detail）：
     category      CategoryVO
     auditLogs     List<CategoryAuditLogVO>（该分类的流水）
     pendingLogId  当前待审批流水 ID（审批动作传它，不是分类 ID）
     canAuditNow   true = 有 category:audit 且分类处于待审批（status=1）
     canManage     category:manage

   V2 的审批按“审批流水 ID”提交，所以通过/驳回的 action 是
   /category/approve/{pendingLogId} 与 /category/reject/{pendingLogId}。
  ============================================================================
--%>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>
<%@ include file="/WEB-INF/jsp/common/head.jsp" %>
<%@ include file="/WEB-INF/jsp/common/sidebar.jsp" %>

<div class="layout-main">

    <div class="page-header">
        <h2>${pageTitle}</h2>
        <span class="sub">ID ${category.id}</span>
        <div class="actions">
            <c:if test="${canManage}">
                <a class="btn" href="${ctx}/category/edit/${category.id}">编辑</a>
            </c:if>
            <a class="btn" href="${ctx}/category/list">返回列表</a>
        </div>
    </div>

    <c:if test="${not empty success}">
        <div class="alert alert-success" data-auto-hide>${fn:escapeXml(success)}</div>
    </c:if>
    <c:if test="${not empty error}">
        <div class="alert alert-error" data-auto-hide>${fn:escapeXml(error)}</div>
    </c:if>

    <%-- ---------- 一、基本信息 ---------- --%>
    <div class="card">
        <div class="card-title">基本信息</div>
        <dl class="detail-list">
            <dt>分类名称</dt>
            <dd><b>${fn:escapeXml(category.categoryName)}</b></dd>

            <dt>分类编码</dt>
            <dd><code>${fn:escapeXml(category.categoryCode)}</code></dd>

            <dt>层级</dt>
            <dd>
                <c:choose>
                    <c:when test="${category.level == 1}">一级分类</c:when>
                    <c:when test="${category.level == 2}">二级分类</c:when>
                    <c:otherwise>三级分类</c:otherwise>
                </c:choose>
            </dd>

            <dt>排序</dt>
            <dd>${category.sortNo}</dd>

            <dt>已挂文章</dt>
            <dd>${category.articleCount} 篇</dd>

            <dt>状态</dt>
            <dd>
                <c:choose>
                    <c:when test="${category.status == 2}">
                        <span class="badge badge-green">${category.statusDesc}</span>
                        <span class="text-muted">（可被文章选用）</span>
                    </c:when>
                    <c:when test="${category.status == 1}">
                        <span class="badge badge-orange">${category.statusDesc}</span>
                        <span class="text-muted">（尚未生效，文章编辑页看不到它）</span>
                    </c:when>
                    <c:when test="${category.status == 3}">
                        <span class="badge badge-red">${category.statusDesc}</span>
                        <span class="text-muted">（可按驳回意见修改后再次提交）</span>
                    </c:when>
                    <c:otherwise>
                        <span class="badge badge-gray">${category.statusDesc}</span>
                    </c:otherwise>
                </c:choose>
            </dd>

            <dt>描述</dt>
            <dd>${empty category.description ? '—' : fn:escapeXml(category.description)}</dd>

            <dt>创建时间</dt>
            <dd>${fn:substring(fn:replace(category.createTime, 'T', ' '), 0, 16)}</dd>

            <dt>更新时间</dt>
            <dd>${fn:substring(fn:replace(category.updateTime, 'T', ' '), 0, 16)}</dd>
        </dl>

        <%-- 状态流程条：5 态里的“主路径” --%>
        <div class="flow" style="margin-top:14px;">
            <span class="step done">已创建</span>
            <span class="arrow">→</span>
            <span class="step ${category.status == 1 ? 'now' : (category.status == 0 ? '' : 'done')}">待审批</span>
            <span class="arrow">→</span>
            <c:choose>
                <c:when test="${category.status == 2}">
                    <span class="step now">已启用</span>
                </c:when>
                <c:when test="${category.status == 3}">
                    <span class="step now" style="background:#fef0f0;border-color:#fde2e2;color:#c45656;">
                        已驳回
                    </span>
                </c:when>
                <c:when test="${category.status == 4}">
                    <span class="step now">已停用</span>
                </c:when>
                <c:otherwise>
                    <span class="step">已启用</span>
                </c:otherwise>
            </c:choose>
        </div>
    </div>

    <%-- ---------- 二、审批表单（仅待审批 + 有审批权） ---------- --%>
    <c:if test="${canAuditNow}">
        <div class="card">
            <div class="card-title">审批操作</div>

            <form method="post" action="${ctx}/category/approve/${pendingLogId}" id="auditForm">
                <input type="hidden" name="categoryId" value="${category.id}">
                <div class="form-item">
                    <label>审批意见</label>
                    <textarea class="textarea" name="opinion" rows="3" maxlength="200"
                              placeholder="通过时选填；驳回时必填，写清不通过的原因"></textarea>
                    <div class="form-tip">
                        驳回必须填写意见 —— 创建人需要知道哪里不合规，否则只能反复猜、反复提交。
                    </div>
                </div>

                <div class="form-actions">
                    <button class="btn btn-success" type="submit" data-guard>审批通过</button>
                    <button class="btn btn-danger" type="submit" data-guard
                            formaction="${ctx}/category/reject/${pendingLogId}"
                            data-confirm="确定驳回该分类吗？">审批驳回</button>
                </div>
            </form>
        </div>
    </c:if>

    <%-- ---------- 三、维护操作 ---------- --%>
    <c:if test="${canManage}">
        <div class="card">
            <div class="card-title">维护操作</div>

            <div class="form-actions">
                <a class="btn" href="${ctx}/category/edit/${category.id}">编辑信息</a>

                <%-- 启停用：V2 必须提申请，审批通过后才生效 --%>
                <c:if test="${category.status == 2}">
                    <form method="post" action="${ctx}/category/status/${category.id}" style="display:inline">
                        <input type="hidden" name="changeType" value="4">
                        <button class="btn" type="submit"
                                data-confirm="确定提交停用申请吗？审批通过后文章不能再选它。">
                            申请停用
                        </button>
                    </form>
                </c:if>
                <c:if test="${category.status == 4}">
                    <form method="post" action="${ctx}/category/status/${category.id}" style="display:inline">
                        <input type="hidden" name="changeType" value="3">
                        <button class="btn btn-success" type="submit"
                                data-confirm="确定提交启用申请吗？">
                            申请启用
                        </button>
                    </form>
                </c:if>

                <form method="post" action="${ctx}/category/delete/${category.id}"
                      style="display:inline;margin-left:auto;">
                    <button class="btn btn-danger" type="submit"
                            data-confirm="将提交删除申请，审批通过后不可恢复。确定继续吗？">
                        申请删除
                    </button>
                </form>
            </div>
        </div>
    </c:if>

    <%-- ---------- 四、审批流水 ---------- --%>
    <div class="card">
        <div class="card-title">审批流水（${fn:length(auditLogs)} 条）</div>

        <c:choose>
            <c:when test="${empty auditLogs}">
                <div class="empty">
                    <span class="icon">🕘</span>
                    还没有审批记录
                </div>
            </c:when>
            <c:otherwise>
                <table class="table">
                    <thead>
                    <tr>
                        <th class="col-id">#</th>
                        <th>变更类型</th>
                        <th>申请人</th>
                        <th>审批人</th>
                        <th>结果</th>
                        <th>意见</th>
                        <th>时间</th>
                    </tr>
                    </thead>
                    <tbody>
                    <c:forEach items="${auditLogs}" var="log" varStatus="st">
                        <tr>
                            <td class="col-id">${st.count}</td>
                            <td>${fn:escapeXml(log.changeTypeDesc)}</td>
                            <td>${empty log.applicantName ? '—' : fn:escapeXml(log.applicantName)}</td>
                            <td>${empty log.approverName ? '—' : fn:escapeXml(log.approverName)}</td>
                            <td>
                                <c:choose>
                                    <c:when test="${log.auditResult == 1}">
                                        <span class="badge badge-green">${log.auditResultDesc}</span>
                                    </c:when>
                                    <c:when test="${log.auditResult == 2}">
                                        <span class="badge badge-red">${log.auditResultDesc}</span>
                                    </c:when>
                                    <c:otherwise>
                                        <span class="badge badge-orange">${log.auditResultDesc}</span>
                                    </c:otherwise>
                                </c:choose>
                            </td>
                            <td>${empty log.auditOpinion ? '—' : fn:escapeXml(log.auditOpinion)}</td>
                            <td class="nowrap">
                                <c:choose>
                                    <c:when test="${not empty log.auditTime}">
                                        ${fn:substring(fn:replace(log.auditTime, 'T', ' '), 0, 19)}
                                    </c:when>
                                    <c:otherwise>
                                        ${fn:substring(fn:replace(log.applyTime, 'T', ' '), 0, 19)}
                                    </c:otherwise>
                                </c:choose>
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
