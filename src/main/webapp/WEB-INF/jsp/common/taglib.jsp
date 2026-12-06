<%--
  ============================================================================
   公共标签库声明  common/taglib.jsp
  ----------------------------------------------------------------------------
   用法：每个 JSP 页面的第一行写
        <%@ include file="/WEB-INF/jsp/common/taglib.jsp" %>

   ⚠️ 必须用静态包含 <%@ include %>，不能用 <jsp:include>：
      taglib 是"翻译期"指令，JSP 容器在把 .jsp 翻译成 .java 时就要看到它；
      <jsp:include> 是运行期动作，那时编译已经结束，标签库根本来不及注册，
      页面直接报 "The absolute uri ... cannot be resolved"。

   只放 taglib 指令，不放 page 指令：
      page 指令里的 contentType / pageEncoding 由各页面自己声明，
      集中在这里声明反而会让"某个页面想换编码"变得不可能。
  ============================================================================
--%>
<%@ taglib prefix="c" uri="http://java.sun.com/jsp/jstl/core" %>
<%@ taglib prefix="fmt" uri="http://java.sun.com/jsp/jstl/fmt" %>
<%@ taglib prefix="fn" uri="http://java.sun.com/jsp/jstl/functions" %>
