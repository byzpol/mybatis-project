/* ============================================================
   API 请求封装
   统一处理相对路径、Result 结构、错误提示
   ============================================================ */
(function (global) {
    "use strict";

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

    const API = {
        /* ---------------- 分类 ---------------- */
        category: {
            tree: function () { return get("api/category/tree"); },
            get: function (id) { return get("api/category/" + id); },
            create: function (data) { return post("api/category", data); },
            update: function (data) { return put("api/category", data); },
            remove: function (id) { return del("api/category/" + id); },
            sort: function (items) { return put("api/category/sort", items); },
            submitStatus: function (data) { return post("api/category/status", data); },
            children: function (parentId) { return get("api/category/children", { parentId: parentId }); },
            subtree: function (rootId) { return get("api/category/subtree/" + rootId); },
            search: function (query) { return post("api/category/search", query); }
        },

        /* ---------------- 审批 ---------------- */
        audit: {
            pending: function (page, size) { return get("api/category/audit/pending", { page: page, size: size }); },
            history: function (page, size) { return get("api/category/audit/history", { page: page, size: size }); },
            approve: function (logId, opinion) { return post("api/category/audit/approve", { logId: logId, opinion: opinion }); },
            reject: function (logId, opinion) { return post("api/category/audit/reject", { logId: logId, opinion: opinion }); }
        },

        /* ---------------- 标签 ---------------- */
        tag: {
            page: function (page, size, tagName, status) {
                return get("api/tag", { page: page, size: size, tagName: tagName, status: status });
            },
            get: function (id) { return get("api/tag/" + id); },
            create: function (data) { return post("api/tag", data); },
            update: function (data) { return put("api/tag", data); },
            changeStatus: function (id, status) { return put("api/tag/status", { id: id, status: status }); },
            remove: function (id) { return del("api/tag/" + id); }
        },

        /* ---------------- 文章-标签 ---------------- */
        articleTag: {
            bind: function (articleId, tagIds) { return post("api/article-tag/bind", { articleId: articleId, tagIds: tagIds }); },
            unbind: function (articleId, tagId) { return post("api/article-tag/unbind", { articleId: articleId, tagId: tagId }); },
            tagsOf: function (articleId) { return get("api/article-tag/tags/" + articleId); },
            map: function (articleIds) { return post("api/article-tag/map", articleIds); }
        }
    };

    global.API = API;
})(window);
