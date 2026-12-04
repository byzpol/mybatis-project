/* ============================================================
   应用入口：路由、导航、刷新、侧边栏折叠
   各视图模块向 window.Views 注册
   ============================================================ */
(function (global) {
    "use strict";

    global.Views = {};

    const TITLES = {
        dashboard: "仪表盘",
        category: "分类管理",
        audit: "审批中心",
        tag: "标签库",
        article: "文章打标"
    };

    let current = "dashboard";

    function navigate(name) {
        if (!global.Views[name]) return;
        current = name;

        document.querySelectorAll(".nav-item").forEach(function (a) {
            a.classList.toggle("active", a.getAttribute("data-view") === name);
        });
        document.getElementById("pageTitle").textContent = TITLES[name] || name;

        const view = document.getElementById("view");
        view.innerHTML = "";
        global.Views[name].render(view);
        window.scrollTo({ top: 0 });
    }

    function refresh() { navigate(current); }

    function bindEvents() {
        document.querySelectorAll(".nav-item").forEach(function (a) {
            a.addEventListener("click", function () {
                navigate(a.getAttribute("data-view"));
            });
        });

        const refreshBtn = document.getElementById("refreshBtn");
        refreshBtn.addEventListener("click", function () {
            refreshBtn.classList.add("spin");
            refresh();
            setTimeout(function () { refreshBtn.classList.remove("spin"); }, 800);
        });

        document.getElementById("toggleSidebar").addEventListener("click", function () {
            document.querySelector(".app").classList.toggle("sidebar-collapsed");
        });
    }

    global.App = {
        navigate: navigate,
        refresh: refresh,
        currentName: function () { return current; }
    };

    document.addEventListener("DOMContentLoaded", function () {
        bindEvents();
        navigate("dashboard");
    });
})(window);
