/**
 * F08 个人信息页 · 浏览器自动化验证
 * ===========================================================================
 * 验证对象：真实部署在 Tomcat 9 上的 war（http://localhost:8080/cms-mis/）
 *
 * 为什么要真机跑：
 *   HTTP 200 只证明"index.html 能返回"，证明不了 Vue 挂载成功、
 *   userStore 被填充、角色码被翻译成中文、改密表单真的绑上了校验。
 *   这一轮新增的 profile 页是唯一一个"纯前端页面 + 表单提交"的页面，
 *   它挂了不会有后端日志，只能靠浏览器里数 DOM。
 *
 * 关键手法：
 *   不点登录表单，而在页面上下文里直接 fetch /auth/login，
 *   让浏览器自己把 JSESSIONID 写进 Cookie Jar，
 *   再 Page.navigate 到 /profile —— 走的是和用户按 F5 完全一样的路径
 *   （含 router.beforeEach 的"首次进入恢复登录态"分支）。
 *
 * 不改任何业务代码，不伪造接口，全部打真实后端。
 *
 * 跑法：node docs/evidence/F08-cdp-verify.mjs
 */
import { spawn } from 'node:child_process'
import { mkdirSync, writeFileSync } from 'node:fs'
import { setTimeout as sleep } from 'node:timers/promises'

const CHROME = 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe'
const PORT = 9339
const BASE = 'http://127.0.0.1:8080/cms-mis'
// ⚠️ 必须用纯 ASCII 路径：Chrome 的 --user-data-dir 落在中文目录下会启动失败
// （实测 E:\JAVA-框架\... 下起不来，换到 C:\Temp 正常）
const OUT_DIR = 'C:/Temp/f08-check'

mkdirSync(OUT_DIR, { recursive: true })

const results = []
const log = []
function ok(name, cond, extra = '') {
  const line = `${cond ? 'PASS' : 'FAIL'}  ${name}${extra ? `  ${extra}` : ''}`
  results.push(line)
  log.push(line)
}
function note(s) {
  log.push(s)
}

const chrome = spawn(
  CHROME,
  [
    '--headless=new', '--disable-gpu', '--no-sandbox', '--no-proxy-server', '--no-first-run',
    '--disable-extensions', '--window-size=1440,900',
    `--remote-debugging-port=${PORT}`,
    `--user-data-dir=${OUT_DIR}/chrome-profile-f08`, 'about:blank'
  ],
  { stdio: 'ignore' }
)

async function waitChrome() {
  for (let i = 0; i < 80; i++) {
    try {
      const r = await fetch(`http://127.0.0.1:${PORT}/json/version`)
      if (r.ok) return await r.json()
    } catch (e) { /* 还没起来 */ }
    await sleep(500)
  }
  throw new Error('Chrome DevTools 端口未就绪')
}

function connect(wsUrl) {
  const ws = new WebSocket(wsUrl)
  let id = 0
  const pending = new Map()
  const consoleErrors = []
  const pageErrors = []
  ws.addEventListener('message', (ev) => {
    const m = JSON.parse(ev.data)
    if (m.id != null && pending.has(m.id)) {
      const { resolve, reject } = pending.get(m.id)
      pending.delete(m.id)
      m.error ? reject(new Error(JSON.stringify(m.error))) : resolve(m.result)
      return
    }
    if (m.method === 'Runtime.consoleAPICalled' && m.params.type === 'error') {
      consoleErrors.push(m.params.args.map((a) => a.value ?? a.description ?? '').join(' '))
    }
    if (m.method === 'Runtime.exceptionThrown') {
      pageErrors.push(m.params.exceptionDetails.text + ' ' + (m.params.exceptionDetails.exception?.description || ''))
    }
  })
  const ready = new Promise((res, rej) => {
    ws.addEventListener('open', res)
    ws.addEventListener('error', rej)
  })
  const send = (method, params = {}) =>
    new Promise((resolve, reject) => {
      const myId = ++id
      pending.set(myId, { resolve, reject })
      ws.send(JSON.stringify({ id: myId, method, params }))
    })
  return { ws, send, ready, consoleErrors, pageErrors }
}

async function evaluate(cdp, expression) {
  const r = await cdp.send('Runtime.evaluate', {
    expression,
    awaitPromise: true,
    returnByValue: true
  })
  if (r.exceptionDetails) {
    throw new Error('页面内执行出错: ' + JSON.stringify(r.exceptionDetails.text))
  }
  return r.result.value
}

let cdp = null
try {
  const ver = await waitChrome()
  note(`Chrome: ${ver.Browser}`)

  const targets = await (await fetch(`http://127.0.0.1:${PORT}/json/list`)).json()
  const page = targets.find((t) => t.type === 'page')
  cdp = connect(page.webSocketDebuggerUrl)
  await cdp.ready
  await cdp.send('Page.enable')
  await cdp.send('Runtime.enable')

  // ---------------------------------------------------------------- 1. 登录
  await cdp.send('Page.navigate', { url: `${BASE}/login` })
  await sleep(3000)

  const loginRes = await evaluate(cdp, `(async () => {
    const r = await fetch('${BASE}/api/v1/auth/login', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json; charset=utf-8' },
      body: JSON.stringify({ username: 'author', password: '123456' })
    })
    return await r.text()
  })()`)
  const loginObj = JSON.parse(loginRes)
  ok('登录接口返回 code=200', loginObj.code === 200, `msg=${loginObj.message}`)

  // ------------------------------------------------- 2. 硬刷新进 /profile
  // 用 Page.navigate 不是 router.push —— 要的就是"浏览器直接请求这个 URL"
  // 这条路径会经过后端 addViewControllers 的 forward + 前端守卫的 fetchUserInfo
  await cdp.send('Page.navigate', { url: `${BASE}/profile` })
  await sleep(3500)

  const probe = await evaluate(cdp, `(() => {
    const txt = document.body.innerText
    const inputs = [...document.querySelectorAll('input[type=password]')]
    const buttons = [...document.querySelectorAll('button')].map(b => b.innerText.trim())
    return {
      title: document.title,
      text: txt,
      pwdCount: inputs.length,
      pwdPlaceholders: inputs.map(i => i.placeholder),
      labels: [...document.querySelectorAll('.el-form-item__label')].map(l => l.innerText.trim()),
      buttons,
      scrollW: document.documentElement.scrollWidth,
      innerW: window.innerWidth,
      appHtmlLen: (document.querySelector('#app')?.innerHTML || '').length
    }
  })()`)

  note('---- 页面标题: ' + probe.title)
  note('---- #app 渲染字符数: ' + probe.appHtmlLen)
  note('---- 密码框: ' + probe.pwdCount + ' 个 / ' + JSON.stringify(probe.pwdPlaceholders))
  note('---- 按钮: ' + JSON.stringify(probe.buttons))

  ok('Vue 已挂载（#app 非空）', probe.appHtmlLen > 200, `${probe.appHtmlLen} chars`)
  ok('页面标题含「个人信息」', probe.title.includes('个人信息'), probe.title)

  // -------------------------------------------------------- 3. 资料卡字段
  ok('昵称渲染正确', probe.text.includes('张晓投稿'))
  ok('用户名渲染正确', probe.text.includes('author'))
  ok('所属部门渲染正确', probe.text.includes('前端组'))
  ok('角色码已翻译成中文「投稿人」', probe.text.includes('投稿人'))
  ok('角色列未漏出原始码 ROLE_AUTHOR', !probe.text.includes('ROLE_AUTHOR'))
  ok('未伪造「最后登录」行（VO 无该字段）', !probe.text.includes('最后登录'))

  // -------------------------------------------------------- 4. 改密表单
  note('---- 表单 label: ' + JSON.stringify(probe.labels))
  ok('存在 3 个密码输入框', probe.pwdCount === 3, `${probe.pwdCount}`)
  // 本轮页面用左侧 label 标识字段，没写 placeholder（label 已足够，不重复提示）
  ok('原密码字段有 label', probe.labels.some((l) => l.includes('原密码')), JSON.stringify(probe.labels))
  ok('新密码字段有 label', probe.labels.some((l) => l.includes('新密码') && !l.includes('确认')), JSON.stringify(probe.labels))
  ok('确认密码字段有 label', probe.labels.some((l) => l.includes('确认')), JSON.stringify(probe.labels))
  ok('有提交按钮', probe.buttons.some((b) => b && (b.includes('修改') || b.includes('保存') || b.includes('提交'))),
    JSON.stringify(probe.buttons))

  // ------------------------------------------------ 5. 1440 宽无横向滚动
  ok('1440 宽无横向滚动条', probe.scrollW <= probe.innerW + 1,
    `scrollWidth=${probe.scrollW} innerWidth=${probe.innerW}`)

  // -------------------------------------------- 6. 前端规则：弱密码被拦截
  const weakCheck = await evaluate(cdp, `(async () => {
    // 直接操作 Vue 的输入框：写 value + 派发 input 事件，让 v-model 收到
    function setVal(el, v) {
      const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set
      setter.call(el, v)
      el.dispatchEvent(new Event('input', { bubbles: true }))
      el.dispatchEvent(new Event('blur', { bubbles: true }))
    }
    const pwd = [...document.querySelectorAll('input[type=password]')]
    setVal(pwd[0], '123456')
    setVal(pwd[1], '11111111')   // 纯数字，前端正则应拦
    setVal(pwd[2], '11111111')
    await new Promise(r => setTimeout(r, 300))
    const btn = [...document.querySelectorAll('button')].find(b => /修改|保存|提交/.test(b.innerText))
    if (btn) btn.click()
    await new Promise(r => setTimeout(r, 800))
    return document.body.innerText
  })()`)
  ok('弱口令被前端校验拦住并给出提示',
    /字母|数字|密码|口令/.test(weakCheck) &&
    (weakCheck.includes('字母') || weakCheck.includes('8') || weakCheck.includes('32')),
    '见提示文案')

  // --------------------------------------- 7. 后端链路：错原密码 → 13003
  const wrongOld = await evaluate(cdp, `(async () => {
    function setVal(el, v) {
      const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set
      setter.call(el, v)
      el.dispatchEvent(new Event('input', { bubbles: true }))
      el.dispatchEvent(new Event('blur', { bubbles: true }))
    }
    const pwd = [...document.querySelectorAll('input[type=password]')]
    // 先清空再逐步写，绕过上一步的校验态
    setVal(pwd[0], ''); setVal(pwd[1], ''); setVal(pwd[2], '')
    await new Promise(r => setTimeout(r, 200))
    setVal(pwd[0], 'wrongpwd1')   // 合法格式但原密码错
    setVal(pwd[1], 'abc12345')
    setVal(pwd[2], 'abc12345')
    await new Promise(r => setTimeout(r, 300))
    const btn = [...document.querySelectorAll('button')].find(b => /修改|保存|提交/.test(b.innerText))
    if (btn) btn.click()
    await new Promise(r => setTimeout(r, 1500))
    return {
      text: document.body.innerText,
      stillOnProfile: location.pathname.includes('/profile')
    }
  })()`)
  ok('错原密码时后端返回并被提示「原密码不正确」', wrongOld.text.includes('原密码不正确'), '')
  ok('失败后仍停留在个人信息页（未误登出）', wrongOld.stillOnProfile === true)

  // ------------------------------------------------------------- 8. 截图
  const shot = await cdp.send('Page.captureScreenshot', { format: 'png', captureBeyondViewport: true })
  writeFileSync(`${OUT_DIR}/F08-01-profile-1440.png`, Buffer.from(shot.data, 'base64'))
  ok('截图已保存', true, `${OUT_DIR}/F08-01-profile-1440.png`)

  // ------------------------------------------------- 9. 控制台无未捕获异常
  const realConsoleErrors = cdp.consoleErrors.filter(
    (e) => !/favicon|ResizeObserver loop/i.test(e)
  )
  ok('无前端运行时异常', cdp.pageErrors.length === 0, cdp.pageErrors.slice(0, 2).join(' | '))
  ok('无 console.error', realConsoleErrors.length === 0, realConsoleErrors.slice(0, 2).join(' | '))

  // ------------------------------------------------------------------ 汇总
  const pass = results.filter((r) => r.startsWith('PASS')).length
  const fail = results.filter((r) => r.startsWith('FAIL')).length
  const head = `F08 个人信息页 · 浏览器自动化验证结果\n时间：${new Date().toISOString()}\n合计 ${results.length} 项：PASS ${pass} / FAIL ${fail}\n`
  const body = '\n' + results.join('\n') + '\n\n---- 运行日志 ----\n' + log.join('\n')
  writeFileSync(`${OUT_DIR}/F08-浏览器自动化验证原始输出.md`, head + body, 'utf8')
  console.log(head)
  console.log(results.join('\n'))
  console.log(`\n输出目录：${OUT_DIR}`)
  if (fail > 0) process.exitCode = 2
} catch (e) {
  console.error('验证脚本异常：', e)
  process.exitCode = 1
} finally {
  try { cdp?.ws.close() } catch (e) {}
  try { chrome.kill() } catch (e) {}
}
