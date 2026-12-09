<template>
  <div class="dial" :style="{ '--c': color }" aria-hidden="true">
    <svg viewBox="0 0 100 60">
      <path class="track" d="M 12 52 A 40 40 0 0 1 88 52" />
      <path class="value" d="M 12 52 A 40 40 0 0 1 88 52" :stroke-dasharray="`${arcLen} 200`" />
      <g class="needle" :style="{ transform: `rotate(${-90 + safeRatio * 180}deg)` }">
        <line x1="50" y1="52" x2="50" y2="18" />
      </g>
      <circle class="hub" cx="50" cy="52" r="4" />
    </svg>
    <b class="pct">{{ percent }}<i>%</i></b>
  </div>
</template>

<script setup>
import { computed } from 'vue'

/**
 * 半圆表盘：指针指向通过率，半圆造型与整圆仪表环区分。
 * 弧长 = π × r（r=40）≈ 125.7。
 */
const props = defineProps({
  ratio: { type: Number, default: 0 },
  color: { type: String, default: '#10b981' }
})

const safeRatio = computed(() => Math.min(1, Math.max(0, Number(props.ratio) || 0)))
const percent = computed(() => Math.round(safeRatio.value * 100))
const arcLen = computed(() => 125.7 * safeRatio.value)
</script>

<style scoped>
.dial { position: relative; width: 96px; height: 62px; flex: 0 0 auto; }
.dial svg { width: 100%; height: 100%; }
.track { fill: none; stroke: #e8eef8; stroke-width: 7; stroke-linecap: round; }
.value {
  fill: none; stroke: var(--c); stroke-width: 7; stroke-linecap: round;
  filter: drop-shadow(0 0 4px var(--c));
  transition: stroke-dasharray 1s cubic-bezier(.22, .68, .36, 1);
}
.needle { transform-origin: 50px 52px; transition: transform 1s cubic-bezier(.22, .68, .36, 1); }
.needle line { stroke: #33415e; stroke-width: 2.5; stroke-linecap: round; }
.hub { fill: #33415e; }
.pct { position: absolute; left: 0; right: 0; bottom: -2px; text-align: center; font-size: 12px; font-weight: 700; color: #223154; }
.pct i { font-size: 9px; font-style: normal; color: #8b98ae; }
@media (prefers-reduced-motion: reduce) {
  .value, .needle { transition: none; }
}
</style>
