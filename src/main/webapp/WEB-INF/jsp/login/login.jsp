<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/common/taglib.jsp" %>
<%--
  ============================================================================
   登录页  login/login.jsp
  ----------------------------------------------------------------------------
   布局：左侧品牌栏 + 右侧表单，不套公共头尾（独立全屏页）。

   表单提交目标：POST ${ctx}/login
   处理者：AuthPageController#doLogin
   成功后 302 到 "/"（首页概览），失败则回显 error 并保留用户名。

   ⚠️ 密码框不做"记住密码"：Session 方案下记住密码要靠 Cookie，
      在课程项目的安全口径里属于负分项，明确不做。
  ============================================================================
--%>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>
<!DOCTYPE html>
<html lang="zh-CN">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>登录 · CMS 内容管理系统</title>
    <link rel="stylesheet" href="${ctx}/static/css/app.css?v=6.4">
</head>
<body class="login-page">

<div class="login-shell">

    <%-- ---------- 左：品牌介绍 ---------- --%>
    <section class="login-brand">
        <span class="brand-mark">
            <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                 stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
                <path d="M4 19.5A2.5 2.5 0 0 1 6.5 17H20"/>
                <path d="M6.5 2H20v20H6.5A2.5 2.5 0 0 1 4 19.5v-15A2.5 2.5 0 0 1 6.5 2z"/>
            </svg>
        </span>

        <span class="login-badge">企业内容管理平台</span>
        <h2>把内容管好，<br>让协作更简单</h2>
        <p class="lead">面向企业内容团队的一体化管理系统：<br>多级审核、分类体系、权限治理、全程留痕。</p>

        <div class="brand-features">
            <div class="feature">
                <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                     stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round">
                    <polyline points="20 6 9 17 4 12"/>
                </svg>
                <span>文章两级审核：编辑初审、主编终审，驳回必填意见</span>
            </div>
            <div class="feature">
                <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                     stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round">
                    <polyline points="20 6 9 17 4 12"/>
                </svg>
                <span>分类独立审批：通过后才允许被文章引用</span>
            </div>
            <div class="feature">
                <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                     stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round">
                    <polyline points="20 6 9 17 4 12"/>
                </svg>
                <span>RBAC 权限模型：菜单与接口共用同一套权限码</span>
            </div>
        </div>

        <div class="login-process">
            <div class="login-process-head">
                <span>内容流转</span>
                <small>两级审核</small>
            </div>
            <div class="login-process-track">
                <span class="lp-step done"><i></i>草稿</span>
                <span class="lp-line"></span>
                <span class="lp-step current"><i></i>初审</span>
                <span class="lp-line"></span>
                <span class="lp-step"><i></i>终审</span>
                <span class="lp-line"></span>
                <span class="lp-step"><i></i>发布</span>
            </div>
        </div>

        <div class="login-brand-foot">
            <div class="login-stats">
                <span><b>17</b> 数据表</span>
                <span><b>2</b> 业务流程</span>
                <span><b>4</b> 类角色</span>
            </div>
            <div class="login-copy">JAVA 框架技术（一）课程项目</div>
        </div>
    </section>

    <%-- ---------- 右：登录表单 ---------- --%>
    <section class="login-panel">
        <h1>欢迎回来</h1>
        <p class="subtitle">请使用系统账号登录</p>

        <%-- 登录失败提示：只有 error 存在时才渲染这一块 --%>
        <c:if test="${not empty error}">
            <div class="alert alert-error">${fn:escapeXml(error)}</div>
        </c:if>

        <form method="post" action="${ctx}/login" data-guard>

            <div class="form-item">
                <label for="username">用户名</label>
                <%-- value 用 c:out 输出，自动做 HTML 转义，防止用户名里带 <script> --%>
                <input class="input" type="text" id="username" name="username"
                       value="<c:out value='${username}'/>"
                       placeholder="请输入用户名" autocomplete="username" autofocus required>
            </div>

            <div class="form-item">
                <label for="password">密码</label>
                <input class="input" type="password" id="password" name="password"
                       placeholder="请输入密码" autocomplete="current-password" required>
            </div>

            <button class="btn btn-primary btn-block" type="submit">登 录</button>
        </form>

        <div class="demo-accounts">
            <b>演示账号</b>（密码均为 123456）<br>
            admin / 系统管理员 —— 全部权限<br>
            chief / 王主编 —— 终审、发布、下架<br>
            editor / 李编辑 —— 初审<br>
            author / 张晓投稿 —— 投稿、撤回
        </div>

        <p class="login-panel-foot">CMS v1.0.0 · Session 认证 · RBAC 权限</p>
    </section>

</div>

</body>
</html>
