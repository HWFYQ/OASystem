<!--
  迷你趋势折线（流程看板卡片上的装饰性指标）
  用途：把「近 7 天每日数量」画成平滑折线 + 渐变面积 + 峰值点，无数据时退化成流动虚线。
  preserveAspectRatio="none"：允许随卡片拉伸，小尺寸下优先保证走势形状。
  纯展示组件：values 由父页面从接口结果里取好传入。
-->
<template>
  <div class="mini-trend" :style="{ '--c': color }" aria-hidden="true">
    <svg viewBox="0 0 120 60" preserveAspectRatio="none">
      <!-- defs：渐变填充色 + 揭示动画用的裁切矩形（id 带随机后缀，同页多实例不冲突） -->
      <defs>
        <linearGradient :id="areaId" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" :stop-color="color" stop-opacity=".36" />
          <stop offset="100%" :stop-color="color" stop-opacity="0" />
        </linearGradient>
        <clipPath :id="clipId">
          <rect class="reveal" x="0" y="0" width="120" height="60" />
        </clipPath>
      </defs>

      <g :clip-path="`url(#${clipId})`">
        <path v-if="!flat" class="area" :d="areaPath" :fill="`url(#${areaId})`" />
        <!-- 无数据时线退化为虚线基线并持续流动，避免出现一条"死线" -->
        <path class="line" :class="{ 'is-idle': flat }" :d="linePath" />

        <!-- 有数据：亮色光段沿折线循环滑行；无数据：光点沿基线来回巡游 -->
        <template v-if="!flat">
          <path class="stream" :d="linePath" pathLength="100" />
          <path class="stream stream--late" :d="linePath" pathLength="100" />
        </template>
        <circle v-else class="spark" cx="0" :cy="baselineY" r="3.6" />
      </g>

      <circle v-if="peak && !flat" class="peak" :cx="peak.x" :cy="peak.y" r="3.2" />
    </svg>
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  /** 近 7 天每日数量 */
  values: { type: Array, default: () => [] },
  color: { type: String, default: '#2f7ff0' }
})

// 渐变与裁切 id 加随机后缀，避免同一页面渲染多个实例时 id 撞车互相覆盖
const uid = Math.random().toString(36).slice(2, 8)
const areaId = `trend-area-${uid}`
const clipId = `trend-clip-${uid}`

// 画布尺寸与内边距：PAD 留白防止峰值点被裁掉
const WIDTH = 120
const HEIGHT = 60
const PAD = 6

// 数据归一：非数字一律当 0；全 0 时标记 flat，走"流动虚线"的空态表现
const series = computed(() => props.values.map(value => Number(value) || 0))
const flat = computed(() => series.value.every(value => value === 0))
// 基线 y 坐标：虚线/光点空态就画在这个高度上
const baselineY = HEIGHT - PAD

/* 把数值换算成坐标：x 按等分插值，y 按「当前值 / 最大值」反比例映射（数值越大越靠上）；
   max 至少为 1，避免全 0 或空数组算出 NaN */
const points = computed(() => {
  const list = series.value
  const max = Math.max(...list, 1)
  // 只有一个点时 stepX 取 0，让它落在左边距上而不是除零
  const stepX = list.length > 1 ? (WIDTH - PAD * 2) / (list.length - 1) : 0
  return list.map((value, index) => ({
    x: PAD + index * stepX,
    y: HEIGHT - PAD - (value / max) * (HEIGHT - PAD * 2)
  }))
})

/** 三次贝塞尔中点法：小尺寸下比直线折角顺滑，也不需要额外依赖 */
function smooth(pointsList) {
  if (pointsList.length < 2) return ''
  let path = `M${pointsList[0].x.toFixed(1)} ${pointsList[0].y.toFixed(1)}`
  for (let i = 1; i < pointsList.length; i++) {
    const prev = pointsList[i - 1]
    const cur = pointsList[i]
    const midX = (prev.x + cur.x) / 2
    path += ` C${midX.toFixed(1)} ${prev.y.toFixed(1)} ${midX.toFixed(1)} ${cur.y.toFixed(1)} ${cur.x.toFixed(1)} ${cur.y.toFixed(1)}`
  }
  return path
}

// 折线路径与面积路径：面积 = 折线 + 右下角 + 左下角闭合，形成渐变填充区
const linePath = computed(() => smooth(points.value))
const areaPath = computed(() => {
  const list = points.value
  if (list.length < 2) return ''
  const last = list[list.length - 1]
  const first = list[0]
  return `${linePath.value} L${last.x.toFixed(1)} ${HEIGHT} L${first.x.toFixed(1)} ${HEIGHT} Z`
})
// 峰值点：取最大值所在下标对应的坐标（indexOf 取第一个最大值，重复峰值只标最左那个）
const peak = computed(() => {
  const list = points.value
  if (!list.length) return null
  const max = Math.max(...series.value)
  const index = series.value.indexOf(max)
  return index >= 0 ? list[index] : null
})
</script>

<style scoped lang="scss">
.mini-trend { width: 112px; height: 56px; flex: 0 0 auto; }
.mini-trend svg { display: block; width: 100%; height: 100%; overflow: visible; }

.reveal { transform-box: fill-box; transform-origin: left center; animation: reveal-x .92s cubic-bezier(.22, .68, .36, 1) both; animation-delay: .12s; }
@keyframes reveal-x {
  from { transform: scaleX(0); }
  to { transform: scaleX(1); }
}

.line { fill: none; stroke: var(--c); stroke-width: 2.6; stroke-linecap: round; stroke-linejoin: round; filter: drop-shadow(0 1px 3px color-mix(in srgb, var(--c) 42%, transparent)); }
.line.is-idle {
  stroke-width: 2.2;
  stroke-dasharray: 5 6;
  opacity: .5;
  animation: idle-flow 1.9s linear infinite;
}
@keyframes idle-flow { to { stroke-dashoffset: -22; } }

.area { stroke: none; }

/* 光段：用 pathLength=100 归一化，不必测量真实路径长度 */
.stream {
  fill: none;
  stroke: #fff;
  stroke-width: 3.6;
  stroke-linecap: round;
  stroke-dasharray: 9 100;
  opacity: .92;
  animation: stream-run 2.8s linear infinite;
  animation-delay: .7s;
}
.stream--late { opacity: .5; animation-delay: 2.1s; }
@keyframes stream-run {
  from { stroke-dashoffset: 0; }
  to { stroke-dashoffset: -109; }
}

.spark {
  fill: var(--c);
  transform-box: view-box;
  filter: drop-shadow(0 0 6px var(--c));
  animation: spark-run 3.2s cubic-bezier(.42, 0, .58, 1) infinite;
}
@keyframes spark-run {
  0% { transform: translateX(6px); opacity: 0; }
  16% { opacity: 1; }
  84% { opacity: 1; }
  100% { transform: translateX(110px); opacity: 0; }
}

.peak { fill: var(--c); transform-box: fill-box; transform-origin: center; animation: peak-pop .42s cubic-bezier(.34, 1.5, .64, 1) both; animation-delay: .92s; }
@keyframes peak-pop {
  from { transform: scale(0); opacity: 0; }
  to { transform: scale(1); opacity: 1; }
}

@media (prefers-reduced-motion: reduce) {
  .reveal, .peak, .stream, .spark { animation: none !important; }
  .reveal { transform: none; }
  .line.is-idle { stroke-dashoffset: 0; }
  .stream, .spark { display: none; }
}
</style>
