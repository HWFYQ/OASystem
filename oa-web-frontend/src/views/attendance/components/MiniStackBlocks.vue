<template>
  <div class="mini-stack" :style="{ '--c': color }" aria-hidden="true">
    <span
      v-for="block in blocks"
      :key="block.order"
      class="block"
      :class="{ on: block.on }"
      :style="{ '--i': block.order }"
    />
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  /** 后端算好的比例 0~1 */
  ratio: { type: Number, default: 0 },
  /** 分段数：像电量格一样一眼可数 */
  segments: { type: Number, default: 5 },
  color: { type: String, default: '#dc921d' }
})

const safeRatio = computed(() => Math.min(1, Math.max(0, Number(props.ratio) || 0)))

/**
 * 高度从下往上堆叠：已填充的块落位后常亮，未填充的块低幅呼吸。
 * 0 比例时至少保留底部一块"待命"微光，避免整列死掉。
 */
const blocks = computed(() => {
  const count = Math.max(1, props.segments)
  const filled = safeRatio.value <= 0 ? 0 : Math.max(1, Math.round(safeRatio.value * count))
  return Array.from({ length: count }, (_, index) => ({
    order: index,
    // 自上而下排列，所以底部序号更大
    on: count - index <= filled
  }))
})
</script>

<style scoped lang="scss">
.mini-stack { display: flex; flex-direction: column; gap: 3px; width: 30px; flex: 0 0 auto; }

.block {
  height: 7px;
  border-radius: 3px;
  background: var(--mini-cell, #eef2f8);
  transform-origin: left center;
  /* 未填充块：从左侧做低幅"充电"呼吸 */
  animation: block-idle 2.6s ease-in-out infinite;
  animation-delay: calc(var(--i) * 120ms);
}
.block.on {
  background: var(--c);
  box-shadow: 0 0 7px color-mix(in srgb, var(--c) 38%, transparent);
  /* 已填充块：落位动画结束后保持静止，只留一点光泽 */
  animation: block-fill .62s cubic-bezier(.34, 1.3, .64, 1) both;
  animation-delay: calc(var(--i) * 110ms);
}

@keyframes block-fill {
  from { transform: scaleX(.25); opacity: .4; }
  to { transform: scaleX(1); opacity: 1; }
}
@keyframes block-idle {
  0%, 100% { opacity: .55; transform: scaleX(.92); }
  50% { opacity: 1; transform: scaleX(1); }
}

@media (prefers-reduced-motion: reduce) {
  .block, .block.on { animation: none !important; transform: none; opacity: 1; }
}
</style>
