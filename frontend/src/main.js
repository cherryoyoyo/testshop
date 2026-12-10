import { createApp } from 'vue'
import { createRouter, createWebHashHistory } from 'vue-router'
import App from './App.vue'
import './style.css'

const url = new URL(location.href)
const lineConsentResult = url.searchParams.get('lineConsent')
if (lineConsentResult) {
  url.searchParams.delete('lineConsent')
  history.replaceState(history.state, '', url)
}
const invite = url.searchParams.get('managerInvite')
if (invite) {
  sessionStorage.setItem('earth-manager-invite', invite)
  sessionStorage.removeItem('earth-line-intent')
  url.searchParams.delete('managerInvite')
  history.replaceState(history.state, '', url)
}

const shell = { template: '<span />' }
const router = createRouter({
  history: createWebHashHistory(),
  routes: [
    { path: '/', name: 'home', component: shell },
    { path: '/login', name: 'login', component: shell },
    { path: '/s/:slug', name: 'catalog', component: shell },
    { path: '/s/:slug/product/:id', name: 'product', component: shell },
    { path: '/s/:slug/cart', name: 'cart', component: shell },
    { path: '/s/:slug/orders', name: 'orders', component: shell },
    { path: '/s/:slug/manage', name: 'manage', component: shell },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
  scrollBehavior: () => ({ top: 0 }),
})
createApp(App, {lineConsentResult}).use(router).mount('#app')
