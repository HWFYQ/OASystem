<template>
  <div class="panel-title">
    <span class="pt-mark" />
    <h2>{{ title }}</h2>
    <span v-if="sub" class="pt-sub">{{ sub }}</span>
  </div>
</template>

<script setup>
defineProps({
  title: { type: String, required: true },
  sub: { type: String, default: '' }
})
</script>

<style scoped lang="scss">
.panel-title {
  position: relative; flex: 0 0 auto; display: flex; align-items: center; gap: 8px;
  padding: 2px 0 8px; border-bottom: 1px solid rgba(56, 182, 255, .16);
}
.panel-title::after {
  content: ''; position: absolute; left: 0; bottom: -1px; width: 96px; height: 2px; border-radius: 2px;
  background: linear-gradient(90deg, #38b6ff, rgba(56, 182, 255, 0));
}
.pt-mark {
  width: 4px; height: 14px; border-radius: 2px;
  background: linear-gradient(180deg, #9ceaff, #1e80ff);
  box-shadow: 0 0 8px rgba(56, 182, 255, .9);
}
.panel-title h2 { margin: 0; font-size: 15px; font-weight: 600; color: #eaf4ff; letter-spacing: .6px; }
.pt-sub { margin-left: auto; font-size: 11px; color: #5f88b8; letter-spacing: .6px; }
</style>
