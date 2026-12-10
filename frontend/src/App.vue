<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api } from './api'
import ProductCard from './ProductCard.vue'
import StoreCarousel from './StoreCarousel.vue'
import ProductEditor from './ProductEditor.vue'
import Checkout from './Checkout.vue'
import OrdersView from './OrdersView.vue'
import StoreSettings from './StoreSettings.vue'
import StoreMembers from './StoreMembers.vue'
import PlatformAdmins from './PlatformAdmins.vue'
import ProductPhoto from './ProductPhoto.vue'

const props = defineProps({lineConsentResult:String})
const route = useRoute()
const router = useRouter()
const stores = ref([])
const products = ref([])
const user = ref({ role:'guest' })
const signedIn = computed(() => ['customer', 'merchant', 'platform'].includes(user.value.role))
const sessionReady = ref(false)
const showLogin = computed(() => !signedIn.value || route.name === 'login')
const removeGuard = router.beforeEach(to => {
  if (sessionReady.value && !signedIn.value && to.name !== 'login') return { name:'login', replace:true }
})
const config = ref({})
const loading = ref(true)
const productLoading = ref(false)
const error = ref('')
const authError = ref('')
const busy = ref(false)
const username = ref('')
const password = ref('')
const demoAccounts = [
  { label:'新店家', username:'newshop', password:'Newshop123!' },
  { label:'顧客', username:'customer', password:'Customer123!' },
  { label:'hanna花藝', username:'merchant', password:'Merchant123!' },
  { label:'黑皮陶藝', username:'ceramics', password:'Ceramics123!' },
  { label:'第三方', username:'platform', password:'Platform123!' },
]
const lineId = ref('')
const toast = ref('')
const editing = ref(false)
const modal = ref('')
const memberStoreId = ref(null)
const loginReturn = ref('')
const managerInvite = ref('')
const carts = ref(readCart())
const newStore = ref({ slug:'', name:'', description:'', bank:'' })
const memberStore = computed(() => stores.value.find(item => item.id === memberStoreId.value))
const store = computed(() => stores.value.find(item => item.slug === route.params.slug))
const carouselProducts = computed(() => {
  if (store.value?.slug !== 'jewelry') return products.value
  return [...products.value].sort((left, right) =>
    Number(right.photo.startsWith('/api/photos/ceramic-')) - Number(left.photo.startsWith('/api/photos/ceramic-')))
})
const product = computed(() => products.value.find(item => String(item.id) === route.params.id))
const canManage = computed(() => !!store.value && (user.value.role === 'platform' || user.value.stores?.includes(store.value.id)))
const cart = computed(() => carts.value[store.value?.slug] || [])
const cartCount = computed(() => cart.value.reduce((count, item) => count + item.quantity, 0))
const title = computed(() => ({ cart:'購物車', orders:'我的訂單', manage:'訂單管理', login:'登入' })[route.name])
const visibleStores = computed(() => user.value.role === 'merchant'
  ? stores.value.filter(item => user.value.stores.includes(item.id)) : stores.value)
const navStore = computed(() => store.value || (user.value.role === 'platform' ? undefined : visibleStores.value[0]))
const storefront = computed(() => signedIn.value && !showLogin.value ? navStore.value : undefined)
const storeTheme = computed(() => storefront.value?.slug === 'jewelry' ? 'ceramics' : 'floral')
const storePalette = computed(() => storefront.value?.palette || (storeTheme.value === 'ceramics' ? 'ocean' : 'earth'))
const storeMark = computed(() => {
  if (storefront.value?.slug === 'flower') return 'h.'
  if (storefront.value?.slug === 'jewelry') return '黑'
  return storefront.value?.name.slice(0, 1) || '✳︎'
})
watch(storefront, selected => {
  document.title = selected ? selected.name : 'EasyShop｜SimpleShop 簡單購'
})
const customerOrders = ref({active:0, unread:0})
const merchantOrders = ref({active:0,unread:0})
let orderPoll
let summaryRequest = 0
async function refreshOrderBadges() {
  const sequence = ++summaryRequest
  const selected = navStore.value
  if (!signedIn.value || !selected || document.hidden) return
  const endpoint = '/stores/' + selected.id + '/orders/summary'
  try {
    const [personal, managed] = await Promise.all([
      api(endpoint),
      canManage.value ? api(endpoint + '?manage=true') : {unread:0},
    ])
    if (sequence !== summaryRequest) return
    customerOrders.value = personal
    merchantOrders.value = managed
  } catch {
    // The next poll can recover from a temporary network failure.
  }
}
watch([() => navStore.value?.id, () => user.value.id, canManage], () => {
  customerOrders.value = {active:0, unread:0}
  merchantOrders.value = {active:0,unread:0}
  void refreshOrderBadges()
})
let toastTimer
let loadSequence = 0
let liff
let liffReady

function readCart() {
  try { return JSON.parse(localStorage.getItem('earth-carts') || '{}') || {} } catch { return {} }
}
watch(carts, () => localStorage.setItem('earth-carts', JSON.stringify(carts.value)), { deep: true })

function notify(message) {
  toast.value = message
  clearTimeout(toastTimer)
  toastTimer = setTimeout(() => { toast.value = '' }, 3200)
}
function goto(name, slug = store.value?.slug) {
  return router.push(slug ? { name, params:{slug} } : { name })
}
async function refresh() {
  const current = store.value
  const sequence = ++loadSequence
  if (!current) {
    products.value = []
    productLoading.value = false
    return
  }
  productLoading.value = true
  try {
    const result = await api('/stores/' + current.id + '/products')
    if (sequence === loadSequence) {
      products.value = result
      error.value = ''
      const entries = carts.value[current.slug]
      if (entries) {
        for (const item of entries) {
          const entry = result.find(product => product.id === item.productId)
          const variant = entry?.variants.find(variant => variant.id === item.variantId)
          if (variant) Object.assign(item, { name:entry.name, photo:entry.photo, price:variant.price, variant:variant.name })
        }
      }
    }
  } catch (failure) {
    if (sequence === loadSequence) error.value = failure.message
  } finally {
    if (sequence === loadSequence) productLoading.value = false
  }
}
watch(() => store.value?.id, () => {
  editing.value = false
  modal.value = ''
  products.value = []
  refresh()
})
watch(() => route.name, () => { editing.value = false; modal.value = '' })

function add(product, variant, quantity) {
  const list = carts.value[store.value.slug] ||= []
  const existing = list.find(item => item.variantId === variant.id)
  if ((existing?.quantity || 0) + quantity > 99) return notify('同一款式最多可選 99 件')
  if (existing) existing.quantity += quantity
  else list.push({ productId:product.id, variantId:variant.id, name:product.name, photo:product.photo,
    variant:variant.name, price:variant.price, quantity })
  notify('商品已加入購物車')
}
function quantity(id, value) {
  if (Number.isInteger(value) && value >= 1 && value <= 99) cart.value.find(item => item.variantId === id).quantity = value
}
function remove(id) {
  carts.value[store.value.slug] = cart.value.filter(item => item.variantId !== id)
}
function done(id) {
  carts.value[store.value.slug] = []
  notify('訂單 #' + id + ' 已送出')
  void refreshOrderBadges()
  goto('orders')
}
function goLogin() {
  loginReturn.value = route.fullPath
  return router.push({name:'login'})
}
async function landing({fromLine = false, invitedStore} = {}) {
  const target = loginReturn.value || sessionStorage.getItem('earth-login-return')
  loginReturn.value = ''
  sessionStorage.removeItem('earth-login-return')
  if (user.value.role === 'platform') return router.replace({name:'home'})

  const first = visibleStores.value[0]
  if (user.value.role === 'merchant' && fromLine && first) {
    const shop = visibleStores.value.find(item => item.slug === invitedStore) || first
    return router.replace({name:'manage', params:{slug:shop.slug}})
  }
  if (user.value.role === 'customer' && target?.startsWith('/s/')) {
    const destination = router.resolve(target)
    const shoppingPages = ['catalog', 'product', 'cart', 'orders']
    if (shoppingPages.includes(destination.name)
      && visibleStores.value.some(item => item.slug === destination.params.slug)) {
      return router.replace(destination.fullPath)
    }
  }
  if (first) return router.replace({name:'catalog', params:{slug:first.slug}})
  return router.replace({name:'home'})
}
async function auth(action) {
  if (busy.value) return
  authError.value = ''
  busy.value = true
  try { await action() } catch (failure) { authError.value = failure.message } finally { busy.value = false }
}
function fillDemoAccount(account) {
  username.value = account.username
  password.value = account.password
  authError.value = ''
}
function localLogin() {
  return auth(async () => {
    user.value = await api('/auth/login','POST',{ username:username.value, password:password.value })
    password.value = ''
    stores.value = await api('/stores')
    await landing()
    await refresh()
  })
}
async function initLiff() {
  if (!liffReady) {
    liffReady = (async () => {
      liff = (await import('@line/liff')).default
      await liff.init({ liffId: config.value.liffId })
      return liff
    })().catch(error => { liffReady = undefined; throw error })
  }
  return liffReady
}
async function lineLogin() {
  return auth(async () => {
    if (config.value.lineConsent) {
      if (location.origin !== new URL(config.value.inviteBaseUrl).origin) {
        throw new Error('請用 PUBLIC_URL 設定的 HTTPS 網址開啟網站，再使用 LINE 登入。')
      }
      sessionStorage.setItem('earth-login-return', loginReturn.value)
      const {url} = await api('/auth/line-consent', 'POST')
      location.assign(url)
      return
    }
    if (!config.value.liffId) throw new Error('請先設定 LINE_CHANNEL_ID 與 LINE_LIFF_ID，再重啟後端。')
    const line = await initLiff()
    if (!line.isLoggedIn()) {
      sessionStorage.removeItem('earth-line-logged-out')
      sessionStorage.setItem('earth-line-intent','member')
      sessionStorage.setItem('earth-login-return', loginReturn.value)
      line.login({ redirectUri: location.origin + '/' })
      return
    }
    const token = line.getIDToken()
    if (!token) throw new Error('LIFF 需要啟用 openid 權限')
    sessionStorage.removeItem('earth-line-intent')
    user.value = await api('/auth/line','POST',{idToken:token})
    await finishLineLogin()
  })
}
async function finishLineLogin() {
  sessionStorage.removeItem('earth-line-intent')
  sessionStorage.removeItem('earth-line-logged-out')
  let invitedStore
  let inviteMessage
  const token = managerInvite.value
  if (token) {
    managerInvite.value = ''
    sessionStorage.removeItem('earth-manager-invite')
    try {
      const result = await api('/store-manager-invites/accept', 'POST', {token})
      user.value = result.user
      if (!result.pending) invitedStore = result.slug
      inviteMessage = result.pending ? '已送出申請，等待平台方核准' : '已接受店家管理員邀請'
    } catch (failure) {
      inviteMessage = failure.message
    }
  }
  stores.value = await api('/stores')
  await landing({fromLine:true, invitedStore})
  await refresh()
  if (inviteMessage) notify(inviteMessage)
}
async function cancelManagerInvite() {
  sessionStorage.removeItem('earth-line-intent')
  managerInvite.value = ''
  sessionStorage.removeItem('earth-manager-invite')
  authError.value = ''
  if (signedIn.value) {
    stores.value = await api('/stores')
    await landing()
    await refresh()
  }
}
async function showLineId() {
  try {
    lineId.value = (await api('/auth/line-id')).lineId || '目前是本機帳號。'
    modal.value = 'account'
  } catch (failure) { notify(failure.message) }
}
function clearSession() {
  user.value = {role:'guest'}
  stores.value = []
  products.value = []
  productLoading.value = false
  ++loadSequence
  authError.value = ''
  error.value = ''
  username.value = ''
  password.value = ''
  loginReturn.value = ''
  modal.value = ''
  sessionStorage.removeItem('earth-line-intent')
  sessionStorage.removeItem('earth-login-return')
  return router.replace({name:'login'})
}
function expiredSession() {
  if (signedIn.value) void clearSession()
}
async function logout() {
  try {
    await api('/auth/logout','POST')
  } catch (failure) {
    notify(failure.message)
    return
  }
  sessionStorage.setItem('earth-line-logged-out','1')
  await clearSession()
  if (liff?.isLoggedIn() && !liff.isInClient()) liff.logout()
  notify('已登出')
}
async function refreshStores() {
  try { stores.value = await api('/stores') }
  catch (failure) { notify(failure.message) }
}
function openNewProduct() {
  if (products.value.length >= 20) {
    notify('已超過上架數量限制')
    return
  }
  modal.value = 'product'
}
function openMembers() {
  memberStoreId.value = stores.value[0]?.id ?? null
  modal.value = 'members'
}
async function savedProduct(message) {
  modal.value = ''
  await refresh()
  notify(message)
}
async function createStore() {
  await auth(async () => {
    await api('/stores','POST',newStore.value)
    stores.value = await api('/stores')
    const slug = newStore.value.slug
    newStore.value = { slug:'', name:'', description:'', bank:'' }
    modal.value = ''
    await goto('catalog',slug)
    notify('商店已建立')
  })
}
onMounted(async () => {
  window.addEventListener('shop-session-ended', expiredSession)
  window.addEventListener('focus', refreshOrderBadges)
  orderPoll = setInterval(refreshOrderBadges, 4000)
  try {
    await router.isReady()
    managerInvite.value = sessionStorage.getItem('earth-manager-invite') || ''
    ;[config.value, user.value] = await Promise.all([api('/config'),api('/auth/me')])
    sessionReady.value = true
    if (props.lineConsentResult === 'ok' && signedIn.value) {
      if (managerInvite.value) await router.replace({name:'login'})
      await auth(finishLineLogin)
    } else if (props.lineConsentResult) {
      await router.replace({name:'login'})
      authError.value = {
        cancelled:'已取消 LINE 授權，可以再試一次。',
        expired:'LINE 登入已逾時，請重新按「使用 LINE 登入」。',
      }[props.lineConsentResult] || 'LINE 登入驗證失敗，請確認 Callback URL 與 Channel Secret 後重試。'
    } else if (managerInvite.value) {
      await router.replace({name:'login'})
      if (!config.value.lineConsent && sessionStorage.getItem('earth-line-intent')) await lineLogin()
    } else if (signedIn.value) {
      stores.value = await api('/stores')
      if (route.name === 'login' || (route.name === 'home' && user.value.role !== 'platform')) await landing()
      await refresh()
    } else {
      if (route.fullPath.startsWith('/s/')) loginReturn.value = route.fullPath
      if (!config.value.lineConsent && config.value.liffId && sessionStorage.getItem('earth-line-intent')
        && !sessionStorage.getItem('earth-line-logged-out')) await lineLogin()
      if (!signedIn.value) await router.replace({name:'login'})
    }
  } catch (failure) {
    if (signedIn.value) error.value = failure.message
    else {
      authError.value = failure.message
      await router.replace({name:'login'})
    }
  } finally {
    sessionReady.value = true
    loading.value = false
  }
})
watch(() => route.name, async (name, previous) => {
  if (name !== 'home' || !previous || user.value.role !== 'platform') return
  try { stores.value = await api('/stores') }
  catch (failure) { if (signedIn.value) error.value = failure.message }
})
onUnmounted(() => {
  removeGuard()
  clearInterval(orderPoll)
  window.removeEventListener('focus', refreshOrderBadges)
  window.removeEventListener('shop-session-ended', expiredSession)
})
</script>

<template>
  <div class="shop-shell" :class="storefront ? 'theme-' + storeTheme : ''" :data-palette="storefront && storePalette">
  <header class="site-header">
    <div class="container bar">
      <RouterLink class="brand" :to="!signedIn ? {name:'login'} : !navStore ? {name:'home'} : {name:'catalog',params:{slug:navStore.slug}}">
        <ProductPhoto v-if="storefront?.logo" class="store-logo" :src="storefront.logo" :alt="storefront.name + ' Logo'" />
        <span v-else class="brand-mark" aria-hidden="true">{{ storeMark }}</span>
        <span v-if="storefront"><strong>{{ storefront.name }}</strong></span>
        <span v-else-if="showLogin || user.role === 'platform'"><strong>SimpleShop 簡單購</strong><small>EASYSHOP</small></span>
        <span v-else><strong>商店</strong></span>
      </RouterLink>
      <nav v-if="signedIn" aria-label="主選單">
        <RouterLink v-if="user.role === 'platform'" :to="{name:'home'}">所有商店</RouterLink>
        <RouterLink v-if="navStore" :to="{name:'catalog',params:{slug:navStore.slug}}">商品選物</RouterLink>
        <RouterLink v-if="navStore && user.role !== 'guest'" :to="{name:'orders',params:{slug:navStore.slug}}" class="order-nav-link">
          我的訂單<span v-if="customerOrders.active">（{{ customerOrders.active }}）</span>
          <span v-if="customerOrders.unread" class="order-unread" :aria-label="customerOrders.unread + ' 筆未讀通知'">{{ customerOrders.unread }}</span>
        </RouterLink>
        <RouterLink v-if="canManage" :to="{name:'manage',params:{slug:store.slug}}" class="order-nav-link">
          訂單管理<span v-if="merchantOrders.active">（{{ merchantOrders.active }}）</span><span v-if="merchantOrders.unread" class="order-unread" :aria-label="merchantOrders.unread + ' 筆未讀通知'">{{ merchantOrders.unread }}</span>
        </RouterLink>
      </nav>
      <div v-if="signedIn" class="header-actions">
        <RouterLink v-if="navStore" class="cart-link" :to="{name:'cart',params:{slug:navStore.slug}}">購物車 <b>{{ cartCount }}</b></RouterLink>
        <button class="text" @click="showLineId">{{ user.name }}</button>
        <button class="text" @click="logout">登出</button>
      </div>
    </div>
  </header>

  <main class="container main">
    <p v-if="loading">確認登入狀態…</p>
    <p v-else-if="error" class="error" role="alert">{{ error }}</p>
    <template v-else>
      <section v-if="showLogin" class="panel stack login-panel">
        <h1>{{ managerInvite ? '接受店家管理員邀請' : '登入 SimpleShop 簡單購' }}</h1>
        <p v-if="managerInvite">使用你的 LINE 帳號登入，提交管理員申請。</p>
        <fieldset v-if="config.demo && !managerInvite" class="demo-accounts">
          <legend>測試帳號</legend>
          <div class="demo-account-buttons">
            <button v-for="account in demoAccounts" :key="account.username" type="button" class="secondary"
              :disabled="busy" @click="fillDemoAccount(account)">{{ account.label }}</button>
          </div>
        </fieldset>
        <form v-if="!managerInvite" class="stack" @submit.prevent="localLogin">
          <label>帳號<input v-model.trim="username" autocomplete="username" required></label>
          <label>密碼<input v-model="password" type="password" autocomplete="current-password" required></label>
          <button class="primary" :disabled="busy">登入</button>
        </form>
        <div class="line-platform-login">
          <button class="secondary" :disabled="busy" @click="lineLogin">{{ managerInvite ? '使用 LINE 登入繼續' : '使用 LINE 登入' }}</button>
          <button v-if="managerInvite" class="text" :disabled="busy" @click="auth(cancelManagerInvite)">取消邀請流程</button>
        </div>
        <p v-if="authError" class="error" role="alert">{{ authError }}</p>
      </section>

      <section v-else-if="route.name === 'home'" class="stack">
        <div class="page-heading">
          <div><p class="eyebrow">EASYSHOP</p><h1>{{ user.role === 'platform' ? '商店總覽' : '商店' }}</h1></div>
          <div v-if="user.role === 'platform'" class="actions">
            <button class="secondary" :disabled="!visibleStores.length" @click="openMembers">＋ 新增管理人員</button>
            <button v-if="user.platformOwner" class="secondary" @click="modal = 'platform-admins'">平台管理員</button>
            <button class="primary" @click="authError = ''; modal = 'store'">＋ 新增商店</button>
          </div>
        </div>
        <ul v-if="visibleStores.length" class="panel store-list">
          <li v-for="item in visibleStores" :key="item.id">
            <RouterLink class="store-row" :to="{name:'catalog',params:{slug:item.slug}}">
              <div>
                <h2>{{ item.name }}</h2>
                <p v-if="user.role === 'platform'">管理員 · {{ item.managers?.join('、') || '尚未指派' }}</p>
              </div>
              <span aria-hidden="true">→</span>
            </RouterLink>
          </li>
        </ul>
        <p v-if="!visibleStores.length">目前沒有可瀏覽的商店。</p>
      </section>

      <section v-else-if="!store" class="panel empty"><h1>找不到商店</h1><RouterLink to="/">回首頁</RouterLink></section>
      <template v-else>
        <StoreCarousel v-if="route.name === 'catalog'" :key="store.id" :store="store" :products="carouselProducts" />
        <div v-else class="breadcrumb">
          <RouterLink :to="{name:'catalog',params:{slug:store.slug}}">{{ store.name }}</RouterLink><span>/</span><span>{{ title || product?.name || '商品' }}</span>
        </div>
        <template v-if="route.name === 'catalog'">
          <div class="section-heading catalog-heading">
            <div><h2>商品選物</h2><p>{{ canManage ? `已上架 ${products.length} / 20 件` : `${products.length} 件商品` }}</p></div>
            <div class="actions">
              <select v-if="visibleStores.length > 1" aria-label="切換商店" :value="store.slug" @change="goto('catalog',$event.target.value)">
                <option v-for="item in visibleStores" :key="item.id" :value="item.slug">{{ item.name }}</option>
              </select>
              <template v-if="canManage">
                <button class="secondary" @click="modal = 'settings'">商店設定</button>
                <button class="secondary" @click="editing = !editing">{{ editing ? '完成編輯' : '編輯商品' }}</button>
                <button class="primary" :disabled="productLoading" @click="openNewProduct">＋ 新增商品</button>
              </template>
            </div>
          </div>
          <p v-if="productLoading && !products.length">讀取商品中…</p>
          <p v-else-if="!products.length" class="panel empty">目前沒有上架商品。</p>
          <div v-else class="product-grid">
            <template v-for="item in products" :key="item.id">
              <ProductEditor v-if="editing && canManage" :key="item.revision" :product="item" :store="store" inline
                @saved="savedProduct('商品已儲存')" @removed="savedProduct('商品已下架')" />
              <ProductCard v-else :product="item" :slug="store.slug" @add="add" />
            </template>
          </div>
        </template>
        <template v-else-if="route.name === 'product'">
          <ProductCard v-if="product" :product="product" :slug="store.slug" detail @add="add" />
          <p v-else class="panel empty">{{ productLoading ? '讀取商品中…' : '這項商品已下架或不存在。' }}</p>
        </template>
        <template v-else>
          <div v-if="route.name === 'cart'" class="page-heading"><h1>{{ title }}</h1></div>
          <Checkout v-if="route.name === 'cart'" :key="store.id" :store="store" :cart="cart" :user="user" :config="config"
            @quantity="quantity" @remove="remove" @done="done" @login="goLogin" />
          <div v-else-if="user.role === 'guest'" class="panel empty"><button class="primary" @click="goLogin">登入查看訂單</button></div>
          <div v-else-if="route.name === 'manage' && !canManage" class="panel empty">沒有這間商店的管理權限。</div>
          <OrdersView v-else :key="store.id + ':' + route.name" :store="store" :products="products" :manage="route.name === 'manage'"
            @notify="notify" @refresh="refresh" @read="refreshOrderBadges" />
        </template>
      </template>
    </template>
  </main>

  <footer v-if="storefront || showLogin || user.role === 'platform'" class="site-footer">
    <div class="container"><strong>{{ storefront?.name || 'SimpleShop 簡單購' }}</strong></div>
  </footer>
  </div>
  <Transition><div v-if="toast" class="toast" role="status">{{ toast }}</div></Transition>
  <Teleport to="body">
    <div v-if="modal" class="modal-backdrop" @click.self="modal = ''" @keydown.esc="modal = ''">
      <section class="modal stack" role="dialog" aria-modal="true" aria-labelledby="modal-title">
        <div class="section-heading">
          <h2 id="modal-title">{{ {product:'新增商品', settings:'商店設定', members:'新增管理人', 'platform-admins':'平台管理員', store:'新增商店', account:'帳號資料'}[modal] }}</h2>
          <button class="text" type="button" @click="modal = ''">關閉</button>
        </div>
        <ProductEditor v-if="modal === 'product'" :store="store" @saved="savedProduct('商品已上架')" @close="modal = ''" />
        <StoreSettings v-else-if="modal === 'settings'" :store="store" :platform="user.role === 'platform'" :invite-base-url="config.inviteBaseUrl" :init-liff="initLiff" @notify="notify" @updated="refreshStores" />
        <div v-else-if="modal === 'members'" class="stack">
          <label>商店<select v-model="memberStoreId" aria-label="商店">
            <option v-for="item in stores" :key="item.id" :value="item.id">{{ item.name }}</option>
          </select></label>
          <StoreMembers v-if="memberStore" :key="memberStore.id" :store="memberStore" :invite-base-url="config.inviteBaseUrl" :init-liff="initLiff" platform
            @notify="notify" @updated="refreshStores" />
        </div>
        <PlatformAdmins v-else-if="modal === 'platform-admins'" @notify="notify" />
        <form v-else-if="modal === 'store'" class="stack" @submit.prevent="createStore">
          <label>商店名稱<input v-model.trim="newStore.name" maxlength="100" required></label>
          <label>商店代碼<input v-model.trim="newStore.slug" maxlength="60" placeholder="例如 studio" required></label>
          <label>商店介紹<textarea v-model.trim="newStore.description" maxlength="400" required></textarea></label>
          <label>轉帳資訊<textarea v-model.trim="newStore.bank" maxlength="500" required></textarea></label>
          <p v-if="authError" class="error" role="alert">{{ authError }}</p>
          <button class="primary" :disabled="busy">建立商店</button>
        </form>
        <div v-else class="stack">
          <p>{{ user.name }} · {{ {customer:'客戶', merchant:'店家', platform:'平台方'}[user.role] }}</p>
          <label>LINE 使用者 ID<input :value="lineId" readonly></label>
          <button class="secondary" @click="logout">登出</button>
        </div>
      </section>
    </div>
  </Teleport>
</template>
