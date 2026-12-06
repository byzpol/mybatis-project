<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/common/taglib.jsp" %>
<%--
  ============================================================================
   操作日志  system/log/list.jsp
  ----------------------------------------------------------------------------
   数据（SystemPageController#logList）：
     pageData  PageResult<OperLogVO>
     query     OperLogQueryDTO（回显筛选条件）

   这一页是"权限与日志切面真的在工作"的证据页：
   答辩时随便做一个写操作（发文章、改分类），回到这里刷新就能看到那一行。

   ⚠️ 时间筛选用 <input type="text"> 而不是 <input type="datetime-local">：
      datetime-local 提交的格式是 "2026-12-03T10:00"（带字母 T），
      而 StringToLocalDateTimeConverter 只认 "yyyy-MM-dd HH:mm:ss" /
      "yyyy-MM-dd HH:mm" / "yyyy-MM-dd" 三种，带 T 会直接 400。
      这类"格式对不上就 400"的坑，在只走 JSON 的 Vue 版本里是看不到的。

   ⚠️ 请求参数可能很长（文章正文是 LONGTEXT），表格里只显示前 80 字，
      完整内容放在 title 属性里，鼠标悬停可见。
  ============================================================================
--%>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>
<%@ include file="/WEB-INF/jsp/common/head.jsp" %>
<%@ include file="/WEB-INF/jsp/common/sidebar.jsp" %>

<div class="layout-main">

    <div class="page-header">
        <h2>${pageTitle}</h2>
        <span class="sub">共 ${pageData.total} 条</span>
    </div>

    <%-- ---------- 筛选 ---------- --%>
    <div class="card">
        <form method="get" action="${ctx}/system/log/list">
            <div class="filter-bar">
                <div class="form-item">
                    <label>模块</label>
                    <input class="input" type="text" name="module" maxlength="50"
                           value="${fn:escapeXml(query.module)}" placeholder="如：文章管理">
                </div>
                <div class="form-item">
                    <label>操作人</label>
                    <input class="input" type="text" name="operName" maxlength="50"
                           value="${fn:escapeXml(query.operName)}" placeholder="昵称">
                </div>
                <div class="form-item">
                    <label>状态</label>
                    <select class="select" name="status">
                        <option value="">全部</option>
                        <option value="1" ${query.status == 1 ? 'selected' : ''}>成功</option>
                        <option value="0" ${query.status == 0 ? 'selected' : ''}>失败</option>
                    </select>
                </div>
            </div>

            <div class="filter-bar" style="margin-top:12px;">
                <div class="form-item wide">
                    <label>开始时间</label>
                    <input class="input" type="text" name="beginTime"
                           value="${empty query.beginTime ? '' : fn:substring(fn:replace(query.beginTime, 'T', ' '), 0, 16)}"
                           placeholder="2026-12-01 00:00">
                </div>
                <div class="form-item wide">
                    <label>结束时间</label>
                    <input class="input" type="text" name="endTime"
                           value="${empty query.endTime ? '' : fn:substring(fn:replace(query.endTime, 'T', ' '), 0, 16)}"
                           placeholder="2026-12-31 23:59">
                </div>
                <div class="form-item">
                    <button class="btn btn-primary" type="submit">查 询</button>
                    <a class="btn" href="${ctx}/system/log/list">重 置</a>
                </div>
            </div>
            <div class="form-tip">
                时间格式：yyyy-MM-dd HH:mm（也可只填 yyyy-MM-dd，表示当天 00:00）。
            </div>
        </form>
    </div>

    <%-- ---------- 表格 ---------- --%>
    <div class="card">
        <div class="card-title">日志明细 <span class="text-muted">登录与内容操作留痕</span></div>
        <c:choose>
            <c:when test="${empty pageData.records}">
                <div class="empty">
                    <span class="icon">📋</span>
                    没有符合条件的日志
                </div>
            </c:when>
            <c:otherwise>
                <table class="table">
                    <thead>
                    <tr>
                        <th class="col-id">ID</th>
                        <th>模块</th>
                        <th>操作</th>
                        <th>操作人</th>
                        <th>IP</th>
                        <th>耗时</th>
                        <th>状态</th>
                        <th>时间</th>
                    </tr>
                    </thead>
                    <tbody>
                    <c:forEach items="${pageData.records}" var="row">
                        <tr>
                            <td class="col-id">${row.id}</td>
                            <td>${fn:escapeXml(row.module)}</td>
                            <td>
                                ${fn:escapeXml(row.operTypeDesc)}
                                <c:if test="${not empty row.operDesc}">
                                    <span class="text-muted">· ${fn:escapeXml(row.operDesc)}</span>
                                </c:if>
                            </td>
                            <td>${empty row.operName ? '—' : fn:escapeXml(row.operName)}</td>
                            <td class="text-muted">${fn:escapeXml(row.operIp)}</td>
                            <td class="nowrap">${row.costTime} ms</td>
                            <td>
                                <c:choose>
                                    <c:when test="${row.status == 1}">
                                        <span class="badge badge-green">${row.statusDesc}</span>
                                    </c:when>
                                    <c:otherwise>
                                        <span class="badge badge-red"
                                              title="${fn:escapeXml(row.errorMsg)}">
                                            ${row.statusDesc}
                                        </span>
                                    </c:otherwise>
                                </c:choose>
                            </td>
                            <td class="nowrap">
                                ${fn:substring(fn:replace(row.operTime, 'T', ' '), 0, 19)}
                            </td>
                        </tr>
                    </c:forEach>
                    </tbody>
                </table>

                <%-- ---------- 分页 ---------- --%>
                <div class="pagination">
                    <span class="total">共 ${pageData.total} 条，第 ${pageData.current} / ${pageData.pages} 页</span>

                    <c:url var="prevUrl" value="/system/log/list">
                        <c:param name="page" value="${pageData.current - 1}"/>
                        <c:param name="size" value="${pageData.size}"/>
                        <c:if test="${not empty query.module}"><c:param name="module" value="${query.module}"/></c:if>
                        <c:if test="${not empty query.operName}"><c:param name="operName" value="${query.operName}"/></c:if>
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

                    <c:url var="nextUrl" value="/system/log/list">
                        <c:param name="page" value="${pageData.current + 1}"/>
                        <c:param name="size" value="${pageData.size}"/>
                        <c:if test="${not empty query.module}"><c:param name="module" value="${query.module}"/></c:if>
                        <c:if test="${not empty query.operName}"><c:param name="operName" value="${query.operName}"/></c:if>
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
