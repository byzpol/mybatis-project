<%--
  ============================================================================
   公共页头  common/head.jsp
  ----------------------------------------------------------------------------
   输出：<!DOCTYPE html> … </head> … <header class="layout-header"> … </header>
   入参（request 作用域）：
     pageTitle  页面标题，如 "文章管理"。缺省时显示系统名。
   调用方必须先 c:set 再 include，例如：
     <c:set var="pageTitle" value="文章管理" scope="request"/>
     <%@ include file="/WEB-INF/jsp/common/head.jsp" %>

   为什么登录页不用这个片段：
     登录页是独立的左右分栏品牌布局（body 上没有侧栏与顶栏），
     套公共页头会多出一条导航栏，所以 login.jsp 自己写了 <head>。
  ============================================================================
--%>
<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>
<!DOCTYPE html>
<html lang="zh-CN">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>${empty pageTitle ? 'CMS 内容管理系统' : pageTitle} · CMS</title>
    <link rel="stylesheet" href="${ctx}/static/css/app.css?v=6.4">
</head>
<body>

<header class="layout-header">

    <%-- 面包屑：首页图标 + 当前页面名，页面名由各页 c:set pageTitle 传入 --%>
    <div class="crumb">
        <a class="home" href="${ctx}/" title="回到首页">
            <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                 stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
                <path d="M3 10.5 12 3l9 7.5"/>
                <path d="M5 9.5V21h14V9.5"/>
            </svg>
        </a>
        <span>首页</span>
        <span class="sep">/</span>
        <b>${empty pageTitle ? '工作台' : pageTitle}</b>
    </div>

    <div class="layout-header-right">

        <%-- 全局搜索：直接落到文章列表的 title 查询参数 --%>
        <c:if test="${sessionScope.LOGIN_USER.hasPermission('article:view')}">
            <form class="header-search" method="get" action="${ctx}/article/list" role="search">
                <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                     stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
                    <circle cx="11" cy="11" r="7"/>
                    <line x1="21" y1="21" x2="16.65" y2="16.65"/>
                </svg>
                <input type="search" name="title" value="<c:out value='${param.title}'/>"
                       placeholder="搜索文章标题…" aria-label="搜索文章标题">
            </form>
        </c:if>

        <%-- 当前登录人：头像 + 昵称 + 角色中文名 --%>
        <span class="user-chip">
            <span class="avatar">${fn:substring(sessionScope.LOGIN_USER.nickname, 0, 1)}</span>
            <span class="user-meta">
                <b>${sessionScope.LOGIN_USER.nickname}</b>
                <small>
                    <c:choose>
                        <c:when test="${sessionScope.LOGIN_USER.hasRole('ROLE_ADMIN')}">系统管理员</c:when>
                        <c:when test="${sessionScope.LOGIN_USER.hasRole('ROLE_CHIEF')}">主编</c:when>
                        <c:when test="${sessionScope.LOGIN_USER.hasRole('ROLE_EDITOR')}">编辑</c:when>
                        <c:otherwise>投稿人</c:otherwise>
                    </c:choose>
                </small>
            </span>
        </span>

        <%-- 退出：走 /logout，由 AuthPageController 清 Session 后重定向到登录页 --%>
        <a class="icon-btn" href="${ctx}/logout" data-confirm="确定退出登录吗？" title="退出登录">
            <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                 stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
                <path d="M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4"/>
                <polyline points="16 17 21 12 16 7"/>
                <line x1="21" y1="12" x2="9" y2="12"/>
            </svg>
        </a>
    </div>
</header>
