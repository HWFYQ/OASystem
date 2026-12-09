<template>
  <div class="mini-ping" :style="{ '--c': color, '--pace': pace }" aria-hidden="true">
    <svg viewBox="0 0 64 64">
      <!-- 三层波环由内向外扩散，像雷达点头：校验越活跃，脉冲越急 -->
      <circle v-for="wave in 3" :key="wave" class="wave" cx="32" cy="32" r="21" :style="{ '--w': wave }" />
      <circle class="core" cx="32" cy="32" r="4.2" />
    </svg>
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  /** 后端算好的通过率 0~1 */
  ratio: { type: Number, default: 0 },
  color: { type: String, default: '#12a37f' }
})

const safeRatio = computed(() => Math.min(1, Math.max(0, Number(props.ratio) || 0)))
// 通过率越高，脉冲越沉稳（1.9s ~ 1.1s）；为 0 时也保持匀速脉冲，图表不能"死"
const pace = computed(() => safeRatio.value > 0 ? `${(1.9 - safeRatio.value * 0.8).toFixed(2)}s` : '1.9s')
</script>

<style scoped lang="scss">
.mini-ping { position: relative; display: grid; place-items: center; width: 50px; height: 50px; flex: 0 0 auto; }
.mini-ping svg { position: absolute; inset: 0; width: 100%; height: 100%; }

.wave {
  fill: none;
  stroke: var(--c);
  stroke-width: 2.2;
  transform-box: fill-box;
  transform-origin: center;
  animation: ping-out var(--pace) cubic-bezier(.2, .7, .3, 1) infinite;
  animation-delay: calc((var(--w) - 1) * var(--pace) / 3);
}

@keyframes ping-out {
  0% { transform: scale(.34); opacity: 0; }
  18% { opacity: .85; }
  100% { transform: scale(1); opacity: 0; }
}

.core {
  fill: var(--c);
  transform-box: fill-box;
  transform-origin: center;
  filter: drop-shadow(0 0 5px color-mix(in srgb, var(--c) 55%, transparent));
  animation: core-beat var(--pace) ease-in-out infinite;
}
@keyframes core-beat {
  0%, 100% { transform: scale(.86); }
  50% { transform: scale(1.12); }
}

@media (prefers-reduced-motion: reduce) {
  .wave { animation: none !important; opacity: .35; transform: scale(1); }
  .core { animation: none !important; }
}
</style>
