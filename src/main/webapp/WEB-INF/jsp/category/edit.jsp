<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/common/taglib.jsp" %>
<%--
  ============================================================================
   分类表单  category/edit.jsp（新建 / 编辑共用）
  ----------------------------------------------------------------------------
   数据（CategoryPageController#createForm / #editForm）：
     form       CategorySaveDTO（表单回显值）
     category   编辑时的原分类（新建时为 null）
     parentName 编辑时父级的名称（顶级分类时不传）
     roots      分类树（父级下拉）
     editing    true=编辑 / false=新建

   ⚠️ 编辑时"父级"是只读的，且用 hidden 把原值带回去。
      原因：CategoryServiceImpl#updateCategory 明确拒绝修改 parentId
      （要级联重算整棵子树的 level，还要防成环），传了不同的值会返回 400。
      这里既不让用户改，又把原值原样提交 —— 两者缺一不可：
        · 只 disabled 不 hidden → parentId 为 null，Service 当成"没传"，语义模糊
        · 只 hidden 不 disabled → 用户看不见却能改（改了就报错），更糟

   ⚠️ 新建分类提交后是"待审批"，不是"直接生效"。
      页面上必须写明，否则用户新建完去写文章、发现下拉里没有这个分类，
      会以为系统坏了 —— 这是流程二最容易让人困惑的地方。

   ⚠️ 本页的 CSS 类名必须与 app.css 严格对应：
      提示文字是 .form-tip（不是 .hint），必填星号是 .req（不是 .required），
      写了不存在的类名不会报错，只会"样式静默丢失"。
  ============================================================================
--%>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>
<%@ include file="/WEB-INF/jsp/common/head.jsp" %>
<%@ include file="/WEB-INF/jsp/common/sidebar.jsp" %>

<div class="layout-main">

    <div class="page-header">
        <h2>${pageTitle}</h2>
        <div class="actions">
            <a class="btn" href="${ctx}/category/list">返回列表</a>
        </div>
    </div>

    <c:if test="${not empty error}">
        <div class="alert alert-error">${fn:escapeXml(error)}</div>
    </c:if>

    <c:if test="${not editing}">
        <div class="alert alert-info">
            新建的分类将进入 <b>待审批</b> 状态。需要由有审批权限的人通过后，
            才会出现在文章编辑页的分类下拉中。
        </div>
    </c:if>

    <%--
      ⚠️ 表单地址必须先 c:set 算好，不能写成 ${'/category/update/'.concat(category.id)}：
         EL 的 String.concat 只接受 String，category.id 是 Long，
         会抛 MethodNotFoundException（文章编辑页踩过同一个坑）。
    --%>
    <c:choose>
        <c:when test="${editing}">
            <c:set var="formAction" value="${ctx}/category/update/${category.id}"/>
        </c:when>
        <c:otherwise>
            <c:set var="formAction" value="${ctx}/category/create"/>
        </c:otherwise>
    </c:choose>

    <div class="editor-grid">
    <div class="card form-card">
        <form method="post" action="${formAction}">

            <div class="form-item">
                <label><span class="req">*</span>分类名称</label>
                <input class="input" type="text" name="categoryName" maxlength="50"
                       value="${fn:escapeXml(form.categoryName)}"
                       placeholder="例如：技术前沿" required>
                <div class="form-tip">同一父级下不允许重名，最多 50 个字符。</div>
            </div>

            <div class="form-item">
                <label>父级分类</label>
                <c:choose>
                    <c:when test="${editing}">
                        <%-- 编辑：只读展示 + hidden 回传原值（见文件头注释） --%>
                        <input type="hidden" name="parentId" value="${form.parentId}">
                        <input class="input" type="text" disabled
                               value="${empty parentName ? '（无 · 顶级分类）' : fn:escapeXml(parentName)}">
                        <div class="form-tip">
                            暂不支持调整父级（需要级联更新整棵子树的层级）。
                            如需移动，请新建分类后把文章迁过去。
                        </div>
                    </c:when>
                    <c:otherwise>
                        <select class="select" name="parentId">
                            <option value="">（无 · 作为顶级分类）</option>
                            <c:forEach items="${roots}" var="r">
                                <%-- 一级、二级分类都能当父级；三级下面不能再挂 --%>
                                <c:if test="${r.level < 3}">
                                    <option value="${r.id}"
                                            ${form.parentId == r.id ? 'selected' : ''}>
                                        ${fn:escapeXml(r.categoryName)}
                                    </option>
                                </c:if>
                                <c:forEach items="${r.children}" var="c">
                                    <c:if test="${c.level < 3}">
                                        <option value="${c.id}"
                                                ${form.parentId == c.id ? 'selected' : ''}>
                                            &nbsp;&nbsp;└ ${fn:escapeXml(c.categoryName)}
                                        </option>
                                    </c:if>
                                </c:forEach>
                            </c:forEach>
                        </select>
                        <div class="form-tip">不选则创建为一级分类；分类最多三级。</div>
                    </c:otherwise>
                </c:choose>
            </div>

            <div class="form-item">
                <label>排序</label>
                <input class="input" type="number" name="sortNo" min="0" max="9999"
                       style="max-width:180px;"
                       value="${empty form.sortNo ? 10 : form.sortNo}">
                <div class="form-tip">数字越小越靠前，同级内生效。</div>
            </div>

            <div class="form-item">
                <label>描述</label>
                <textarea class="textarea" name="description" rows="4" maxlength="200"
                          placeholder="这个分类收什么类型的文章（选填）">${fn:escapeXml(form.description)}</textarea>
            </div>

            <div class="form-actions">
                <button class="btn btn-primary" type="submit" data-guard>
                    ${editing ? '保存修改' : '创建并提交审批'}
                </button>
                <a class="btn" href="${ctx}/category/list">取 消</a>
            </div>
        </form>
    </div>

    <aside class="editor-aside">
        <div class="card">
            <div class="card-title">审批流程</div>
            <div class="aside-steps">
                <div class="aside-step">
                    <span class="aside-node">1</span>
                    <div><b>提交分类</b><small>新建或修改后进入审批</small></div>
                </div>
                <div class="aside-step">
                    <span class="aside-node">2</span>
                    <div><b>待审批</b><small>由有审批权限的人处理</small></div>
                </div>
                <div class="aside-step">
                    <span class="aside-node">3</span>
                    <div><b>生效</b><small>出现在文章分类下拉中</small></div>
                </div>
            </div>
            <p class="aside-note">未审批通过前，文章编辑页不会出现该分类。</p>
        </div>

        <div class="card">
            <div class="card-title">注意事项</div>
            <ul class="tip-list">
                <li>同一父级下不允许重名，最多 50 字。</li>
                <li>父级暂不支持调整，需要移动请新建分类。</li>
                <li>分类最多三级，三级下不能再挂子级。</li>
                <li>排序号越小越靠前，同级内生效。</li>
            </ul>
        </div>
    </aside>
    </div>

</div>

<%@ include file="/WEB-INF/jsp/common/footer.jsp" %>
