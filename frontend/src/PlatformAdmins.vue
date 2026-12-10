<script setup>
import { onMounted, ref } from 'vue'
import { api } from './api'

const emit = defineEmits(['notify'])
const endpoint = '/platform/admins'
const lineSub = ref('')
const admins = ref([])
const error = ref('')
const busy = ref(false)
async function run(action) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    await action()
    admins.value = await api(endpoint)
  } catch (failure) {
    error.value = failure.message
  } finally {
    busy.value = false
  }
}
onMounted(() => run(() => {}))
function add() {
  return run(async () => {
    await api(endpoint, 'POST', {lineSub:lineSub.value})
    lineSub.value = ''
    emit('notify','平台管理員已授權')
  })
}
function remove(member) {
  if (!confirm('確定移除這個 LINE 帳號的平台管理權限？')) return
  return run(async () => {
    await api(endpoint + '/' + member.line_sub, 'DELETE')
    emit('notify','平台管理權限已移除')
  })
}
</script>

<template>
  <div class="stack">
    <p>請對方先用「使用 LINE 登入」，再從「帳號資料」複製 U 開頭的 LINE 使用者 ID。</p>
    <form class="stack" @submit.prevent="add">
      <label>LINE 使用者 ID
        <input v-model.trim="lineSub" pattern="U[0-9a-fA-F]{32}" maxlength="33" required>
      </label>
      <div><button class="primary" :disabled="busy">授予平台管理權限</button></div>
    </form>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <ul class="order-items">
      <li v-for="member in admins" :key="member.line_sub">
        <span>{{ member.name || '尚未登入' }} · {{ member.line_sub }}</span>
        <button class="text danger" :disabled="busy" @click="remove(member)">移除平台權限</button>
      </li>
    </ul>
  </div>
</template>
