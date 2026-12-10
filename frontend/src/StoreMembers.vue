<script setup>
import { onMounted, ref } from 'vue'
import { api } from './api'
const props = defineProps({store:Object, platform:Boolean, inviteBaseUrl:String, initLiff:Function})
const emit = defineEmits(['notify','updated'])
const base = '/stores/' + props.store.id + '/members'
const requestsPath = '/stores/' + props.store.id + '/manager-invites/requests'
const members = ref([])
const pending = ref([])
const lineSub = ref('')
const inviteDraftKey = 'earth-store-invite-' + props.store.id
const inviteUrl = ref(sessionStorage.getItem(inviteDraftKey) || '')
const inviteMessage = () => `邀請你成為「${props.store.name}」的管理員\n${inviteUrl.value}`
const shareUrl = () => 'https://line.me/R/share?text=' + encodeURIComponent(inviteMessage())
const local = ref({username:'',name:'',password:''})
const busy = ref(false)
const error = ref('')
async function run(action) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try { await action() } catch (failure) { error.value = failure.message } finally { busy.value = false }
}
async function load() {
  members.value = await api(base)
  if (props.platform) pending.value = await api(requestsPath)
}
onMounted(() => run(load))
function approve(item) {
  if (!confirm('確定授予「' + item.name + '」這間店的管理權限？')) return
  return run(async () => {
    await api(requestsPath + '/' + item.id + '/approve', 'POST')
    await load()
    emit('updated')
    emit('notify','已核准店家管理員')
  })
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
async function generateInvite() {
  const endpoint = location.protocol === 'https:' ? location.origin + location.pathname : props.inviteBaseUrl
  if (!endpoint) throw new Error('請用目前的 ngrok HTTPS 網址開啟 SimpleShop，再發送邀請。')
  const url = new URL(endpoint)
  const {token} = await api('/stores/' + props.store.id + '/manager-invites', 'POST', {})
  url.searchParams.set('managerInvite', token)
  inviteUrl.value = url.href
  sessionStorage.setItem(inviteDraftKey, url.href)
}
function createInvite() {
  return run(generateInvite)
}
function inviteLineFriend() {
  return run(async () => {
    await generateInvite()
    const line = await props.initLiff?.().catch(() => null)
    if (line?.isLoggedIn() && line.isApiAvailable('shareTargetPicker')) {
      const result = await line.shareTargetPicker(
        [{type:'text', text:inviteMessage()}], {isMultiple:false})
      if (result?.status === 'success') emit('notify','LINE 邀請已送出')
    } else {
      location.assign(shareUrl())
    }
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
    <div v-if="platform" class="stack">
      <p>選擇 LINE 好友並發送邀請。對方登入後，回到這裡核准。</p>
      <div class="actions">
        <button type="button" class="primary" :disabled="busy" @click="inviteLineFriend">選 LINE 好友並發送邀請</button>
        <button type="button" class="secondary" :disabled="busy" @click="createInvite">只產生邀請連結</button>
      </div>
      <div v-if="inviteUrl" class="stack" aria-live="polite">
        <label>邀請連結<input :value="inviteUrl" readonly @focus="$event.target.select()"></label>
        <div class="actions">
          <button class="secondary" type="button" :disabled="busy" @click="copyInvite">複製連結</button>
          <a :href="shareUrl()">分享到 LINE</a>
        </div>
      </div>
      <h3>待核准</h3>
      <ul v-if="pending.length" class="order-items">
        <li v-for="item in pending" :key="item.id">
          <span>{{ item.name }}</span>
          <button type="button" class="secondary" :disabled="busy" @click="approve(item)">核准</button>
        </li>
      </ul>
      <p v-else>目前沒有待核准的申請。</p>
      <div><button type="button" class="text" :disabled="busy" @click="run(load)">更新待核准名單</button></div>
    </div>
    <details :open="!platform">
      <summary>使用 LINE 使用者 ID 直接授權</summary>
      <form class="stack" @submit.prevent="add">
        <label>LINE 使用者 ID
          <input v-model.trim="lineSub" pattern="U[0-9a-fA-F]{32}" maxlength="33" placeholder="U 開頭的 33 字元 ID" required>
        </label>
        <div><button class="secondary" :disabled="busy">直接新增管理人</button></div>
      </form>
    </details>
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
