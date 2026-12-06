<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/common/taglib.jsp" %>
<%--
  ============================================================================
   分类管理列表  category/list.jsp（V2-JSP）
  ----------------------------------------------------------------------------
   数据（CategoryPageController#list）：
     pageData     PageResult<CategoryVO>
     query        CategoryQueryDTO
     roots        分类树（父级下拉用，只取 level=1）
     pendingCount 待审批分类总数
     canManage    category:manage
     canAudit     category:audit

   V2 的分类状态是 5 态：0 草稿 / 1 待审批 / 2 已启用 / 3 已驳回 / 4 已停用。
   ⚠️ 1 不再是“启用”，2 才是“已启用”。
  ============================================================================
--%>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>
<%@ include file="/WEB-INF/jsp/common/head.jsp" %>
<%@ include file="/WEB-INF/jsp/common/sidebar.jsp" %>

<div class="layout-main">

    <div class="page-header">
        <h2>${pageTitle}</h2>
        <span class="sub">共 ${pageData.total} 个分类</span>
        <div class="actions">
            <c:if test="${canManage}">
                <a class="btn btn-primary" href="${ctx}/category/create">新建分类</a>
            </c:if>
        </div>
    </div>

    <c:if test="${not empty success}">
        <div class="alert alert-success" data-auto-hide>${fn:escapeXml(success)}</div>
    </c:if>
    <c:if test="${not empty error}">
        <div class="alert alert-error" data-auto-hide>${fn:escapeXml(error)}</div>
    </c:if>

    <c:if test="${canAudit and pendingCount > 0}">
        <div class="alert alert-info">
            有 <b>${pendingCount}</b> 个分类等待审批。
            <a href="${ctx}/category/list?status=1">只看待审批 →</a>
        </div>
    </c:if>

    <%-- ---------- 筛选条 ---------- --%>
    <div class="card">
        <form method="get" action="${ctx}/category/list">
            <div class="filter-bar">
                <div class="form-item wide">
                    <label>分类名称</label>
                    <input class="input" type="text" name="categoryName"
                           value="${fn:escapeXml(query.categoryName)}" placeholder="输入名称关键字">
                </div>

                <div class="form-item">
                    <label>父级</label>
                    <select class="select" name="parentId">
                        <option value="">全部</option>
                        <%-- parentId=0 是“只看顶级”，与“不传”语义不同 --%>
                        <option value="0" ${query.parentId != null and query.parentId == 0 ? 'selected' : ''}>
                            仅顶级分类
                        </option>
                        <c:forEach items="${roots}" var="r">
                            <c:if test="${r.level == 1}">
                                <option value="${r.id}" ${query.parentId == r.id ? 'selected' : ''}>
                                    ${fn:escapeXml(r.categoryName)} 下的子分类
                                </option>
                            </c:if>
                        </c:forEach>
                    </select>
                </div>

                <div class="form-item">
                    <label>状态</label>
                    <select class="select" name="status">
                        <option value="">全部</option>
                        <option value="0" ${query.status == 0 ? 'selected' : ''}>草稿</option>
                        <option value="1" ${query.status == 1 ? 'selected' : ''}>待审批</option>
                        <option value="2" ${query.status == 2 ? 'selected' : ''}>已启用</option>
                        <option value="3" ${query.status == 3 ? 'selected' : ''}>已驳回</option>
                        <option value="4" ${query.status == 4 ? 'selected' : ''}>已停用</option>
                    </select>
                </div>

                <div class="form-item">
                    <button class="btn btn-primary" type="submit">查 询</button>
                    <a class="btn" href="${ctx}/category/list">重 置</a>
                </div>
            </div>
        </form>
    </div>

    <%-- ---------- 数据表格 ---------- --%>
    <div class="card">
        <div class="card-title">分类树 <span class="text-muted">最多三级，按排序号展示</span></div>
        <c:choose>
            <c:when test="${empty pageData.records}">
                <div class="empty">
                    <span class="icon">🗂</span>
                    没有符合条件的分类
                </div>
            </c:when>
            <c:otherwise>
                <table class="table">
                    <thead>
                    <tr>
                        <th class="col-id">ID</th>
                        <th>分类名称</th>
                        <th>层级</th>
                        <th>排序</th>
                        <th>文章数</th>
                        <th>状态</th>
                        <th>更新时间</th>
                        <th class="col-ops">操作</th>
                    </tr>
                    </thead>
                    <tbody>
                    <c:forEach items="${pageData.records}" var="row">
                        <tr>
                            <td class="col-id">${row.id}</td>
                            <td class="cat-name">
                                <c:if test="${row.level > 1}">&nbsp;&nbsp;└ </c:if>
                                <a class="title-cell" href="${ctx}/category/detail/${row.id}"
                                   title="${fn:escapeXml(row.description)}">${fn:escapeXml(row.categoryName)}</a>
                            </td>
                            <td>
                                <c:choose>
                                    <c:when test="${row.level == 1}">一级</c:when>
                                    <c:when test="${row.level == 2}">二级</c:when>
                                    <c:otherwise>三级</c:otherwise>
                                </c:choose>
                            </td>
                            <td>${row.sortNo}</td>
                            <td>${row.articleCount}</td>
                            <td>
                                <c:choose>
                                    <c:when test="${row.status == 2}">
                                        <span class="badge badge-green">${row.statusDesc}</span>
                                    </c:when>
                                    <c:when test="${row.status == 1}">
                                        <span class="badge badge-orange">${row.statusDesc}</span>
                                    </c:when>
                                    <c:when test="${row.status == 3}">
                                        <span class="badge badge-red">${row.statusDesc}</span>
                                    </c:when>
                                    <c:otherwise>
                                        <span class="badge badge-gray">${row.statusDesc}</span>
                                    </c:otherwise>
                                </c:choose>
                            </td>
                            <td class="nowrap">
                                ${fn:substring(fn:replace(row.updateTime, 'T', ' '), 0, 16)}
                            </td>
                            <td class="col-ops">
                                <a class="btn btn-sm" href="${ctx}/category/detail/${row.id}">查看</a>

                                <c:if test="${canManage}">
                                    <a class="btn btn-sm" href="${ctx}/category/edit/${row.id}">编辑</a>
                                </c:if>

                                <c:if test="${canAudit and row.status == 1}">
                                    <a class="btn btn-sm btn-warning"
                                       href="${ctx}/category/detail/${row.id}">去审批</a>
                                </c:if>
                            </td>
                        </tr>
                    </c:forEach>
                    </tbody>
                </table>

                <%-- ---------- 分页（带上全部筛选条件） ---------- --%>
                <div class="pagination">
                    <span class="total">共 ${pageData.total} 条，第 ${pageData.current} / ${pageData.pages} 页</span>

                    <c:url var="prevUrl" value="/category/list">
                        <c:param name="page" value="${pageData.current - 1}"/>
                        <c:param name="size" value="${pageData.size}"/>
                        <c:if test="${not empty query.categoryName}"><c:param name="categoryName" value="${query.categoryName}"/></c:if>
                        <c:if test="${query.parentId != null}"><c:param name="parentId" value="${query.parentId}"/></c:if>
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

                    <c:url var="nextUrl" value="/category/list">
                        <c:param name="page" value="${pageData.current + 1}"/>
                        <c:param name="size" value="${pageData.size}"/>
                        <c:if test="${not empty query.categoryName}"><c:param name="categoryName" value="${query.categoryName}"/></c:if>
                        <c:if test="${query.parentId != null}"><c:param name="parentId" value="${query.parentId}"/></c:if>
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
