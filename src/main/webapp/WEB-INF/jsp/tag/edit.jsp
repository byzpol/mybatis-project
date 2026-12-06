<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/common/taglib.jsp" %>
<%--
  ============================================================================
   标签重命名  tag/edit.jsp
  ----------------------------------------------------------------------------
   数据（TagPageController#editForm）：
     form  TagSaveDTO（回显当前名称）
     tag   TagVO（显示 id / 使用次数 / 创建时间，便于确认改的是哪一个）

   ⚠️ 为什么标签只要一个字段还要单独一页：
      列表页行内放输入框会让表格在 1366 宽的投影上挤成一团（答辩要投屏），
      而重命名是一个"确认后再改"的动作，给它一个独立页面更稳。
      新建就不给页面 —— 新建是高频动作，内联更顺手。这是两种不同的取舍。
  ============================================================================
--%>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>
<%@ include file="/WEB-INF/jsp/common/head.jsp" %>
<%@ include file="/WEB-INF/jsp/common/sidebar.jsp" %>

<div class="layout-main">

    <div class="page-header">
        <h2>${pageTitle}</h2>
        <span class="sub">ID ${tag.id}</span>
        <div class="actions">
            <a class="btn" href="${ctx}/tag/list">返回列表</a>
        </div>
    </div>

    <c:if test="${not empty error}">
        <div class="alert alert-error">${fn:escapeXml(error)}</div>
    </c:if>

    <div class="editor-grid">
    <div class="card form-card">
        <div class="card-title">标签信息</div>
        <dl class="detail-list" style="margin-bottom:16px;">
            <dt>当前名称</dt>
            <dd><span class="badge badge-blue">${fn:escapeXml(tag.tagName)}</span></dd>

            <dt>使用次数</dt>
            <dd>${tag.realUseCount != null ? tag.realUseCount : tag.useCount} 篇</dd>

            <dt>创建时间</dt>
            <dd>${fn:substring(fn:replace(tag.createTime, 'T', ' '), 0, 16)}</dd>
        </dl>

        <form method="post" action="${ctx}/tag/update/${tag.id}">
            <div class="form-item">
                <label><span class="req">*</span>新名称</label>
                <input class="input" type="text" name="tagName" maxlength="30"
                       value="${fn:escapeXml(form.tagName)}" required>
                <div class="form-tip">改名后，已打过这个标签的文章会自动显示新名字（关联表存的是 id）。</div>
            </div>

            <div class="form-actions">
                <button class="btn btn-primary" type="submit" data-guard>保存修改</button>
                <a class="btn" href="${ctx}/tag/list">取 消</a>
            </div>
        </form>
    </div>

    <aside class="editor-aside">
        <div class="card">
            <div class="card-title">标签使用</div>
            <div class="aside-steps">
                <div class="aside-step">
                    <span class="aside-node">1</span>
                    <div><b>文章打标</b><small>在编辑页选择标签</small></div>
                </div>
                <div class="aside-step">
                    <span class="aside-node">2</span>
                    <div><b>检索筛选</b><small>按标签聚合内容</small></div>
                </div>
                <div class="aside-step">
                    <span class="aside-node">3</span>
                    <div><b>复用统计</b><small>列表页展示使用次数</small></div>
                </div>
            </div>
            <p class="aside-note">关联表存的是标签 ID，改名不会影响已打标文章。</p>
        </div>

        <div class="card">
            <div class="card-title">注意事项</div>
            <ul class="tip-list">
                <li>标签名全局唯一，最多 30 字。</li>
                <li>删除标签前先解除与文章的关联。</li>
                <li>停用后不再出现在文章标签选择器。</li>
                <li>改名后历史文章自动显示新名称。</li>
            </ul>
        </div>
    </aside>
    </div>

</div>

<%@ include file="/WEB-INF/jsp/common/footer.jsp" %>
