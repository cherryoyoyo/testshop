<script setup>
import ProductPhoto from './ProductPhoto.vue'
import { ref } from 'vue'
import { api } from './api'

const props = defineProps({ product: Object, store: Object, inline: Boolean })
const emit = defineEmits(['saved', 'removed', 'close'])
const model = ref(props.product ? structuredClone(JSON.parse(JSON.stringify(props.product))) : {
  name: '', description: '', photo: '', variants: [{ name: '', price: 100, stock: 0 }],
})
const error = ref('')
const busy = ref(false)
const base = '/stores/' + props.store.id

async function perform(action) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try { await action() } catch (failure) { error.value = failure.message } finally { busy.value = false }
}
async function upload(event) {
  const file = event.target.files[0]
  if (!file) return
  if (file.size > 20 * 1024 * 1024) {
    error.value = '照片最大為 20 MB'
    return
  }
  await perform(async () => {
    const body = new FormData()
    body.append('file', file)
    model.value.photo = (await api(base + '/photos', 'POST', body)).photo
  })
}
async function save() {
  await perform(async () => {
    await api(base + '/products' + (props.product ? '/' + props.product.id : ''), props.product ? 'PUT' : 'POST', model.value)
    emit('saved')
  })
}
async function remove() {
  if (!window.confirm('確定將「' + model.value.name + '」從商店下架？')) return
  await perform(async () => {
    await api(base + '/products/' + props.product.id, 'DELETE')
    emit('removed')
  })
}
</script>

<template>
  <form class="product-editor stack" :class="{ panel: inline }" @submit.prevent="save">
    <div class="edit-photo">
      <ProductPhoto v-if="model.photo" class="editor-photo" :src="model.photo" alt="商品照片預覽" />
      <span v-else>選擇商品照片</span>
      <button v-if="product" type="button" class="remove-photo" aria-label="下架商品" title="下架商品" @click="remove" :disabled="busy">−</button>
    </div>
    <label>上傳照片<input type="file" accept="image/jpeg,image/png,image/webp" @change="upload" :disabled="busy"></label>
    <label>商品名稱<input v-model.trim="model.name" maxlength="120" required></label>
    <label>商品介紹<textarea v-model.trim="model.description" maxlength="5000" rows="3" required></textarea></label>
    <fieldset v-for="(variant, index) in model.variants" :key="index" class="variant-editor">
      <legend>款式 {{ index + 1 }}</legend>
      <label>名稱<input v-model.trim="variant.name" maxlength="100" required></label>
      <div class="fields">
        <label>價格（NT$）<input v-model.number="variant.price" type="number" min="1" max="1000000" required></label>
        <label>庫存<input v-model.number="variant.stock" type="number" min="0" max="1000000" required></label>
      </div>
      <button type="button" class="text danger" v-if="model.variants.length > 1" @click="model.variants.splice(index, 1)">移除款式</button>
    </fieldset>
    <button type="button" class="secondary" :disabled="model.variants.length >= 30" @click="model.variants.push({ name: '', price: 100, stock: 0 })">＋ 新增款式</button>
    <p v-if="error" role="alert" class="error">{{ error }}</p>
    <div class="actions">
      <button class="primary" :disabled="busy || !model.photo">{{ product ? '儲存商品' : '新增商品' }}</button>
      <button v-if="!inline" type="button" class="secondary" @click="emit('close')">取消</button>
    </div>
  </form>
</template>
