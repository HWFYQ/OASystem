<!--
  迷你双环占比图（流程看板卡片上的装饰性指标）
  用途：外环 = 已办占比（绿），内环 = 待办占比（黄），圆心显示办结百分比。
  两环用同一分母（已办 + 待办）对比，避免各自按自身量程显得比例失真。
-->
<template>
  <!-- --c / --c-pending 分别是已办与待办的主色，由父页面传入 -->
  <div class="mini-rings" :style="{ '--c': color, '--c-pending': pendingColor }" aria-hidden="true">
    <svg viewBox="0 0 64 64">
      <!-- 两条底轨：先画灰圈，再叠进度圈，形成"槽 + 填充"效果 -->
      <circle class="track" cx="32" cy="32" r="24" />
      <circle class="track" cx="32" cy="32" r="15" />
      <circle
        v-for="(ring, index) in rings"
        :key="index"
        class="value"
        :class="index === 0 ? 'is-done' : 'is-pending'"
        cx="32"
        cy="32"
        :r="ring.radius"
        :style="{ '--len': ring.length, '--circ': ring.circumference, '--i': index }"
      />
      <!-- 外环常驻环绕光段：0 值也一直在走 -->
      <circle class="orbit" cx="32" cy="32" r="24" pathLength="100" />
    </svg>
    <b class="ratio">{{ percent }}<i>%</i></b>
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  /** 已办审批数 */
  done: { type: Number, default: 0 },
  /** 待我审批数 */
  pending: { type: Number, default: 0 },
  color: { type: String, default: '#12a37f' },
  pendingColor: { type: String, default: '#e79a24' }
})

// 外环 = 已办占比，内环 = 待办占比，同量程对比，避免两个环各说各话
/* 共同分母，最小取 1：全是 0 时不会出现除以 0；
   circumference 是两个半径对应的周长（2πr），length 是本次要画的弧长 */
const total = computed(() => Math.max(1, (Number(props.done) || 0) + (Number(props.pending) || 0)))
const rings = computed(() => {
  const done = Number(props.done) || 0
  const pending = Number(props.pending) || 0
  return [
    // 外环 r=24 → 周长 150.8；内环 r=15 → 周长 94.2
    { radius: 24, circumference: 150.8, length: (150.8 * done / total.value).toFixed(2), color: props.color },
    { radius: 15, circumference: 94.2, length: (94.2 * pending / total.value).toFixed(2), color: props.pendingColor }
  ]
})
// 圆心百分比只表示办结率（已办 / 总数），四舍五入取整
const percent = computed(() => Math.round((Number(props.done) || 0) / total.value * 100))
</script>

<style scoped lang="scss">
.mini-rings { position: relative; width: 76px; height: 76px; flex: 0 0 auto; display: grid; place-items: center; }
.mini-rings svg { position: absolute; inset: 0; width: 100%; height: 100%; transform: rotate(-90deg); }
.track { fill: none; stroke: var(--mini-track, #eef2f8); stroke-width: 6; }
.value {
  fill: none;
  stroke-width: 6;
  stroke-linecap: round;
  filter: drop-shadow(0 0 3px color-mix(in srgb, var(--c) 32%, transparent));
  animation: ring-draw .95s cubic-bezier(.22, .68, .36, 1) both;
  animation-delay: calc(var(--i) * 130ms + .12s);
}
.value.is-done { stroke: var(--c); }
.value.is-pending { stroke: var(--c-pending, #e79a24); }
@keyframes ring-draw {
  from { stroke-dasharray: 0 var(--circ); }
  to { stroke-dasharray: var(--len) var(--circ); }
}
.orbit {
  fill: none;
  stroke: color-mix(in srgb, var(--c) 55%, #fff);
  stroke-width: 3.4;
  stroke-linecap: round;
  stroke-dasharray: 8 100;
  animation: ring-orbit 3.6s linear infinite;
  animation-delay: .9s;
}
@keyframes ring-orbit {
  from { stroke-dashoffset: 0; }
  to { stroke-dashoffset: -108; }
}
.ratio { position: relative; color: var(--mini-value, #223154); font-size: 15px; font-weight: 700; letter-spacing: -.3px; font-variant-numeric: tabular-nums; }
.ratio i { margin-left: 1px; color: var(--mini-value-unit, #8b98ae); font-size: 10px; font-style: normal; }

@media (prefers-reduced-motion: reduce) {
  .value, .orbit { animation: none !important; }
  .value { stroke-dasharray: var(--len) var(--circ); }
  .orbit { display: none; }
}
</style>
