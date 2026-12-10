<script setup>
import { computed, ref } from 'vue'

const props = defineProps({ modelValue: String, dates: Array })
const emit = defineEmits(['update:modelValue'])
const dialog = ref(null)
const today = new Intl.DateTimeFormat('sv-SE', {
  year:'numeric', month:'2-digit', day:'2-digit', timeZone:'Asia/Taipei',
}).format(new Date())
const [currentYear, currentMonth] = today.split('-').map(Number)
const year = ref(currentYear)
const month = ref(currentMonth)
const years = computed(() => {
  const available = props.dates.map(date => Number(date.slice(0, 4)))
  const first = Math.min(currentYear - 10, ...available)
  const last = Math.max(currentYear + 10, ...available)
  return Array.from({length:last - first + 1}, (_, index) => first + index)
})
const prefix = computed(() => year.value + '-' + String(month.value).padStart(2, '0'))
const offset = computed(() => new Date(Date.UTC(year.value, month.value - 1, 1)).getUTCDay())
const days = computed(() => new Date(Date.UTC(year.value, month.value, 0)).getUTCDate())
const recorded = computed(() => new Set(props.dates))
const isoDay = day => prefix.value + '-' + String(day).padStart(2, '0')
function open() {
  const [chosenYear, chosenMonth] = (props.modelValue || today).split('-').map(Number)
  year.value = chosenYear
  month.value = chosenMonth
  dialog.value.showModal()
}
function move(direction) {
  const shifted = new Date(Date.UTC(year.value, month.value - 1 + direction, 1))
  if (!years.value.includes(shifted.getUTCFullYear())) return
  year.value = shifted.getUTCFullYear()
  month.value = shifted.getUTCMonth() + 1
}
function choose(value) {
  emit('update:modelValue', value)
  dialog.value.close()
}
</script>

<template>
  <div class="date-control">
    <span class="date-label">訂單日期</span>
    <button type="button" class="secondary date-trigger" aria-haspopup="dialog" @click="open">
      {{ modelValue ? modelValue.replaceAll('-', '/') : '選擇日期' }}
    </button>
    <dialog ref="dialog" class="date-dialog" aria-label="選擇訂單日期">
      <div class="stack">
        <div class="section-heading">
          <h2>選擇訂單日期</h2>
          <button type="button" class="text" @click="dialog.close()">關閉</button>
        </div>
        <div class="date-selects">
          <button type="button" class="secondary" aria-label="上個月" @click="move(-1)">‹</button>
          <select v-model.number="year" aria-label="年份">
            <option v-for="item in years" :key="item" :value="item">{{ item }} 年</option>
          </select>
          <select v-model.number="month" aria-label="月份">
            <option v-for="item in 12" :key="item" :value="item">{{ item }} 月</option>
          </select>
          <button type="button" class="secondary" aria-label="下個月" @click="move(1)">›</button>
        </div>
        <div class="calendar-days">
          <span v-for="day in ['日','一','二','三','四','五','六']" :key="day" aria-hidden="true">{{ day }}</span>
          <span v-for="blank in offset" :key="'blank-' + blank" aria-hidden="true"></span>
          <button v-for="day in days" :key="isoDay(day)" type="button"
            :aria-label="year + '年' + month + '月' + day + '日'"
            :aria-pressed="isoDay(day) === modelValue"
            :aria-current="isoDay(day) === today ? 'date' : undefined"
            :class="{ 'has-orders': recorded.has(isoDay(day)) }" @click="choose(isoDay(day))">{{ day }}</button>
        </div>
        <div class="actions">
          <button type="button" class="secondary" @click="choose(prefix)">查看整月</button>
          <button type="button" class="text" @click="choose('')">清除日期</button>
        </div>
      </div>
    </dialog>
  </div>
</template>
