<script setup>
import ProductPhoto from './ProductPhoto.vue'
import { onMounted, ref, computed } from 'vue'
import { api, money } from './api'

const props = defineProps({ cart: Array, store: Object, user: Object, config: Object })
const emit = defineEmits(['quantity', 'remove', 'done', 'login'])
const contact = ref({ recipient: '', phone: '', email: '', pickupCode: '', pickupName: '', pickupAddress: '' })
const busy = ref(false)
const error = ref('')
const total = computed(() => props.cart.reduce((sum, item) => sum + item.quantity * item.price, 0))
let lastRequest
const mapBusy = ref(false)
const demoOpen = ref(false)
const autoStoreMap = computed(() => props.config.storeMap ||
  (props.config.demo && /^http:\/\/(localhost|127[.]0[.]0[.]1)(:[0-9]+)?$/.test(location.origin)))
const pickupSelected = ref(false)
const officialMapUrl = 'https://emap.pcsc.com.tw/ecmap/default.aspx?eshopparid=899&eshopid=899&eshoppwd=a00013&tempvar=&sid=1&storecategory=3&showtype=1&url=/emap.pcsc.com.tw'
const county = ref('')
const branch = ref('')
const demoBranches = {
  '台北市': [
    {code:'DEMO01', name:'信義測試門市', address:'台北市信義區測試路 1 號'},
    {code:'DEMO02', name:'中山測試門市', address:'台北市中山區測試路 2 號'},
  ],
  '新北市': [{code:'DEMO03', name:'板橋測試門市', address:'新北市板橋區測試路 3 號'}],
  '台中市': [{code:'DEMO04', name:'西區測試門市', address:'台中市西區測試路 4 號'}],
  '高雄市': [{code:'DEMO05', name:'左營測試門市', address:'高雄市左營區測試路 5 號'}],
}
function selectPickup(item) {
  Object.assign(contact.value, {pickupCode:item.code, pickupName:item.name, pickupAddress:item.address})
  pickupSelected.value = true
}
onMounted(() => {
  const raw = sessionStorage.getItem('simpleshop-store-map')
  if (!raw) return
  let draft
  try { draft = JSON.parse(raw) }
  catch { sessionStorage.removeItem('simpleshop-store-map'); return }
  const currentUrl = location.pathname + location.hash
  if (!draft || draft.returnTo !== currentUrl || draft.account !== props.user.id) return
  sessionStorage.removeItem('simpleshop-store-map')
  Object.assign(contact.value, draft.contact)
  if (draft.selected) selectPickup(draft.selected)
})
async function chooseStore(provider) {
  if (mapBusy.value) return
  error.value = ''
  mapBusy.value = true
  try {
    const result = await api('/store-map', 'POST', {provider, origin:location.origin, mobile: matchMedia('(max-width: 760px)').matches})
    sessionStorage.setItem('simpleshop-store-map', JSON.stringify({
      state:result.state, contact:contact.value,
      returnTo:location.pathname + location.hash, account:props.user.id,
    }))
    const form = document.createElement('form')
    form.method = 'POST'
    form.action = result.url
    for (const [key, value] of Object.entries(result.fields)) {
      const input = document.createElement('input')
      input.type = 'hidden'
      input.name = key
      input.value = value
      form.append(input)
    }
    document.body.append(form)
    form.submit()
  } catch (failure) {
    error.value = failure.message
  } finally {
    mapBusy.value = false
  }
}

function confirmDemoStore() {
  const item = demoBranches[county.value]?.find(entry => entry.code === branch.value)
  if (!item) return
  selectPickup(item)
  demoOpen.value = false
}

async function submit() {
  if (props.user.role === 'guest') return emit('login')
  if (busy.value) return
  error.value = ''
  busy.value = true
  const body = { ...contact.value, items: props.cart.map(({ variantId, quantity }) => ({ variantId, quantity })) }
  const signature = JSON.stringify(body)
  if (lastRequest?.signature !== signature) lastRequest = { signature, key: crypto.randomUUID() }
  try {
    const order = await api('/stores/' + props.store.id + '/orders', 'POST', { ...body, requestKey: lastRequest.key })
    emit('done', order.id)
  } catch (failure) {
    error.value = failure.message
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <section v-if="!cart.length" class="panel empty">
    <h2>購物車目前是空的</h2>
    <RouterLink class="primary" :to="{name:'catalog',params:{slug:store.slug}}">逛逛商品</RouterLink>
  </section>
  <div v-else class="checkout-grid">
    <section class="panel stack" aria-label="已選商品">
      <h2>已選商品</h2>
      <div v-for="item in cart" :key="item.variantId" class="cart-row">
        <ProductPhoto class="cart-photo" :src="item.photo" :alt="item.name" />
        <div><strong>{{ item.name }}</strong><p>{{ item.variant }} · {{ money(item.price) }}</p></div>
        <label>數量<input type="number" min="1" max="99" :value="item.quantity" :disabled="busy" @change="event => { emit('quantity', item.variantId, Number(event.target.value)); event.target.value = item.quantity }"></label>
        <button class="text danger" type="button" :disabled="busy" @click="emit('remove', item.variantId)">移除</button>
      </div>
      <div class="total"><span>商品合計</span><strong>{{ money(total) }}</strong></div>
    </section>
    <section v-if="user.role === 'guest'" class="panel stack">
      <h2>登入後完成訂單</h2><button class="primary" @click="emit('login')">登入</button>
    </section>
    <form v-else class="panel stack" @submit.prevent="submit">
      <h2>取貨與付款</h2>
      <label>姓名<input v-model.trim="contact.recipient" required maxlength="100" autocomplete="name"></label>
      <div class="fields">
        <label>電話<input v-model.trim="contact.phone" required type="tel" maxlength="32" autocomplete="tel"></label>
        <label>Email<input v-model.trim="contact.email" required type="email" maxlength="254" autocomplete="email"></label>
      </div>
      <div class="actions">
        <button v-if="autoStoreMap" type="button" class="secondary" :disabled="mapBusy" @click="chooseStore('pcsc')">
          開啟 7-ELEVEN 門市查詢
        </button>
        <a v-else-if="!config.demo" class="secondary" :href="officialMapUrl" target="_blank" rel="noopener noreferrer">開啟 7-ELEVEN 門市查詢</a>
        <button v-if="config.ecpayMap" type="button" class="secondary" :disabled="mapBusy" @click="chooseStore('ecpay')">綠界電子地圖</button>
        <button v-if="config.demo && !config.storeMap" type="button" class="secondary" @click="demoOpen = true">選擇測試門市</button>
      </div>
      <p v-if="pickupSelected" class="mail-status" role="status">已帶入門市代碼、名稱與地址。</p>
      <p v-else-if="!autoStoreMap && !config.ecpayMap && !config.demo" class="mail-status">請填寫查詢到的門市代碼、名稱和地址。</p>
      <div class="fields">
        <label>7-ELEVEN 門市代碼<input v-model.trim="contact.pickupCode" required maxlength="32"></label>
        <label>門市名稱<input v-model.trim="contact.pickupName" required maxlength="100"></label>
      </div>
      <label>門市地址<input v-model.trim="contact.pickupAddress" required maxlength="250"></label>
      <p class="payment-note"><strong>銀行轉帳</strong><br>店家接單後，請到「我的訂單」查看轉帳資訊。</p>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <button class="primary" :disabled="busy">{{ busy ? '送出中…' : '送出訂單' }}</button>
    </form>
    <Teleport to="body">
      <div v-if="demoOpen" class="modal-backdrop" @click.self="demoOpen = false" @keydown.esc="demoOpen = false">
        <form class="modal stack" role="dialog" aria-modal="true" aria-label="選擇 7-ELEVEN 測試門市" @submit.prevent="confirmDemoStore">
          <h2>選擇 7-ELEVEN 取貨門市</h2>
          <p>目前為測試門市，供試單使用。</p>
          <label>縣市<select v-model="county" required @change="branch = ''">
            <option value="">請選擇縣市</option>
            <option v-for="name in Object.keys(demoBranches)" :key="name">{{ name }}</option>
          </select></label>
          <label>分店<select v-model="branch" required :disabled="!county">
            <option value="">請選擇分店</option>
            <option v-for="item in demoBranches[county]" :key="item.code" :value="item.code">{{ item.name }}</option>
          </select></label>
          <div class="actions">
            <button class="primary" :disabled="!branch">確認門市</button>
            <button type="button" class="secondary" @click="demoOpen = false">取消</button>
          </div>
        </form>
      </div>
    </Teleport>
  </div>
</template>
