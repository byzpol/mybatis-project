<%--
  ============================================================================
   公共侧边栏  common/sidebar.jsp
  ----------------------------------------------------------------------------
   输出：<aside class="layout-sidebar"> … </aside>
   入参（request 作用域）：
     activeMenu  当前高亮的菜单项 key，如 "article-list"。
                 由各页面 c:set 后 include，未设置时不高亮任何项。

   菜单可见性完全由权限码决定，不看角色：
     article:view   → 文章管理
     article:create → 我的文章
     article:audit  → 审核中心
     category:view  → 分类管理 / 标签管理
     user:view      → 用户管理
     role:manage    → 角色管理
     log:view       → 操作日志
  ============================================================================
--%>
<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>

<aside class="layout-sidebar">

    <%-- 品牌区：位于侧栏顶部，与顶栏同高，点击回首页 --%>
    <a class="sidebar-brand" href="${ctx}/">
        <span class="brand-mark">
            <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                 stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
                <path d="M4 19.5A2.5 2.5 0 0 1 6.5 17H20"/>
                <path d="M6.5 2H20v20H6.5A2.5 2.5 0 0 1 4 19.5v-15A2.5 2.5 0 0 1 6.5 2z"/>
            </svg>
        </span>
        <span class="brand-text">
            <b>CMS</b>
            <small>内容管理系统</small>
        </span>
    </a>

    <c:if test="${sessionScope.LOGIN_USER.hasPermission('article:create')}">
        <a class="sidebar-cta" href="${ctx}/article/create">
            <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                 stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
                <line x1="12" y1="5" x2="12" y2="19"/>
                <line x1="5" y1="12" x2="19" y2="12"/>
            </svg>
            新建内容
        </a>
    </c:if>

    <div class="menu-group">工作台</div>
    <a class="menu-item ${activeMenu eq 'dashboard' ? 'active' : ''}" href="${ctx}/">
        <svg class="menu-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor"
             stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
            <rect x="3" y="3" width="7" height="9" rx="1.5"/>
            <rect x="14" y="3" width="7" height="5" rx="1.5"/>
            <rect x="14" y="12" width="7" height="9" rx="1.5"/>
            <rect x="3" y="16" width="7" height="5" rx="1.5"/>
        </svg>
        首页概览
    </a>

    <c:if test="${sessionScope.LOGIN_USER.hasPermission('article:view')}">
        <div class="menu-group">内容管理</div>

        <a class="menu-item ${activeMenu eq 'article-list' ? 'active' : ''}" href="${ctx}/article/list">
            <svg class="menu-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                 stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
                <path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"/>
                <polyline points="14 2 14 8 20 8"/>
                <line x1="8" y1="13" x2="16" y2="13"/>
                <line x1="8" y1="17" x2="13" y2="17"/>
            </svg>
            文章管理
        </a>

        <c:if test="${sessionScope.LOGIN_USER.hasPermission('article:create')}">
            <a class="menu-item ${activeMenu eq 'article-mine' ? 'active' : ''}" href="${ctx}/article/mine">
                <svg class="menu-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                     stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
                    <path d="M12 20h9"/>
                    <path d="M16.5 3.5a2.12 2.12 0 0 1 3 3L7 19l-4 1 1-4z"/>
                </svg>
                我的文章
            </a>
        </c:if>

        <c:if test="${sessionScope.LOGIN_USER.hasPermission('article:audit')}">
            <a class="menu-item ${activeMenu eq 'article-audit' ? 'active' : ''}" href="${ctx}/article/audit">
                <svg class="menu-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                     stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
                    <polyline points="9 11 12 14 22 4"/>
                    <path d="M21 12v7a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h11"/>
                </svg>
                审核中心
            </a>
        </c:if>
    </c:if>

    <c:if test="${sessionScope.LOGIN_USER.hasPermission('category:view')}">
        <div class="menu-group">分类体系</div>
        <a class="menu-item ${activeMenu eq 'category-list' ? 'active' : ''}" href="${ctx}/category/list">
            <svg class="menu-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                 stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
                <path d="M22 19a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h5l2 3h9a2 2 0 0 1 2 2z"/>
            </svg>
            分类管理
        </a>
        <a class="menu-item ${activeMenu eq 'tag-list' ? 'active' : ''}" href="${ctx}/tag/list">
            <svg class="menu-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                 stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
                <path d="M20.59 13.41l-7.17 7.17a2 2 0 0 1-2.83 0L2 12V2h10l8.59 8.59a2 2 0 0 1 0 2.82z"/>
                <line x1="7" y1="7" x2="7.01" y2="7"/>
            </svg>
            标签管理
        </a>
    </c:if>

    <%--
      ⚠️ 这里不用 hasAnyPermission('a','b','c')：
         EL 3.0 对 Java 可变参数方法的调用支持在各容器上表现不一致
         （Tomcat 9 能过，某些容器会报找不到方法）。
         拆成三个 hasPermission 用 or 连接，语义相同且绝对安全。
    --%>
    <c:if test="${sessionScope.LOGIN_USER.hasPermission('user:view')
                  or sessionScope.LOGIN_USER.hasPermission('role:manage')
                  or sessionScope.LOGIN_USER.hasPermission('log:view')}">
        <div class="menu-group">系统管理</div>

        <c:if test="${sessionScope.LOGIN_USER.hasPermission('user:view')}">
            <a class="menu-item ${activeMenu eq 'user-list' ? 'active' : ''}" href="${ctx}/system/user/list">
                <svg class="menu-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                     stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
                    <path d="M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"/>
                    <circle cx="9" cy="7" r="4"/>
                    <path d="M23 21v-2a4 4 0 0 0-3-3.87"/>
                    <path d="M16 3.13a4 4 0 0 1 0 7.75"/>
                </svg>
                用户管理
            </a>
        </c:if>

        <c:if test="${sessionScope.LOGIN_USER.hasPermission('role:manage')}">
            <a class="menu-item ${activeMenu eq 'role-list' ? 'active' : ''}" href="${ctx}/system/role/list">
                <svg class="menu-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                     stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
                    <path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z"/>
                </svg>
                角色管理
            </a>
        </c:if>

        <c:if test="${sessionScope.LOGIN_USER.hasPermission('log:view')}">
            <a class="menu-item ${activeMenu eq 'log-list' ? 'active' : ''}" href="${ctx}/system/log/list">
                <svg class="menu-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                     stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
                    <polyline points="22 12 18 12 15 21 9 3 6 12 2 12"/>
                </svg>
                操作日志
            </a>
        </c:if>
    </c:if>

    <div class="sidebar-foot">
        <b>JAVA 框架技术（一）</b><br>
        Spring + SpringMVC + MyBatis<br>
        JSP 服务端渲染 · RBAC 权限
    </div>

</aside>
