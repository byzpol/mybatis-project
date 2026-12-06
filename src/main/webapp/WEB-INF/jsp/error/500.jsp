<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/common/taglib.jsp" %>
<%--
  ============================================================================
   500 系统错误页  error/500.jsp
  ----------------------------------------------------------------------------
   触发：PageExceptionAdvice 捕获未预期异常后返回本视图（同时响应码置 500）。

   ⚠️ 本页刻意不显示任何异常细节：
      堆栈、SQL、类名一律只进日志（log.error 已记录），
      页面上只给一句"系统内部错误"。
      把 SQLException 的原文贴到页面上，等于把数据库表结构告诉访问者。
  ============================================================================
--%>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>
<!DOCTYPE html>
<html lang="zh-CN">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>500 系统错误 · CMS</title>
    <link rel="stylesheet" href="${ctx}/static/css/app.css?v=6.4">
</head>
<body>

<div class="error-page">
    <div>
        <div class="code">500</div>
        <h2>系统内部错误</h2>
        <p>${fn:escapeXml(errorMessage)}</p>
        <p class="text-muted" style="font-size:12px;">
            详细原因已记录到服务端日志，请联系管理员并提供出错时间。
        </p>
        <a class="btn btn-primary" href="${ctx}/">返回首页</a>
    </div>
</div>

</body>
</html>
