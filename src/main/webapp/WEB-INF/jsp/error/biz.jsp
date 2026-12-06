<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/common/taglib.jsp" %>
<%--
  ============================================================================
   业务提示页  error/biz.jsp
  ----------------------------------------------------------------------------
   触发：PageExceptionAdvice 捕获 BusinessException（非 403）后返回本视图。
        典型场景 —— 对一篇"已发布"的文章点"提交初审"，
        状态机抛 ARTICLE_STATUS_ILLEGAL(11002)。

   为什么不用 alert 弹窗、而是单独一页：
      ① 这类错误通常由"列表数据已过期"引起（别人刚推进了状态），
         用户需要看清楚"到底为什么不行"，弹窗容易一点而过；
      ② 页面能给出"回列表刷新"的明确下一步，弹窗只能点确定。

   数据：
     errorCode    Integer 业务错误码（如 11002）
     errorMessage String  具体原因（如"文章当前状态为「已发布」，不允许提交初审"）
  ============================================================================
--%>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>
<!DOCTYPE html>
<html lang="zh-CN">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>操作未完成 · CMS</title>
    <link rel="stylesheet" href="${ctx}/static/css/app.css?v=6.4">
</head>
<body>

<div class="error-page">
    <div>
        <div class="code">!</div>
        <h2>操作未完成</h2>
        <p>${fn:escapeXml(errorMessage)}</p>
        <p class="text-muted" style="font-size:12px;">错误码 ${errorCode}</p>
        <a class="btn btn-primary" href="javascript:history.back()">返回上一页</a>
        <a class="btn" href="${ctx}/article/list">回文章列表</a>
    </div>
</div>

</body>
</html>
