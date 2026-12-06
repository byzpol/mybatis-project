<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/common/taglib.jsp" %>
<%--
  ============================================================================
   文章编辑  article/edit.jsp（新建与编辑共用）
  ----------------------------------------------------------------------------
   入口：
     GET  /article/create      新建（isEdit = false，article 为 null）
     GET  /article/edit/{id}   编辑（isEdit = true，article 为 CmsArticleDetailVO）

   提交：
     新建 POST /article/save
     编辑 POST /article/update/{id}
   两者的字段完全一致，只有 action 不同 —— 所以能合并成一个页面。
   ⚠️ 表单字段名必须与 CmsArticleSaveDTO 的属性名一模一样
      （title / summary / coverUrl / content / categoryId / isTop），
      否则 Spring 绑不上，Service 收到的是 null，报"标题不能为空"却查不出原因。

   ⚠️ 保存后为什么重定向到编辑页而不是列表页：
      新建接口每调用一次就插入一篇新文章。如果保存后直接渲染页面，
      用户按一次 F5 就会多出一篇一模一样的草稿。
      重定向（PRG）之后，F5 只是重新打开编辑页，不会重复插入。
  ============================================================================
--%>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>
<c:set var="pageTitle" value="${isEdit ? '编辑文章' : '写新文章'}" scope="request"/>
<%@ include file="/WEB-INF/jsp/common/head.jsp" %>
<%@ include file="/WEB-INF/jsp/common/sidebar.jsp" %>

<div class="layout-main">

    <div class="page-header">
        <h2>${pageTitle}</h2>
        <c:if test="${isEdit}">
            <span class="sub">
                当前状态：<span class="badge badge-gray">${article.statusDesc}</span>
            </span>
        </c:if>
        <div class="actions">
            <a class="btn" href="${ctx}/article/mine">返回列表</a>
            <c:if test="${isEdit}">
                <a class="btn" href="${ctx}/article/detail/${article.id}">查看详情</a>
            </c:if>
        </div>
    </div>

    <c:if test="${not empty success}">
        <div class="alert alert-success" data-auto-hide>${fn:escapeXml(success)}</div>
    </c:if>

    <%-- 编辑已驳回的文章时，把驳回意见顶在最上面 —— 这是作者最需要看的信息 --%>
    <c:if test="${isEdit and not empty article.rejectReason}">
        <div class="alert alert-error">
            <b>上次驳回意见：</b>${fn:escapeXml(article.rejectReason)}
        </div>
    </c:if>

    <%--
      ⚠️ 表单 action 必须先算好再放进 <form>，不能写成一行三元：
         EL 里 article.id 是 Long，String.concat(Long) 会抛 MethodNotFoundException。
         用 c:choose + c:set 分别拼两条 URL，最稳。
    --%>
    <c:choose>
        <c:when test="${isEdit}">
            <c:set var="formAction" value="${ctx}/article/update/${article.id}"/>
        </c:when>
        <c:otherwise>
            <c:set var="formAction" value="${ctx}/article/save"/>
        </c:otherwise>
    </c:choose>

    <div class="editor-grid">
    <div class="card form-card">
        <form method="post" data-guard action="${formAction}">

            <div class="form-item">
                <label for="title"><span class="req">*</span>标题</label>
                <input class="input" type="text" id="title" name="title" maxlength="200"
                       value="${fn:escapeXml(article.title)}"
                       placeholder="请输入文章标题（最多 200 字）" required>
            </div>

            <div class="form-row">
                <div class="form-item">
                    <label for="categoryId"><span class="req">*</span>分类</label>
                    <select class="select" id="categoryId" name="categoryId" required>
                        <option value="">请选择分类</option>
                        <%-- 分类树逐层展开，理由见 article/list.jsp 同一处的注释 --%>
                        <c:forEach items="${categories}" var="cat">
                            <option value="${cat.id}" ${article.categoryId == cat.id ? 'selected' : ''}>
                                ${cat.categoryName}
                            </option>
                            <c:forEach items="${cat.children}" var="sub">
                                <option value="${sub.id}" ${article.categoryId == sub.id ? 'selected' : ''}>
                                    &nbsp;&nbsp;└ ${sub.categoryName}
                                </option>
                                <c:forEach items="${sub.children}" var="sub2">
                                    <option value="${sub2.id}" ${article.categoryId == sub2.id ? 'selected' : ''}>
                                        &nbsp;&nbsp;&nbsp;&nbsp;└ ${sub2.categoryName}
                                    </option>
                                </c:forEach>
                            </c:forEach>
                        </c:forEach>
                    </select>
                </div>

                <div class="form-item">
                    <label for="isTop">是否置顶</label>
                    <select class="select" id="isTop" name="isTop">
                        <option value="0" ${article.isTop == 1 ? '' : 'selected'}>否</option>
                        <option value="1" ${article.isTop == 1 ? 'selected' : ''}>是</option>
                    </select>
                </div>
            </div>

            <div class="form-item">
                <label for="summary">摘要</label>
                <textarea class="textarea" id="summary" name="summary" maxlength="500"
                          style="min-height:70px"
                          placeholder="一两句话概括本文内容（最多 500 字，可不填）">${fn:escapeXml(article.summary)}</textarea>
            </div>

            <div class="form-item">
                <label for="coverUrl">封面图地址</label>
                <input class="input" type="text" id="coverUrl" name="coverUrl" maxlength="500"
                       value="${fn:escapeXml(article.coverUrl)}"
                       placeholder="http://... （可不填）">
                <div class="form-tip">课程项目不做文件上传，此处填一个图片 URL 即可。</div>
            </div>

            <div class="form-item">
                <label for="content"><span class="req">*</span>正文</label>
                <textarea class="textarea" id="content" name="content" required
                          style="min-height:320px"
                          placeholder="请输入正文内容">${fn:escapeXml(article.content)}</textarea>
                <div class="form-tip">纯文本编辑，保存后按原样展示（保留换行）。</div>
            </div>

            <div class="form-actions">
                <button class="btn btn-primary" type="submit">
                    ${isEdit ? '保存修改' : '保存草稿'}
                </button>
                <a class="btn" href="${ctx}/article/mine">取消</a>
            </div>

            <div class="form-tip" style="margin-top:12px;">
                保存后文章为「草稿」状态，需在详情页点「提交初审」才会进入审核流程。
            </div>
        </form>
    </div>

    <aside class="editor-aside">
        <div class="card">
            <div class="card-title">发布流程</div>
            <div class="aside-steps">
                <div class="aside-step">
                    <span class="aside-node">1</span>
                    <div><b>保存草稿</b><small>随时继续编辑</small></div>
                </div>
                <div class="aside-step">
                    <span class="aside-node">2</span>
                    <div><b>提交初审</b><small>编辑审核内容</small></div>
                </div>
                <div class="aside-step">
                    <span class="aside-node">3</span>
                    <div><b>主编终审</b><small>终审通过后待发布</small></div>
                </div>
                <div class="aside-step">
                    <span class="aside-node">4</span>
                    <div><b>发布上线</b><small>可撤回、下架或归档</small></div>
                </div>
            </div>
            <p class="aside-note">保存后仍是草稿，需在详情页点「提交初审」。</p>
        </div>

        <div class="card">
            <div class="card-title">写作提示</div>
            <ul class="tip-list">
                <li>标题控制在 200 字以内，列表页单行截断。</li>
                <li>摘要建议 60–120 字，用作列表与详情导语。</li>
                <li>正文为纯文本，换行会原样保留。</li>
                <li>封面填图片 URL，课程项目不做文件上传。</li>
            </ul>
        </div>
    </aside>
    </div>

</div>

<%@ include file="/WEB-INF/jsp/common/footer.jsp" %>
