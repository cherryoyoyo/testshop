const config = document.body.dataset
const query = new URLSearchParams(location.search)
const status = document.getElementById('site-status')
const lineButton = document.getElementById('line-login')
const passwordForm = document.getElementById('password-login')
const inviteKey = 'earth-manager-invite'
const intentKey = 'earth-line-intent'
const noticeKey = 'simpleshop-site-notice'
const shopKey = 'simpleshop-login-shop'
let liffReady

export function message(text) {
  status.textContent = text
  status.hidden = !text
}

export async function request(path, method = 'GET', body) {
  const headers = {'X-Earth-Request':'1'}
  if (body !== undefined && !(body instanceof FormData)) {
    headers['Content-Type'] = 'application/json'
    body = JSON.stringify(body)
  }
  const response = await fetch('/api' + path, {method, headers, body})
  if (!response.ok) {
    const details = await response.json().catch(() => ({}))
    throw new Error(details.message || (response.status === 413 ? '照片最大為 20 MB' : '目前無法完成操作，請稍後再試。'))
  }
  return response.headers.get('Content-Type')?.includes('application/json') ? response.json() : undefined
}

function post(path, body) {
  return request(path, 'POST', body)
}

export async function run(button, action) {
  if (button.disabled) return
  button.disabled = true
  message('')
  try { await action() }
  catch (error) { message(error.message) }
  finally { button.disabled = false }
}

export function loadLiff() {
  if (!liffReady) {
    liffReady = (async () => {
      if (!config.liffId) throw new Error('後端尚未設定 LINE LIFF ID。')
      await new Promise((resolve, reject) => {
        const script = document.createElement('script')
        script.src = 'https://static.line-scdn.net/liff/edge/2/sdk.js'
        script.onload = resolve
        script.onerror = () => reject(new Error('無法載入 LINE 登入，請確認手機網路後重試。'))
        document.head.append(script)
      })
      await window.liff.init({liffId:config.liffId})
      return window.liff
    })().catch(error => {
      liffReady = undefined
      throw error
    })
  }
  return liffReady
}

function shopEntrance(slug) {
  return slug ? '/?shop=' + encodeURIComponent(slug) : '/'
}

function completeLogin() {
  const slug = sessionStorage.getItem(shopKey)
  sessionStorage.removeItem(shopKey)
  location.replace(shopEntrance(slug))
}

async function afterLogin() {
  sessionStorage.removeItem(intentKey)
  sessionStorage.removeItem('earth-line-logged-out')
  const invite = sessionStorage.getItem(inviteKey)
  if (invite) {
    sessionStorage.removeItem(inviteKey)
    try {
      const result = await post('/store-manager-invites/accept', {token:invite})
      sessionStorage.setItem(noticeKey, result.pending ? '邀請申請已送出，等待平台方核准。' : '已接受店家管理員邀請。')
      if (!result.pending && result.user.role === 'merchant') {
        sessionStorage.removeItem(shopKey)
        location.replace('/shops/' + encodeURIComponent(result.slug) + '/manage')
        return
      }
    } catch (error) {
      sessionStorage.setItem(noticeKey, error.message)
    }
  }
  completeLogin()
}

async function signInWithLine({continueLogin = false} = {}) {
  if (config.lineConsent === 'true' && !continueLogin) {
    if (location.origin !== config.publicUrl) {
      throw new Error('請從 PUBLIC_URL 所設定的 HTTPS 網址開啟 SimpleShop。')
    }
    const {url} = await post('/auth/line-consent')
    location.assign(url)
    return
  }
  const line = await loadLiff()
  if (!line.isLoggedIn()) {
    if (continueLogin || line.isInClient()) {
      sessionStorage.removeItem(intentKey)
      throw new Error('LINE 登入尚未完成，請重新按「使用 LINE 登入」。')
    }
    if (location.protocol !== 'https:') {
      throw new Error('請從 LINE 聊天室開啟 LIFF 入口，或從手機可開啟的 HTTPS 網址登入。')
    }
    sessionStorage.setItem(intentKey, 'member')
    line.login({redirectUri:location.origin + '/'})
    return
  }
  const idToken = line.getIDToken()
  if (!idToken) throw new Error('請在 LINE Developers 的 LIFF 設定中啟用 openid 權限。')
  await post('/auth/line', {idToken})
  await afterLogin()
}

const notice = sessionStorage.getItem(noticeKey)
if (notice) {
  sessionStorage.removeItem(noticeKey)
  message(notice)
}

document.getElementById('logout')?.addEventListener('click', event => run(event.currentTarget, async () => {
  await post('/auth/logout')
  sessionStorage.removeItem(intentKey)
  sessionStorage.removeItem(inviteKey)
  sessionStorage.setItem('earth-line-logged-out','1')
  sessionStorage.removeItem(shopKey)
  location.replace(config.role === 'customer' && config.slug ? shopEntrance(config.slug) : '/login')
}))

if (lineButton) {
  if (config.requestedShop) sessionStorage.setItem(shopKey, config.requestedShop)
  else if (!config.consentResult && !sessionStorage.getItem(intentKey) && !query.has('liff.state')) {
    sessionStorage.removeItem(shopKey)
  }
  const skipInvite = document.getElementById('skip-invite')
  const invited = query.get('managerInvite')
  if (invited) sessionStorage.setItem(inviteKey, invited)
  if (sessionStorage.getItem(inviteKey)) {
    document.getElementById('login-title').textContent = '接受店家管理員邀請'
    passwordForm.hidden = true
    skipInvite.hidden = false
    skipInvite.addEventListener('click', () => sessionStorage.removeItem(inviteKey))
  }
  lineButton.addEventListener('click', () => run(lineButton, signInWithLine))
  passwordForm.addEventListener('submit', event => {
    event.preventDefault()
    run(event.submitter, async () => {
      const data = new FormData(passwordForm)
      await post('/auth/login', {username:data.get('account'), password:data.get('password')})
      completeLogin()
    })
  })
  const demos = {
    customer:['customer','Customer123!'], merchant:['merchant','Merchant123!'], platform:['platform','Platform123!'],
    ceramics:['ceramics','Ceramics123!'], newshop:['newshop','Newshop123!'],
  }
  passwordForm.querySelectorAll('[data-demo]').forEach(button => {
    button.addEventListener('click', () => {
      const [account, password] = demos[button.dataset.demo]
      passwordForm.elements.account.value = account
      passwordForm.elements.password.value = password
    })
  })
  const result = config.consentResult
  if (query.has('error') && query.has('state')) {
    sessionStorage.removeItem(intentKey)
    message('LINE 授權沒有完成，可以重新登入。')
  }
  if (result === 'ok' && config.role !== 'guest') {
    void run(lineButton, afterLogin)
  } else if (result) {
    message({
      cancelled:'已取消 LINE 授權，可以再試一次。',
      expired:'LINE 登入已逾時，請重新登入。',
    }[result] || 'LINE 登入未完成。請確認 Callback URL 與 Channel Secret 後再試。')
  } else if (sessionStorage.getItem(intentKey)) {
    void run(lineButton, () => signInWithLine({continueLogin:true}))
  } else if (query.has('liff.state') || /(?:^|[&#])access_token=/.test(location.hash)) {
    void run(lineButton, loadLiff)
  }
}
