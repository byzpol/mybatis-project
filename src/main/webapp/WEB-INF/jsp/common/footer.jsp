<%--
  ============================================================================
   公共页脚  common/footer.jsp
  ----------------------------------------------------------------------------
   输出：</footer> + 脚本引用 + </body></html>
   无入参。

   每个内容页面的结尾都必须 include 本文件，否则：
     ① 侧边栏/内容区的 HTML 结构不闭合，浏览器会自行"纠错"，
        可能出现样式错乱（尤其是 flex 布局）；
     ② app.js 没加载，"删除"按钮的二次确认失效 —— 会直接删。
  ============================================================================
--%>
<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>

<footer class="layout-footer">
    <span>© 2026 CMS 内容管理系统</span>
    <span class="sep">·</span>
    <span>《JAVA 框架技术（一）》课程项目</span>
    <span class="right">Spring 5.3 · SpringMVC · MyBatis-Plus · JSP</span>
</footer>

<script src="${ctx}/static/js/app.js?v=6.4"></script>
</body>
</html>
