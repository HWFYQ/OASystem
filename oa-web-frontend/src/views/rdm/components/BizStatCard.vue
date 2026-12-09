<template>
  <!--
    经营类页面统计卡：与经营看板同一套动效体系。
    错峰上滑入场（--i 控制延迟）+ 常驻柔光漂移 + 悬停光标追随高光
    + CountUpValue 数字滚动 + 右上角迷你动效图 + 12 色调 tone。
    看板 12 卡一排用紧凑版，这里一排 4 卡，用标准尺寸。
  -->
  <div class="stat-card biz-card" :class="[tone, { clickable }]" :style="{ '--i': index }"
       @mousemove="trackGlow" @mouseleave="resetGlow" @click="clickable && emit('activate')">
    <span class="stat-glow" aria-hidden="true"></span>
    <span class="stat-icon"><el-icon><component :is="icon" /></el-icon></span>
    <div class="info">
      <div class="num" :class="numClass">
        <CountUpValue v-if="isNum" :value="numValue" :decimals="decimals" />
        <template v-else>{{ value }}</template>
        <em v-if="unit">{{ unit }}</em>
      </div>
      <div class="title">{{ title }}</div>
      <div class="hint">{{ hint }}</div>
    </div>
    <div v-if="viz" class="stat-viz"><component :is="viz" v-bind="vizProps" /></div>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import CountUpValue from '@/components/CountUpValue.vue'

const props = defineProps({
  /** 卡片标题（原 stat-label 位置） */
  title: { type: String, default: '' },
  /** Number 走滚动动画；String（如 money() 产物）原样显示 */
  value: { type: [Number, String], default: 0 },
  decimals: { type: Number, default: 0 },
  unit: { type: String, default: '' },
  hint: { type: String, default: '' },
  /** 12 色调：is-blue/cyan/purple/green/orange/indigo/teal/red/rose/sky/lime/amber */
  tone: { type: String, default: 'is-blue' },
  icon: { type: [Object, Function], default: null },
  /** 入场错峰序号，第 n 张卡延迟 n*80ms */
  index: { type: Number, default: 0 },
  /** 迷你动效图组件（Mini* 系列），不传则不渲染 */
  viz: { type: [Object, Function], default: null },
  vizProps: { type: Object, default: () => ({}) },
  /** 数值语义色：danger 红 / warn 黄（如超支、告警） */
  numClass: { type: String, default: '' },
  /** 可点击卡（如"生成今日预警"） */
  clickable: { type: Boolean, default: false }
})
const emit = defineEmits(['activate'])

const numValue = computed(() => Number(props.value) || 0)
const isNum = computed(() => typeof props.value === 'number')

/* 光标位置写进 CSS 变量，::after 用它定位高光圆心 */
function trackGlow(event) {
  const target = event.currentTarget
  if (!target) return
  const rect = target.getBoundingClientRect()
  target.style.setProperty('--mx', `${event.clientX - rect.left}px`)
  target.style.setProperty('--my', `${event.clientY - rect.top}px`)
}
function resetGlow(event) {
  event.currentTarget?.style.removeProperty('--mx')
  event.currentTarget?.style.removeProperty('--my')
}
</script>

<style scoped>
.stat-card {
  position: relative; display: flex; align-items: center; gap: 14px;
  min-height: 118px; padding: 18px 20px; overflow: hidden;
  background: var(--oa-surface); border: 1px solid var(--oa-border); border-radius: 10px;
  box-shadow: 0 5px 18px var(--oa-shadow, rgba(33, 56, 93, .035));
  transition: border-color .2s, box-shadow .2s, transform .2s;
  animation: stat-rise .5s cubic-bezier(.22, .68, .36, 1) both;
  animation-delay: calc(var(--i, 0) * 80ms);
}
.stat-card.clickable { cursor: pointer; }
.stat-card.clickable:hover { border-style: dashed; }
.stat-card:hover {
  border-color: color-mix(in srgb, var(--tone) 40%, var(--oa-border));
  box-shadow: 0 8px 22px var(--oa-shadow, rgba(33, 56, 93, .08));
  transform: translateY(-2px);
}
.info, .stat-viz { position: relative; z-index: 1; }

@keyframes stat-rise {
  from { opacity: 0; translate: 0 14px; }
  to { opacity: 1; translate: 0 0; }
}

/* 常驻柔光：不依赖鼠标，用本卡色调持续漂移 + 呼吸 */
.stat-glow { position: absolute; inset: 0; border-radius: inherit; overflow: hidden; pointer-events: none; }
.stat-glow::before {
  content: ''; position: absolute; left: -20%; top: -55%; width: 140%; height: 210%;
  background: radial-gradient(closest-side, color-mix(in srgb, var(--tone) 14%, transparent), transparent 72%);
  animation: glow-drift 7s ease-in-out infinite; animation-delay: calc(var(--i) * 900ms);
  will-change: transform, opacity;
}
@keyframes glow-drift {
  0% { transform: translate3d(-16%, 7%, 0) scale(1); opacity: .8; }
  30% { transform: translate3d(13%, -9%, 0) scale(1.2); opacity: 1; }
  62% { transform: translate3d(17%, 5%, 0) scale(1.05); opacity: .74; }
  100% { transform: translate3d(-16%, 7%, 0) scale(1); opacity: .8; }
}
/* 悬停时再叠一层跟随光标的高光，常驻光由动画自己控制 */
.stat-glow::after {
  content: ''; position: absolute; inset: 0; opacity: 0;
  background: radial-gradient(190px circle at var(--mx, 50%) var(--my, 50%),
              color-mix(in srgb, var(--tone) 18%, transparent), transparent 66%);
  transition: opacity .3s ease;
}
.stat-card:hover .stat-glow::after { opacity: 1; }

.stat-icon {
  position: relative; display: inline-flex; align-items: center; justify-content: center;
  width: 48px; height: 48px; flex: 0 0 48px; border-radius: 8px;
  background: color-mix(in srgb, var(--tone) 14%, var(--oa-surface)); color: var(--tone); font-size: 23px;
}
.stat-card .info { min-width: 0; }
.stat-card .info .num {
  color: var(--oa-text); font-size: 26px; font-weight: 700; line-height: 1.1;
  font-variant-numeric: tabular-nums; transition: color .24s ease;
}
.stat-card .info .num em { margin-left: 2px; font-size: 13px; font-style: normal; font-weight: 600; color: var(--oa-muted); }
.stat-card .info .title { margin-top: 7px; color: var(--oa-muted); font-size: 13px; }
.stat-card .info .hint { margin-top: 3px; color: var(--oa-muted); font-size: 12px; opacity: .85; }
.stat-card:hover .info .num { color: var(--tone); }
.stat-card .info .num.danger { color: #f56c6c !important; }
.stat-card .info .num.warn { color: #e6a23c !important; }

/* 迷你图有两种写法：预留了 --mini-* 变量的走变量（只影响未点亮部分，不破坏点亮逻辑），
   写死深色的用 :deep 覆盖。否则暗色主题下轨道和读数会陷进深色卡片里看不见。 */
.stat-viz {
  position: relative; display: grid; place-items: center; flex: 0 0 auto; margin-left: auto; padding-left: 10px;
  --mini-track: var(--oa-border);
  --mini-cell: var(--oa-border);
  --mini-value: var(--oa-text);
  --mini-value-unit: var(--oa-muted);
  --mini-needle: var(--oa-text);
}
.stat-viz :deep(.pct) { color: var(--oa-text); }
.stat-viz :deep(.pct i) { color: var(--oa-muted); }
.stat-viz :deep(.percent) { color: var(--oa-text); }
.stat-viz :deep(.percent i) { color: var(--oa-muted); }
.stat-viz :deep(.track) { stroke: var(--oa-border); }
.stat-viz :deep(.needle line) { stroke: var(--oa-text); }
.stat-viz :deep(.hub) { fill: var(--oa-text); }
.stat-viz :deep(.rail) { background: var(--oa-border); }
.stat-viz :deep(.mark.end) { background: var(--oa-border); }

/* ---- 12 色调（与经营看板同一套） ---- */
.stat-card.is-blue { --tone: #2878f0; }
.stat-card.is-cyan { --tone: #0ca5c4; }
.stat-card.is-purple { --tone: #7465d6; }
.stat-card.is-green { --tone: #21a881; }
.stat-card.is-orange { --tone: #e8681a; }
.stat-card.is-indigo { --tone: #6366f1; }
.stat-card.is-teal { --tone: #12a37f; }
.stat-card.is-red { --tone: #f56c6c; }
.stat-card.is-rose { --tone: #e0455f; }
.stat-card.is-sky { --tone: #36a3e8; }
.stat-card.is-lime { --tone: #7cb305; }
.stat-card.is-amber { --tone: #e79a24; }

@media (max-width: 768px) { .stat-viz { display: none; } }
@media (prefers-reduced-motion: reduce) {
  /* 只关入场与过渡；常驻柔光降级为静态保留，颜色不该消失 */
  .stat-card { animation: none !important; }
  .stat-card, .info .num { transition: none !important; }
  .stat-glow::before { animation: none; transform: translate3d(-16%, 7%, 0); opacity: .85; }
}
</style>
