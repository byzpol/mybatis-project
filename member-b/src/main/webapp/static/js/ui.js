/* ============================================================
   通用 UI 工具：转义、格式化、Toast、Modal、徽章、分页等
   ============================================================ */
(function (global) {
    "use strict";

    /* ---------- HTML 转义 ---------- */
    const ESCAPE_MAP = { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" };
    function escape(s) {
        if (s === null || s === undefined) return "";
        return String(s).replace(/[&<>"']/g, function (c) { return ESCAPE_MAP[c]; });
    }

    /* ---------- 日期格式化（兼容时间戳数字与字符串） ---------- */
    function pad(n) { return n < 10 ? "0" + n : "" + n; }
    function toDate(v) {
        if (v === null || v === undefined || v === "") return null;
        const d = (typeof v === "number") ? new Date(v) : new Date(v);
        return isNaN(d.getTime()) ? null : d;
    }
    function formatDate(v) {
        const d = toDate(v);
        if (!d) return "—";
        return d.getFullYear() + "-" + pad(d.getMonth() + 1) + "-" + pad(d.getDate()) +
            " " + pad(d.getHours()) + ":" + pad(d.getMinutes());
    }

    /* ---------- 状态字典 ---------- */
    const CATEGORY_STATUS = {
        0: { text: "草稿", cls: "badge-slate" },
        1: { text: "待审批", cls: "badge-amber" },
        2: { text: "已启用", cls: "badge-emerald" },
        3: { text: "已驳回", cls: "badge-rose" },
        4: { text: "已停用", cls: "badge-slate" }
    };
    const AUDIT_RESULT = {
        0: { text: "待审批", cls: "badge-amber" },
        1: { text: "通过", cls: "badge-emerald" },
        2: { text: "驳回", cls: "badge-rose" }
    };
    const CHANGE_TYPE = { 1: "新增", 2: "编辑", 3: "启用", 4: "停用", 5: "删除" };
    const TAG_STATUS = {
        0: { text: "停用", cls: "badge-slate" },
        1: { text: "启用", cls: "badge-emerald" }
    };

    function badge(map, code) {
        const item = map[code];
        if (!item) return '<span class="badge badge-slate">未知</span>';
        return '<span class="badge ' + item.cls + '">' + escape(item.text) + "</span>";
    }

    /* ---------- 加载 / 空状态 ---------- */
    const LOADING_HTML =
        '<div class="loading"><div class="spinner"></div><p>数据加载中…</p></div>';
    function emptyHTML(text) {
        return '<div class="empty">' +
            '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="17 8 12 3 7 8"/><line x1="12" y1="3" x2="12" y2="15"/></svg>' +
            "<p>" + escape(text || "暂无数据") + "</p></div>";
    }

    /* ---------- Toast ---------- */
    const TOAST_ICONS = {
        success: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M22 11.08V12a10 10 0 1 1-5.93-9.14"/><polyline points="22 4 12 14.01 9 11.01"/></svg>',
        error: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="10"/><line x1="15" y1="9" x2="9" y2="15"/><line x1="9" y1="9" x2="15" y2="15"/></svg>',
        info: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="10"/><line x1="12" y1="16" x2="12" y2="12"/><line x1="12" y1="8" x2="12.01" y2="8"/></svg>'
    };
    function toast(msg, type) {
        type = type || "info";
        const root = document.getElementById("toastRoot");
        const el = document.createElement("div");
        el.className = "toast " + type;
        el.innerHTML = (TOAST_ICONS[type] || TOAST_ICONS.info) +
            '<span class="toast-msg">' + escape(msg) + "</span>";
        root.appendChild(el);
        setTimeout(function () {
            el.classList.add("leaving");
            setTimeout(function () { if (el.parentNode) el.parentNode.removeChild(el); }, 260);
        }, 2800);
    }

    /* ---------- Modal ---------- */
    function openModal(opts) {
        const root = document.getElementById("modalRoot");
        const mask = document.createElement("div");
        mask.className = "modal-mask";
        const sizeClass = opts.size === "lg" ? " modal-lg" : "";
        mask.innerHTML =
            '<div class="modal' + sizeClass + '">' +
            '<div class="modal-head"><span class="modal-title">' + escape(opts.title) + "</span>" +
            '<button class="modal-close" data-close><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><line x1="18" y1="6" x2="6" y2="18"/><line x1="6" y1="6" x2="18" y2="18"/></svg></button></div>' +
            '<div class="modal-body">' + (opts.bodyHTML || "") + "</div>" +
            (opts.footerHTML ? '<div class="modal-foot">' + opts.footerHTML + "</div>" : "") +
            "</div>";
        root.appendChild(mask);

        function close() {
            if (mask.parentNode) mask.parentNode.removeChild(mask);
            document.removeEventListener("keydown", onKey);
        }
        function onKey(e) { if (e.key === "Escape") close(); }

        mask.addEventListener("click", function (e) {
            if (e.target === mask || e.target.closest("[data-close]")) close();
        });
        document.addEventListener("keydown", onKey);

        const box = mask.querySelector(".modal");
        if (typeof opts.onOpen === "function") opts.onOpen(box, close);
        return { close: close, box: box };
    }

    /* ---------- 确认框，返回 Promise ---------- */
    function confirm(title, message, danger) {
        return new Promise(function (resolve) {
            openModal({
                title: title,
                bodyHTML: '<p style="color:var(--text-2);line-height:1.7">' + escape(message) + "</p>",
                footerHTML:
                    '<button class="btn btn-ghost" data-cancel>取消</button>' +
                    '<button class="btn ' + (danger ? "btn-danger" : "btn-primary") + '" data-ok>确定</button>',
                onOpen: function (box, close) {
                    box.querySelector("[data-cancel]").addEventListener("click", function () {
                        close(); resolve(false);
                    });
                    box.querySelector("[data-ok]").addEventListener("click", function () {
                        close(); resolve(true);
                    });
                }
            });
        });
    }

    /* ---------- 分页渲染 ---------- */
    function renderPager(parent, current, totalPages, total, onSelect) {
        const pager = document.createElement("div");
        pager.className = "pagination";
        let html = '<span class="page-info">共 ' + total + " 条 · 第 " + current + " / " + Math.max(totalPages, 1) + " 页</span>";
        html += '<button class="page-btn" data-page="prev" ' + (current <= 1 ? "disabled" : "") + ">上一页</button>";

        // 最多显示 5 个页码
        let start = Math.max(1, current - 2);
        let end = Math.min(totalPages, start + 4);
        start = Math.max(1, end - 4);
        for (let i = start; i <= end; i++) {
            html += '<button class="page-btn ' + (i === current ? "active" : "") + '" data-page="' + i + '">' + i + "</button>";
        }
        html += '<button class="page-btn" data-page="next" ' + (current >= totalPages ? "disabled" : "") + ">下一页</button>";
        pager.innerHTML = html;

        pager.addEventListener("click", function (e) {
            const btn = e.target.closest("[data-page]");
            if (!btn || btn.disabled) return;
            const v = btn.getAttribute("data-page");
            if (v === "prev") onSelect(current - 1);
            else if (v === "next") onSelect(current + 1);
            else onSelect(parseInt(v, 10));
        });
        parent.appendChild(pager);
    }

    /* ---------- 快照 JSON 美化 ---------- */
    function prettySnapshot(raw) {
        if (!raw) return "（无快照）";
        try {
            return JSON.stringify(JSON.parse(raw), null, 2);
        } catch (e) {
            return escape(raw);
        }
    }

    global.UI = {
        escape: escape,
        formatDate: formatDate,
        toDate: toDate,
        badge: badge,
        CATEGORY_STATUS: CATEGORY_STATUS,
        AUDIT_RESULT: AUDIT_RESULT,
        CHANGE_TYPE: CHANGE_TYPE,
        TAG_STATUS: TAG_STATUS,
        LOADING_HTML: LOADING_HTML,
        emptyHTML: emptyHTML,
        toast: toast,
        openModal: openModal,
        confirm: confirm,
        renderPager: renderPager,
        prettySnapshot: prettySnapshot
    };
})(window);
