/* ============================================================
   仪表盘视图
   ============================================================ */
(function () {
    "use strict";

    function countNodes(nodes, acc) {
        if (!nodes) return;
        nodes.forEach(function (n) {
            acc.total++;
            if (n.status === 2) acc.enabled++;
            if (n.children && n.children.length) countNodes(n.children, acc);
        });
    }

    function statCard(iconCls, label, value, iconSVG) {
        return '<div class="stat-card"><div class="stat-icon ' + iconCls + '">' + iconSVG +
            '</div><div class="stat-info"><div class="stat-label">' + label +
            '</div><div class="stat-value">' + value + "</div></div></div>";
    }

    window.Views.dashboard = {
        render: function (view) {
            view.innerHTML = UI.LOADING_HTML;

            Promise.all([
                API.category.tree().catch(function () { return []; }),
                API.tag.page(1, 1).catch(function () { return null; }),
                API.audit.pending(1, 5).catch(function () { return null; })
            ]).then(function (results) {
                const tree = results[0];
                const tagPage = results[1];
                const pendingPage = results[2];

                const acc = { total: 0, enabled: 0 };
                countNodes(tree, acc);
                const tagTotal = tagPage ? tagPage.total : 0;
                const pendingTotal = pendingPage ? pendingPage.total : 0;

                let html = '<div class="stat-grid">';
                html += statCard("indigo", "分类总数", acc.total,
                    '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M3 6h18M3 12h18M3 18h12"/></svg>');
                html += statCard("emerald", "已启用分类", acc.enabled,
                    '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M22 11.08V12a10 10 0 1 1-5.93-9.14"/><polyline points="22 4 12 14.01 9 11.01"/></svg>');
                html += statCard("violet", "标签总数", tagTotal,
                    '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M20.59 13.41 13.42 20.58a2 2 0 0 1-2.83 0L2 12V2h10l8.59 8.59a2 2 0 0 1 0 2.82Z"/><line x1="7" y1="7" x2="7.01" y2="7"/></svg>');
                html += statCard("amber", "待审批申请", pendingTotal,
                    '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="10"/><polyline points="12 6 12 12 16 14"/></svg>');
                html += "</div>";

                // 下方两栏
                html += '<div class="split-grid">';

                // 待审批速览
                html += '<div class="card"><div class="card-head"><span class="card-title">待审批速览</span>';
                html += '<div class="card-actions"><button class="btn btn-sm btn-text" data-go-audit>全部处理</button></div></div>';
                const records = pendingPage ? pendingPage.records : [];
                if (!records.length) {
                    html += '<div class="card-body">' + UI.emptyHTML("暂无待审批事项") + "</div>";
                } else {
                    html += '<div class="table-wrap"><table class="table"><tbody>';
                    records.forEach(function (r) {
                        html += "<tr><td><span class=\"cell-strong\">" +
                            UI.escape(UI.CHANGE_TYPE[r.changeType] || "变更") + "</span></td>" +
                            "<td>" + UI.escape(r.applicantName || "申请人") + "</td>" +
                            "<td>" + UI.formatDate(r.applyTime) + "</td></tr>";
                    });
                    html += "</tbody></table></div>";
                }
                html += "</div>";

                // 快捷入口
                html += '<div class="card"><div class="card-head"><span class="card-title">快捷入口</span></div>';
                html += '<div class="card-body" style="display:grid;gap:12px">';
                html += '<button class="btn btn-ghost" data-go="category" style="justify-content:flex-start">管理多级分类树</button>';
                html += '<button class="btn btn-ghost" data-go="tag" style="justify-content:flex-start">维护标签库</button>';
                html += '<button class="btn btn-ghost" data-go="article" style="justify-content:flex-start">文章打标演示</button>';
                html += "</div></div>";

                html += "</div>";
                view.innerHTML = html;

                view.querySelector("[data-go-audit]").addEventListener("click", function () {
                    App.navigate("audit");
                });
                view.querySelectorAll("[data-go]").forEach(function (btn) {
                    btn.addEventListener("click", function () {
                        App.navigate(btn.getAttribute("data-go"));
                    });
                });
            }).catch(function (err) {
                view.innerHTML = UI.emptyHTML(err.message);
            });
        }
    };
})();
