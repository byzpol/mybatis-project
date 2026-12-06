<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/common/taglib.jsp" %>
<%--
  ============================================================================
   403 无权限页  error/403.jsp
  ----------------------------------------------------------------------------
   触发：PageExceptionAdvice 捕获 BusinessException(403) 后返回本视图。
        典型场景 —— 投稿人手动敲 /cms-mis/system/user/list，
        接口守卫 PermissionAspect 抛 FORBIDDEN。
   数据：errorMessage（String，来自异常的 message）

   ⚠️ 独立布局，不 include 公共侧栏：
      显示 403 的人可能本来就没有那个模块的权限，
      给他渲染一整套菜单等于又一次信息暴露。
  ============================================================================
--%>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>
<!DOCTYPE html>
<html lang="zh-CN">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>403 无权限 · CMS</title>
    <link rel="stylesheet" href="${ctx}/static/css/app.css?v=6.4">
</head>
<body>

<div class="error-page">
    <div>
        <div class="code">403</div>
        <h2>没有访问权限</h2>
        <p>${fn:escapeXml(errorMessage)}</p>
        <a class="btn btn-primary" href="${ctx}/">返回首页</a>
        <a class="btn" href="${ctx}/login">重新登录</a>
    </div>
</div>

</body>
</html>
