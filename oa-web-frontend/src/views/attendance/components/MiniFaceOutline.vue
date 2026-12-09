<template>
  <div class="mini-face" :class="{ 'is-missing': warn }" :style="{ '--c': color, '--pace': pace }" aria-hidden="true">
    <svg viewBox="0 0 64 64">
      <!-- 人脸轮廓：一笔画出（脸型 + 双眼 + 嘴），描边逐段"写"出来 -->
      <path class="outline" pathLength="100" d="M32 6 C45 6 52 15 52 27 C52 34 50 38 47 43 M32 6 C19 6 12 15 12 27 C12 34 14 38 17 43" />
      <path class="outline" pathLength="100" d="M22 27 L27 27 M37 27 L42 27" />
      <path class="outline" pathLength="100" d="M25 40 Q32 45 39 40" />
      <!-- 缺失提醒：轮廓内部的告警十字/斜杠，只做姿态，不与描边抢视线 -->
      <path class="alert" pathLength="100" d="M26 30 L38 42 M38 30 L26 42" />
    </svg>
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  /** 后端算好的缺失占比 0~1：>0 时轮廓进入告警呼吸 */
  ratio: { type: Number, default: 0 },
  /** 是否处于异常态（未录入/需重录），由后端结论字段决定 */
  warn: { type: Boolean, default: false },
  color: { type: String, default: '#dc921d' }
})

const safeRatio = computed(() => Math.min(1, Math.max(0, Number(props.ratio) || 0)))
// 缺失越多，描边呼吸越快（2.6s ~ 1.1s），小尺寸下也能感到"更急"
const pace = computed(() => `${(2.6 - safeRatio.value * 1.5).toFixed(2)}s`)
</script>

<style scoped lang="scss">
.mini-face { width: 46px; height: 46px; flex: 0 0 auto; }
.mini-face svg { display: block; width: 100%; height: 100%; overflow: visible; }

.outline {
  fill: none;
  stroke: var(--c);
  stroke-width: 2.6;
  stroke-linecap: round;
  stroke-linejoin: round;
  filter: drop-shadow(0 0 3px color-mix(in srgb, var(--c) 34%, transparent));
  /* 先"写"出轮廓（描边揭示），再进入呼吸 */
  animation:
    face-draw .95s cubic-bezier(.22, .68, .36, 1) both,
    face-breathe var(--pace) ease-in-out 1s infinite;
}

/* 告警态：轮廓转为虚线，像取景框没对上焦 */
.alert {
  fill: none;
  stroke: var(--c);
  stroke-width: 2.4;
  stroke-linecap: round;
  opacity: 0;
}
.is-missing .outline { stroke-dasharray: 9 7; }
.is-missing .alert { opacity: 1; animation: alert-blink 1.6s ease-in-out infinite; }

@keyframes face-draw {
  from { stroke-dasharray: 0 100; opacity: 0; }
  to { stroke-dasharray: 100 100; opacity: 1; }
}
@keyframes face-breathe {
  0%, 100% { opacity: .55; }
  50% { opacity: 1; }
}
@keyframes alert-blink {
  0%, 100% { opacity: .2; }
  50% { opacity: .95; }
}

@media (prefers-reduced-motion: reduce) {
  .outline, .alert { animation: none !important; }
  .outline { stroke-dasharray: 100 100; opacity: 1; }
  .alert { opacity: .9; }
}
</style>
