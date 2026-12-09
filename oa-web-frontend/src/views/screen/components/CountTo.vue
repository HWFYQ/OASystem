<template>
  <span class="count-to">{{ display }}</span>
</template>

<script setup>
// 纯展示工具：把后端返回的数值做成滚动增长动画，不含任何业务计算
import { onBeforeUnmount, ref, watch } from 'vue'

const props = defineProps({
  value: { type: [Number, String], default: 0 },
  duration: { type: Number, default: 1400 },
  decimals: { type: Number, default: 0 },
  separator: { type: Boolean, default: true }
})

const display = ref('')
let current = 0
let raf = 0

function format(num) {
  const fixed = num.toFixed(props.decimals)
  if (!props.separator) return fixed
  const [int, dec] = fixed.split('.')
  const grouped = int.replace(/\B(?=(\d{3})+(?!\d))/g, ',')
  return dec ? `${grouped}.${dec}` : grouped
}

function apply(raw) {
  cancelAnimationFrame(raf)
  const target = Number(raw)
  // 非数值（例如「暂无调用」）原样展示，不做动画
  if (!Number.isFinite(target)) {
    current = 0
    display.value = String(raw ?? '')
    return
  }
  const from = current
  const delta = target - from
  if (!delta) {
    current = target
    display.value = format(target)
    return
  }
  const startTime = performance.now()
  const step = now => {
    const progress = Math.min((now - startTime) / props.duration, 1)
    const eased = 1 - Math.pow(1 - progress, 3)
    current = from + delta * eased
    display.value = format(current)
    if (progress < 1) raf = requestAnimationFrame(step)
    else {
      current = target
      display.value = format(target)
    }
  }
  raf = requestAnimationFrame(step)
}

watch(() => props.value, apply, { immediate: true })
onBeforeUnmount(() => cancelAnimationFrame(raf))
</script>

<style scoped>
.count-to { font-variant-numeric: tabular-nums; letter-spacing: .5px; }
</style>
