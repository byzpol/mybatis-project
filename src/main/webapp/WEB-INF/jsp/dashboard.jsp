<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="/WEB-INF/jsp/common/taglib.jsp" %>
<%--
  ============================================================================
   首页概览（工作台）  dashboard.jsp
  ----------------------------------------------------------------------------
   数据来源：HomePageController#dashboard
     totalCount     文章总数（审核人=全站；投稿人=仅自己）
     draftCount     草稿数
     pendingCount   待审数（状态 1 + 状态 2 合计）
     publishedCount 已发布数
     canAudit       当前用户是否有 article:audit（决定文案与快捷入口）

   布局：公共页头 + 公共侧栏 + 统计卡片 + 快捷入口 + 流程说明 + 公共页脚。
  ============================================================================
--%>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>
<%@ include file="/WEB-INF/jsp/common/head.jsp" %>
<%@ include file="/WEB-INF/jsp/common/sidebar.jsp" %>

<div class="layout-main">

    <c:set var="otherCount" value="${totalCount - draftCount - pendingCount - publishedCount}"/>
    <c:set var="draftPct" value="${totalCount > 0 ? draftCount * 100 / totalCount : 0}"/>
    <c:set var="pendingPct" value="${totalCount > 0 ? pendingCount * 100 / totalCount : 0}"/>
    <c:set var="publishedPct" value="${totalCount > 0 ? publishedCount * 100 / totalCount : 0}"/>
    <c:set var="p2" value="${draftPct + pendingPct}"/>
    <c:set var="p3" value="${p2 + publishedPct}"/>

    <div class="dash-hero">
        <div class="hero-copy">
            <span class="hero-eyebrow">内容运营工作台</span>
            <h2>你好，${sessionScope.LOGIN_USER.nickname}</h2>
            <p class="sub">
                今天有 <b>${pendingCount}</b> 篇内容等待处理，先处理审核队列，再安排发布。
            </p>
            <div class="actions">
                <a class="btn btn-primary" href="${ctx}/article/create">
                    <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                         stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
                        <line x1="12" y1="5" x2="12" y2="19"/>
                        <line x1="5" y1="12" x2="19" y2="12"/>
                    </svg>
                    写新文章
                </a>
                <c:if test="${canAudit}">
                    <a class="btn" href="${ctx}/article/audit">
                        <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                             stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
                            <polyline points="9 11 12 14 22 4"/>
                            <path d="M21 12v7a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h11"/>
                        </svg>
                        审核中心
                    </a>
                </c:if>
            </div>
            <div class="hero-meta">
                <span class="hero-live"><i></i>服务运行中</span>
                <span class="hero-sep"></span>
                <span>Spring 5.3 · MyBatis-Plus · JSP</span>
            </div>
        </div>

        <div class="hero-chart">
            <div class="chart-card">
                <div class="chart-head">
                    <div>
                        <b>内容状态</b>
                        <small>实时统计</small>
                    </div>
                    <span class="chart-total">${totalCount} 篇</span>
                </div>
                <div class="chart-body">
                    <div class="donut" style="--p1:${draftPct}%;--p2:${p2}%;--p3:${p3}%;">
                        <div class="donut-hole">
                            <b>${totalCount}</b>
                            <small>总内容</small>
                        </div>
                    </div>
                    <ul class="legend">
                        <li><i class="dot dot-draft"></i><span>草稿</span><b>${draftCount}</b></li>
                        <li><i class="dot dot-pending"></i><span>待审</span><b>${pendingCount}</b></li>
                        <li><i class="dot dot-published"></i><span>已发布</span><b>${publishedCount}</b></li>
                        <li><i class="dot dot-other"></i><span>其他</span><b>${otherCount}</b></li>
                    </ul>
                </div>
            </div>
        </div>
    </div>

    <%-- 四个统计卡片：数字全部由服务端算好，页面只负责显示 --%>
    <div class="stat-row">

        <div class="stat-card">
            <div class="stat-icon blue">
                <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                     stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
                    <path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"/>
                    <polyline points="14 2 14 8 20 8"/>
                </svg>
            </div>
            <div class="stat-body">
                <div class="label">${canAudit ? '全部文章' : '我的文章'}</div>
                <div class="value blue">${totalCount}</div>
                <div class="stat-meter"><span class="blue" style="width:100%"></span></div>
                <div class="stat-foot">内容总量</div>
            </div>
        </div>

        <div class="stat-card">
            <div class="stat-icon">
                <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                     stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
                    <path d="M12 20h9"/>
                    <path d="M16.5 3.5a2.12 2.12 0 0 1 3 3L7 19l-4 1 1-4z"/>
                </svg>
            </div>
            <div class="stat-body">
                <div class="label">草稿</div>
                <div class="value">${draftCount}</div>
                <div class="stat-meter"><span class="amber" style="width:${draftPct}%"></span></div>
                <div class="stat-foot">占比 <fmt:formatNumber value="${draftPct}" maxFractionDigits="0"/>%</div>
            </div>
        </div>

        <div class="stat-card">
            <div class="stat-icon orange">
                <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                     stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
                    <circle cx="12" cy="12" r="9"/>
                    <polyline points="12 7 12 12 15 14"/>
                </svg>
            </div>
            <div class="stat-body">
                <div class="label">待审</div>
                <div class="value orange">${pendingCount}</div>
                <div class="stat-meter"><span class="indigo" style="width:${pendingPct}%"></span></div>
                <div class="stat-foot">占比 <fmt:formatNumber value="${pendingPct}" maxFractionDigits="0"/>%</div>
            </div>
        </div>

        <div class="stat-card">
            <div class="stat-icon green">
                <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                     stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
                    <path d="M22 11.08V12a10 10 0 1 1-5.93-9.14"/>
                    <polyline points="22 4 12 14.01 9 11.01"/>
                </svg>
            </div>
            <div class="stat-body">
                <div class="label">已发布</div>
                <div class="value green">${publishedCount}</div>
                <div class="stat-meter"><span class="green" style="width:${publishedPct}%"></span></div>
                <div class="stat-foot">占比 <fmt:formatNumber value="${publishedPct}" maxFractionDigits="0"/>%</div>
            </div>
        </div>

    </div>

    <div class="card">
        <div class="card-title">快捷操作</div>

        <div class="quick-grid">

            <a class="quick-item" href="${ctx}/article/create">
                <span class="quick-icon">
                    <svg width="19" height="19" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                         stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round">
                        <line x1="12" y1="5" x2="12" y2="19"/>
                        <line x1="5" y1="12" x2="19" y2="12"/>
                    </svg>
                </span>
                <span>
                    <b>写新文章</b>
                    <small>创建草稿并保存</small>
                </span>
            </a>

            <a class="quick-item" href="${ctx}/article/mine">
                <span class="quick-icon">
                    <svg width="19" height="19" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                         stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round">
                        <path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"/>
                        <polyline points="14 2 14 8 20 8"/>
                    </svg>
                </span>
                <span>
                    <b>我的文章</b>
                    <small>查看自己的稿件</small>
                </span>
            </a>

            <c:if test="${canAudit}">
                <a class="quick-item" href="${ctx}/article/audit">
                    <span class="quick-icon">
                        <svg width="19" height="19" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                             stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round">
                            <polyline points="9 11 12 14 22 4"/>
                            <path d="M21 12v7a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h11"/>
                        </svg>
                    </span>
                    <span>
                        <b>进入审核中心</b>
                        <small>初审与终审待办</small>
                    </span>
                </a>
            </c:if>

            <c:if test="${sessionScope.LOGIN_USER.hasPermission('category:view')}">
                <a class="quick-item" href="${ctx}/category/list">
                    <span class="quick-icon">
                        <svg width="19" height="19" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                             stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round">
                            <path d="M22 19a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h5l2 3h9a2 2 0 0 1 2 2z"/>
                        </svg>
                    </span>
                    <span>
                        <b>分类管理</b>
                        <small>分类树与审批</small>
                    </span>
                </a>
            </c:if>

        </div>
    </div>

    <div class="card">
        <div class="card-title">内容流转 · 典型路径</div>

        <div class="process">
            <div class="process-step done">
                <span class="process-node">1</span>
                <b>草稿</b>
                <small>撰写与保存</small>
            </div>
            <div class="process-step done">
                <span class="process-node">2</span>
                <b>编辑初审</b>
                <small>编辑审核</small>
            </div>
            <div class="process-step current">
                <span class="process-node">3</span>
                <b>主编终审</b>
                <small>终审把关</small>
            </div>
            <div class="process-step">
                <span class="process-node">4</span>
                <b>发布</b>
                <small>上线可见</small>
            </div>
            <div class="process-step">
                <span class="process-node">5</span>
                <b>归档 / 下架</b>
                <small>内容下线</small>
            </div>
        </div>

        <div class="feature-row">
            <div class="feature-item">
                <span class="feature-icon">
                    <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                         stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round">
                        <polyline points="9 11 12 14 22 4"/>
                        <path d="M21 12v7a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h11"/>
                    </svg>
                </span>
                <div>
                    <b>文章两级审核</b>
                    <small>编辑初审 → 主编终审，驳回必填意见</small>
                </div>
            </div>
            <div class="feature-item">
                <span class="feature-icon green">
                    <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                         stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round">
                        <path d="M22 19a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h5l2 3h9a2 2 0 0 1 2 2z"/>
                        <polyline points="9 14 11 16 15 11"/>
                    </svg>
                </span>
                <div>
                    <b>分类独立审批</b>
                    <small>审批通过后才允许被文章引用</small>
                </div>
            </div>
            <div class="feature-item">
                <span class="feature-icon purple">
                    <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                         stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round">
                        <path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z"/>
                    </svg>
                </span>
                <div>
                    <b>RBAC 权限模型</b>
                    <small>菜单与接口共用同一套权限码</small>
                </div>
            </div>
        </div>
    </div>

    <div class="dash-grid">

        <div class="card">
            <div class="card-title">待办提醒</div>
            <c:choose>
                <c:when test="${pendingCount > 0}">
                    <div class="todo">
                        <span class="todo-dot"></span>
                        <div class="todo-body">
                            <b>有 ${pendingCount} 篇文章等待审核</b>
                            <small>
                                <c:choose>
                                    <c:when test="${canAudit}">进入审核中心，按初审 → 终审顺序处理</c:when>
                                    <c:otherwise>你的稿件已提交，等待编辑初审</c:otherwise>
                                </c:choose>
                            </small>
                        </div>
                        <c:if test="${canAudit}">
                            <a class="btn btn-primary" href="${ctx}/article/audit">去审核</a>
                        </c:if>
                    </div>
                </c:when>
                <c:otherwise>
                    <div class="todo">
                        <span class="todo-dot ok"></span>
                        <div class="todo-body">
                            <b>暂无待办</b>
                            <small>审核队列已清空，可以去写点新内容</small>
                        </div>
                        <a class="btn" href="${ctx}/article/create">写文章</a>
                    </div>
                </c:otherwise>
            </c:choose>
        </div>

        <div class="card">
            <div class="card-title">系统信息</div>
            <dl class="info-list">
                <dt>技术栈</dt><dd>Spring 5.3 + SpringMVC + MyBatis-Plus</dd>
                <dt>视图层</dt><dd>JSP + JSTL（服务端渲染）</dd>
                <dt>权限模型</dt><dd>RBAC：用户 — 角色 — 权限</dd>
                <dt>当前账号</dt><dd>${sessionScope.LOGIN_USER.username}</dd>
                <dt>版本</dt><dd>v1.0.0</dd>
            </dl>
        </div>

    </div>

</div>

<%@ include file="/WEB-INF/jsp/common/footer.jsp" %>
