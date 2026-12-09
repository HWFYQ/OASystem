<template>
  <div class="mini-ticks" :style="{ '--c': color }" aria-hidden="true">
    <svg viewBox="0 0 120 74">
      <path class="track" d="M14 60 A46 46 0 0 1 106 60" />
      <!-- 刻度点：从中间向两侧按覆盖率点亮，同时整排走一道"流光"（0% 时也在跑） -->
      <circle
        v-for="tick in ticks"
        :key="tick.order"
        class="tick"
        :class="{ on: tick.on }"
        :cx="tick.x"
        :cy="tick.y"
        r="2.6"
        :style="{ '--i': tick.order }"
      />
    </svg>
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  /** 后端算好的覆盖率 0~1 */
  ratio: { type: Number, default: 0 },
  color: { type: String, default: '#2878f0' }
})

/** 弧上说刻度点个数：太多在小尺寸下发糊，20 个刚好能"读"出覆盖率 */
const TICK_COUNT = 20
const CENTER_X = 60
const CENTER_Y = 60
const RADIUS = 46

const safeRatio = computed(() => Math.min(1, Math.max(0, Number(props.ratio) || 0)))

/** 只做"比例 -> 坐标"的视觉换算；覆盖率结论本身来自后端 */
const ticks = computed(() => {
  const list = []
  for (let index = 0; index < TICK_COUNT; index++) {
    const progress = index / (TICK_COUNT - 1)
    const angle = Math.PI - progress * Math.PI
    list.push({
      order: index,
      x: (CENTER_X + Math.cos(angle) * RADIUS).toFixed(2),
      y: (CENTER_Y - Math.sin(angle) * RADIUS).toFixed(2),
      // 点亮个数按四舍五入，1% 也能亮起第一颗
      on: index < Math.round(safeRatio.value * TICK_COUNT)
    })
  }
  return list
})
</script>

<style scoped lang="scss">
.mini-ticks { position: relative; width: 64px; height: 44px; flex: 0 0 auto; }
.mini-ticks svg { display: block; width: 100%; height: 100%; overflow: visible; }

.track {
  fill: none;
  stroke: var(--mini-track, #e8eef8);
  stroke-width: 5;
  stroke-linecap: round;
}

.tick {
  fill: var(--mini-track, #dde6f3);
  transform-box: fill-box;
  transform-origin: center;
  /* 流光：逐点错峰提亮，视觉上是一道光沿弧滑行 */
  animation: tick-flow 2.9s ease-in-out infinite;
  animation-delay: calc(var(--i) * 105ms);
}
.tick.on { fill: var(--c); }

@keyframes tick-flow {
  0%, 100% { opacity: .34; transform: scale(.86); }
  42% { opacity: 1; transform: scale(1.16); }
}

.value {
  position: absolute;
  left: 50%;
  top: 60%;
  transform: translateX(-50%);
  color: var(--mini-value, #223154);
  font-size: 16px;
  font-weight: 700;
  letter-spacing: -.3px;
  font-variant-numeric: tabular-nums;
}
.value i { margin-left: 1px; color: var(--mini-value-unit, #8b98ae); font-size: 10px; font-style: normal; }

@media (prefers-reduced-motion: reduce) {
  .tick { animation: none !important; opacity: 1; transform: none; }
}
</style>
