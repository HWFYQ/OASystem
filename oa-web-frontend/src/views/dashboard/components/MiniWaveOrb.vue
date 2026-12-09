<template>
  <div class="mini-orb" :style="{ '--c': color }" aria-hidden="true">
    <svg class="orb-ring" viewBox="0 0 100 100">
      <circle class="ring-track" cx="50" cy="50" r="46" />
      <circle class="ring-value" cx="50" cy="50" r="46" :stroke-dasharray="`${arcLength} 289`" />
    </svg>
    <div class="orb-body">
      <div class="orb-fill" :style="{ height: `${fillHeight}%` }">
        <svg class="wave wave-a" viewBox="0 0 200 20" preserveAspectRatio="none">
          <path d="M0 10 Q 25 0 50 10 T 100 10 T 150 10 T 200 10 V 20 H 0 Z" />
        </svg>
        <svg class="wave wave-b" viewBox="0 0 200 20" preserveAspectRatio="none">
          <path d="M0 10 Q 25 0 50 10 T 100 10 T 150 10 T 200 10 V 20 H 0 Z" />
        </svg>
      </div>
    </div>
    <span class="orb-value">{{ value }}</span>
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  /** 后端算好的占比 0~1：决定液位高度与圆环弧长 */
  ratio: { type: Number, default: 0 },
  /** 实际数值（在岗人数），球心直接展示 */
  value: { type: Number, default: 0 },
  color: { type: String, default: '#2878f0' }
})

const safeRatio = computed(() => Math.min(1, Math.max(0, Number(props.ratio) || 0)))
// 液面做线性压缩（14%~80%）：占满 100% 时波浪会被球体裁掉，图表就变成静止的纯色圆
const fillHeight = computed(() => 14 + safeRatio.value * 66)
// 圆环周长 2πr（r=46）
const arcLength = computed(() => 289 * safeRatio.value)
</script>

<style scoped lang="scss">
.mini-orb { position: relative; width: 64px; height: 64px; flex: 0 0 auto; }
.orb-ring { position: absolute; inset: 0; transform: rotate(-90deg); }
.ring-track { fill: none; stroke: var(--c); stroke-width: 4; opacity: .14; }
.ring-value { fill: none; stroke: var(--c); stroke-width: 4; stroke-linecap: round; filter: drop-shadow(0 0 3px var(--c)); transition: stroke-dasharray .9s cubic-bezier(.22, .68, .36, 1); }
.orb-body { position: absolute; inset: 7px; overflow: hidden; border-radius: 50%; background: #eef3fb; }
.orb-fill { position: absolute; left: 0; right: 0; bottom: 0; height: 0; background: linear-gradient(180deg, var(--c), rgba(255, 255, 255, .1)); opacity: .7; transition: height 1.1s cubic-bezier(.22, .68, .36, 1); }
.wave { position: absolute; left: 0; top: -7px; width: 200%; height: 12px; fill: #fff; }
.wave-a { opacity: .55; animation: orb-flow 4.2s linear infinite; }
.wave-b { opacity: .3; animation: orb-flow 6.8s linear infinite -2.2s; }
.orb-value { position: absolute; inset: 0; z-index: 1; display: grid; place-items: center; color: #16305c; font-size: 16px; font-weight: 700; letter-spacing: -.3px; text-shadow: 0 0 7px rgba(255, 255, 255, .98), 0 0 3px rgba(255, 255, 255, .95); }

.mini-orb::after { content: ''; position: absolute; inset: 0; border-radius: 50%; box-shadow: inset 0 -7px 12px rgba(255, 255, 255, .5), inset 0 7px 14px rgba(15, 42, 105, .14); animation: orb-breathe 3.4s ease-in-out infinite; pointer-events: none; }

@keyframes orb-flow {
  from { transform: translateX(0); }
  to { transform: translateX(-50%); }
}
@keyframes orb-breathe {
  0%, 100% { opacity: .65; }
  50% { opacity: 1; }
}
</style>
