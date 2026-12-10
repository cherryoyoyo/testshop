<script setup>
import { onMounted, ref } from 'vue'
import { api } from './api'
const props = defineProps({store:Object, platform:Boolean})
const emit = defineEmits(['notify','updated'])
const base = '/stores/' + props.store.id + '/members'
const members = ref([])
const lineSub = ref('')
const inviteUrl = ref('')
const shareUrl = () => 'https://line.me/R/share?text=' + encodeURIComponent(
  `邀請你成為「${props.store.name}」的管理員\n${inviteUrl.value}`)
const local = ref({username:'',name:'',password:''})
const busy = ref(false)
const error = ref('')
async function run(action) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try { await action() } catch (failure) { error.value = failure.message } finally { busy.value = false }
}
async function load() { members.value = await api(base) }
onMounted(() => run(load))
function submitLineMember(event) {
  return event.submitter?.value === 'invite' ? createInvite() : add()
}
function add() {
  return run(async () => {
    await api(base, 'POST', {lineSub:lineSub.value})
    lineSub.value = ''
    await load()
    emit('updated')
    emit('notify','管理人已加入')
  })
}
function createInvite() {
  return run(async () => {
    inviteUrl.value = ''
    if (location.protocol !== 'https:') throw new Error('請從手機可開啟的 HTTPS 網址產生邀請')
    const {token} = await api('/stores/' + props.store.id + '/manager-invites', 'POST', {lineSub:lineSub.value})
    const url = new URL(location.pathname, location.origin)
    url.searchParams.set('managerInvite', token)
    inviteUrl.value = url.href
    lineSub.value = ''
  })
}
function copyInvite() {
  return run(async () => {
    await navigator.clipboard.writeText(inviteUrl.value)
    emit('notify','邀請連結已複製')
  })
}
function addLocal() {
  return run(async () => {
    await api(base, 'POST', local.value)
    local.value = {username:'',name:'',password:''}
    await load()
    emit('updated')
    emit('notify','本機管理帳號已加入')
  })
}
function remove(item) {
  if (!confirm('確定移除「' + item.name + '」的這間店管理權限？')) return
  return run(async () => {
    await api(base + '/' + item.id, 'DELETE')
    await load()
    emit('updated')
    emit('notify','已移除管理權限')
  })
}
</script>

<template>
  <div class="stack">
    <form class="stack" @submit.prevent="submitLineMember">
      <label>LINE 使用者 ID
        <input v-model.trim="lineSub" pattern="U[0-9a-fA-F]{32}" maxlength="33" placeholder="U 開頭的 33 字元 ID" required>
      </label>
      <p class="mail-status">管理人可透過同一個 LINE 登入管道登入，在「帳號資料」查到使用者 ID。</p>
      <div class="actions">
        <button class="primary" :disabled="busy">新增管理人</button>
        <button v-if="platform" class="secondary" :disabled="busy" type="submit" value="invite">產生 LINE 邀請</button>
      </div>
    </form>
    <div v-if="inviteUrl" class="stack">
      <label>邀請連結<input :value="inviteUrl" readonly></label>
      <p class="mail-status">連結有效 7 天，只有指定的 LINE 帳號可以接受。</p>
      <div class="actions">
        <button class="secondary" type="button" :disabled="busy" @click="copyInvite">複製連結</button>
        <a :href="shareUrl()">分享到 LINE</a>
      </div>
    </div>
    <details v-if="platform">
      <summary>以本機帳號授權</summary>
      <form class="stack" @submit.prevent="addLocal">
        <label>本機帳號<input v-model.trim="local.username" required></label>
        <label>新帳號顯示名稱<input v-model.trim="local.name"></label>
        <label>新帳號密碼<input v-model="local.password" type="password" autocomplete="new-password" placeholder="新帳號至少 12 字元"></label>
        <div><button class="secondary" :disabled="busy">加入本機帳號</button></div>
      </form>
    </details>
    <ul class="order-items">
      <li v-for="item in members" :key="item.id">
        <span>{{ item.name }}</span>
        <button v-if="platform" class="text danger" :disabled="busy" @click="remove(item)">移除</button>
      </li>
      <li v-if="!members.length">目前沒有指定店家管理人</li>
    </ul>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
  </div>
</template>
