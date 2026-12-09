<template>
  <div class="mini-bars" :style="{ '--c': color }" aria-hidden="true">
    <span v-if="active" class="ping" />
    <span
      v-for="(ratio, index) in bars"
      :key="index"
      class="bar"
      :style="{ height: `${barHeight(ratio)}%`, animationDelay: `${index * 130}ms` }"
    />
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  /** 后端归一化好的近 7 天比例 0~1 */
  ratios: { type: Array, default: () => [] },
  color: { type: String, default: '#ec6175' },
  active: { type: Boolean, default: false }
})

const bars = computed(() => (props.ratios.length ? props.ratios : [0, 0, 0, 0, 0, 0, 0]))

/** 后端已给比例；底部留一段可见高度，避免全为 0 时整组柱“看不见” */
function barHeight(ratio) {
  const value = Math.min(1, Math.max(0, Number(ratio) || 0))
  return 36 + Math.round(value * 64)
}
</script>

<style scoped lang="scss">
.mini-bars { position: relative; display: flex; align-items: flex-end; gap: 4px; height: 66px; padding-top: 6px; }
.bar {
  width: 7px;
  border-radius: 3px 3px 2px 2px;
  background: var(--c);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, .55);
  transform-origin: bottom;
  animation: bar-flow 2.5s ease-in-out infinite;
}
.ping { position: absolute; top: -1px; right: 0; width: 7px; height: 7px; border-radius: 50%; background: var(--c); }
.ping::after { content: ''; position: absolute; inset: 0; border: 1.5px solid var(--c); border-radius: 50%; animation: ping-out 1.9s ease-out infinite; }

@keyframes bar-flow {
  0%, 100% { transform: scaleY(.62); opacity: .5; }
  50% { transform: scaleY(1); opacity: 1; }
}
@keyframes ping-out {
  from { transform: scale(1); opacity: .85; }
  to { transform: scale(3.4); opacity: 0; }
}
</style>
