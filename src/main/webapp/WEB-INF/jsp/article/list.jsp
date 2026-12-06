<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/common/taglib.jsp" %>
<%--
  ============================================================================
   文章列表  article/list.jsp
  ----------------------------------------------------------------------------
   复用：本页同时服务三个入口
     GET /article/list   文章管理（审核人看全站，投稿人只看自己）
     GET /article/mine   我的文章（强制只看自己）
   数据（ArticlePageController#fillListModel）：
     pageData   PageResult<CmsArticleVO>（records / total / current / size / pages）
     query      CmsArticleQueryDTO（用于回显筛选条件）
     categories 分类树（下拉用）
     statuses   ArticleStatus[]（状态下拉用）
     canAudit   当前用户是否有审核权（决定"审核"按钮与"审核中心"入口）
     canCreate  当前用户是否有创建权（决定"写新文章"按钮）

   ⚠️ 为什么每一行都要重新判断"能不能编辑"，而不是统一显示按钮：
      服务端渲染没有前端路由守卫，按钮一旦渲染出去，
      用户点下去就会真的发请求。宁可少显示一个按钮，
      也不要让用户看到一个"点了就 403"的按钮。
  ============================================================================
--%>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>
<%@ include file="/WEB-INF/jsp/common/head.jsp" %>
<%@ include file="/WEB-INF/jsp/common/sidebar.jsp" %>

<div class="layout-main">

    <div class="page-header">
        <h2>${pageTitle}</h2>
        <span class="sub">共 ${pageData.total} 篇</span>
        <div class="actions">
            <c:if test="${canAudit}">
                <a class="btn" href="${ctx}/article/audit">审核中心</a>
            </c:if>
            <c:if test="${canCreate}">
                <a class="btn btn-primary" href="${ctx}/article/create">写新文章</a>
            </c:if>
        </div>
    </div>

    <%-- 操作结果提示：由 RedirectAttributes 的 flash 属性带过来，读一次即消失 --%>
    <c:if test="${not empty success}">
        <div class="alert alert-success" data-auto-hide>${fn:escapeXml(success)}</div>
    </c:if>
    <c:if test="${not empty error}">
        <div class="alert alert-error" data-auto-hide>${fn:escapeXml(error)}</div>
    </c:if>

    <%-- ---------- 筛选条 ---------- --%>
    <div class="card">
        <form method="get" action="${ctx}${activeMenu eq 'article-mine' ? '/article/mine' : '/article/list'}">
            <div class="filter-bar">
                <div class="form-item wide">
                    <label>标题</label>
                    <input class="input" type="text" name="title"
                           value="${fn:escapeXml(query.title)}" placeholder="输入标题关键字">
                </div>

                <div class="form-item">
                    <label>状态</label>
                    <select class="select" name="status">
                        <option value="">全部</option>
                        <c:forEach items="${statuses}" var="s">
                            <option value="${s.code}" ${query.status == s.code ? 'selected' : ''}>
                                ${s.description}
                            </option>
                        </c:forEach>
                    </select>
                </div>

                <div class="form-item">
                    <label>分类</label>
                    <select class="select" name="categoryId">
                        <option value="">全部</option>
                        <%-- 分类是树形结构，必须逐层展开 —— 只遍历一层的话子分类不会出现。
                             目前库里只有两级（level 1/2），第三层是防御性预留。 --%>
                        <c:forEach items="${categories}" var="cat">
                            <option value="${cat.id}" ${query.categoryId == cat.id ? 'selected' : ''}>
                                ${cat.categoryName}
                            </option>
                            <c:forEach items="${cat.children}" var="sub">
                                <option value="${sub.id}" ${query.categoryId == sub.id ? 'selected' : ''}>
                                    &nbsp;&nbsp;└ ${sub.categoryName}
                                </option>
                                <c:forEach items="${sub.children}" var="sub2">
                                    <option value="${sub2.id}" ${query.categoryId == sub2.id ? 'selected' : ''}>
                                        &nbsp;&nbsp;&nbsp;&nbsp;└ ${sub2.categoryName}
                                    </option>
                                </c:forEach>
                            </c:forEach>
                        </c:forEach>
                    </select>
                </div>

                <div class="form-item">
                    <button class="btn btn-primary" type="submit">查 询</button>
                    <a class="btn" href="${ctx}${activeMenu eq 'article-mine' ? '/article/mine' : '/article/list'}">重 置</a>
                </div>
            </div>
        </form>
    </div>

    <%-- ---------- 数据表格 ---------- --%>
    <div class="card">
        <div class="card-title">${activeMenu eq 'article-mine' ? '我的文章' : '文章列表'}
            <span class="text-muted">${activeMenu eq 'article-mine' ? '草稿、审核中与已发布' : '按标题、状态与分类筛选'}</span>
        </div>
        <c:choose>
            <c:when test="${empty pageData.records}">
                <div class="empty">
                    <span class="icon">📄</span>
                    没有符合条件的文章
                </div>
            </c:when>
            <c:otherwise>
                <table class="table">
                    <thead>
                    <tr>
                        <th class="col-id">ID</th>
                        <th>标题</th>
                        <th>分类</th>
                        <th>状态</th>
                        <th>作者</th>
                        <th>更新时间</th>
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
                                <%-- 状态徽章：把枚举里的 color 映射到 CSS class --%>
                                <c:choose>
                                    <c:when test="${row.statusColor eq 'success'}">
                                        <span class="badge badge-green">${row.statusDesc}</span>
                                    </c:when>
                                    <c:when test="${row.statusColor eq 'warning'}">
                                        <span class="badge badge-orange">${row.statusDesc}</span>
                                    </c:when>
                                    <c:when test="${row.statusColor eq 'danger'}">
                                        <span class="badge badge-red">${row.statusDesc}</span>
                                    </c:when>
                                    <c:when test="${row.statusColor eq 'primary'}">
                                        <span class="badge badge-blue">${row.statusDesc}</span>
                                    </c:when>
                                    <c:otherwise>
                                        <span class="badge badge-gray">${row.statusDesc}</span>
                                    </c:otherwise>
                                </c:choose>
                            </td>
                            <td>
                                <span class="user-inline">
                                    <span class="avatar-xs tone-${row.authorId % 5}">${fn:substring(row.authorName, 0, 1)}</span>
                                    ${fn:escapeXml(row.authorName)}
                                </span>
                            </td>
                            <td class="nowrap">
                                <%-- ⚠️ 不能用 <fmt:formatDate>：它只认 java.util.Date，
                                     而 VO 里的 updateTime 是 java.time.LocalDateTime，
                                     传进去会抛 IllegalArgumentException。
                                     这里用 fn:replace 把 ISO 格式的 "T" 换成空格再截到分钟。 --%>
                                ${fn:substring(fn:replace(row.updateTime, 'T', ' '), 0, 16)}
                            </td>
                            <td class="col-ops">
                                <a class="btn btn-sm" href="${ctx}/article/detail/${row.id}">查看</a>

                                <%-- 编辑：草稿(0) 或 已驳回(4)，且是本人（Service 会再校验一次） --%>
                                <c:if test="${(row.status == 0 or row.status == 4)
                                              and row.authorId == sessionScope.LOGIN_USER.userId}">
                                    <a class="btn btn-sm" href="${ctx}/article/edit/${row.id}">编辑</a>
                                </c:if>

                                <%-- 提交：同样只对草稿/驳回，且本人 --%>
                                <c:if test="${(row.status == 0 or row.status == 4)
                                              and row.authorId == sessionScope.LOGIN_USER.userId}">
                                    <form method="post" action="${ctx}/article/submit/${row.id}"
                                          style="display:inline"
                                          onsubmit="return confirm('确定提交初审吗？')">
                                        <button class="btn btn-sm btn-primary" type="submit">提交</button>
                                    </form>
                                </c:if>

                                <%-- 审核：状态在审核环节 + 有审核权 + 不是自己的稿 --%>
                                <c:if test="${(row.status == 1 or row.status == 2) and canAudit
                                              and row.authorId != sessionScope.LOGIN_USER.userId}">
                                    <a class="btn btn-sm btn-warning"
                                       href="${ctx}/article/detail/${row.id}">去审核</a>
                                </c:if>
                            </td>
                        </tr>
                    </c:forEach>
                    </tbody>
                </table>

                <%-- ---------- 分页 ---------- --%>
                <div class="pagination">
                    <span class="total">共 ${pageData.total} 条，第 ${pageData.current} / ${pageData.pages} 页</span>

                    <c:url var="prevUrl" value="${activeMenu eq 'article-mine' ? '/article/mine' : '/article/list'}">
                        <c:param name="page" value="${pageData.current - 1}"/>
                        <c:param name="size" value="${pageData.size}"/>
                        <c:if test="${not empty query.title}"><c:param name="title" value="${query.title}"/></c:if>
                        <c:if test="${not empty query.status}"><c:param name="status" value="${query.status}"/></c:if>
                        <c:if test="${not empty query.categoryId}"><c:param name="categoryId" value="${query.categoryId}"/></c:if>
                    </c:url>
                    <c:choose>
                        <c:when test="${pageData.current > 1}">
                            <a href="${prevUrl}">上一页</a>
                        </c:when>
                        <c:otherwise>
                            <span class="disabled">上一页</span>
                        </c:otherwise>
                    </c:choose>

                    <span class="cur">${pageData.current}</span>

                    <c:url var="nextUrl" value="${activeMenu eq 'article-mine' ? '/article/mine' : '/article/list'}">
                        <c:param name="page" value="${pageData.current + 1}"/>
                        <c:param name="size" value="${pageData.size}"/>
                        <c:if test="${not empty query.title}"><c:param name="title" value="${query.title}"/></c:if>
                        <c:if test="${not empty query.status}"><c:param name="status" value="${query.status}"/></c:if>
                        <c:if test="${not empty query.categoryId}"><c:param name="categoryId" value="${query.categoryId}"/></c:if>
                    </c:url>
                    <c:choose>
                        <c:when test="${pageData.current < pageData.pages}">
                            <a href="${nextUrl}">下一页</a>
                        </c:when>
                        <c:otherwise>
                            <span class="disabled">下一页</span>
                        </c:otherwise>
                    </c:choose>
                </div>
            </c:otherwise>
        </c:choose>
    </div>

</div>

<%@ include file="/WEB-INF/jsp/common/footer.jsp" %>
