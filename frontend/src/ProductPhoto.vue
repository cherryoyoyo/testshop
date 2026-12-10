<script setup>
import { ref, watch } from 'vue'

const props = defineProps({ src: String, alt: String })
const failed = ref(false)
watch(() => props.src, () => { failed.value = false })
</script>

<template>
  <img v-if="src && !failed" :src="src" :alt="alt" @error="failed = true">
  <div v-else class="photo-unavailable" role="img" :aria-label="alt + '，照片暫時無法載入'">
    照片暫時無法載入
  </div>
</template>
