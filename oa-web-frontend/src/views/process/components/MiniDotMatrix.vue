<!--
  迷你点阵图（流程看板卡片右上角的装饰性指标）
  用途：把「近 7 天每日数量」画成 7 列 × 3 格的点阵，数值越大点得越高，一眼看出趋势强弱。
  纯展示组件：不取数、不判断业务，values 由父页面从接口结果里取好再传进来。
-->
<template>
  <!-- aria-hidden：纯装饰图形，对读屏软件隐藏，真实数字由卡片文字给出 -->
  <div class="mini-matrix" :style="{ '--c': color }" aria-hidden="true">
    <!-- 每个 cell 用 gridColumn/gridRow 定位到固定格子，--i 控制入场动画的错峰延迟 -->
    <span
      v-for="cell in cells"
      :key="`${cell.column}-${cell.row}`"
      class="cell"
      :class="{ on: cell.on }"
      :style="{ gridColumn: cell.column, gridRow: cell.row, '--i': cell.order }"
    />
    <!-- 扫描柔光条：点阵全暗时也在反复扫，表示"数据源在等" -->
    <span class="scan" />
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  /** 近 7 天每日数量，每列从底部向上点亮，最多 3 格 */
  values: { type: Array, default: () => [] },
  color: { type: String, default: '#7465d6' }
})

// 每列最多 3 格：数量 1 → 亮 1 格，3 及以上 → 整列全亮
const LEVELS = 3

/* 生成 7×3 共 21 个格子：column 对应第几天，row 从下往上编号（第 3 行最靠底），
   on 决定是否点亮，order 决定动画先后（从左到右、从下到上依次亮起） */
const cells = computed(() => {
  const result = []
  for (let column = 0; column < 7; column++) {
    // 后端没给或给了非数字都按 0 处理，避免 NaN 让整列不亮
    const value = Number(props.values[column]) || 0
    for (let level = 0; level < LEVELS; level++) {
      result.push({
        column: column + 1,
        // 第 3 行在最下方：数量从下往上堆叠
        row: LEVELS - level,
        on: value > level,
        order: column * LEVELS + level
      })
    }
  }
  return result
})
</script>

<style scoped lang="scss">
.mini-matrix {
  position: relative;
  display: grid;
  grid-template-columns: repeat(7, 8px);
  grid-template-rows: repeat(3, 8px);
  gap: 4px;
  width: 80px;
  height: 32px;
  flex: 0 0 auto;
  overflow: hidden;
}
.cell {
  border-radius: 2.5px;
  background: var(--mini-cell, #eef2f8);
  transform-origin: center;
  animation: dot-in .52s cubic-bezier(.34, 1.3, .64, 1) both;
  animation-delay: calc(var(--i) * 22ms);
}
.cell.on {
  background: var(--c);
  box-shadow: 0 0 6px color-mix(in srgb, var(--c) 40%, transparent);
}
@keyframes dot-in {
  from { opacity: 0; transform: scale(.3); }
  to { opacity: 1; transform: scale(1); }
}

.scan {
  position: absolute;
  top: -2px;
  bottom: -2px;
  left: 0;
  width: 20px;
  background: linear-gradient(90deg, transparent, color-mix(in srgb, var(--c) 30%, transparent), transparent);
  pointer-events: none;
  animation: matrix-scan 3.1s ease-in-out infinite;
  animation-delay: .9s;
}
@keyframes matrix-scan {
  0% { transform: translateX(-22px); opacity: 0; }
  14% { opacity: 1; }
  86% { opacity: 1; }
  100% { transform: translateX(82px); opacity: 0; }
}

@media (prefers-reduced-motion: reduce) {
  .cell, .scan { animation: none !important; }
  .scan { display: none; }
}
</style>
