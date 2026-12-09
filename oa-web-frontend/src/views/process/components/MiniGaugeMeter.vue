<!--
  迷你半圆仪表盘（流程看板卡片上的装饰性指标）
  用途：把「当前待我审批数」画成指针表盘，量程取近 7 天流入峰值，指针一摆就知道轻重。
  纯展示组件：value / peak 由父页面从接口取好传入，组件内部只做比例换算，不含业务判断。
-->
<template>
  <!-- 四个 CSS 变量分别给：主色、指针目标角度、弧长、弧长偏移（填充进度） -->
  <div class="mini-meter" :style="{ '--c': color, '--rot': `${rotation}deg`, '--arc': arcLength, '--offset': arcOffset }" aria-hidden="true">
    <svg viewBox="0 0 120 70">
      <path class="track" d="M16 58 A44 44 0 0 1 104 58" />
      <path class="fill" d="M16 58 A44 44 0 0 1 104 58" />
      <!-- 表盘扫描光段：常态常驻，0 值也一直转 -->
      <path class="orbit" d="M16 58 A44 44 0 0 1 104 58" pathLength="100" />
      <line class="needle" x1="60" y1="58" x2="60" y2="29" />
      <circle class="hub" cx="60" cy="58" r="3.1" />
    </svg>
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  /** 当前待我审批数 */
  value: { type: Number, default: 0 },
  /** 近 7 天流入峰值，用作表盘量程 */
  peak: { type: Number, default: 0 },
  color: { type: String, default: '#e79a24' }
})

// 半径 44 的半圆弧长
const arcLength = 138.2

/* 比例 = 当前值 / 量程。量程取「峰值 与 当前值 的较大者」，最小为 1，
   这样峰值没给、或当前数反而比峰值大时，指针也不会算出负数或超过满格 */
const ratio = computed(() => {
  const value = Number(props.value) || 0
  const scale = Math.max(Number(props.peak) || 0, value, 1)
  return Math.min(1, Math.max(0, value / scale))
})
// 指针角度：-90°（左端 0）到 +90°（右端满量程），按比例线性插值
const rotation = computed(() => -90 + ratio.value * 180)
const arcOffset = computed(() => (arcLength * (1 - ratio.value)).toFixed(2))
</script>

<style scoped lang="scss">
.mini-meter { width: 108px; height: 62px; flex: 0 0 auto; }
.mini-meter svg { display: block; width: 100%; height: 100%; }

.track { fill: none; stroke: var(--mini-track, #e8eef8); stroke-width: 6.5; stroke-linecap: round; }
.fill {
  fill: none;
  stroke: var(--c);
  stroke-width: 6.5;
  stroke-linecap: round;
  stroke-dasharray: var(--arc);
  filter: drop-shadow(0 0 4px color-mix(in srgb, var(--c) 45%, transparent));
  animation: gauge-fill .95s cubic-bezier(.22, .68, .36, 1) both;
  animation-delay: .12s;
}
@keyframes gauge-fill {
  from { stroke-dashoffset: var(--arc); }
  to { stroke-dashoffset: var(--offset); }
}

.orbit {
  fill: none;
  stroke: color-mix(in srgb, var(--c) 58%, #fff);
  stroke-width: 3.4;
  stroke-linecap: round;
  stroke-dasharray: 9 100;
  animation: gauge-orbit 3.6s linear infinite;
  animation-delay: .8s;
}
@keyframes gauge-orbit {
  from { stroke-dashoffset: 0; }
  to { stroke-dashoffset: -109; }
}

/* 摆动结束后进入怠速微抖，像仪表通电待命 */
.needle {
  stroke: var(--mini-needle, #40506c);
  stroke-width: 2.4;
  stroke-linecap: round;
  transform-box: view-box;
  transform-origin: 60px 58px;
  animation:
    needle-swing .98s cubic-bezier(.34, 1.3, .64, 1) both,
    needle-idle 3.2s ease-in-out 1.5s infinite;
}
@keyframes needle-swing {
  from { transform: rotate(-90deg); }
  to { transform: rotate(var(--rot)); }
}
@keyframes needle-idle {
  0%, 100% { transform: rotate(var(--rot)); }
  38% { transform: rotate(calc(var(--rot) + 2.8deg)); }
  72% { transform: rotate(calc(var(--rot) - 2.8deg)); }
}
.hub { fill: var(--mini-needle, #40506c); }

@media (prefers-reduced-motion: reduce) {
  .fill, .needle, .orbit { animation: none !important; }
  .fill { stroke-dashoffset: var(--offset); }
  .needle { transform: rotate(var(--rot)); }
  .orbit { display: none; }
}
</style>
