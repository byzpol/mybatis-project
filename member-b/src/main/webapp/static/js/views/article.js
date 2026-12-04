/* ============================================================
   文章打标演示：查询已绑定标签、批量打标、单个解绑
   ============================================================ */
(function () {
    "use strict";

    const state = {
        articleId: null,
        loaded: false,
        bound: [],
        allTags: [],
        selected: new Set()
    };

    const X_ICON = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round"><line x1="18" y1="6" x2="6" y2="18"/><line x1="6" y1="6" x2="18" y2="18"/></svg>';

    function draw(view) {
        let html = '<div class="card mb-24"><div class="card-body" style="display:flex;gap:12px;align-items:center;flex-wrap:wrap">';
        html += '<div style="flex:1;min-width:240px"><label class="form-hint" style="display:block;margin-bottom:6px">文章 ID</label>';
        html += '<input class="input" id="articleIdInput" type="number" min="1" value="' + UI.escape(state.articleId || "") + '" placeholder="输入要打标的文章ID，如 1001"></div>';
        html += '<div style="align-self:flex-end"><button class="btn btn-primary" id="loadArticle">加载文章</button></div>';
        html += "</div></div>";

        if (!state.loaded) {
            html += '<div class="card"><div class="card-body">' + UI.emptyHTML("请先输入文章 ID 并加载") + "</div></div>";
            view.innerHTML = html;
            bindTop(view);
            return;
        }

        html += '<div class="split-grid">';

        // 左：已绑定
        html += '<div class="card"><div class="card-head"><span class="card-title">已绑定标签</span>';
        html += '<span class="badge badge-sky" style="margin-left:auto">' + state.bound.length + " 个</span></div>";
        html += '<div class="card-body">';
        if (!state.bound.length) {
            html += UI.emptyHTML("该文章还没有标签");
        } else {
            html += '<div style="display:flex;flex-wrap:wrap;gap:9px">';
            state.bound.forEach(function (t) {
                html += '<span class="chip">' + UI.escape(t.tagName) +
                    '<button data-unbind="' + t.id + '" title="解绑">' + X_ICON + "</button></span>";
            });
            html += "</div>";
        }
        html += "</div></div>";

        // 右：可选标签
        html += '<div class="card"><div class="card-head"><span class="card-title">选择标签打标</span></div>';
        html += '<div class="card-body">';
        if (!state.allTags.length) {
            html += UI.emptyHTML("标签库暂无启用的标签，请先到标签库创建");
        } else {
            html += '<div class="tag-picker" id="tagPicker">';
            state.allTags.forEach(function (t) {
                const isBound = state.bound.some(function (b) { return b.id === t.id; });
                let cls = "tag-option";
                if (isBound) cls += " selected";
                else if (state.selected.has(t.id)) cls += " selected";
                html += '<button class="' + cls + '" data-pick="' + t.id + '"' +
                    (isBound ? " data-bound" : "") + ">" + UI.escape(t.tagName) + "</button>";
            });
            html += "</div>";
            html += '<div style="margin-top:16px;display:flex;justify-content:space-between;align-items:center;gap:10px">';
            html += '<span class="form-hint">已选 ' + state.selected.size + " 个待打标</span>";
            html += '<button class="btn btn-primary" id="doBind" ' + (state.selected.size ? "" : "disabled") + ">批量打标</button>";
            html += "</div>";
        }
        html += "</div></div>";

        html += "</div>";
        view.innerHTML = html;
        bindTop(view);
        bindActions(view);
    }

    function bindTop(view) {
        const input = view.querySelector("#articleIdInput");
        view.querySelector("#loadArticle").addEventListener("click", function () {
            const id = Number(input.value);
            if (!id) { UI.toast("请输入有效的文章 ID", "error"); return; }
            loadArticle(id);
        });
        input.addEventListener("keydown", function (e) {
            if (e.key === "Enter") view.querySelector("#loadArticle").click();
        });
    }

    function bindActions(view) {
        view.querySelectorAll("[data-unbind]").forEach(function (b) {
            b.addEventListener("click", function () {
                const tagId = Number(b.getAttribute("data-unbind"));
                API.articleTag.unbind(state.articleId, tagId).then(function () {
                    UI.toast("已解绑", "success");
                    refreshBound();
                }).catch(function (err) { UI.toast(err.message, "error"); });
            });
        });

        view.querySelectorAll("[data-pick]").forEach(function (b) {
            if (b.hasAttribute("data-bound")) return;
            b.addEventListener("click", function () {
                const id = Number(b.getAttribute("data-pick"));
                if (state.selected.has(id)) state.selected.delete(id);
                else state.selected.add(id);
                draw(view);
            });
        });

        const doBind = view.querySelector("#doBind");
        if (doBind) {
            doBind.addEventListener("click", function () {
                const ids = Array.from(state.selected);
                if (!ids.length) return;
                API.articleTag.bind(state.articleId, ids).then(function () {
                    UI.toast("打标成功（已绑定的自动跳过）", "success");
                    state.selected = new Set();
                    refreshBound();
                }).catch(function (err) { UI.toast(err.message, "error"); });
            });
        }
    }

    function refreshBound() {
        API.articleTag.tagsOf(state.articleId).then(function (tags) {
            state.bound = tags || [];
            draw(document.getElementById("view"));
        }).catch(function (err) { UI.toast(err.message, "error"); });
    }

    function loadArticle(id) {
        const view = document.getElementById("view");
        view.innerHTML = UI.LOADING_HTML;
        state.articleId = id;
        state.selected = new Set();

        Promise.all([
            API.articleTag.tagsOf(id).catch(function () { return []; }),
            API.tag.page(1, 100, null, 1).catch(function () { return null; })
        ]).then(function (res) {
            state.bound = res[0] || [];
            state.allTags = res[1] ? res[1].records : [];
            state.loaded = true;
            draw(view);
        }).catch(function (err) {
            view.innerHTML = UI.emptyHTML(err.message);
        });
    }

    window.Views.article = {
        render: function (view) {
            state.loaded = false;
            draw(view);
        }
    };
})();
