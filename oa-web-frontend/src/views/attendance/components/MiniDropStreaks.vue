<template>
  <div class="mini-drop" :class="{ 'is-alert': active }" :style="{ '--c': color, '--pace': pace }" aria-hidden="true">
    <span
      v-for="drop in drops"
      :key="drop.key"
      class="drop"
      :style="{ left: `${drop.left}%`, '--d': drop.delay, '--h': drop.height }"
    />
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  /** 后端算好的占比 0~1：决定下落速度与亮度 */
  ratio: { type: Number, default: 0 },
  /** 是否处于异常态（今天确实有人被挡下），异常时下落更急更亮 */
  active: { type: Boolean, default: false },
  color: { type: String, default: '#ec6175' }
})

const safeRatio = computed(() => Math.min(1, Math.max(0, Number(props.ratio) || 0)))
// 比例越高下落越快（3.4s -> 1.3s）；为 0 时仍有慢速下落的"数据流"，图表保持活着
const pace = computed(() => `${(3.4 - safeRatio.value * 2.1).toFixed(2)}s`)

/** 五列错峰下落的短光条，列位置与长度是纯视觉量 */
const drops = computed(() => {
  const columns = 5
  return Array.from({ length: columns * 2 }, (_, index) => ({
    key: index,
    left: 6 + (index % columns) * 20,
    delay: `-${((index % columns) * 0.42 + Math.floor(index / columns) * 0.9).toFixed(2)}s`,
    height: index % columns % 2 === 0 ? '14px' : '9px'
  }))
})
</script>

<style scoped lang="scss">
.mini-drop { position: relative; width: 46px; height: 50px; flex: 0 0 auto; overflow: hidden; }

.drop {
  position: absolute;
  top: -18px;
  width: 3px;
  height: var(--h, 12px);
  border-radius: 2px;
  background: linear-gradient(180deg, transparent, var(--c));
  opacity: .62;
  animation: drop-run var(--pace) linear infinite;
  animation-delay: var(--d, 0s);
}
.is-alert .drop { opacity: .95; box-shadow: 0 0 6px color-mix(in srgb, var(--c) 45%, transparent); }

@keyframes drop-run {
  0% { transform: translateY(-14px); opacity: 0; }
  16% { opacity: inherit; }
  78% { opacity: inherit; }
  100% { transform: translateY(84px); opacity: 0; }
}

@media (prefers-reduced-motion: reduce) {
  .drop { animation: none !important; opacity: .5; }
}
</style>
