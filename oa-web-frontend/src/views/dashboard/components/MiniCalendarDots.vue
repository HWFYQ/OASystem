<template>
  <div class="mini-dots" :style="{ '--c': color }" aria-hidden="true">
    <span
      v-for="(cell, index) in dots"
      :key="index"
      class="dot"
      :class="cell === 1 ? 'dot--ok' : cell === 2 ? 'dot--abnormal' : 'dot--idle'"
      :style="{ animationDelay: `${index * 55}ms` }"
    />
    <i class="scan" />
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  /** 后端返回的当月逐日状态：0=未打卡 1=正常 2=异常 */
  cells: { type: Array, default: () => [] },
  color: { type: String, default: '#18aa8a' }
})

const dots = computed(() => props.cells)
</script>

<style scoped lang="scss">
.mini-dots {
  position: relative;
  display: grid;
  grid-template-columns: repeat(7, 6px);
  gap: 4px;
  padding: 2px 0;
}
.dot { width: 6px; height: 6px; border-radius: 2px; background: #e7ecf5; }
.dot--ok { background: var(--c); animation: dot-pulse 2.3s ease-in-out infinite; }
.dot--abnormal { background: #f2a33a; animation: dot-pulse 2.3s ease-in-out infinite; }
.dot--idle { animation: dot-fade 3.6s ease-in-out infinite; }
.scan {
  position: absolute;
  top: -7px;
  bottom: -7px;
  left: -14px;
  width: 15px;
  background: linear-gradient(90deg, transparent, rgba(255, 255, 255, .85), transparent);
  filter: blur(1px);
  animation: dot-scan 3.8s ease-in-out infinite;
}

@keyframes dot-pulse {
  0%, 100% { opacity: .45; transform: scale(.86); }
  45% { opacity: 1; transform: scale(1.14); }
}
@keyframes dot-fade {
  0%, 100% { opacity: .3; }
  50% { opacity: .65; }
}
@keyframes dot-scan {
  0% { left: -14px; opacity: 0; }
  18% { opacity: 1; }
  78% { opacity: 1; }
  100% { left: 66px; opacity: 0; }
}
</style>
