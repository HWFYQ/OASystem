<template>
  <div class="mini-ring" :style="{ '--c': color }" aria-hidden="true">
    <span class="sweep" />
    <svg viewBox="0 0 100 100">
      <circle class="track" cx="50" cy="50" r="38" />
      <circle class="value" cx="50" cy="50" r="38" :stroke-dasharray="`${arcLength} 238.8`" />
    </svg>
    <span class="orbit" />
    <b class="percent">{{ percent }}<i>%</i></b>
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  /** 后端算好的完成率 0~1 */
  ratio: { type: Number, default: 0 },
  color: { type: String, default: '#e79a24' }
})

const safeRatio = computed(() => Math.min(1, Math.max(0, Number(props.ratio) || 0)))
const percent = computed(() => Math.round(safeRatio.value * 100))
// 圆环周长 2πr（r=38）
const arcLength = computed(() => 238.8 * safeRatio.value)
</script>

<style scoped lang="scss">
.mini-ring { position: relative; display: grid; place-items: center; width: 62px; height: 62px; flex: 0 0 auto; }
.mini-ring svg { position: absolute; inset: 0; transform: rotate(-90deg); }
.track { fill: none; stroke: #e8eef8; stroke-width: 6; }
.value { fill: none; stroke: var(--c); stroke-width: 6; stroke-linecap: round; filter: drop-shadow(0 0 4px var(--c)); transition: stroke-dasharray 1s cubic-bezier(.22, .68, .36, 1); }
.sweep {
  position: absolute;
  inset: 4px;
  border-radius: 50%;
  background: conic-gradient(from 0deg, transparent 0 62%, var(--c) 100%);
  opacity: .2;
  animation: ring-spin 3.6s linear infinite;
}
.orbit { width: 5px; height: 5px; border-radius: 50%; background: var(--c); box-shadow: 0 0 7px var(--c); animation: ring-orbit 3.6s linear infinite; }
.percent { position: relative; color: #223154; font-size: 14px; font-weight: 700; letter-spacing: -.2px; }
.percent i { margin-left: 1px; font-size: 9px; font-style: normal; color: #8b98ae; }

@keyframes ring-spin {
  to { transform: rotate(360deg); }
}
@keyframes ring-orbit {
  from { transform: rotate(0deg) translateY(-31px); }
  to { transform: rotate(360deg) translateY(-31px); }
}
</style>
