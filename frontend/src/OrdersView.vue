<script setup>
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import OrderEditor from './OrderEditor.vue'
import ProductPhoto from './ProductPhoto.vue'
import OrderDatePicker from './OrderDatePicker.vue'
import { api, money, statuses } from './api'
const props = defineProps({ store: Object, products: Array, manage: Boolean })
const emit = defineEmits(['notify', 'refresh', 'read'])
const orders = ref([])
const showingHistory = ref(false)
const keyword = ref('')
const dateFilter = ref('')
const dateFormat = new Intl.DateTimeFormat('sv-SE', {
  year:'numeric', month:'2-digit', day:'2-digit', timeZone:'Asia/Taipei',
})
const isHistory = order => ['COMPLETED','CANCELLED'].includes(order.status)
const orderDate = order => dateFormat.format(parseTime(order.created_at))
const orderDates = computed(() => [...new Set(orders.value.map(orderDate))])
const normalize = value => String(value ?? '').normalize('NFKC').toLowerCase()
const visibleOrders = computed(() => {
  const words = normalize(keyword.value).trim().split(/\s+/).filter(Boolean)
  return orders.value.filter(order => {
    if (isHistory(order) !== showingHistory.value || (dateFilter.value && !orderDate(order).startsWith(dateFilter.value))) return false
    const text = normalize([
      '#' + order.id, order.recipient, order.phone, order.email, order.pickup_code, order.pickup_name,
      order.pickup_address, statusLabel(order.status), orderDate(order).replaceAll('-', '/'),
      ...order.items.flatMap(item => [item.product_name, item.variant_name]),
    ].join(' '))
    return words.every(word => text.includes(word))
  })
})
const historyUnread = computed(() => orders.value.filter(order => isHistory(order) && order.unread_revision != null).length)
const editing = ref(null)
const viewingProduct = ref(null)
const activeProduct = computed(() => props.products?.find(product => product.id === viewingProduct.value?.product_id))
const photoFor = item => item.product_photo || props.products?.find(product => product.id === item.product_id
  || product.variants.some(variant => variant.id === item.variant_id))?.photo
const error = ref('')
const busy = ref(false)
const loading = ref(true)
const base = '/stores/' + props.store.id + '/orders'
const mailStatus = {
  pending: '等待寄送', sent: '已交給郵件伺服器',
  retry: '寄送失敗，系統會重試', unconfigured: '等待設定 SMTP',
  obsolete: '已停止寄送',
}
const merchantStatuses = {
  PLACED: '未接單', WAITING: '已接單，未付款', PREPARING: '已付款，準備出貨中',
  SHIPPED: '已出貨', COMPLETED: '訂單已完成', CANCELLED: '已取消',
}
const selectableStatuses = ['PLACED','WAITING','PREPARING','SHIPPED','COMPLETED']
function statusLabel(status) {
  return (props.manage ? merchantStatuses : statuses)[status]
}
function parseTime(value) {
  const date = typeof value === 'string' && !/[Zz]|[+-][0-9]{2}:[0-9]{2}$/.test(value) ? value + 'Z' : value
  return new Date(date)
}
function time(value) {
  return new Intl.DateTimeFormat('zh-TW', { dateStyle:'medium', timeStyle:'short', timeZone:'Asia/Taipei' }).format(parseTime(value))
}
const scope = props.manage ? '?manage=true' : ''
let currentLoad = 0
async function load() {
  const request = ++currentLoad
  error.value = ''
  try {
    const result = await api(base + scope)
    if (request !== currentLoad) return
    orders.value = result
    loading.value = false
    await acknowledge(request)
  } catch (failure) {
    if (request === currentLoad) error.value = failure.message
  } finally {
    if (request === currentLoad) loading.value = false
  }
}
async function acknowledge(request) {
  await nextTick()
  if (request !== currentLoad || document.hidden) return
  const seen = visibleOrders.value.filter(order => order.unread_revision != null)
    .map(order => ({id:order.id, revision:order.unread_revision}))
  if (seen.length) {
    await api(base + '/read' + scope, 'POST', seen)
    if (request !== currentLoad) return
    for (const order of orders.value) {
      if (seen.some(item => item.id === order.id && item.revision === order.unread_revision)) order.unread_revision = null
    }
  }
  emit('read')
}
function changeView(history) {
  if (history === showingHistory.value) return
  showingHistory.value = history
  void load()
}
watch([keyword, dateFilter], () => {
  if (!loading.value) acknowledge(currentLoad).catch(failure => { error.value = failure.message })
})
onMounted(load)
onUnmounted(() => { ++currentLoad })
async function update(order, status, event) {
  if (event) event.target.value = order.status
  if (status === order.status || busy.value) return
  if (status === 'CANCELLED' && !window.confirm('確定取消這筆訂單？')) return
  busy.value = true
  error.value = ''
  try {
    await api(base + '/' + order.id + (props.manage ? '/status' : '/cancel'), props.manage ? 'PUT' : 'POST',
      { status, revision: order.revision })
    await load()
    emit('refresh')
    emit('notify', status === 'CANCELLED' ? '訂單已取消' : '訂單狀態已更新')
  } catch (failure) {
    error.value = failure.message
  } finally { busy.value = false }
}
async function saved() {
  editing.value = null
  await load()
  emit('refresh')
  emit('notify', '訂單已儲存')
}
</script>

<template>
  <div class="stack orders-view">
    <div class="order-page-title">
      <h1>{{ manage ? '訂單管理' : '我的訂單' }}</h1>
      <span v-if="!loading" class="order-count">{{ visibleOrders.length }} 筆訂單</span>
    </div>
    <div class="orders-toolbar">
    <div class="actions order-filters">
      <button :class="showingHistory ? 'secondary' : 'primary'" :aria-pressed="!showingHistory" @click="changeView(false)">進行中訂單</button>
      <button :class="showingHistory ? 'primary' : 'secondary'" :aria-pressed="showingHistory" @click="changeView(true)">
        歷史訂單<span v-if="historyUnread" class="order-unread" :aria-label="historyUnread + ' 筆未讀歷史訂單'">{{ historyUnread }}</span>
      </button>
      <button class="secondary" @click="load">重新整理</button>
    </div>
    <div class="order-search">
      <label>搜尋訂單<input v-model="keyword" type="search" placeholder="訂單編號、收件人、商品或門市"></label>
      <OrderDatePicker v-model="dateFilter" :dates="orderDates" />
      <button v-if="keyword || dateFilter" class="secondary" type="button" @click="keyword = ''; dateFilter = ''">清除篩選</button>
    </div>
    </div>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <p v-else-if="loading">讀取訂單中…</p>
    <div v-else-if="!visibleOrders.length" class="panel empty">{{ keyword || dateFilter ? '沒有符合條件的訂單' : showingHistory ? '目前沒有歷史訂單' : '目前沒有進行中的訂單' }}</div>
    <article v-for="order in visibleOrders" :key="order.id" class="panel stack order">
      <div class="section-heading">
        <div><h2>訂單 #{{ order.id }}</h2><p>下單時間：{{ time(order.created_at) }}</p></div>
        <span class="status" :data-status="order.status">{{ statusLabel(order.status) }}</span>
      </div>
      <section class="stack order-details">
        <h3>收件人與取貨資訊</h3>
        <div class="order-contact">
          <div><strong>收件人資訊</strong><span>{{ order.recipient }}</span><span>{{ order.phone }}</span><span>{{ order.email }}</span></div>
          <div><strong>7-ELEVEN 取貨資訊</strong><span>{{ order.pickup_name }}（{{ order.pickup_code }}）</span><span>{{ order.pickup_address }}</span></div>
        </div>
      </section>
      <section class="stack order-details">
        <h3>訂購商品明細</h3>
        <div class="order-table-wrap">
          <table class="order-table">
            <thead><tr><th scope="col">商品名稱／規格</th><th scope="col">數量</th><th scope="col">單價</th><th scope="col">小計</th></tr></thead>
            <tbody>
              <tr v-for="item in order.items" :key="item.variant_id">
                <td>
                  <component :is="manage ? 'button' : 'div'" :type="manage ? 'button' : undefined"
                    class="order-product" @click="manage && (viewingProduct = item)">
                    <ProductPhoto class="order-photo" :src="photoFor(item)" :alt="item.product_name" />
                    <span>{{ item.product_name }}<small v-if="item.variant_name">{{ item.variant_name }}</small></span>
                  </component>
                </td>
                <td>× {{ item.quantity }}</td><td>{{ money(item.unit_price) }}</td><td>{{ money(item.quantity * item.unit_price) }}</td>
              </tr>
            </tbody>
            <tfoot><tr><th scope="row" colspan="3">訂單總額</th><td>{{ money(order.total) }}</td></tr></tfoot>
          </table>
        </div>
      </section>
      <p v-if="order.received">已收 {{ money(order.received) }}<span v-if="order.received > order.total"> · 多收 {{ money(order.received - order.total) }}</span></p>
      <div v-if="order.bank" class="payment-note"><strong>待轉帳 {{ money(Math.max(0, order.total - order.received)) }}</strong><br>{{ order.bank }}</div>
      <div v-if="manage" class="order-actions actions">
        <label v-if="selectableStatuses.includes(order.status)" class="inline-label">更新狀態
          <select :value="order.status" :disabled="busy" @change="event => update(order,event.target.value,event)">
            <option v-for="status in selectableStatuses" :key="status" :value="status">
              {{ statusLabel(status) }}
            </option>
          </select>
        </label>
        <p v-if="mailStatus[order.mail_state]" class="mail-status">轉帳通知 · {{ mailStatus[order.mail_state] }}</p>
        <div class="order-action-buttons actions">
        <button v-if="['PLACED','WAITING','PREPARING'].includes(order.status)" class="secondary" @click="editing = order">編輯訂單</button>
        <button v-if="['PLACED','WAITING'].includes(order.status) && !order.received" class="secondary danger"
          :disabled="busy" @click="update(order,'CANCELLED')">取消訂單</button>
        </div>
      </div>
      <div v-else-if="['PLACED','WAITING'].includes(order.status) && !order.received" class="actions">
        <button class="secondary danger" :disabled="busy" @click="update(order,'CANCELLED')">取消訂單</button>
      </div>
    </article>
    <Teleport to="body">
      <div v-if="viewingProduct" class="modal-backdrop" @click.self="viewingProduct = null" @keydown.esc="viewingProduct = null">
        <section class="modal stack order-product-dialog" role="dialog" aria-modal="true" aria-labelledby="order-product-title">
          <div class="section-heading">
            <h2 id="order-product-title">{{ viewingProduct.product_name }}</h2>
            <button type="button" class="text" autofocus @click="viewingProduct = null">關閉</button>
          </div>
          <ProductPhoto class="order-product-preview" :src="photoFor(viewingProduct)" :alt="viewingProduct.product_name" />
          <p v-if="viewingProduct.product_description">{{ viewingProduct.product_description }}</p>
          <p>款式：{{ viewingProduct.variant_name }} · 單價 {{ money(viewingProduct.unit_price) }}</p>
          <RouterLink v-if="activeProduct" class="secondary"
            :to="{ name:'product', params:{slug:store.slug,id:activeProduct.id} }">查看目前商品頁</RouterLink>
        </section>
      </div>
      <div v-if="editing" class="modal-backdrop" @click.self="editing = null" @keydown.esc="editing = null">
        <section class="modal stack" role="dialog" aria-modal="true" aria-label="編輯訂單">
          <h2>編輯訂單 #{{ editing.id }}</h2>
          <OrderEditor :order="editing" :products="products" :base="base" @saved="saved" @close="editing = null" />
        </section>
      </div>
    </Teleport>
  </div>
</template>
