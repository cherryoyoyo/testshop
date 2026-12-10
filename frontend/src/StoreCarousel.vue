<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import ProductPhoto from './ProductPhoto.vue'

const props = defineProps({ store: Object, products: Array })
const index = ref(0)
const paused = ref(false)
const hovered = ref(false)
const focused = ref(false)
const slide = computed(() => props.products[index.value])
let timer
watch(() => props.products.length, count => {
  if (index.value >= count) index.value = 0
})
function move(step) {
  const count = props.products.length
  if (count > 1) index.value = (index.value + step + count) % count
}
onMounted(() => {
  paused.value = window.matchMedia('(prefers-reduced-motion: reduce)').matches
  timer = setInterval(() => {
    if (!paused.value && !hovered.value && !focused.value && !document.hidden) move(1)
  }, 6000)
})
onUnmounted(() => clearInterval(timer))
</script>

<template>
  <section class="store-hero" aria-label="主圖商品輪播" @mouseenter="hovered = true"
    @mouseleave="hovered = false" @focusin="focused = true"
    @focusout="focused = $event.currentTarget.contains($event.relatedTarget)">
    <div class="store-hero-copy">
      <h1>{{ store.name }}</h1>
      <p>{{ store.description }}</p>
      <RouterLink v-if="slide" class="featured-product" :to="{name:'product', params:{slug:store.slug,id:slide.id}}">
        {{ slide.name }} <span aria-hidden="true">→</span>
      </RouterLink>
    </div>
    <RouterLink v-if="slide" class="store-hero-media" :key="slide.id" :aria-label="slide.name"
      :to="{name:'product', params:{slug:store.slug,id:slide.id}}">
      <ProductPhoto :src="slide.photo" :alt="slide.name" />
    </RouterLink>
    <div v-if="products.length > 1" class="carousel-controls">
      <button type="button" aria-label="上一張商品圖" @click="move(-1)">‹</button>
      <span :aria-live="paused ? 'polite' : 'off'">{{ index + 1 }} / {{ products.length }}</span>
      <button type="button" aria-label="下一張商品圖" @click="move(1)">›</button>
      <button type="button" class="carousel-pause" @click="paused = !paused">{{ paused ? '播放' : '暫停' }}</button>
    </div>
  </section>
</template>
