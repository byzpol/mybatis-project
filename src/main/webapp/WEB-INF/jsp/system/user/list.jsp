<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/common/taglib.jsp" %>
<%--
  ============================================================================
   用户管理  system/user/list.jsp
  ----------------------------------------------------------------------------
   数据（SystemPageController#userList）：
     pageData      PageResult<SysUserVO>
     keyword       关键词（回显）
     statusFilter  状态筛选（回显）
     canManage     是否有 user:manage
     currentUserId 当前登录用户 id（用于把"停用自己"的按钮藏掉）

   ⚠️ 本页只是"看账号 + 启停用"，没有新增用户、没有重置密码。
      理由：本项目没有"注册"入口，5 个演示账号由 init.sql 固定生成。
      在页面上加"新增用户"会引出"密码怎么传、怎么加密、初始密码怎么告知"
      一整套流程，而演示价值几乎为零。
      报告里如实写明这一点，比硬做一个半成品更好。
  ============================================================================
--%>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>
<%@ include file="/WEB-INF/jsp/common/head.jsp" %>
<%@ include file="/WEB-INF/jsp/common/sidebar.jsp" %>

<div class="layout-main">

    <div class="page-header">
        <h2>${pageTitle}</h2>
        <span class="sub">共 ${pageData.total} 个账号</span>
        <div class="actions">
            <span class="header-tag">RBAC 权限模型</span>
        </div>
    </div>

    <c:if test="${not empty success}">
        <div class="alert alert-success" data-auto-hide>${fn:escapeXml(success)}</div>
    </c:if>
    <c:if test="${not empty error}">
        <div class="alert alert-error" data-auto-hide>${fn:escapeXml(error)}</div>
    </c:if>

    <%-- ---------- 筛选 ---------- --%>
    <div class="card">
        <form method="get" action="${ctx}/system/user/list">
            <div class="filter-bar">
                <div class="form-item wide">
                    <label>用户名 / 昵称</label>
                    <input class="input" type="text" name="keyword"
                           value="${fn:escapeXml(keyword)}" placeholder="输入关键字">
                </div>
                <div class="form-item">
                    <label>状态</label>
                    <select class="select" name="status">
                        <option value="">全部</option>
                        <option value="1" ${statusFilter == 1 ? 'selected' : ''}>启用</option>
                        <option value="0" ${statusFilter == 0 ? 'selected' : ''}>停用</option>
                    </select>
                </div>
                <div class="form-item">
                    <button class="btn btn-primary" type="submit">查 询</button>
                    <a class="btn" href="${ctx}/system/user/list">重 置</a>
                </div>
            </div>
        </form>
    </div>

    <%-- ---------- 表格 ---------- --%>
    <div class="card">
        <div class="card-title">账号列表 <span class="text-muted">系统内全部账号</span></div>
        <c:choose>
            <c:when test="${empty pageData.records}">
                <div class="empty">
                    <span class="icon">👤</span>
                    没有符合条件的账号
                </div>
            </c:when>
            <c:otherwise>
                <table class="table">
                    <thead>
                    <tr>
                        <th class="col-id">ID</th>
                        <th>用户名</th>
                        <th>昵称</th>
                        <th>角色</th>
                        <th>手机</th>
                        <th>状态</th>
                        <th>最后登录</th>
                        <th class="col-ops">操作</th>
                    </tr>
                    </thead>
                    <tbody>
                    <c:forEach items="${pageData.records}" var="row">
                        <tr>
                            <td class="col-id">${row.id}</td>
                            <td>
                                <b>${fn:escapeXml(row.username)}</b>
                                <c:if test="${row.id == currentUserId}">
                                    <span class="badge badge-blue">当前登录</span>
                                </c:if>
                            </td>
                            <td>
                                <span class="user-inline">
                                    <span class="avatar-xs tone-${row.id % 5}">${fn:substring(row.nickname, 0, 1)}</span>
                                    ${fn:escapeXml(row.nickname)}
                                </span>
                            </td>
                            <td>
                                <c:choose>
                                    <c:when test="${fn:contains(row.roleNames, '管理员')}">
                                        <span class="role-badge role-badge-admin">${fn:escapeXml(row.roleNames)}</span>
                                    </c:when>
                                    <c:when test="${fn:contains(row.roleNames, '主编')}">
                                        <span class="role-badge role-badge-chief">${fn:escapeXml(row.roleNames)}</span>
                                    </c:when>
                                    <c:when test="${fn:contains(row.roleNames, '编辑')}">
                                        <span class="role-badge role-badge-editor">${fn:escapeXml(row.roleNames)}</span>
                                    </c:when>
                                    <c:otherwise>
                                        <span class="role-badge role-badge-author">${fn:escapeXml(row.roleNames)}</span>
                                    </c:otherwise>
                                </c:choose>
                            </td>
                            <td>${empty row.phone ? '—' : fn:escapeXml(row.phone)}</td>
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
                                ${empty row.lastLoginTime
                                    ? '从未登录'
                                    : fn:substring(fn:replace(row.lastLoginTime, 'T', ' '), 0, 16)}
                            </td>
                            <td class="col-ops">
                                <c:choose>
                                    <%-- 自己那条不给"停用"按钮：Service 会拒绝，
                                         与其让用户点了看报错，不如根本不显示 --%>
                                    <c:when test="${row.id == currentUserId}">
                                        <span class="text-muted">—</span>
                                    </c:when>
                                    <c:when test="${not canManage}">
                                        <span class="text-muted">—</span>
                                    </c:when>
                                    <c:otherwise>
                                        <form method="post"
                                              action="${ctx}/system/user/status/${row.id}"
                                              style="display:inline">
                                            <input type="hidden" name="status"
                                                   value="${row.status == 1 ? 0 : 1}">
                                            <button class="btn btn-sm ${row.status == 1 ? '' : 'btn-success'}"
                                                    type="submit"
                                                    data-confirm="${row.status == 1
                                                        ? '停用后该账号将无法登录。确定停用吗？'
                                                        : '确定启用该账号吗？'}">
                                                ${row.status == 1 ? '停用' : '启用'}
                                            </button>
                                        </form>
                                    </c:otherwise>
                                </c:choose>
                            </td>
                        </tr>
                    </c:forEach>
                    </tbody>
                </table>

                <%-- ---------- 分页 ---------- --%>
                <div class="pagination">
                    <span class="total">共 ${pageData.total} 条，第 ${pageData.current} / ${pageData.pages} 页</span>

                    <c:url var="prevUrl" value="/system/user/list">
                        <c:param name="page" value="${pageData.current - 1}"/>
                        <c:param name="size" value="${pageData.size}"/>
                        <c:if test="${not empty keyword}"><c:param name="keyword" value="${keyword}"/></c:if>
                        <c:if test="${statusFilter != null}"><c:param name="status" value="${statusFilter}"/></c:if>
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

                    <c:url var="nextUrl" value="/system/user/list">
                        <c:param name="page" value="${pageData.current + 1}"/>
                        <c:param name="size" value="${pageData.size}"/>
                        <c:if test="${not empty keyword}"><c:param name="keyword" value="${keyword}"/></c:if>
                        <c:if test="${statusFilter != null}"><c:param name="status" value="${statusFilter}"/></c:if>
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

    <%-- ---------- 四类角色说明：补足页面下半屏，也让权限模型一眼可见 ---------- --%>
    <div class="role-strip">
        <div class="role-card role-card-admin">
            <span class="role-orb">管</span>
            <div>
                <b>管理员</b>
                <small>54 项权限 · 系统与权限治理</small>
            </div>
        </div>
        <div class="role-card role-card-chief">
            <span class="role-orb">审</span>
            <div>
                <b>主编</b>
                <small>14 项权限 · 终审与发布决策</small>
            </div>
        </div>
        <div class="role-card role-card-editor">
            <span class="role-orb">编</span>
            <div>
                <b>编辑</b>
                <small>12 项权限 · 内容初审</small>
            </div>
        </div>
        <div class="role-card role-card-author">
            <span class="role-orb">投</span>
            <div>
                <b>投稿人</b>
                <small>10 项权限 · 投稿与撤回</small>
            </div>
        </div>
    </div>

</div>

<%@ include file="/WEB-INF/jsp/common/footer.jsp" %>

