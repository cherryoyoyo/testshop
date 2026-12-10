<script setup>
import { computed, ref } from 'vue'
import { api, money } from './api'
const props = defineProps({ order: Object, products: Array, base: String })
const emit = defineEmits(['saved', 'close'])
const model = ref({
  recipient: props.order.recipient, phone: props.order.phone, email: props.order.email,
  pickupCode: props.order.pickup_code, pickupName: props.order.pickup_name, pickupAddress: props.order.pickup_address,
  items: props.order.items.map(item => ({
    variantId: item.variant_id, product: item.product_name, variant: item.variant_name,
    unitPrice: item.unit_price, quantity: item.quantity,
  })),
  total: props.order.total, revision: props.order.revision,
})
const options = computed(() => props.products.flatMap(product => product.variants.map(variant => ({
  variantId: variant.id, product: product.name, variant: variant.name, unitPrice: variant.price, quantity: 1,
}))).filter(item => !model.value.items.some(existing => existing.variantId === item.variantId)))
const sum = computed(() => model.value.items.reduce((total, item) => total + item.unitPrice * item.quantity, 0))
const choice = ref('')
const busy = ref(false)
const error = ref('')
function add() {
  const item = options.value.find(item => item.variantId === choice.value)
  if (item) model.value.items.push({ ...item })
  choice.value = ''
}
async function save() {
  busy.value = true
  error.value = ''
  try {
    await api(props.base + '/' + props.order.id, 'PUT', {
      ...model.value,
      items: model.value.items.map(({ variantId, quantity, unitPrice }) => ({ variantId, quantity, unitPrice })),
    })
    emit('saved')
  } catch (failure) {
    error.value = failure.message
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <form class="stack" @submit.prevent="save">
    <div class="fields">
      <label>姓名<input v-model.trim="model.recipient" maxlength="100" required></label>
      <label>電話<input v-model.trim="model.phone" maxlength="32" required></label>
    </div>
    <label>Email<input v-model.trim="model.email" type="email" maxlength="254" required></label>
    <div class="fields">
      <label>門市代碼<input v-model.trim="model.pickupCode" maxlength="32" required></label>
      <label>門市名稱<input v-model.trim="model.pickupName" maxlength="100" required></label>
    </div>
    <label>門市地址<input v-model.trim="model.pickupAddress" maxlength="250" required></label>
    <fieldset v-for="(item,index) in model.items" :key="item.variantId">
      <legend>{{ item.product }} · {{ item.variant }}</legend>
      <div class="fields">
        <label>數量<input v-model.number="item.quantity" type="number" min="1" max="99" required></label>
        <label>單價（NT$）<input v-model.number="item.unitPrice" type="number" min="1" max="1000000" required></label>
      </div>
      <button type="button" class="text danger" @click="model.items.splice(index,1)">移除品項</button>
    </fieldset>
    <div class="actions">
      <select v-model="choice" aria-label="選取新增品項">
        <option value="">選擇商品款式</option>
        <option v-for="item in options" :key="item.variantId" :value="item.variantId">{{ item.product }} · {{ item.variant }}</option>
      </select>
      <button type="button" class="secondary" :disabled="!choice" @click="add">加入品項</button>
    </div>
    <p>品項合計 {{ money(sum) }} <button type="button" class="text" @click="model.total = sum">套用合計</button></p>
    <label>訂單應收總額（NT$）<input v-model.number="model.total" type="number" min="1" max="4950000000" required></label>
    <p v-if="order.received">已收 {{ money(order.received) }} · 待補 {{ money(Math.max(0, model.total - order.received)) }}</p>
    <p class="error" role="alert" v-if="error">{{ error }}</p>
    <div class="actions">
      <button class="primary" :disabled="busy || !model.items.length">儲存訂單</button>
      <button class="secondary" type="button" @click="emit('close')">取消編輯</button>
    </div>
  </form>
</template>
