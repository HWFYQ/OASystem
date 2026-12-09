<template>
  <div class="ripple" :class="{ idle: !active }" :style="{ '--c': color }" aria-hidden="true">
    <span class="core"></span>
    <span v-for="i in 3" :key="'r' + i" class="bar right" :style="{ animationDelay: (i * 0.22) + 's' }"></span>
    <span v-for="i in 3" :key="'l' + i" class="bar left" :style="{ animationDelay: (i * 0.22) + 's' }"></span>
  </div>
</template>

<script setup>
/**
 * 双向涟漪：中心警示点向两侧水平扩散波纹，有失败/阻塞时激活。
 * 与雷达波环（同心圆纵向扩散）、脉冲柱（竖向立柱）形态不同。
 */
defineProps({
  active: { type: Boolean, default: false },
  color: { type: String, default: '#f43f5e' }
})
</script>

<style scoped>
.ripple { position: relative; width: 84px; height: 44px; flex: 0 0 auto; }
.core {
  position: absolute; left: 50%; top: 50%; width: 9px; height: 9px; margin: -4.5px;
  border-radius: 50%; background: var(--c); box-shadow: 0 0 8px var(--c);
}
.bar {
  position: absolute; top: 50%; width: 3.5px; height: 24px; margin-top: -12px;
  border-radius: 2px; background: var(--c);
  animation: ripple-x 1.8s ease-out infinite;
}
.bar.right:nth-of-type(2) { left: calc(50% + 12px); }
.bar.right:nth-of-type(3) { left: calc(50% + 23px); }
.bar.right:nth-of-type(4) { left: calc(50% + 34px); }
.bar.left { animation-name: ripple-x-l; }
.bar.left:nth-of-type(5) { left: calc(50% - 15.5px); }
.bar.left:nth-of-type(6) { left: calc(50% - 26.5px); }
.bar.left:nth-of-type(7) { left: calc(50% - 37.5px); }
.ripple.idle .bar { animation: none; opacity: .16; }
.ripple.idle .core { background: #cbd5e1; box-shadow: none; }
@keyframes ripple-x {
  0% { opacity: .9; transform: scaleY(1); }
  100% { opacity: .08; transform: scaleY(.45); }
}
@keyframes ripple-x-l {
  0% { opacity: .9; transform: scaleY(1); }
  100% { opacity: .08; transform: scaleY(.45); }
}
@media (prefers-reduced-motion: reduce) {
  .bar { animation: none; opacity: .4; }
}
</style>
