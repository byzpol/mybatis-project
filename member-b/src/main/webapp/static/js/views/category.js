/* ============================================================
   分类管理视图：分类树 + 增删改查 + 多维筛选 + 排序 + 启停
   ============================================================ */
(function () {
    "use strict";

    const state = {
        tree: [],
        expanded: new Set(),
        mode: "tree",
        filters: { categoryName: "", categoryCode: "", status: "", level: "", parentId: "" },
        searchResult: []
    };

    const ICONS = {
        chevron: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round"><polyline points="9 18 15 12 9 6"/></svg>',
        folder: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M22 19a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h5l2 3h9a2 2 0 0 1 2 2Z"/></svg>',
        file: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8Z"/><path d="M14 2v6h6"/></svg>',
        up: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round"><polyline points="18 15 12 9 6 15"/></svg>',
        down: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round"><polyline points="6 9 12 15 18 9"/></svg>',
        plus: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><line x1="12" y1="5" x2="12" y2="19"/><line x1="5" y1="12" x2="19" y2="12"/></svg>',
        edit: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M11 4H4a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-7"/><path d="M18.5 2.5a2.12 2.12 0 0 1 3 3L12 15l-4 1 1-4Z"/></svg>',
        trash: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polyline points="3 6 5 6 21 6"/><path d="M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6m3 0V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2"/></svg>',
        play: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polygon points="5 3 19 12 5 21 5 3"/></svg>',
        stop: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect x="6" y="6" width="12" height="12" rx="2"/></svg>'
    };

    /* ---------- 树工具 ---------- */
    function collectExpanded(nodes) {
        nodes.forEach(function (n) {
            if (n.children && n.children.length) {
                state.expanded.add(n.id);
                collectExpanded(n.children);
            }
        });
    }
    function flatten(nodes, depth, out) {
        nodes.forEach(function (n) {
            out.push({ id: n.id, label: n.label || n.categoryName, depth: depth });
            if (n.children && n.children.length) flatten(n.children, depth + 1, out);
        });
        return out;
    }
    function buildIndex(nodes, map) {
        nodes.forEach(function (n) {
            map[n.id] = { node: n, siblings: nodes };
            if (n.children && n.children.length) buildIndex(n.children, map);
        });
    }

    /* ---------- 渲染树 ---------- */
    function renderNodes(nodes) {
        let html = "";
        nodes.forEach(function (n) {
            const hasChildren = n.children && n.children.length;
            const isOpen = state.expanded.has(n.id);
            const toggleCls = "tree-toggle" + (hasChildren ? (isOpen ? " open" : "") : " leaf");
            const iconCls = "tree-node-icon" + (hasChildren ? " folder" : "");

            html += '<div class="tree-node"><div class="tree-row">';
            html += '<button class="' + toggleCls + '" data-action="toggle" data-id="' + n.id + '">' + ICONS.chevron + "</button>";
            html += '<div class="' + iconCls + '">' + (hasChildren ? ICONS.folder : ICONS.file) + "</div>";
            html += '<span class="tree-label">' + UI.escape(n.label) + "</span>";
            html += '<span class="tree-code">' + UI.escape(n.categoryCode || "") + "</span>";
            html += '<div class="tree-meta">' + UI.badge(UI.CATEGORY_STATUS, n.status);
            html += '<span class="text-muted" style="font-size:12px">Lv.' + n.level + " · #" + n.sortNo + "</span></div>";

            html += '<div class="tree-actions">';
            html += '<button class="btn-text muted" data-action="up" data-id="' + n.id + '" title="上移">' + ICONS.up + "</button>";
            html += '<button class="btn-text muted" data-action="down" data-id="' + n.id + '" title="下移">' + ICONS.down + "</button>";
            html += '<button class="btn-text" data-action="addChild" data-id="' + n.id + '" title="新增子分类">' + ICONS.plus + "</button>";
            html += '<button class="btn-text" data-action="edit" data-id="' + n.id + '" title="编辑">' + ICONS.edit + "</button>";
            if (n.status === 2) {
                html += '<button class="btn-text danger" data-action="disable" data-id="' + n.id + '" title="停用">' + ICONS.stop + "</button>";
            } else if (n.status !== 1) {
                html += '<button class="btn-text" data-action="enable" data-id="' + n.id + '" title="启用">' + ICONS.play + "</button>";
            }
            html += '<button class="btn-text danger" data-action="delete" data-id="' + n.id + '" title="删除">' + ICONS.trash + "</button>";
            html += "</div></div>";

            if (hasChildren) {
                html += '<div class="tree-children' + (isOpen ? "" : " collapsed") + '">' + renderNodes(n.children) + "</div>";
            }
            html += "</div>";
        });
        return html;
    }

    /* ---------- 筛选视图 ---------- */
    function renderSearch() {
        let html = '<div class="card mb-24"><div class="card-body">';
        html += '<div class="form-grid">';
        html += '<div class="form-item"><label>分类名称</label><input class="input" id="fName" value="' + UI.escape(state.filters.categoryName) + '" placeholder="模糊匹配"></div>';
        html += '<div class="form-item"><label>分类编码</label><input class="input" id="fCode" value="' + UI.escape(state.filters.categoryCode) + '" placeholder="模糊匹配"></div>';

        html += '<div class="form-item"><label>状态</label><select class="input" id="fStatus"><option value="">全部</option>';
        [0, 1, 2, 3, 4].forEach(function (s) {
            html += '<option value="' + s + '"' + (String(state.filters.status) === String(s) ? " selected" : "") + ">" +
                UI.CATEGORY_STATUS[s].text + "</option>";
        });
        html += "</select></div>";

        html += '<div class="form-item"><label>层级</label><input class="input" id="fLevel" type="number" min="1" value="' + UI.escape(state.filters.level) + '" placeholder="如 2"></div>';
        html += '<div class="form-item"><label>父级ID</label><input class="input" id="fParent" type="number" value="' + UI.escape(state.filters.parentId) + '" placeholder="根为 0"></div>';
        html += '<div class="form-item full" style="flex-direction:row;gap:10px"><button class="btn btn-primary" data-action="doSearch">查询</button><button class="btn btn-ghost" data-action="resetSearch">重置</button></div>';
        html += "</div></div></div>";

        html += '<div class="card"><div class="table-wrap"><table class="table"><thead><tr>';
        html += "<th>分类名称</th><th>编码</th><th>父级</th><th>层级</th><th>排序</th><th>状态</th><th style=\"text-align:right\">操作</th>";
        html += "</tr></thead><tbody>";
        if (!state.searchResult.length) {
            html += '<tr><td colspan="7">' + UI.emptyHTML("点击查询，暂无匹配结果") + "</td></tr>";
        } else {
            state.searchResult.forEach(function (c) {
                html += "<tr><td class=\"cell-strong\">" + UI.escape(c.categoryName) + "</td>";
                html += '<td class="cell-mono">' + UI.escape(c.categoryCode) + "</td>";
                html += "<td>" + UI.escape(c.parentId) + "</td><td>" + UI.escape(c.level) + "</td>";
                html += "<td>" + UI.escape(c.sortNo) + "</td><td>" + UI.badge(UI.CATEGORY_STATUS, c.status) + "</td>";
                html += '<td><div class="ops"><button class="btn-text" data-action="edit" data-id="' + c.id + '">编辑</button>';
                html += '<button class="btn-text danger" data-action="delete" data-id="' + c.id + '">删除</button></div></td></tr>';
            });
        }
        html += "</tbody></table></div></div>";
        return html;
    }

    /* ---------- 整体绘制 ---------- */
    function draw(view) {
        let html = '<div class="toolbar">';
        html += '<button class="btn btn-ghost btn-sm ' + (state.mode === "tree" ? "btn-primary" : "") + '" data-action="modeTree">分类树</button>';
        html += '<button class="btn btn-ghost btn-sm ' + (state.mode === "search" ? "btn-primary" : "") + '" data-action="modeSearch">多维筛选</button>';
        html += '<span class="spacer"></span>';
        html += '<button class="btn btn-primary" data-action="addRoot">' + ICONS.plus + "新增根分类</button>";
        html += "</div>";

        if (state.mode === "tree") {
            html += '<div class="card"><div class="card-body"><div class="tree">';
            html += state.tree.length ? renderNodes(state.tree) : UI.emptyHTML("还没有分类，点击右上角新增");
            html += "</div></div></div>";
        } else {
            html += renderSearch();
        }
        view.innerHTML = html;
    }

    /* ---------- 新增 / 编辑弹窗 ---------- */
    function openSave(id, presetParent) {
        const flat = flatten(state.tree, 0, []);
        let data = { id: null, categoryCode: "", categoryName: "", parentId: presetParent || 0, sortNo: 0, description: "" };

        function buildModal() {
            let options = '<option value="0"' + (data.parentId === 0 ? " selected" : "") + ">（根节点）</option>";
            flat.forEach(function (f) {
                if (id && f.id === id) return; // 排除自身
                const prefix = f.depth ? "└" + "─".repeat(f.depth) + " " : "";
                options += '<option value="' + f.id + '"' + (String(data.parentId) === String(f.id) ? " selected" : "") + ">" +
                    prefix + UI.escape(f.label) + "</option>";
            });

            UI.openModal({
                title: id ? "编辑分类" : "新增分类",
                bodyHTML:
                    '<div class="form-grid">' +
                    '<div class="form-item"><label>分类编码<span class="req">*</span></label><input class="input" id="svCode" value="' + UI.escape(data.categoryCode) + '" placeholder="唯一编码，如 tech"></div>' +
                    '<div class="form-item"><label>分类名称<span class="req">*</span></label><input class="input" id="svName" value="' + UI.escape(data.categoryName) + '" placeholder="分类名称"></div>' +
                    '<div class="form-item"><label>父级分类<span class="req">*</span></label><select class="input" id="svParent">' + options + "</select></div>" +
                    '<div class="form-item"><label>排序号</label><input class="input" id="svSort" type="number" min="0" value="' + UI.escape(data.sortNo) + '"></div>' +
                    '<div class="form-item full"><label>描述</label><textarea class="input" id="svDesc" placeholder="选填">' + UI.escape(data.description) + "</textarea></div>" +
                    '<div class="form-item full" id="svError"></div>' +
                    "</div>",
                footerHTML: '<button class="btn btn-ghost" data-close>取消</button><button class="btn btn-primary" id="svSubmit">保存</button>',
                onOpen: function (box, close) {
                    box.querySelector("#svSubmit").addEventListener("click", function () {
                        const code = box.querySelector("#svCode").value.trim();
                        const name = box.querySelector("#svName").value.trim();
                        const errBox = box.querySelector("#svError");
                        if (!code || !name) {
                            errBox.innerHTML = '<span class="form-error">编码和名称不能为空</span>';
                            return;
                        }
                        const dto = {
                            id: id || null,
                            categoryCode: code,
                            categoryName: name,
                            parentId: Number(box.querySelector("#svParent").value),
                            sortNo: Number(box.querySelector("#svSort").value) || 0,
                            description: box.querySelector("#svDesc").value.trim()
                        };
                        const action = id ? API.category.update(dto) : API.category.create(dto);
                        action.then(function () {
                            UI.toast(id ? "分类已更新" : "分类已创建，可提交启用审批", "success");
                            close();
                            reload();
                        }).catch(function (err) {
                            errBox.innerHTML = '<span class="form-error">' + UI.escape(err.message) + "</span>";
                        });
                    });
                }
            });
        }

        if (id) {
            API.category.get(id).then(function (c) {
                data = { id: c.id, categoryCode: c.categoryCode, categoryName: c.categoryName, parentId: c.parentId, sortNo: c.sortNo, description: c.description || "" };
                buildModal();
            }).catch(function (err) { UI.toast(err.message, "error"); });
        } else {
            buildModal();
        }
    }

    /* ---------- 排序移动 ---------- */
    function move(id, dir) {
        const map = {};
        buildIndex(state.tree, map);
        const entry = map[id];
        if (!entry) return;
        const arr = entry.siblings;
        const idx = arr.indexOf(entry.node);
        const target = idx + dir;
        if (target < 0 || target >= arr.length) {
            UI.toast("已经到边界了", "info");
            return;
        }
        const tmp = arr[idx];
        arr[idx] = arr[target];
        arr[target] = tmp;

        const items = arr.map(function (n, i) { return { id: n.id, sortNo: i }; });
        API.category.sort(items).then(function () {
            UI.toast("排序已保存", "success");
            reload();
        }).catch(function (err) { UI.toast(err.message, "error"); });
    }

    /* ---------- 数据加载 ---------- */
    function reload() {
        return API.category.tree().then(function (data) {
            state.tree = data || [];
            state.expanded = new Set();
            collectExpanded(state.tree);
            const view = document.getElementById("view");
            draw(view);
        }).catch(function (err) {
            document.getElementById("view").innerHTML = UI.emptyHTML(err.message);
        });
    }

    window.Views.category = {
        render: function (view) {
            view.innerHTML = UI.LOADING_HTML;
            API.category.tree().then(function (data) {
                state.tree = data || [];
                state.expanded = new Set();
                collectExpanded(state.tree);

                view.onclick = function (e) {
                    const btn = e.target.closest("[data-action]");
                    if (!btn) return;
                    const action = btn.getAttribute("data-action");
                    const id = btn.getAttribute("data-id") ? Number(btn.getAttribute("data-id")) : null;

                    switch (action) {
                        case "toggle":
                            if (state.expanded.has(id)) state.expanded.delete(id);
                            else state.expanded.add(id);
                            draw(view);
                            break;
                        case "modeTree": state.mode = "tree"; draw(view); break;
                        case "modeSearch": state.mode = "search"; draw(view); break;
                        case "addRoot": openSave(null, 0); break;
                        case "addChild": openSave(null, id); break;
                        case "edit": openSave(id); break;
                        case "up": move(id, -1); break;
                        case "down": move(id, 1); break;
                        case "delete":
                            UI.confirm("删除分类", "确定逻辑删除该分类吗？删除后可在审批留痕中追溯。", true).then(function (ok) {
                                if (!ok) return;
                                API.category.remove(id).then(function () {
                                    UI.toast("删除申请已提交", "success");
                                    reload();
                                }).catch(function (err) { UI.toast(err.message, "error"); });
                            });
                            break;
                        case "enable":
                            API.category.submitStatus({ id: id, changeType: 3 }).then(function () {
                                UI.toast("启用申请已提交，等待审批", "success");
                                reload();
                            }).catch(function (err) { UI.toast(err.message, "error"); });
                            break;
                        case "disable":
                            API.category.submitStatus({ id: id, changeType: 4 }).then(function () {
                                UI.toast("停用申请已提交，等待审批", "success");
                                reload();
                            }).catch(function (err) { UI.toast(err.message, "error"); });
                            break;
                        case "doSearch":
                            state.filters = {
                                categoryName: view.querySelector("#fName").value.trim(),
                                categoryCode: view.querySelector("#fCode").value.trim(),
                                status: view.querySelector("#fStatus").value,
                                level: view.querySelector("#fLevel").value,
                                parentId: view.querySelector("#fParent").value
                            };
                            const q = {
                                categoryName: state.filters.categoryName || null,
                                categoryCode: state.filters.categoryCode || null,
                                status: state.filters.status === "" ? null : Number(state.filters.status),
                                level: state.filters.level === "" ? null : Number(state.filters.level),
                                parentId: state.filters.parentId === "" ? null : Number(state.filters.parentId)
                            };
                            API.category.search(q).then(function (list) {
                                state.searchResult = list || [];
                                draw(view);
                            }).catch(function (err) { UI.toast(err.message, "error"); });
                            break;
                        case "resetSearch":
                            state.filters = { categoryName: "", categoryCode: "", status: "", level: "", parentId: "" };
                            state.searchResult = [];
                            draw(view);
                            break;
                    }
                };

                draw(view);
            }).catch(function (err) {
                view.innerHTML = UI.emptyHTML(err.message);
            });
        }
    };
})();
