<template>
  <div class="runner" :style="{ '--c': color, '--dur': duration + 's' }" aria-hidden="true">
    <span class="rail"></span>
    <span class="progress" :style="{ width: Math.round(safeRatio * 100) + '%' }"></span>
    <span class="comet"><i class="tail"></i></span>
    <span class="mark end"></span>
  </div>
</template>

<script setup>
import { computed } from 'vue'

/**
 * 跑道彗星：光点带拖尾沿跑道冲刺，ratio 越高跑得越快，
 * 轨道下的进度衬底同步填充。与趋势线（静态虚线）、电量格形态不同。
 */
const props = defineProps({
  ratio: { type: Number, default: 0 },
  color: { type: String, default: '#06b6d4' }
})

const safeRatio = computed(() => Math.min(1, Math.max(0, Number(props.ratio) || 0)))
const duration = computed(() => (4.6 - safeRatio.value * 3).toFixed(2))
</script>

<style scoped>
.runner { position: relative; width: 84px; height: 44px; flex: 0 0 auto; }
.rail { position: absolute; left: 0; right: 0; top: 26px; height: 3px; border-radius: 2px; background: #e8eef8; }
.progress {
  position: absolute; left: 0; top: 26px; height: 3px; border-radius: 2px;
  background: linear-gradient(90deg, transparent, var(--c));
  opacity: .45;
  transition: width 1s cubic-bezier(.22, .68, .36, 1);
}
.mark.end { position: absolute; right: 0; top: 24px; width: 7px; height: 7px; border-radius: 50%; background: #e8eef8; }
.comet { position: absolute; top: 22px; left: 6%; width: 10px; height: 10px; border-radius: 50%; background: var(--c); box-shadow: 0 0 8px var(--c); animation: comet-run var(--dur) cubic-bezier(.45, .05, .55, .95) infinite alternate; }
.tail { position: absolute; right: 7px; top: 50%; width: 26px; height: 3px; border-radius: 2px; background: linear-gradient(90deg, transparent, var(--c)); opacity: .5; }
@keyframes comet-run {
  from { left: 6%; }
  to { left: 90%; }
}
@media (prefers-reduced-motion: reduce) {
  .comet { animation: none; left: calc(6% + (90% - 6%) * 0.5); }
}
</style>
