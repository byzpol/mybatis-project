<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/common/taglib.jsp" %>
<%--
  ============================================================================
   404 页面不存在  error/404.jsp
  ----------------------------------------------------------------------------
   触发方式（当前实现）：
     · 用户手输一个不存在的页面地址（如 /cms-mis/foo/bar）
     · SpringMVC 找不到 handler → 由容器返回 404

   ⚠️ 诚实说明当前状态：
      本项目用代码式配置（ServletContainersInitConfig），没有 web.xml，
      因此没有配 <error-page>；而 DispatcherServlet 的
      throwExceptionIfNoHandlerFound 在 Spring 5.3 默认是 false，
      所以真实的 404 目前由 Tomcat 默认页兜底，本文件是"已就位的备选视图"。
      若要让它真正接管 404，需要两步（留作 T26 测试适配时一起做）：
        1. onStartup 里 dispatcherServlet.setThrowExceptionIfNoHandlerFound(true)
        2. 在 PageExceptionAdvice 加 @ExceptionHandler(NoHandlerFoundException.class)
           —— 注意 @ControllerAdvice 的 basePackages 限定对"没有 handler"的异常不生效，
              这一条要放在不限包的 advice 里，或者去掉 basePackages。

   ⚠️ 独立布局，不 include 公共侧栏：
      走到 404 的人连自己在哪个模块都不知道，渲染一套菜单只会让人更困惑。
  ============================================================================
--%>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>
<!DOCTYPE html>
<html lang="zh-CN">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>404 页面不存在 · CMS</title>
    <link rel="stylesheet" href="${ctx}/static/css/app.css?v=6.4">
</head>
<body>

<div class="error-page">
    <div>
        <div class="code">404</div>
        <h2>页面不存在</h2>
        <p>你访问的地址没有对应的页面，可能是链接输错了，或者这个功能还没做。</p>
        <a class="btn btn-primary" href="${ctx}/">返回首页</a>
        <a class="btn" href="${ctx}/article/list">去文章列表</a>
    </div>
</div>

</body>
</html>
