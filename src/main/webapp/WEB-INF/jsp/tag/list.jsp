<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/common/taglib.jsp" %>
<%--
  ============================================================================
   标签管理  tag/list.jsp
  ----------------------------------------------------------------------------
   数据（TagPageController#list）：
     pageData   PageResult<TagVO>
     query      TagQueryDTO（回显筛选条件）
     canManage  是否有 category:manage（标签复用分类域权限码）

   页面结构：筛选条 → 内联新建 → 表格 → 分页
     内联新建而不是独立新建页的原因：标签只有一个字段，
     为它开一个页面等于"点进去、填一个词、保存、跳回来"四步做一步的事。

   ⚠️ 使用次数显示 realUseCount（关联表里的真实条数）优先，
      为空才退回 useCount（冗余计数字段）。
      useCount 是靠打标 +1 / 取消 -1 维护的，理论上会与实际有漂移；
      真实引用数每次都从 cms_article_tag 数出来，是"审计口径"。
      两个都显示会让人问"到底哪个准"，所以只显示可信的那个。
  ============================================================================
--%>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>
<%@ include file="/WEB-INF/jsp/common/head.jsp" %>
<%@ include file="/WEB-INF/jsp/common/sidebar.jsp" %>

<div class="layout-main">

    <div class="page-header">
        <h2>${pageTitle}</h2>
        <span class="sub">共 ${pageData.total} 个标签</span>
    </div>

    <c:if test="${not empty success}">
        <div class="alert alert-success" data-auto-hide>${fn:escapeXml(success)}</div>
    </c:if>
    <c:if test="${not empty error}">
        <div class="alert alert-error" data-auto-hide>${fn:escapeXml(error)}</div>
    </c:if>

    <%-- ---------- 内联新建 ---------- --%>
    <c:if test="${canManage}">
        <div class="card">
            <div class="card-title">新建标签</div>
            <form method="post" action="${ctx}/tag/create">
                <div class="filter-bar">
                    <div class="form-item wide">
                        <label>标签名称</label>
                        <input class="input" type="text" name="tagName" maxlength="30"
                               value="${fn:escapeXml(draftTagName)}"
                               placeholder="例如：Spring Boot" required>
                    </div>
                    <div class="form-item">
                        <button class="btn btn-primary" type="submit" data-guard>新 建</button>
                    </div>
                </div>
            </form>
        </div>
    </c:if>

    <%-- ---------- 筛选 ---------- --%>
    <div class="card">
        <form method="get" action="${ctx}/tag/list">
            <div class="filter-bar">
                <div class="form-item wide">
                    <label>标签名称</label>
                    <input class="input" type="text" name="tagName"
                           value="${fn:escapeXml(query.tagName)}" placeholder="输入名称关键字">
                </div>
                <div class="form-item">
                    <label>状态</label>
                    <select class="select" name="status">
                        <option value="">全部</option>
                        <option value="1" ${query.status == 1 ? 'selected' : ''}>启用</option>
                        <option value="0" ${query.status == 0 ? 'selected' : ''}>停用</option>
                    </select>
                </div>
                <div class="form-item">
                    <button class="btn btn-primary" type="submit">查 询</button>
                    <a class="btn" href="${ctx}/tag/list">重 置</a>
                </div>
            </div>
        </form>
    </div>

    <%-- ---------- 表格 ---------- --%>
    <div class="card">
        <div class="card-title">标签列表 <span class="text-muted">用于文章打标与检索</span></div>
        <c:choose>
            <c:when test="${empty pageData.records}">
                <div class="empty">
                    <span class="icon">🏷</span>
                    还没有标签
                </div>
            </c:when>
            <c:otherwise>
                <table class="table">
                    <thead>
                    <tr>
                        <th class="col-id">ID</th>
                        <th>标签名称</th>
                        <th>使用次数</th>
                        <th>状态</th>
                        <th>创建时间</th>
                        <th class="col-ops">操作</th>
                    </tr>
                    </thead>
                    <tbody>
                    <c:forEach items="${pageData.records}" var="row">
                        <tr>
                            <td class="col-id">${row.id}</td>
                            <td><span class="badge badge-blue">${fn:escapeXml(row.tagName)}</span></td>
                            <td>
                                ${row.realUseCount != null ? row.realUseCount : row.useCount}
                            </td>
                            <td>
                                <c:choose>
                                    <c:when test="${row.status == 1}">
                                        <span class="badge badge-green">启用</span>
                                    </c:when>
                                    <c:otherwise>
                                        <span class="badge badge-gray">停用</span>
                                    </c:otherwise>
                                </c:choose>
                            </td>
                            <td class="nowrap">
                                ${fn:substring(fn:replace(row.createTime, 'T', ' '), 0, 16)}
                            </td>
                            <td class="col-ops">
                                <c:if test="${canManage}">
                                    <a class="btn btn-sm" href="${ctx}/tag/edit/${row.id}">改名</a>
                                    <form method="post" action="${ctx}/tag/delete/${row.id}"
                                          style="display:inline">
                                        <button class="btn btn-sm btn-danger" type="submit"
                                                data-confirm="删除后不可恢复。确定删除标签「${fn:escapeXml(row.tagName)}」吗？">
                                            删除
                                        </button>
                                    </form>
                                </c:if>
                            </td>
                        </tr>
                    </c:forEach>
                    </tbody>
                </table>

                <%-- ---------- 分页 ---------- --%>
                <div class="pagination">
                    <span class="total">共 ${pageData.total} 条，第 ${pageData.current} / ${pageData.pages} 页</span>

                    <c:url var="prevUrl" value="/tag/list">
                        <c:param name="page" value="${pageData.current - 1}"/>
                        <c:param name="size" value="${pageData.size}"/>
                        <c:if test="${not empty query.tagName}"><c:param name="tagName" value="${query.tagName}"/></c:if>
                        <c:if test="${query.status != null}"><c:param name="status" value="${query.status}"/></c:if>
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

                    <c:url var="nextUrl" value="/tag/list">
                        <c:param name="page" value="${pageData.current + 1}"/>
                        <c:param name="size" value="${pageData.size}"/>
                        <c:if test="${not empty query.tagName}"><c:param name="tagName" value="${query.tagName}"/></c:if>
                        <c:if test="${query.status != null}"><c:param name="status" value="${query.status}"/></c:if>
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
