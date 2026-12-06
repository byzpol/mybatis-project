/* ============================================================================
 * CMS 内容管理系统 · 全站脚本
 * ----------------------------------------------------------------------------
 * 只做三件事，不引入 jQuery / Vue 等任何库：
 *   1. 危险操作统一二次确认（删除、下架、禁用等）
 *   2. 表单提交后禁用按钮，防止网络慢时重复提交
 *   3. 顶部提示条 3 秒后自动淡出
 * 所有交互都是原生 DOM API，答辩时可以逐行讲清楚。
 * ========================================================================== */
(function () {
    'use strict';

    /**
     * 危险操作二次确认。
     * 用法（HTML）：<a href="/article/delete/3" data-confirm="确定删除这篇文章吗？">删除</a>
     * 用事件委托绑在 document 上，所以动态渲染出来的行也能生效。
     */
    document.addEventListener('click', function (e) {
        var el = e.target.closest('[data-confirm]');
        if (!el) return;
        var msg = el.getAttribute('data-confirm') || '确定执行该操作吗？';
        if (!window.confirm(msg)) {
            e.preventDefault();
            e.stopPropagation();
        }
    }, true);

    /**
     * 防重复提交：提交按钮点下后置灰 3 秒。
     * 只处理带 data-guard 属性的表单，避免影响普通查询表单。
     *
     * ⚠️ 必须用 e.submitter 定位"真正被点的那一个"提交按钮，不能用
     *    form.querySelector('button[type="submit"]') —— 后者永远返回第一个，
     *    在"一个表单两个提交按钮"的场景（分类审批的 通过 / 驳回）下，
     *    点"驳回"会把"通过"按钮置灰，而驳回按钮仍可点 → 防重提交反而失效。
     */
    document.addEventListener('submit', function (e) {
        var form = e.target;
        if (!form.hasAttribute('data-guard')) return;
        var btn = e.submitter || form.querySelector('button[type="submit"], input[type="submit"]');
        if (!btn || btn.disabled) return;
        btn.disabled = true;
        var old = btn.textContent;
        btn.textContent = '提交中…';
        // 3 秒后恢复：正常情况下页面已经跳走了，这条只是兜底
        window.setTimeout(function () {
            btn.disabled = false;
            btn.textContent = old;
        }, 3000);
    });

    /**
     * 提示条自动淡出。
     * 页面里写 <div class="alert alert-success" data-auto-hide>…</div> 即可。
     */
    window.addEventListener('DOMContentLoaded', function () {
        var alerts = document.querySelectorAll('[data-auto-hide]');
        Array.prototype.forEach.call(alerts, function (node) {
            window.setTimeout(function () {
                node.style.transition = 'opacity .4s';
                node.style.opacity = '0';
                window.setTimeout(function () { node.style.display = 'none'; }, 420);
            }, 3000);
        });
    });
})();
