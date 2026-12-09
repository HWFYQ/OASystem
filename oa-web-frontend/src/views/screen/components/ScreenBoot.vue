<template>
  <!-- 进入大屏的 HUD 编队载入动画：环启动 → 标题逐字 → 进度装载 → 四角展开消散 -->
  <div class="screen-boot" :class="{ 'is-leaving': leaving }" @click="finish">
    <span class="boot-grid" />

    <div class="boot-stage">
      <!-- 同心旋转环 + 雷达刻度 + 扫描扇形 -->
      <div class="boot-hud">
        <svg class="hud-svg" viewBox="0 0 240 240">
          <circle class="hud-ring hud-ring-1" cx="120" cy="120" r="104" />
          <circle class="hud-ring hud-ring-2" cx="120" cy="120" r="80" />
          <circle class="hud-ring hud-ring-3" cx="120" cy="120" r="56" />
          <g class="hud-ticks">
            <line v-for="i in 36" :key="i" x1="120" y1="14" x2="120" y2="24"
                  :class="{ 'is-major': (i - 1) % 9 === 0 }"
                  :style="{ transform: `rotate(${(i - 1) * 10}deg)` }" />
          </g>
        </svg>
        <span class="hud-scan" />
        <span class="hud-core" />
      </div>

      <!-- 标题逐字入场 -->
      <h2 class="brand-title">
        <span v-for="(c, i) in titleChars" :key="i" :style="{ animationDelay: 120 + i * 70 + 'ms' }">{{ c }}</span>
      </h2>
      <p class="brand-sub">DATA VISUALIZATION SCREEN</p>

      <!-- 进度条 + 装载阶段 -->
      <div class="boot-progress">
        <div class="bp-track"><i :style="{ width: pct + '%' }" /></div>
        <div class="bp-meta">
          <span class="bp-pct">{{ pct }}%</span>
          <span class="bp-tip">{{ tipText }}</span>
        </div>
      </div>
    </div>

    <span class="boot-corner tl" /><span class="boot-corner tr" />
    <span class="boot-corner bl" /><span class="boot-corner br" />
    <span class="boot-skip">点击跳过</span>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'

const props = defineProps({
  duration: { type: Number, default: 1900 },
  title: { type: String, default: '数据大屏' }
})
const emit = defineEmits(['done'])

const TIPS = [
  '初始化渲染引擎',
  '装载指标模型',
  '连接实时数据流',
  '解析时间维度',
  '绘制趋势与排行',
  '装配面板矩阵',
  '装载完成'
]

const pct = ref(0)
const leaving = ref(false)
const titleChars = computed(() => props.title.split(''))
const tipText = computed(() => {
  const idx = Math.floor(pct.value / (100 / TIPS.length))
  return TIPS[Math.min(TIPS.length - 1, idx)]
})

let rafId = null
let startAt = 0
let finished = false

function tick(now) {
  if (!startAt) startAt = now
  const p = Math.min(1, (now - startAt) / props.duration)
  // 尾段放缓，避免进度条冲得太急
  pct.value = Math.round((1 - Math.pow(1 - p, 2)) * 100)
  if (p < 1) rafId = requestAnimationFrame(tick)
  else finish()
}

function finish() {
  if (finished) return
  finished = true
  if (rafId) cancelAnimationFrame(rafId)
  leaving.value = true
  setTimeout(() => emit('done'), 620)
}

onMounted(() => { rafId = requestAnimationFrame(tick) })
onBeforeUnmount(() => { if (rafId) cancelAnimationFrame(rafId) })
</script>

<style scoped lang="scss">
.screen-boot {
  position: fixed;
  inset: 0;
  z-index: 999;
  display: grid;
  place-items: center;
  overflow: hidden;
  background:
    radial-gradient(720px 460px at 50% 42%, rgb(var(--scr-primary-rgb) / .16), transparent 66%),
    linear-gradient(180deg, rgb(var(--scr-bg-0-rgb)) 0%, rgb(var(--scr-bg-1-rgb)) 52%, rgb(var(--scr-bg-0-rgb)) 100%);
  cursor: pointer;
  animation: bootIn .32s ease both;
}

/* 背景网格，缓缓漂移 */
.boot-grid {
  position: absolute;
  inset: -80px;
  opacity: .35;
  background-image:
    linear-gradient(rgb(var(--scr-primary-rgb) / .07) 1px, transparent 1px),
    linear-gradient(90deg, rgb(var(--scr-primary-rgb) / .07) 1px, transparent 1px);
  background-size: 52px 52px;
  animation: bootGrid 22s linear infinite;
}

.boot-stage {
  position: relative;
  z-index: 2;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
}

/* ---------- 同心环 + 雷达刻度 ---------- */
.boot-hud { position: relative; width: 240px; height: 240px; }
.hud-svg { position: absolute; inset: 0; width: 100%; height: 100%; overflow: visible; }
.hud-ring {
  fill: none;
  stroke: rgb(var(--scr-accent-rgb) / .55);
  stroke-width: 1.4;
  stroke-dasharray: 46 16;
  transform-origin: 120px 120px;
}
.hud-ring-1 { animation: hudSpin 7.5s linear infinite; }
.hud-ring-2 { stroke: rgb(var(--scr-primary-rgb) / .7); stroke-dasharray: 30 12; animation: hudSpin 5.2s linear infinite reverse; }
.hud-ring-3 { stroke: rgb(var(--scr-mint-rgb) / .75); stroke-dasharray: 18 10; animation: hudSpin 3.6s linear infinite; }
.hud-ticks line {
  stroke: rgb(var(--scr-accent-rgb) / .35);
  stroke-width: 1;
  transform-origin: 120px 120px;
}
.hud-ticks line.is-major { stroke: rgb(var(--scr-accent-rgb) / .9); stroke-width: 2; }

/* 扫描扇形 */
.hud-scan {
  position: absolute;
  inset: 18px;
  border-radius: 50%;
  background: conic-gradient(from 0deg,
    rgb(var(--scr-primary-rgb) / .38) 0deg,
    rgb(var(--scr-primary-rgb) / .06) 46deg,
    transparent 90deg, transparent 360deg);
  animation: hudSpin 2.4s linear infinite;
}
/* 中心脉冲 */
.hud-core {
  position: absolute;
  left: 50%; top: 50%;
  width: 16px; height: 16px;
  margin: -8px 0 0 -8px;
  border-radius: 50%;
  background: rgb(var(--scr-mint-rgb));
  box-shadow: 0 0 22px rgb(var(--scr-mint-rgb) / .95);
  animation: corePulse 1.5s ease-in-out infinite;
}

/* ---------- 标题 ---------- */
.brand-title {
  margin: 14px 0 2px;
  font-size: 30px;
  font-weight: 700;
  letter-spacing: 10px;
  color: rgb(var(--scr-text-rgb));
  text-indent: 10px;
  text-shadow: 0 0 26px rgb(var(--scr-primary-rgb) / .55);
  span {
    display: inline-block;
    opacity: 0;
    animation: charIn .5s cubic-bezier(.2, .9, .3, 1.2) both;
  }
}
.brand-sub {
  margin: 0 0 26px;
  font-size: 11px;
  letter-spacing: 5px;
  color: rgb(var(--scr-text-3-rgb));
  animation: subIn .8s ease .5s both;
}

/* ---------- 进度 ---------- */
.boot-progress { width: 320px; }
.bp-track {
  position: relative;
  height: 3px;
  border-radius: 3px;
  background: rgb(var(--scr-primary-rgb) / .16);
  overflow: hidden;
  i {
    display: block;
    height: 100%;
    border-radius: 3px;
    background: linear-gradient(90deg, rgb(var(--scr-primary-rgb)), rgb(var(--scr-mint-rgb)));
    box-shadow: 0 0 14px rgb(var(--scr-primary-rgb) / .9);
    transition: width .12s linear;
  }
}
.bp-meta {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  margin-top: 9px;
  font-size: 12px;
  .bp-pct { color: rgb(var(--scr-accent-rgb)); font-weight: 700; font-variant-numeric: tabular-nums; }
  .bp-tip { color: rgb(var(--scr-text-3-rgb)); letter-spacing: .5px; }
}

/* ---------- 四角装饰 ---------- */
.boot-corner {
  position: absolute;
  width: 42px; height: 42px;
  border: 2px solid rgb(var(--scr-accent-rgb) / .7);
  animation: cornerIn .7s ease .2s both;
}
.boot-corner.tl { left: 26px; top: 26px; border-right: none; border-bottom: none; }
.boot-corner.tr { right: 26px; top: 26px; border-left: none; border-bottom: none; }
.boot-corner.bl { left: 26px; bottom: 26px; border-right: none; border-top: none; }
.boot-corner.br { right: 26px; bottom: 26px; border-left: none; border-top: none; }

.boot-skip {
  position: absolute;
  right: 30px; bottom: 30px;
  font-size: 12px;
  color: rgb(var(--scr-text-3-rgb));
  letter-spacing: 1px;
}

/* ---------- 离场：从中心向两侧拉开 ---------- */
.is-leaving {
  animation: bootOut .6s cubic-bezier(.6, 0, .3, 1) both;
  pointer-events: none;
}

@keyframes bootIn { from { opacity: 0; } to { opacity: 1; } }
@keyframes bootOut {
  0% { opacity: 1; clip-path: inset(0 0 0 0); }
  40% { opacity: 1; clip-path: inset(0 46% 0 46%); }
  100% { opacity: 0; clip-path: inset(0 50% 0 50%); transform: scale(1.06); }
}
@keyframes bootGrid { to { transform: translate(52px, 52px); } }
@keyframes hudSpin { to { transform: rotate(360deg); } }
@keyframes corePulse {
  0%, 100% { opacity: 1; transform: scale(1); }
  50% { opacity: .4; transform: scale(.7); }
}
@keyframes charIn {
  from { opacity: 0; transform: translateY(14px); filter: blur(6px); }
  to { opacity: 1; transform: translateY(0); filter: blur(0); }
}
@keyframes subIn { from { opacity: 0; letter-spacing: 12px; } to { opacity: 1; letter-spacing: 5px; } }
@keyframes cornerIn {
  from { opacity: 0; transform: scale(.4); }
  to { opacity: 1; transform: scale(1); }
}

@media (prefers-reduced-motion: reduce) {
  .boot-grid, .hud-ring, .hud-scan, .hud-core { animation: none; }
}
</style>
