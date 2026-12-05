/* ============================================================
   API 请求封装（已适配统一后端 · 成员C 合并时改）
   ------------------------------------------------------------
   ⚠️ 这个文件原来指向 member-b 独立工程自己的后端路径：
        api/category/*  api/tag/*  api/article-tag/*
      那套 Controller 只在 member-b 独立工程里存在。合并进主工程后，
      后端统一成 /api/v1/categories、/api/v1/tags、/api/v1/category-audits
      （表结构、权限码、审批流都按主工程那套），旧路径全部 404。

   所以这里做了一层**只改适配、不改视图**的映射：
       · 视图文件（views/*.js）一行没动，函数名与参数保持不变；
       · 路径改到 /api/v1/**；
       · 两处形状差异在适配层抹平（详见下面 update / bind / unbind 的注释）。

   另外：本控制台是静态页，不带登录页 —— 鉴权走 Session（JSESSIONID），
   请先在主 SPA 登录（http://host/cms-mis/），同一浏览器再打开本控制台即可。
   ============================================================ */
(function (global) {
    "use strict";

    /**
     * 统一后端的根路径。
     * 本控制台部署在 <ctx>/console-b/ 下（ctx 形如 /cms-mis），后端在 <ctx>/api/v1，
     * 所以从 location.pathname 里把 ctx 抠出来 —— 硬编码 /cms-mis 换个部署就废了。
     */
    const CTX = (function () {
        const m = location.pathname.match(/^(.*?)\/console-b\//);
        return m ? m[1] : "";
    })();
    const BASE = CTX + "/api/v1";

    /** 拼接查询串，自动过滤空值并编码 */
    function buildQuery(params) {
        if (!params) return "";
        const parts = Object.keys(params)
            .filter(function (k) {
                const v = params[k];
                return v !== undefined && v !== null && v !== "";
            })
            .map(function (k) {
                return encodeURIComponent(k) + "=" + encodeURIComponent(params[k]);
            });
        return parts.length ? "?" + parts.join("&") : "";
    }

    /** 核心请求：返回 Promise，成功 resolve(data)，失败 reject(Error) */
    function request(method, url, body, query) {
        const fullUrl = url + buildQuery(query);
        const opts = { method: method, headers: {} };
        if (body !== undefined && body !== null) {
            opts.headers["Content-Type"] = "application/json;charset=UTF-8";
            opts.body = JSON.stringify(body);
        }

        return fetch(fullUrl, opts).then(function (res) {
            // 401 单独说清楚：控制台没有登录页，最容易在这里卡住
            if (res.status === 401) {
                return res.json().catch(function () { return null; }).then(function () {
                    throw new Error("未登录或会话已过期：请先在主系统（" + (CTX || "") + "/）登录，再打开本控制台");
                });
            }
            return res.json().then(function (json) {
                // HTTP 非 2xx 或业务码非 200 都视为失败
                if (!res.ok) {
                    throw new Error((json && json.message) || ("请求失败：HTTP " + res.status));
                }
                if (json.code !== 200) {
                    throw new Error(json.message || "业务处理失败");
                }
                return json.data;
            });
        }).catch(function (err) {
            // 网络错误 / JSON 解析错误等
            if (err instanceof TypeError) {
                throw new Error("无法连接服务器，请确认后端已启动");
            }
            throw err;
        });
    }

    const get = function (url, query) { return request("GET", url, null, query); };
    const post = function (url, body) { return request("POST", url, body); };
    const put = function (url, body) { return request("PUT", url, body); };
    const del = function (url) { return request("DELETE", url); };

    /** 把 [{id, sortNo}] 之类原样转发，交给后端校验 */
    const API = {
        /* ---------------- 分类（统一后端 /categories） ---------------- */
        category: {
            tree: function () { return get(BASE + "/categories/tree"); },
            get: function (id) { return get(BASE + "/categories/" + id); },
            create: function (data) { return post(BASE + "/categories", data); },
            /**
             * 差异 1：旧的 PUT api/category 是"id 放在 body 里"，
             * 统一后端是 PUT /categories/{id}。这里把 id 抽到路径上，
             * body 里保留其余字段（parentId 后端只接受"与原来相同"，改了会明确报错）。
             */
            update: function (data) {
                const body = Object.assign({}, data);
                delete body.id;
                return put(BASE + "/categories/" + data.id, body);
            },
            remove: function (id) { return del(BASE + "/categories/" + id); },
            sort: function (items) { return put(BASE + "/categories/sort", items); },
            submitStatus: function (data) { return post(BASE + "/categories/status", data); },
            children: function (parentId) { return get(BASE + "/categories/children", { parentId: parentId }); },
            subtree: function (rootId) { return get(BASE + "/categories/subtree/" + rootId); },
            /** 差异 2：旧接口是 POST + body，统一后端是 GET + 查询参数 */
            search: function (query) { return get(BASE + "/categories/search", query); }
        },

        /* ---------------- 分类审批（统一后端 /category-audits） ---------------- */
        audit: {
            pending: function (page, size) { return get(BASE + "/category-audits/pending", { page: page, size: size }); },
            history: function (page, size) { return get(BASE + "/category-audits/history", { page: page, size: size }); },
            approve: function (logId, opinion) { return post(BASE + "/category-audits/approve", { logId: logId, opinion: opinion }); },
            reject: function (logId, opinion) { return post(BASE + "/category-audits/reject", { logId: logId, opinion: opinion }); }
        },

        /* ---------------- 标签（统一后端 /tags） ---------------- */
        tag: {
            page: function (page, size, tagName, status) {
                return get(BASE + "/tags", { page: page, size: size, tagName: tagName, status: status });
            },
            get: function (id) { return get(BASE + "/tags/" + id); },
            create: function (data) { return post(BASE + "/tags", data); },
            /** 差异 3：旧的 PUT api/tag 带 id 在 body，统一后端是 PUT /tags/{id} 且 body 只认 tagName */
            update: function (data) {
                const body = Object.assign({}, data);
                delete body.id;
                return put(BASE + "/tags/" + data.id, body);
            },
            changeStatus: function (id, status) { return put(BASE + "/tags/status", { id: id, status: status }); },
            remove: function (id) { return del(BASE + "/tags/" + id); }
        },

        /* ---------------- 文章-标签（统一后端 /tags/articles/{id}） ---------------- */
        articleTag: {
            /**
             * 差异 4（最要紧的一处）：语义不同。
             *   旧接口 bind = "追加打标"，已绑定的自动跳过；
             *   统一后端 PUT /tags/articles/{id} = **覆盖式**，传什么就是最终结果。
             * 直接转发会把文章原有标签全清掉，所以这里先读当前、并集后再写。
             */
            bind: function (articleId, tagIds) {
                return get(BASE + "/tags/articles/" + articleId).then(function (list) {
                    const ids = (list || []).map(function (t) { return t.id; });
                    (tagIds || []).forEach(function (id) {
                        if (ids.indexOf(id) < 0) ids.push(id);
                    });
                    return put(BASE + "/tags/articles/" + articleId, { tagIds: ids });
                });
            },
            /** 同理：解绑 = 当前集合减去一个，再整体覆盖 */
            unbind: function (articleId, tagId) {
                return get(BASE + "/tags/articles/" + articleId).then(function (list) {
                    const ids = (list || []).map(function (t) { return t.id; })
                        .filter(function (id) { return id !== tagId; });
                    return put(BASE + "/tags/articles/" + articleId, { tagIds: ids });
                });
            },
            tagsOf: function (articleId) { return get(BASE + "/tags/articles/" + articleId); },
            /**
             * 旧接口是批量查询多篇文章的标签；统一后端没有对应端点，
             * 而本控制台的视图里也没用到它（grep 过 views/*.js），
             * 这里保留函数以维持 API 面，返回空映射而不是发一个必然 404 的请求。
             */
            map: function () { return Promise.resolve({}); }
        }
    };

    global.API = API;
})(window);
