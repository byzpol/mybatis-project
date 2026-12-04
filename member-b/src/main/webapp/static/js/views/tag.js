/* ============================================================
   标签库：分页、名称/状态筛选、新增、编辑、启停、删除
   ============================================================ */
(function () {
    "use strict";

    const state = { page: 1, size: 8, tagName: "", status: "", data: null };

    function openSave(id) {
        let data = { id: null, tagName: "", description: "" };

        function build() {
            UI.openModal({
                title: id ? "编辑标签" : "新增标签",
                bodyHTML:
                    '<div class="form-grid">' +
                    '<div class="form-item full"><label>标签名称<span class="req">*</span></label>' +
                    '<input class="input" id="tgName" value="' + UI.escape(data.tagName) + '" placeholder="唯一，最长50字"></div>' +
                    '<div class="form-item full"><label>描述</label>' +
                    '<textarea class="input" id="tgDesc" placeholder="选填">' + UI.escape(data.description) + "</textarea></div>" +
                    '<div class="form-item full" id="tgError"></div></div>',
                footerHTML: '<button class="btn btn-ghost" data-close>取消</button><button class="btn btn-primary" id="tgSubmit">保存</button>',
                onOpen: function (box, close) {
                    box.querySelector("#tgSubmit").addEventListener("click", function () {
                        const name = box.querySelector("#tgName").value.trim();
                        const errBox = box.querySelector("#tgError");
                        if (!name) {
                            errBox.innerHTML = '<span class="form-error">标签名称不能为空</span>';
                            return;
                        }
                        const dto = {
                            id: id || null,
                            tagName: name,
                            description: box.querySelector("#tgDesc").value.trim()
                        };
                        const p = id ? API.tag.update(dto) : API.tag.create(dto);
                        p.then(function () {
                            UI.toast(id ? "标签已更新" : "标签已创建", "success");
                            close();
                            load();
                        }).catch(function (err) {
                            errBox.innerHTML = '<span class="form-error">' + UI.escape(err.message) + "</span>";
                        });
                    });
                }
            });
        }

        if (id) {
            API.tag.get(id).then(function (t) {
                data = { id: t.id, tagName: t.tagName, description: t.description || "" };
                build();
            }).catch(function (err) { UI.toast(err.message, "error"); });
        } else {
            build();
        }
    }

    function draw(view) {
        const p = state.data;
        const records = p.records || [];

        let html = '<div class="toolbar">';
        html += '<div class="search-box"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="11" cy="11" r="8"/><line x1="21" y1="21" x2="16.65" y2="16.65"/></svg>';
        html += '<input class="input" id="qName" value="' + UI.escape(state.tagName) + '" placeholder="搜索标签名称"></div>';
        html += '<select class="input" id="qStatus" style="width:130px"><option value="">全部状态</option>';
        html += '<option value="1"' + (state.status === "1" ? " selected" : "") + ">启用</option>";
        html += '<option value="0"' + (state.status === "0" ? " selected" : "") + ">停用</option></select>";
        html += '<button class="btn btn-ghost" id="qSearch">查询</button>';
        html += '<span class="spacer"></span><button class="btn btn-primary" id="qAdd">+ 新增标签</button>';
        html += "</div>";

        html += '<div class="card"><div class="table-wrap"><table class="table"><thead><tr>';
        html += "<th>标签名称</th><th>使用次数</th><th>状态</th><th>描述</th><th style=\"text-align:right\">操作</th>";
        html += "</tr></thead><tbody>";

        if (!records.length) {
            html += '<tr><td colspan="5">' + UI.emptyHTML("没有符合条件的标签") + "</td></tr>";
        } else {
            records.forEach(function (t) {
                html += "<tr><td class=\"cell-strong\">" + UI.escape(t.tagName) + "</td>";
                html += '<td><span class="badge badge-violet">' + UI.escape(t.useCount || 0) + " 次</span></td>";
                html += "<td>" + UI.badge(UI.TAG_STATUS, t.status) + "</td>";
                html += '<td class="ellipsis" title="' + UI.escape(t.description || "") + '">' + UI.escape(t.description || "—") + "</td>";
                html += '<td><div class="ops">';
                html += '<button class="btn-text" data-edit="' + t.id + '">编辑</button>';
                if (t.status === 1) {
                    html += '<button class="btn-text muted" data-toggle="' + t.id + '" data-status="0">停用</button>';
                } else {
                    html += '<button class="btn-text" data-toggle="' + t.id + '" data-status="1">启用</button>';
                }
                html += '<button class="btn-text danger" data-del="' + t.id + '">删除</button>';
                html += "</div></td></tr>";
            });
        }
        html += "</tbody></table></div></div>";
        view.innerHTML = html;

        UI.renderPager(view, state.page, p.pages, p.total, function (np) {
            state.page = np;
            load();
        });

        view.querySelector("#qSearch").addEventListener("click", function () {
            state.tagName = view.querySelector("#qName").value.trim();
            state.status = view.querySelector("#qStatus").value;
            state.page = 1;
            load();
        });
        view.querySelector("#qName").addEventListener("keydown", function (e) {
            if (e.key === "Enter") view.querySelector("#qSearch").click();
        });
        view.querySelector("#qAdd").addEventListener("click", function () { openSave(null); });

        view.querySelectorAll("[data-edit]").forEach(function (b) {
            b.addEventListener("click", function () { openSave(Number(b.getAttribute("data-edit"))); });
        });
        view.querySelectorAll("[data-toggle]").forEach(function (b) {
            b.addEventListener("click", function () {
                const id = Number(b.getAttribute("data-toggle"));
                const target = Number(b.getAttribute("data-status"));
                API.tag.changeStatus(id, target).then(function () {
                    UI.toast(target === 1 ? "标签已启用" : "标签已停用", "success");
                    load();
                }).catch(function (err) { UI.toast(err.message, "error"); });
            });
        });
        view.querySelectorAll("[data-del]").forEach(function (b) {
            b.addEventListener("click", function () {
                const id = Number(b.getAttribute("data-del"));
                UI.confirm("删除标签", "确定删除该标签吗？若仍被文章引用，系统将拒绝删除。", true).then(function (ok) {
                    if (!ok) return;
                    API.tag.remove(id).then(function () {
                        UI.toast("标签已删除", "success");
                        load();
                    }).catch(function (err) { UI.toast(err.message, "error"); });
                });
            });
        });
    }

    function load() {
        const view = document.getElementById("view");
        view.innerHTML = UI.LOADING_HTML;
        API.tag.page(state.page, state.size, state.tagName, state.status === "" ? null : Number(state.status))
            .then(function (page) {
                state.data = page;
                draw(view);
            }).catch(function (err) {
                view.innerHTML = UI.emptyHTML(err.message);
            });
    }

    window.Views.tag = {
        render: function () { load(); }
    };
})();
