import {request, run, message, loadLiff} from './site.js'

const store = document.body.dataset
const base = '/stores/' + store.storeId
const shop = '/shops/' + store.slug
const money = value => 'NT$ ' + Number(value).toLocaleString('zh-TW')
const fields = form => Object.fromEntries([...new FormData(form)].map(([name, value]) => [name, value.trim()]))

function redirect(path, text) {
  if (text) sessionStorage.setItem('simpleshop-site-notice', text)
  location.assign(path)
}

for (const form of document.querySelectorAll('form[data-api]')) {
  form.addEventListener('submit', event => {
    event.preventDefault()
    run(event.submitter, async () => {
      await request(form.dataset.api, form.dataset.method || 'POST', fields(form))
      redirect(location.pathname, '已儲存')
    })
  })
}
for (const button of document.querySelectorAll('[data-action]')) {
  button.addEventListener('click', () => {
    if (button.dataset.confirm && !confirm(button.dataset.confirm)) return
    run(button, async () => {
      await request(button.dataset.action, button.dataset.method)
      redirect(location.pathname, '已更新')
    })
  })
}

for (const input of document.querySelectorAll('[data-photo]')) {
  const form = input.form
  const target = form.querySelector('input[name="photo"], input[name="logo"]')
  const preview = form.querySelector('[data-preview]')
  input.addEventListener('change', () => {
    const file = input.files[0]
    if (!file) return
    if (file.size > 20 * 1024 * 1024) return message('照片最大為 20 MB')
    const submit = form.querySelector('button[type="submit"], button:not([type])')
    submit.disabled = true
    void run(input, async () => {
      try {
        const data = new FormData()
        data.append('file', file)
        target.value = (await request(base + '/photos', 'POST', data)).photo
        preview.src = target.value
        preview.hidden = false
      } finally {
        submit.disabled = false
      }
    })
  })
  form.querySelector('[data-remove-photo]')?.addEventListener('click', () => {
    target.value = ''
    input.value = ''
    preview.hidden = true
  })
}

const editor = document.querySelector('[data-product-editor]')
if (editor) {
  const variants = editor.querySelector('[data-variants]')
  editor.querySelector('[data-add-variant]').addEventListener('click', () => {
    if (variants.children.length >= 30) return message('每項商品最多 30 個款式')
    variants.append(editor.querySelector('template').content.cloneNode(true))
  })
  variants.addEventListener('click', event => {
    if (event.target.matches('[data-remove-row]') && variants.children.length > 1) event.target.closest('fieldset').remove()
  })
  editor.addEventListener('submit', event => {
    event.preventDefault()
    run(event.submitter, async () => {
      const data = fields(editor)
      if (!data.photo) throw new Error('請先上傳商品照片。')
      const item = {
        name:data.name, description:data.description, photo:data.photo,
        variants:[...variants.children].map(row => ({
          id:row.dataset.id ? Number(row.dataset.id) : null,
          name:row.querySelector('[name="variantName"]').value.trim(),
          price:Number(row.querySelector('[name="price"]').value),
          stock:Number(row.querySelector('[name="stock"]').value),
        })),
        revision:editor.dataset.revision ? Number(editor.dataset.revision) : null,
      }
      const id = editor.dataset.id
      await request(base + '/products' + (id ? '/' + id : ''), id ? 'PUT' : 'POST', item)
      redirect(id ? location.pathname : shop, '商品已儲存')
    })
  })
  editor.querySelector('[data-unlist]')?.addEventListener('click', event => {
    if (!confirm('確定下架這項商品？')) return
    run(event.currentTarget, async () => {
      await request(base + '/products/' + editor.dataset.id, 'DELETE')
      redirect(shop, '商品已下架')
    })
  })
}

const inviteField = document.getElementById('invite-link')
if (inviteField) {
  const draftKey = 'earth-store-invite-' + store.storeId
  const share = document.getElementById('share-invite')
  const invitation = () => '邀請你成為店家管理員\n' + inviteField.value
  function showInvite(url) {
    inviteField.value = url
    share.href = 'https://line.me/R/share?text=' + encodeURIComponent(invitation())
    document.getElementById('invite-result').hidden = false
  }
  const saved = sessionStorage.getItem(draftKey)
  if (saved) showInvite(saved)
  for (const button of document.querySelectorAll('[data-invite]')) {
    button.addEventListener('click', () => run(button, async () => {
      const endpoint = location.protocol === 'https:' ? location.origin : store.publicUrl
      if (!endpoint) throw new Error('請從可公開存取的 HTTPS 網址開啟 SimpleShop。')
      const url = new URL('/', endpoint)
      const {token} = await request(base + '/manager-invites', 'POST', {})
      url.searchParams.set('managerInvite', token)
      sessionStorage.setItem(draftKey, url.href)
      showInvite(url.href)
      if (button.dataset.invite === 'share') {
        const line = await loadLiff().catch(() => null)
        if (line?.isLoggedIn() && line.isApiAvailable('shareTargetPicker')) {
          const result = await line.shareTargetPicker([{type:'text',text:invitation()}], {isMultiple:false})
          if (result?.status === 'success') message('LINE 邀請已送出')
        } else {
          location.assign(share.href)
        }
      }
    }))
  }
  document.getElementById('copy-invite').addEventListener('click', event => run(event.currentTarget, async () => {
    inviteField.select()
    if (navigator.clipboard) {
      await navigator.clipboard.writeText(inviteField.value)
      message('已複製邀請連結')
    } else {
      message('已選取邀請連結，請使用裝置的複製功能。')
    }
  }))
}

function carts() {
  try { return JSON.parse(localStorage.getItem('earth-carts') || '{}') || {} }
  catch { return {} }
}
function currentCart() {
  const items = carts()[store.slug]
  return Array.isArray(items) ? items : []
}
function saveCart(items) {
  localStorage.setItem('earth-carts', JSON.stringify({...carts(), [store.slug]:items}))
  updateCartBadge()
}
function updateCartBadge() {
  const badge = document.querySelector('[data-cart-count]')
  if (badge) badge.textContent = currentCart().reduce((count, item) => count + item.quantity, 0)
}
updateCartBadge()
for (const addCart of document.querySelectorAll('[data-add-cart]')) {
  addCart.addEventListener('submit', event => {
    event.preventDefault()
    const select = addCart.elements.variantId
    const option = select.selectedOptions[0]
    if (!option || option.disabled) return message('請選擇可購買款式。')
    const variantId = Number(option.value)
    const quantity = Number(addCart.elements.quantity.value)
    const list = currentCart()
    const item = list.find(entry => entry.variantId === variantId)
    if ((item?.quantity || 0) + quantity > 99) return message('同一款式最多可選 99 件')
    if (item) item.quantity += quantity
    else list.push({
      productId:Number(addCart.dataset.product), variantId, quantity, name:addCart.dataset.name,
      photo:addCart.dataset.photoUrl, price:Number(option.dataset.price), variant:option.dataset.name,
    })
    saveCart(list)
    message('商品已加入購物車')
  })
}

document.querySelector('[data-shop-switch]')?.addEventListener('change', event => {
  location.assign(event.target.value)
})

const carousel = document.querySelector('[data-carousel]')
const slides = carousel ? [...carousel.querySelectorAll('[data-slide-item]')] : []
if (slides.length > 1) {
  const count = carousel.querySelector('[data-slide-count]')
  const pause = carousel.querySelector('[data-slide-pause]')
  const feature = carousel.querySelector('[data-featured-link]')
  const featureName = carousel.querySelector('[data-featured-name]')
  let current = 0
  let paused = matchMedia('(prefers-reduced-motion: reduce)').matches

  function move(offset) {
    slides[current].hidden = true
    current = (current + offset + slides.length) % slides.length
    const slide = slides[current]
    slide.hidden = false
    feature.href = slide.href
    featureName.textContent = slide.dataset.name
    count.textContent = (current + 1) + ' / ' + slides.length
  }

  function pauseLabel() {
    pause.textContent = paused ? '播放' : '暫停'
    count.setAttribute('aria-live', paused ? 'polite' : 'off')
  }

  carousel.querySelectorAll('[data-slide]').forEach(button => button.addEventListener('click', () => move(Number(button.dataset.slide))))
  pause.addEventListener('click', () => {
    paused = !paused
    pauseLabel()
  })
  pauseLabel()
  setInterval(() => {
    if (!paused && !document.hidden && !carousel.matches(':hover, :focus-within')) move(1)
  }, 6000)
}

const checkout = document.getElementById('checkout-form')
if (checkout) {
  let list = currentCart()
  const products = JSON.parse(document.getElementById('cart-products').textContent)
  for (const item of list) {
    const product = products.find(entry => entry.id === item.productId)
    const variant = product?.variants.find(entry => entry.id === item.variantId)
    if (variant) Object.assign(item, {name:product.name, photo:product.photo, variant:variant.name, price:variant.price})
  }
  saveCart(list)

  function renderCart() {
    document.getElementById('checkout').hidden = list.length === 0
    document.getElementById('empty-cart').hidden = list.length > 0
    document.getElementById('cart-total').textContent = money(list.reduce((total, item) => total + item.price * item.quantity, 0))
    const container = document.getElementById('cart-items')
    container.replaceChildren()
    for (const item of list) {
      const row = document.getElementById('cart-row').content.cloneNode(true)
      row.querySelector('img').src = item.photo
      row.querySelector('strong').textContent = item.name
      row.querySelector('span').textContent = item.variant + ' · ' + money(item.price)
      const input = row.querySelector('input')
      input.value = item.quantity
      input.addEventListener('change', () => {
        if (input.checkValidity()) item.quantity = Number(input.value)
        saveCart(list)
        renderCart()
      })
      row.querySelector('button').addEventListener('click', () => {
        list = list.filter(entry => entry.variantId !== item.variantId)
        saveCart(list)
        renderCart()
      })
      container.append(row)
    }
  }
  renderCart()
  const selectPickup = item => {
    checkout.elements.pickupCode.value = item.code
    checkout.elements.pickupName.value = item.name
    checkout.elements.pickupAddress.value = item.address
    message('已帶入門市代碼、名稱與地址。')
  }
  const mapKey = 'simpleshop-store-map'
  const raw = sessionStorage.getItem(mapKey)
  if (raw) {
    try {
      const draft = JSON.parse(raw)
      if (draft.returnTo === location.pathname && String(draft.account) === store.account) {
        sessionStorage.removeItem(mapKey)
        for (const [name, value] of Object.entries(draft.contact)) {
          if (checkout.elements.namedItem(name)) checkout.elements[name].value = value
        }
        if (draft.selected) selectPickup(draft.selected)
      }
    } catch {
      sessionStorage.removeItem(mapKey)
    }
  }
  document.getElementById('demo-branch')?.addEventListener('change', event => {
    const option = event.target.selectedOptions[0]
    if (option?.value) selectPickup({code:option.value, name:option.text, address:option.dataset.address})
  })
  const autoMap = store.storeMap === 'true' || (store.demo === 'true' && /^http:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/.test(location.origin))
  for (const button of checkout.querySelectorAll('[data-store-map]')) {
    button.addEventListener('click', () => run(button, async () => {
      const provider = button.dataset.storeMap
      if (provider === 'pcsc' && !autoMap) {
        window.open('https://emap.pcsc.com.tw/ecmap/default.aspx?eshopparid=899&eshopid=899&eshoppwd=a00013&tempvar=&sid=1&storecategory=3&showtype=1&url=/emap.pcsc.com.tw',
          '_blank', 'noopener,noreferrer')
        return
      }
      const result = await request('/store-map', 'POST', {provider, origin:location.origin, mobile:matchMedia('(max-width:760px)').matches})
      sessionStorage.setItem(mapKey, JSON.stringify({state:result.state, contact:fields(checkout), returnTo:location.pathname, account:store.account}))
      const form = document.createElement('form')
      form.method = 'POST'
      form.action = result.url
      for (const [name, value] of Object.entries(result.fields)) {
        const input = document.createElement('input')
        Object.assign(input, {type:'hidden',name,value})
        form.append(input)
      }
      document.body.append(form)
      form.submit()
    }))
  }
  let lastRequest
  checkout.addEventListener('submit', event => {
    event.preventDefault()
    run(event.submitter, async () => {
      const body = {...fields(checkout), items:list.map(({variantId,quantity}) => ({variantId,quantity}))}
      const signature = JSON.stringify(body)
      if (lastRequest?.signature !== signature) lastRequest = {signature, key:crypto.randomUUID()}
      const result = await request(base + '/orders', 'POST', {...body, requestKey:lastRequest.key})
      saveCart([])
      redirect(shop + '/orders', '訂單 #' + result.id + ' 已送出')
    })
  })
}

const orderBadges = [...document.querySelectorAll('[data-order-count]')]
async function refreshOrderBadges() {
  await Promise.all(orderBadges.map(async link => {
    const manage = link.dataset.orderCount === 'manage'
    const result = await request(base + '/orders/summary' + (manage ? '?manage=true' : ''))
    const label = manage ? '訂單管理' : '我的訂單'
    link.textContent = result.active ? label + ' (' + result.active + ')' : label
    if (result.unread) link.textContent += ' · ' + result.unread + ' 未讀'
  })).catch(() => {})
}
if (orderBadges.length) {
  void refreshOrderBadges()
  window.addEventListener('focus', refreshOrderBadges)
  setInterval(() => { if (!document.hidden) void refreshOrderBadges() }, 4000)
}

const ordersPage = document.getElementById('orders-page')
if (ordersPage) {
  const manage = ordersPage.dataset.manage === 'true'
  const path = base + '/orders'
  const statuses = {
    PLACED:manage ? '未接單' : '已下單', WAITING:'已接單未付款',
    PREPARING:'已付款待出貨', SHIPPED:'已出貨', COMPLETED:'已完成', CANCELLED:'已取消',
  }
  const mail = {
    pending:'等待寄送', sent:'已交給郵件伺服器', retry:'寄送失敗，系統會重試',
    unconfigured:'等待設定 SMTP', obsolete:'已停止寄送',
  }
  const dateFormat = new Intl.DateTimeFormat('sv-SE',{dateStyle:'short',timeZone:'Asia/Taipei'})
  const timeFormat = new Intl.DateTimeFormat('zh-TW',{dateStyle:'medium',timeStyle:'short',timeZone:'Asia/Taipei'})
  const cards = [...ordersPage.querySelectorAll('[data-order]')]
  const keyword = document.getElementById('search-orders')
  const date = document.getElementById('date-orders')
  const historyButtons = [...ordersPage.querySelectorAll('[data-history]')]
  const filter = new URLSearchParams(location.search)
  let history = filter.get('history') === 'true'
  let marking = false
  const historical = card => ['COMPLETED','CANCELLED'].includes(card.dataset.status)
  const normalize = text => text.normalize('NFKC').toLowerCase()

  async function markRead() {
    if (marking || document.hidden) return
    const visible = cards.filter(card => !card.hidden && card.dataset.unread !== undefined)
    if (!visible.length) return
    marking = true
    try {
      await request(path + '/read' + (manage ? '?manage=true' : ''), 'POST',
        visible.map(card => ({id:Number(card.dataset.order), revision:Number(card.dataset.unread)})))
      visible.forEach(card => { delete card.dataset.unread })
      updateHistoryBadge()
      void refreshOrderBadges()
    } catch (error) {
      message(error.message)
    } finally { marking = false }
  }

  function updateHistoryBadge() {
    const count = cards.filter(card => historical(card) && card.dataset.unread !== undefined).length
    document.getElementById('history-unread').textContent = count || ''
  }

  function filterOrders() {
    const words = normalize(keyword.value).trim().split(/\s+/).filter(Boolean)
    for (const card of cards) {
      const text = normalize(card.innerText || card.textContent)
      card.hidden = historical(card) !== history || (date.value && date.value !== card.dataset.day)
        || !words.every(word => text.includes(word))
    }
    document.getElementById('no-orders').hidden = cards.some(card => !card.hidden)
    for (const button of historyButtons) {
      const selected = (button.dataset.history === 'true') === history
      button.setAttribute('aria-pressed', String(selected))
      button.classList.toggle('secondary', !selected)
    }
    void markRead()
  }

  for (const card of cards) {
    const status = card.dataset.status
    const dateValue = card.dataset.time.replace(' ', 'T')
    const stamp = new Date(/[zZ]|[+-]\d{2}:\d{2}$/.test(dateValue) ? dateValue : dateValue + 'Z')
    if (!Number.isNaN(stamp.valueOf())) {
      card.dataset.day = dateFormat.format(stamp)
      card.querySelector('time').textContent = timeFormat.format(stamp)
    }
    card.querySelector('[data-status-label]').textContent = statuses[status] || status
    const mailStatus = card.querySelector('[data-mail-status]')
    if (mailStatus) mailStatus.textContent = '轉帳通知 · ' + (mail[mailStatus.dataset.mailStatus] || mailStatus.dataset.mailStatus)
    const orderPath = path + '/' + card.dataset.order
    const revision = Number(card.dataset.revision)
    const select = card.querySelector('[data-order-status]')
    if (select) {
      for (const [value, label] of Object.entries(statuses)) {
        if (value !== 'CANCELLED') select.add(new Option(label, value, false, value === status))
      }
      select.addEventListener('change', () => run(select, async () => {
        const next = select.value
        select.value = status
        if (next === status) return
        await request(orderPath + '/status', 'PUT', {status:next, revision})
        redirect(location.pathname + (history ? '?history=true' : ''), '訂單狀態已更新')
      }))
    }
    card.querySelector('[data-cancel-order]')?.addEventListener('click', event => {
      if (!confirm('確定取消這筆訂單？')) return
      run(event.currentTarget, async () => {
        await request(orderPath + (manage ? '/status' : '/cancel'), manage ? 'PUT' : 'POST', {status:'CANCELLED', revision})
        redirect(location.pathname, '訂單已取消')
      })
    })
    const form = card.querySelector('[data-order-editor]')
    if (!form) continue
    const items = form.querySelector('[data-items]')
    const picker = form.querySelector('[data-choose-item]')
    const readItems = () => [...items.children].map(row => ({
      variantId:Number(row.dataset.variantId),
      quantity:Number(row.querySelector('[name="quantity"]').value),
      unitPrice:Number(row.querySelector('[name="unitPrice"]').value),
    }))
    const sum = () => readItems().reduce((total, item) => total + item.quantity * item.unitPrice, 0)
    function updateItems() {
      const ids = new Set(readItems().map(item => item.variantId))
      for (const option of picker.options) if (option.value) option.disabled = ids.has(Number(option.value))
      form.querySelector('[data-items-total]').textContent = '品項合計 ' + money(sum())
    }
    items.addEventListener('input', updateItems)
    items.addEventListener('click', event => {
      if (!event.target.matches('[data-remove-row]')) return
      event.target.closest('fieldset').remove()
      updateItems()
    })
    form.querySelector('[data-add-item]').addEventListener('click', () => {
      const option = picker.selectedOptions[0]
      if (!option?.value || option.disabled) return
      const row = form.querySelector('template').content.firstElementChild.cloneNode(true)
      row.dataset.variantId = option.value
      row.querySelector('legend').textContent = option.text
      row.querySelector('[name="unitPrice"]').value = option.dataset.price
      items.append(row)
      picker.value = ''
      updateItems()
    })
    form.querySelector('[data-use-total]').addEventListener('click', () => { form.elements.total.value = sum() })
    form.addEventListener('submit', event => {
      event.preventDefault()
      run(event.submitter, async () => {
        const data = fields(form)
        const orderItems = readItems()
        if (!orderItems.length) throw new Error('訂單至少需要一項商品。')
        await request(orderPath, 'PUT', {...data, items:orderItems, total:Number(data.total), revision})
        redirect(location.pathname, '訂單已儲存')
      })
    })
    updateItems()
  }
  keyword.addEventListener('input', filterOrders)
  date.addEventListener('change', filterOrders)
  for (const button of historyButtons) button.addEventListener('click', () => {
    history = button.dataset.history === 'true'
    filterOrders()
  })
  document.addEventListener('visibilitychange', () => { if (!document.hidden) void markRead() })
  updateHistoryBadge()
  filterOrders()
}
