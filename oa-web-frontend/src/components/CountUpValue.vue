<template>
  <span class="count-up">{{ display }}</span>
</template>

<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'

const props = defineProps({
  value: { type: Number, default: 0 },
  /** 滚动时长：数字到位要给"确认感"，但超过 1s 会显得拖 */
  duration: { type: Number, default: 820 },
  decimals: { type: Number, default: 0 }
})

// 无障碍：系统开了「减弱动态效果」就直接呈现结果值
const reduced = typeof window !== 'undefined' && typeof window.matchMedia === 'function'
  ? window.matchMedia('(prefers-reduced-motion: reduce)').matches
  : false

const current = ref(reduced ? props.value : 0)
let frame = 0

/** ease-out cubic：起步快收尾稳，数字"落到"目标值 */
function easeOutCubic(progress) {
  return 1 - Math.pow(1 - progress, 3)
}

function animate(from, to) {
  if (reduced || from === to) {
    current.value = to
    return
  }
  cancelAnimationFrame(frame)
  const startedAt = performance.now()
  const step = now => {
    const progress = Math.min(1, (now - startedAt) / props.duration)
    current.value = from + (to - from) * easeOutCubic(progress)
    if (progress < 1) frame = requestAnimationFrame(step)
  }
  frame = requestAnimationFrame(step)
}

onMounted(() => animate(0, Number(props.value) || 0))
watch(() => props.value, (to, from) => animate(Number(from) || 0, Number(to) || 0))
onUnmounted(() => cancelAnimationFrame(frame))

const display = computed(() => {
  const value = Number(current.value) || 0
  return props.decimals > 0 ? value.toFixed(props.decimals) : Math.round(value).toLocaleString()
})
</script>
