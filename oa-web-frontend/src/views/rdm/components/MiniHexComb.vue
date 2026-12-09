<template>
  <div class="comb" :class="{ idle: !active }" :style="{ '--c': color }" aria-hidden="true">
    <span v-for="(cell, i) in 7" :key="i" class="hex" :style="{ left: POS[i].x + 'px', top: POS[i].y + 'px', animationDelay: (i * 0.32) + 's' }" />
  </div>
</template>

<script setup>
/**
 * 蜂窝点亮：7 个六边形随节奏轮流点亮，寓意用例库逐格沉淀。
 * 与点阵（方格矩阵）、电量格（纵向堆叠）形态不同。
 */
defineProps({
  active: { type: Boolean, default: false },
  color: { type: String, default: '#6366f1' }
})

const POS = [
  { x: 27, y: 23 }, { x: 1, y: 23 }, { x: 53, y: 23 },
  { x: 14, y: 0 }, { x: 40, y: 0 }, { x: 14, y: 46 }, { x: 40, y: 46 }
]
</script>

<style scoped>
.comb { position: relative; width: 76px; height: 71px; flex: 0 0 auto; }
.hex {
  position: absolute;
  width: 22px;
  height: 25px;
  background: var(--c);
  clip-path: polygon(50% 0, 100% 25%, 100% 75%, 50% 100%, 0 75%, 0 25%);
  opacity: .9;
  animation: hex-pulse 2.9s ease-in-out infinite;
}
.comb.idle .hex { animation: none; opacity: .16; }
@keyframes hex-pulse {
  0%, 100% { opacity: .22; transform: scale(.86); }
  45% { opacity: .95; transform: scale(1); filter: drop-shadow(0 0 5px var(--c)); }
}
@media (prefers-reduced-motion: reduce) {
  .hex { animation: none; opacity: .55; }
}
</style>
