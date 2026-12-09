<template>
  <div class="mini-frame" :style="{ '--c': color }" aria-hidden="true">
    <svg viewBox="0 0 64 64">
      <!-- 取景框四角：入场时从大缩到目标位（对焦），随后常驻轻呼吸 -->
      <path class="corner" pathLength="100" d="M10 22 L10 10 L22 10" />
      <path class="corner" pathLength="100" d="M42 10 L54 10 L54 22" />
      <path class="corner" pathLength="100" d="M54 42 L54 54 L42 54" />
      <path class="corner" pathLength="100" d="M22 54 L10 54 L10 42" />

      <!-- 三点对齐网格：淡显，作为"正在取景"的底纹 -->
      <circle class="grid" cx="32" cy="24" r="1.5" />
      <circle class="grid" cx="24" cy="32" r="1.5" />
      <circle class="grid" cx="40" cy="32" r="1.5" />
      <circle class="grid" cx="32" cy="40" r="1.5" />

      <!-- 扫描线：上下往复，是这张卡的主节奏 -->
      <line class="scan" x1="15" y1="0" x2="49" y2="0" />
    </svg>
  </div>
</template>

<script setup>
defineProps({
  color: { type: String, default: '#7465d6' }
})
</script>

<style scoped lang="scss">
.mini-frame { width: 46px; height: 46px; flex: 0 0 auto; }
.mini-frame svg { display: block; width: 100%; height: 100%; overflow: visible; }

.corner {
  fill: none;
  stroke: var(--c);
  stroke-width: 2.6;
  stroke-linecap: round;
  transform-box: view-box;
  transform-origin: center;
  filter: drop-shadow(0 0 3px color-mix(in srgb, var(--c) 36%, transparent));
  animation:
    frame-focus .62s cubic-bezier(.34, 1.3, .64, 1) both,
    frame-breathe 3.4s ease-in-out 1s infinite;
}

@keyframes frame-focus {
  from { transform: scale(1.28); opacity: 0; }
  to { transform: scale(1); opacity: 1; }
}
@keyframes frame-breathe {
  0%, 100% { opacity: .62; }
  50% { opacity: 1; }
}

.grid {
  fill: var(--c);
  opacity: .3;
  animation: grid-fade 2.8s ease-in-out infinite;
}
@keyframes grid-fade {
  0%, 100% { opacity: .18; }
  50% { opacity: .5; }
}

/* 扫描线用 translateY 独立属性，避免和 y 坐标互斥 */
.scan {
  stroke: var(--c);
  stroke-width: 2;
  stroke-linecap: round;
  opacity: .8;
  filter: drop-shadow(0 0 5px color-mix(in srgb, var(--c) 55%, transparent));
  animation: frame-scan 2.4s cubic-bezier(.42, 0, .58, 1) infinite;
}
@keyframes frame-scan {
  0% { transform: translateY(17px); opacity: 0; }
  16% { opacity: .9; }
  84% { opacity: .9; }
  100% { transform: translateY(47px); opacity: 0; }
}

@media (prefers-reduced-motion: reduce) {
  .corner, .grid, .scan { animation: none !important; }
  .corner { opacity: 1; transform: none; }
  .scan { transform: translateY(30px); opacity: .7; }
}
</style>
