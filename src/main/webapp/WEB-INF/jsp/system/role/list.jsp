<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/common/taglib.jsp" %>
<%--
  ============================================================================
   角色管理  system/role/list.jsp  （只读）
  ----------------------------------------------------------------------------
   数据（SystemPageController#roleList）：
     roles  List<SysRoleVO>（含各自的 permissionCodes）

   本页展示的是"权限矩阵"：每个角色拥有哪些权限码。
   答辩时这一页的价值在于把"权限控制到底控制在哪一层"讲清楚：
     · 库里 4 张表：sys_user / sys_role / sys_user_role / sys_role_permission / sys_permission
     · 登录时把角色的权限码集合装进 LoginUser，放进 Session
     · 每个请求由 PermissionAspect 读 @RequirePermission 比对
     · JSP 里用 hasPermission 决定按钮渲不渲染
   同一份权限码，贯穿"接口守卫"和"页面渲染"两处 —— 这是本项目的权限设计要点。

   ⚠️ 只读，没有勾选框。理由见 SysRoleVO 类注释：角色权限是演示环境地基，
      在页面上改会让后面所有演示步骤随时 403，且改了不刷新 Session 不生效。
  ============================================================================
--%>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>
<%@ include file="/WEB-INF/jsp/common/head.jsp" %>
<%@ include file="/WEB-INF/jsp/common/sidebar.jsp" %>

<div class="layout-main">

    <div class="page-header">
        <h2>${pageTitle}</h2>
        <span class="sub">共 ${fn:length(roles)} 个角色</span>
    </div>

    <div class="alert alert-info">
        本页为<b>只读</b>权限矩阵。角色权限的变更走 <code>sql/02-seed.sql</code> 重新初始化 ——
        在页面上临时改权限会让演示流程随时中断，且不会即时刷新在线用户的 Session。
    </div>

    <c:forEach items="${roles}" var="role">
        <div class="card">
            <div class="card-title">
                ${fn:escapeXml(role.roleName)}
                <span class="text-muted" style="font-weight:400;font-size:12px;">
                    ${fn:escapeXml(role.roleCode)}
                </span>
                <span class="badge badge-blue" style="margin-left:8px;">
                    ${role.permissionCount} 项权限
                </span>
                <c:if test="${role.status != 1}">
                    <span class="badge badge-gray">已停用</span>
                </c:if>
            </div>

            <p class="text-muted" style="margin-bottom:12px;">
                ${empty role.description ? '（无描述）' : fn:escapeXml(role.description)}
            </p>

            <c:choose>
                <c:when test="${empty role.permissionCodes}">
                    <div class="text-muted">该角色没有任何权限码。</div>
                </c:when>
                <c:otherwise>
                    <div class="check-group">
                        <c:forEach items="${role.permissionCodes}" var="code">
                            <span class="badge badge-gray"
                                  style="font-family:Consolas,Monaco,monospace;">
                                ${fn:escapeXml(code)}
                            </span>
                        </c:forEach>
                    </div>
                </c:otherwise>
            </c:choose>
        </div>
    </c:forEach>

</div>

<%@ include file="/WEB-INF/jsp/common/footer.jsp" %>
