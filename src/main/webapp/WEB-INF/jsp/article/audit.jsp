<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/common/taglib.jsp" %>
<%--
  ============================================================================
   审核中心  article/audit.jsp
  ----------------------------------------------------------------------------
   入口：GET /article/audit?status=1|2
   数据（ArticlePageController#auditList）：
     pageData   PageResult<CmsArticleVO>  当前环节的待审列表
     auditStage 1=待编辑初审  2=待主编终审（决定 tab 高亮）
     query      查询条件（保留 title 搜索）

   两个 tab 分别对应文章状态机的两个审核环节：
     状态 1 PENDING_EDITOR —— 编辑初审
     状态 2 PENDING_CHIEF  —— 主编终审
   初审通过后文章自动进入状态 2，所以"待终审"这一栏就是初审放行的那批。

   ⚠️ 本页只负责"看和挑"，真正的审核动作在详情页做 —
      因为审核必须看到正文，光看标题无法判断，把审核表单放在列表里是反人性的。
  ============================================================================
--%>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>
<%@ include file="/WEB-INF/jsp/common/head.jsp" %>
<%@ include file="/WEB-INF/jsp/common/sidebar.jsp" %>

<div class="layout-main">

    <div class="page-header">
        <h2>审核中心</h2>
        <span class="sub">当前环节共 ${pageData.total} 篇待处理</span>
    </div>

    <c:if test="${not empty success}">
        <div class="alert alert-success" data-auto-hide>${fn:escapeXml(success)}</div>
    </c:if>

    <%-- ---------- 两个环节的 tab ---------- --%>
    <div class="card">
        <a class="btn ${auditStage == 1 ? 'btn-primary' : ''}"
           href="${ctx}/article/audit?status=1">待编辑初审</a>
        <a class="btn ${auditStage == 2 ? 'btn-primary' : ''}"
           href="${ctx}/article/audit?status=2">待主编终审</a>

        <form method="get" action="${ctx}/article/audit" style="display:inline-block;margin-left:16px;">
            <input type="hidden" name="status" value="${auditStage}">
            <input class="input" type="text" name="title" style="width:200px;display:inline-block;"
                   value="${fn:escapeXml(query.title)}" placeholder="按标题搜索">
            <button class="btn" type="submit">搜索</button>
        </form>
    </div>

    <%-- ---------- 待审列表 ---------- --%>
    <div class="audit-grid">
    <div class="card">
        <div class="card-title">待审文章 <span class="text-muted">点击查看正文并审核</span></div>
        <c:choose>
            <c:when test="${empty pageData.records}">
                <div class="empty">
                    <span class="icon">✅</span>
                    当前环节没有待审核的文章
                </div>
            </c:when>
            <c:otherwise>
                <table class="table">
                    <thead>
                    <tr>
                        <th class="col-id">ID</th>
                        <th>标题</th>
                        <th>分类</th>
                        <th>作者</th>
                        <th>状态</th>
                        <th>提交时间</th>
                        <th class="col-ops">操作</th>
                    </tr>
                    </thead>
                    <tbody>
                    <c:forEach items="${pageData.records}" var="row">
                        <tr>
                            <td class="col-id">${row.id}</td>
                            <td>
                                <a class="title-cell" href="${ctx}/article/detail/${row.id}"
                                   title="${fn:escapeXml(row.title)}">${fn:escapeXml(row.title)}</a>
                            </td>
                            <td>${fn:escapeXml(row.categoryName)}</td>
                            <td>
                                <span class="user-inline">
                                    <span class="avatar-xs tone-${row.authorId % 5}">${fn:substring(row.authorName, 0, 1)}</span>
                                    ${fn:escapeXml(row.authorName)}
                                </span>
                            </td>
                            <td>
                                <span class="badge ${row.status == 1 ? 'badge-orange' : 'badge-blue'}">
                                    ${row.statusDesc}
                                </span>
                            </td>
                            <td class="nowrap">
                                ${fn:substring(fn:replace(row.updateTime, 'T', ' '), 0, 16)}
                            </td>
                            <td class="col-ops">
                                <a class="btn btn-sm btn-warning" href="${ctx}/article/detail/${row.id}">
                                    查看并审核
                                </a>
                            </td>
                        </tr>
                    </c:forEach>
                    </tbody>
                </table>

                <div class="pagination">
                    <span class="total">共 ${pageData.total} 条，第 ${pageData.current} / ${pageData.pages} 页</span>

                    <c:url var="prevUrl" value="/article/audit">
                        <c:param name="status" value="${auditStage}"/>
                        <c:param name="page" value="${pageData.current - 1}"/>
                        <c:param name="size" value="${pageData.size}"/>
                        <c:if test="${not empty query.title}"><c:param name="title" value="${query.title}"/></c:if>
                    </c:url>
                    <c:choose>
                        <c:when test="${pageData.current > 1}"><a href="${prevUrl}">上一页</a></c:when>
                        <c:otherwise><span class="disabled">上一页</span></c:otherwise>
                    </c:choose>

                    <span class="cur">${pageData.current}</span>

                    <c:url var="nextUrl" value="/article/audit">
                        <c:param name="status" value="${auditStage}"/>
                        <c:param name="page" value="${pageData.current + 1}"/>
                        <c:param name="size" value="${pageData.size}"/>
                        <c:if test="${not empty query.title}"><c:param name="title" value="${query.title}"/></c:if>
                    </c:url>
                    <c:choose>
                        <c:when test="${pageData.current < pageData.pages}"><a href="${nextUrl}">下一页</a></c:when>
                        <c:otherwise><span class="disabled">下一页</span></c:otherwise>
                    </c:choose>
                </div>
            </c:otherwise>
        </c:choose>
    </div>

    <aside class="audit-aside">
        <div class="card">
            <div class="card-title">当前环节</div>
            <div class="audit-queue-count">${pageData.total}<small>篇待处理</small></div>
            <div class="audit-queue-stage">${auditStage == 1 ? '编辑初审' : '主编终审'}</div>

            <div class="audit-mini-flow">
                <div class="audit-mini-step ${auditStage == 1 ? 'active' : 'done'}">
                    <span></span><b>编辑初审</b>
                </div>
                <div class="audit-mini-step ${auditStage == 2 ? 'active' : ''}">
                    <span></span><b>主编终审</b>
                </div>
                <div class="audit-mini-step">
                    <span></span><b>发布上线</b>
                </div>
            </div>
        </div>

        <div class="card">
            <div class="card-title">审核规范</div>
            <ul class="tip-list">
                <li>初审看标题、分类与正文完整性。</li>
                <li>终审看价值判断、合规风险与发布时机。</li>
                <li>驳回必须填写意见，作者会在详情页看到。</li>
            </ul>
        </div>
    </aside>
    </div>

</div>

<%@ include file="/WEB-INF/jsp/common/footer.jsp" %>
