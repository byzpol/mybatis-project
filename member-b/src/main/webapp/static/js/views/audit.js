/* ============================================================
   审批中心：待审批 / 历史分页，通过、驳回，快照回放
   ============================================================ */
(function () {
    "use strict";

    const state = { tab: "pending", page: 1, size: 8, data: null };

    function updateBadge() {
        API.audit.pending(1, 1).then(function (p) {
            const badgeEl = document.getElementById("navAuditBadge");
            const total = p.total || 0;
            if (total > 0) {
                badgeEl.textContent = total > 99 ? "99+" : total;
                badgeEl.hidden = false;
            } else {
                badgeEl.hidden = true;
            }
        }).catch(function () {});
    }

    function openSnapshot(raw) {
        UI.openModal({
            title: "变更前后值快照",
            size: "lg",
            bodyHTML: '<div class="snapshot-box">' + UI.prettySnapshot(raw) + "</div>",
            footerHTML: '<button class="btn btn-primary" data-close>关闭</button>'
        });
    }

    function openHandle(logId, isApprove) {
        UI.openModal({
            title: isApprove ? "审批通过" : "审批驳回",
            bodyHTML:
                '<div class="form-item"><label>' + (isApprove ? "审批意见（选填）" : '驳回意见<span class="req">*</span>') +
                '</label><textarea class="input" id="opinion" placeholder="请输入意见"></textarea>' +
                '<div class="form-item full" id="opError" style="margin-top:8px"></div></div>',
            footerHTML: '<button class="btn btn-ghost" data-close>取消</button>' +
                '<button class="btn ' + (isApprove ? "btn-primary" : "btn-danger") + '" id="opSubmit">确认</button>',
            onOpen: function (box, close) {
                box.querySelector("#opSubmit").addEventListener("click", function () {
                    const opinion = box.querySelector("#opinion").value.trim();
                    const errBox = box.querySelector("#opError");
                    if (!isApprove && !opinion) {
                        errBox.innerHTML = '<span class="form-error">驳回必须填写意见</span>';
                        return;
                    }
                    const p = isApprove ? API.audit.approve(logId, opinion) : API.audit.reject(logId, opinion);
                    p.then(function () {
                        UI.toast(isApprove ? "已通过，分类状态已更新" : "已驳回，分类恢复可编辑", "success");
                        close();
                        load();
                    }).catch(function (err) {
                        errBox.innerHTML = '<span class="form-error">' + UI.escape(err.message) + "</span>";
                    });
                });
            }
        });
    }

    function draw(view) {
        let html = '<div class="toolbar">';
        html += '<button class="btn btn-ghost btn-sm ' + (state.tab === "pending" ? "btn-primary" : "") + '" data-tab="pending">待审批</button>';
        html += '<button class="btn btn-ghost btn-sm ' + (state.tab === "history" ? "btn-primary" : "") + '" data-tab="history">审批历史</button>';
        html += "</div>";

        const p = state.data;
        const records = p.records || [];

        html += '<div class="card"><div class="table-wrap"><table class="table"><thead><tr>';
        if (state.tab === "pending") {
            html += "<th>变更类型</th><th>分类ID</th><th>申请人</th><th>申请时间</th><th>快照</th><th style=\"text-align:right\">操作</th>";
        } else {
            html += "<th>变更类型</th><th>分类ID</th><th>申请人</th><th>审批人</th><th>结论</th><th>审批意见</th><th>审批时间</th>";
        }
        html += "</tr></thead><tbody>";

        if (!records.length) {
            const span = state.tab === "pending" ? 6 : 7;
            html += '<tr><td colspan="' + span + '">' + UI.emptyHTML(state.tab === "pending" ? "没有待审批的申请" : "暂无审批记录") + "</td></tr>";
        } else {
            records.forEach(function (r) {
                if (state.tab === "pending") {
                    html += "<tr><td><span class=\"cell-strong\">" + UI.escape(UI.CHANGE_TYPE[r.changeType] || "变更") + "</span></td>";
                    html += "<td>" + UI.escape(r.categoryId) + "</td>";
                    html += "<td>" + UI.escape(r.applicantName || "—") + "</td>";
                    html += "<td>" + UI.formatDate(r.applyTime) + "</td>";
                    html += '<td><button class="btn-text" data-snapshot="' + UI.escape(r.changeSnapshot || "") + '">查看快照</button></td>';
                    html += '<td><div class="ops"><button class="btn btn-sm btn-primary" data-approve="' + r.id + '">通过</button>';
                    html += '<button class="btn btn-sm btn-danger" data-reject="' + r.id + '">驳回</button></div></td></tr>';
                } else {
                    html += "<tr><td>" + UI.escape(UI.CHANGE_TYPE[r.changeType] || "变更") + "</td>";
                    html += "<td>" + UI.escape(r.categoryId) + "</td>";
                    html += "<td>" + UI.escape(r.applicantName || "—") + "</td>";
                    html += "<td>" + UI.escape(r.approverName || "—") + "</td>";
                    html += "<td>" + UI.badge(UI.AUDIT_RESULT, r.auditResult) + "</td>";
                    html += '<td class="ellipsis" title="' + UI.escape(r.auditOpinion || "") + '">' + UI.escape(r.auditOpinion || "—") + "</td>";
                    html += "<td>" + UI.formatDate(r.auditTime) + "</td></tr>";
                }
            });
        }
        html += "</tbody></table></div>";

        const bodyCard = document.createElement("div");
        bodyCard.innerHTML = html;
        view.innerHTML = "";
        view.appendChild(bodyCard.firstChild); // toolbar
        const card = bodyCard.firstChild;
        view.appendChild(card);

        // 分页
        UI.renderPager(view, state.page, p.pages, p.total, function (np) {
            state.page = np;
            load();
        });

        // 事件
        view.querySelectorAll("[data-tab]").forEach(function (b) {
            b.addEventListener("click", function () {
                state.tab = b.getAttribute("data-tab");
                state.page = 1;
                load();
            });
        });
        view.querySelectorAll("[data-snapshot]").forEach(function (b) {
            b.addEventListener("click", function () { openSnapshot(b.getAttribute("data-snapshot")); });
        });
        view.querySelectorAll("[data-approve]").forEach(function (b) {
            b.addEventListener("click", function () { openHandle(Number(b.getAttribute("data-approve")), true); });
        });
        view.querySelectorAll("[data-reject]").forEach(function (b) {
            b.addEventListener("click", function () { openHandle(Number(b.getAttribute("data-reject")), false); });
        });
    }

    function load() {
        const view = document.getElementById("view");
        view.innerHTML = UI.LOADING_HTML;
        const p = state.tab === "pending" ? API.audit.pending(state.page, state.size) : API.audit.history(state.page, state.size);
        p.then(function (page) {
            state.data = page;
            draw(view);
            updateBadge();
        }).catch(function (err) {
            view.innerHTML = UI.emptyHTML(err.message);
        });
    }

    window.Views.audit = {
        render: function (view) {
            load();
        }
    };
})();
