<template>
  <!-- abstract-tech main visual: 同心环 = vertical | horizontal(layout="row") -->
  <div class="screen-core" :class="layout === 'row' ? 'is-row' : 'is-column'" :style="{ '--core-size': size + 'px' }">
    <div class="core-stage">
      <svg class="core-svg" viewBox="0 0 300 300">
        <!-- 外圈刻度盘 -->
        <g class="core-ticks">
          <line v-for="i in 48" :key="'t' + i" x1="150" y1="8" x2="150" y2="18"
                :class="{ 'is-major': (i - 1) % 12 === 0 }"
                :style="{ transform: `rotate(${(i - 1) * 7.5}deg)` }" />
        </g>
        <circle class="core-tick-ring" cx="150" cy="150" r="136" />
        <!-- 同心环：不同半径、不同速度反向旋转 -->
        <circle class="core-ring ring-1" cx="150" cy="150" r="118" />
        <circle class="core-ring ring-2" cx="150" cy="150" r="96" />
        <circle class="core-ring ring-3" cx="150" cy="150" r="74" />
        <!-- 内圈实线，包住中央数值 -->
        <circle class="core-ring ring-4" cx="150" cy="150" r="58" />
      </svg>

      <!-- 光点轨道：小圆点沿各自半径公转 -->
      <span class="orbit orbit-1"><i /></span>
      <span class="orbit orbit-2"><i /></span>
      <span class="orbit orbit-3"><i /></span>

      <span class="core-scan" />

      <!-- 中央核心值 -->
      <div class="core-center">
        <span class="cc-value">{{ value ?? '--' }}</span>
        <span class="cc-label">{{ label }}</span>
      </div>
    </div>

    <!-- 等轴测柱群：底部环绕 -->
    <div v-if="bars.length" class="core-bars">
      <div v-for="(b, i) in bars" :key="b.name" class="cb-item" :style="{ animationDelay: i * 90 + 'ms' }">
        <span class="cb-cap" :style="{ height: barHeight(b.value) }">
          <em class="cb-top" />
          <em class="cb-val">{{ b.value }}</em>
        </span>
        <span class="cb-shadow" />
        <span class="cb-name">{{ b.name }}</span>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  value: { type: [Number, String], default: null },
  label: { type: String, default: '' },
  bars: { type: Array, default: () => [] },   // [{ name, value }]
  size: { type: Number, default: 300 },
  /** row：环在左、柱群在右，适合又宽又矮的面板；column：环在上、柱群在下 */
  layout: { type: String, default: 'column' }
})

const max = computed(() => Math.max(1, ...props.bars.map(b => Number(b.value) || 0)))
function barHeight(v) {
  const p = (Number(v) || 0) / max.value
  return `${18 + Math.round(p * 62)}%`
}
</script>

<style scoped lang="scss">
.screen-core {
  position: relative;
  flex: 1 1 auto;
  min-height: 0;
  width: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  overflow: hidden;
}

/* ---------- 环 + 刻度 ---------- */
.core-stage {
  position: relative;
  width: var(--core-size);
  height: var(--core-size);
  flex: 0 0 auto;
}
.core-svg { position: absolute; inset: 0; width: 100%; height: 100%; overflow: visible; }

.core-ticks line {
  stroke: rgb(var(--scr-accent-rgb) / .32);
  stroke-width: 1;
  transform-origin: 150px 150px;
}
.core-ticks line.is-major { stroke: rgb(var(--scr-accent-rgb) / .85); stroke-width: 2; }
.core-tick-ring {
  fill: none;
  stroke: rgb(var(--scr-primary-rgb) / .18);
  stroke-width: 1;
}

.core-ring {
  fill: none;
  stroke-width: 1.6;
  transform-origin: 150px 150px;
}
.ring-1 {
  stroke: rgb(var(--scr-accent-rgb) / .6);
  stroke-dasharray: 54 18;
  animation: coreSpin 9s linear infinite;
}
.ring-2 {
  stroke: rgb(var(--scr-primary-rgb) / .75);
  stroke-dasharray: 34 14;
  animation: coreSpin 6.4s linear infinite reverse;
}
.ring-3 {
  stroke: rgb(var(--scr-mint-rgb) / .8);
  stroke-dasharray: 20 12;
  animation: coreSpin 4.4s linear infinite;
}
.ring-4 {
  stroke: rgb(var(--scr-accent-rgb) / .45);
  stroke-dasharray: 6 8;
  animation: coreSpin 12s linear infinite;
}

/* 扫描扇形 */
.core-scan {
  position: absolute;
  inset: 12%;
  border-radius: 50%;
  background: conic-gradient(from 0deg,
    rgb(var(--scr-primary-rgb) / .3) 0deg,
    rgb(var(--scr-primary-rgb) / .05) 50deg,
    transparent 96deg, transparent 360deg);
  animation: coreSpin 3.4s linear infinite;
  pointer-events: none;
}

/* ---------- 光点轨道 ---------- */
.orbit {
  position: absolute;
  left: 50%; top: 50%;
  border-radius: 50%;
  border: 1px dashed rgb(var(--scr-accent-rgb) / .18);
  transform-origin: 0 0;
  i {
    position: absolute;
    left: -3px; top: -3px;
    width: 6px; height: 6px;
    border-radius: 50%;
    background: rgb(var(--scr-mint-rgb));
    box-shadow: 0 0 12px rgb(var(--scr-mint-rgb) / .95);
  }
}
.orbit-1 { width: 50%; height: 50%; margin: -25% 0 0 -25%; animation: coreSpin 5.6s linear infinite; }
.orbit-2 { width: 38%; height: 38%; margin: -19% 0 0 -19%; animation: coreSpin 4.2s linear infinite reverse; }
.orbit-3 { width: 62%; height: 62%; margin: -31% 0 0 -31%; animation: coreSpin 8s linear infinite; }

/* ---------- 中央数值 ---------- */
.core-center {
  position: absolute;
  left: 50%; top: 50%;
  transform: translate(-50%, -50%);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 3px;
  pointer-events: none;
  .cc-value {
    font-size: 30px;
    font-weight: 700;
    line-height: 1;
    color: rgb(var(--scr-text-rgb));
    font-variant-numeric: tabular-nums;
    text-shadow: 0 0 24px rgb(var(--scr-primary-rgb) / .8);
  }
  .cc-label {
    font-size: 11px;
    letter-spacing: 1px;
    color: rgb(var(--scr-text-3-rgb));
  }
}

/* ---------- 等轴测柱群 ---------- */
.core-bars {
  display: flex;
  align-items: flex-end;
  gap: 10px;
  padding: 0 4px;
}
.cb-item {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  animation: barRise .7s cubic-bezier(.2, .9, .3, 1.1) both;
}
.cb-cap {
  position: relative;
  width: 14px;
  border-radius: 2px;
  background: linear-gradient(180deg, rgb(var(--scr-mint-rgb) / .95), rgb(var(--scr-primary-rgb) / .35));
  box-shadow: 0 0 10px rgb(var(--scr-primary-rgb) / .5);
  .cb-top {
    position: absolute;
    left: 50%; top: -5px;
    width: 14px; height: 10px;
    margin-left: -7px;
    background: rgb(var(--scr-mint-rgb) / .85);
    /* 等轴测顶面：压扁 + 旋转成菱形 */
    transform: rotate(-26.5deg) skewX(30deg) scaleY(.52);
    border-radius: 1px;
    box-shadow: 0 0 10px rgb(var(--scr-mint-rgb) / .8);
  }
  .cb-val {
    position: absolute;
    left: 50%; top: -20px;
    transform: translateX(-50%);
    font-size: 10px;
    font-style: normal;
    color: rgb(var(--scr-accent-rgb));
    white-space: nowrap;
  }
}
.cb-shadow {
  width: 16px; height: 4px;
  border-radius: 50%;
  background: rgb(var(--scr-primary-rgb) / .28);
}
.cb-name {
  font-size: 10px;
  color: rgb(var(--scr-text-3-rgb));
  white-space: nowrap;
  max-width: 52px;
  overflow: hidden;
  text-overflow: ellipsis;
}

/* ---------- 横向版：矮面板里把柱群放到环的右侧 ---------- */
.screen-core.is-row { flex-direction: row; align-items: center; gap: 30px; }
.is-row .core-bars {
  height: calc(var(--core-size) * .7);
  align-items: flex-end;
  gap: 18px;
}
.is-row .cb-item { height: 100%; justify-content: flex-end; }

@keyframes coreSpin { to { transform: rotate(360deg); } }
@keyframes barRise {
  from { opacity: 0; transform: translateY(16px) scaleY(.6); }
  to { opacity: 1; transform: translateY(0) scaleY(1); }
}

@media (prefers-reduced-motion: reduce) {
  .core-ring, .core-scan, .orbit { animation: none; }
  .cb-item { animation: none; }
}
</style>
