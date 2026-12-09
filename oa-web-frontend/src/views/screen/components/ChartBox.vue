<template>
  <div class="chart-box">
    <template v-if="!empty">
      <slot />
    </template>
    <p v-else class="chart-empty">暂无数据</p>
  </div>
</template>

<script setup>
defineProps({
  empty: { type: Boolean, default: false }
})
</script>

<style scoped lang="scss">
.chart-box { position: relative; flex: 1 1 auto; min-height: 0; }
.chart-box > * { width: 100%; height: 100%; }
.chart-empty {
  position: absolute; inset: 0; margin: 0; display: grid; place-items: center;
  color: #7fa5cf; font-size: 13px;
}
</style>
