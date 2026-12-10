<script setup>
import { onMounted, ref } from 'vue'
import { api } from './api'
import ProductPhoto from './ProductPhoto.vue'
import StoreMembers from './StoreMembers.vue'
const props = defineProps({ store: Object, platform: Boolean, inviteBaseUrl: String, initLiff: Function })
const emit = defineEmits(['notify','updated'])
const base = '/stores/' + props.store.id
const settings = ref(null)
const showMembers = ref(false)
const error = ref('')
const busy = ref(false)
async function run(action) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try { await action() } catch (failure) { error.value = failure.message } finally { busy.value = false }
}
onMounted(() => run(async () => {
  settings.value = await api(base + '/settings')
  settings.value.palette ||= props.store.slug === 'jewelry' ? 'ocean' : 'earth'
}))
function save() {
  return run(async () => {
    await api(base + '/settings', 'PUT', settings.value)
    emit('updated')
    emit('notify','商店設定已儲存')
  })
}
function upload(event) {
  const file = event.target.files[0]
  if (!file) return
  if (file.size > 20 * 1024 * 1024) {
    error.value = '照片最大為 20 MB'
    return
  }
  return run(async () => {
    const body = new FormData()
    body.append('file', file)
    settings.value.logo = (await api(base + '/photos', 'POST', body)).photo
  })
}
</script>

<template>
  <div class="stack settings">
    <form v-if="settings" class="stack" @submit.prevent="save">
      <label>店家名稱<input v-model.trim="settings.name" maxlength="100" required></label>
      <label>網站配色
        <select v-model="settings.palette">
          <option value="earth">大地米色</option>
          <option value="ocean">藍色白色</option>
          <option value="citrus">活潑黃綠白</option>
        </select>
      </label>
      <label>店家介紹<textarea v-model.trim="settings.description" maxlength="400" rows="2" required></textarea></label>
      <label>上傳店家 Logo<input type="file" accept="image/jpeg,image/png,image/webp" :disabled="busy" @change="upload"></label>
      <div v-if="settings.logo" class="actions">
        <ProductPhoto :src="settings.logo" alt="店家 Logo 預覽" class="store-logo" />
        <button class="text danger" type="button" @click="settings.logo = null">移除 Logo</button>
      </div>
      <label>銀行、銀行代碼、戶名與帳號<textarea v-model.trim="settings.bank" maxlength="500" rows="3" required></textarea></label>
      <div><button class="primary" :disabled="busy">儲存商店設定</button></div>
    </form>
    <div><button type="button" class="secondary" :aria-expanded="showMembers" @click="showMembers = !showMembers">{{ platform ? '新增管理人員' : '管理人員' }}</button></div>
    <StoreMembers v-if="showMembers" :store="store" :platform="platform" :invite-base-url="inviteBaseUrl" :init-liff="initLiff" @notify="emit('notify',$event)" @updated="emit('updated')" />
    <p v-if="error" class="error" role="alert">{{ error }}</p>
  </div>
</template>
