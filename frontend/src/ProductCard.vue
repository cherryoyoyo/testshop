<script setup>
import ProductPhoto from './ProductPhoto.vue'
import { computed, ref, watch } from 'vue'
import { money } from './api'

const props = defineProps({ product: Object, slug: String, detail: Boolean })
const emit = defineEmits(['add'])
const selected = ref()
const quantity = ref(1)
const variant = computed(() => props.product.variants.find(item => item.id === selected.value))

function reset() {
  selected.value = props.product.variants.find(item => item.available)?.id ?? props.product.variants[0]?.id
  quantity.value = 1
}
watch(() => props.product, reset, { immediate: true })

function add() {
  if (!variant.value?.available || !Number.isInteger(quantity.value) || quantity.value < 1 || quantity.value > 99) return
  emit('add', props.product, variant.value, quantity.value)
  reset()
}
</script>

<template>
  <article class="product-card" :class="{ 'product-detail': detail }">
    <ProductPhoto v-if="detail" class="product-photo" :src="product.photo" :alt="product.name" />
    <RouterLink v-else :to="{ name: 'product', params: { slug, id: product.id } }" class="photo-link">
      <ProductPhoto class="product-photo" :src="product.photo" :alt="product.name" />
    </RouterLink>
    <div class="product-content">
      <p class="price">{{ variant ? money(variant.price) : '暫無款式' }}</p>
      <h2 v-if="detail">{{ product.name }}</h2>
      <h3 v-else><RouterLink :to="{ name: 'product', params: { slug, id: product.id } }">{{ product.name }}</RouterLink></h3>
      <p class="description">{{ product.description }}</p>
      <form class="buy-form" @submit.prevent="add">
        <label>款式
          <select v-model="selected">
            <option v-for="item in product.variants" :key="item.id" :value="item.id" :disabled="!item.available">
              {{ item.name }} · {{ money(item.price) }}{{ item.available ? '' : '（售完）' }}
            </option>
          </select>
        </label>
        <label>數量<input v-model.number="quantity" type="number" min="1" max="99" required></label>
        <button class="primary" :disabled="!variant?.available">{{ variant?.available ? '加入購物車' : '暫無庫存' }}</button>
      </form>
    </div>
  </article>
</template>
