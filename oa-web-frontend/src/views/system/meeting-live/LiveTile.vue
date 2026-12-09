<template>
  <div
    class="tile"
    :class="{ self: tile.isSelf, mirror, focus: tile.focus, speaking: tile.speaking }"
    @click="$emit('pick', tile)"
  >
    <video ref="videoRef" autoplay playsinline :muted="tile.isSelf" />
    <span class="tile-name">
      {{ tile.name }}{{ tile.isSelf ? '（我）' : '' }}{{ tile.isHostPeer ? ' · 主持人' : '' }}
    </span>
    <span class="tile-flags">
      <el-icon v-if="tile.muted" class="flag off"><Mute /></el-icon>
      <el-icon v-if="tile.camOff" class="flag off"><VideoCamera /></el-icon>
      <el-icon v-if="tile.sharing" class="flag on"><Monitor /></el-icon>
    </span>
    <el-tooltip v-if="tile.quality != null" :content="tile.netText" placement="top">
      <span class="tile-net" :class="`q${tile.quality}`"><i /><i /><i /></span>
    </el-tooltip>
    <div v-if="!tile.stream" class="tile-placeholder">连接中…</div>
    <div v-else-if="tile.camOff && !tile.sharing" class="tile-placeholder">摄像头已关闭</div>
  </div>
</template>

<script setup>
import { ref, computed, watchEffect } from 'vue'
import { Mute, VideoCamera, Monitor } from '@element-plus/icons-vue'

const props = defineProps({
  /** { id, name, isSelf, isHostPeer, stream, muted, camOff, sharing, focus } */
  tile: { type: Object, required: true }
})
defineEmits(['pick'])

const videoRef = ref(null)
// stream 变化（远端接通、共享屏幕切换）或元素重新挂载时都要重新挂流
watchEffect(() => {
  const el = videoRef.value
  if (!el) return
  const stream = props.tile.stream || null
  if (el.srcObject !== stream) el.srcObject = stream
  // autoplay 属性偶发不生效（焦点切换重建元素后），挂流后主动拉起播放
  if (stream) el.play?.().catch(() => { /* 等用户交互后重试 */ })
})

// 自己的摄像头画面镜像（自拍直觉）；共享屏幕时不能镜像，否则文字是反的
const mirror = computed(() => !!props.tile.isSelf && !props.tile.sharing)
</script>

<style scoped lang="scss">
.tile {
  position: relative; aspect-ratio: 16 / 9; overflow: hidden; cursor: pointer;
  border: 1px solid var(--oa-border); border-radius: 10px; background: #06101f;
  transition: border-color .15s, box-shadow .15s;
}
.tile:hover { border-color: var(--oa-primary); }
.tile.focus { border-color: var(--oa-primary); box-shadow: 0 0 0 2px rgba(59, 130, 246, .35); }
/* 谁在说话给谁加绿框，扫一眼就知道发言的人 */
.tile.speaking { border-color: #4ade80; box-shadow: 0 0 0 2px rgba(74, 222, 128, .45); }
.tile video { width: 100%; height: 100%; object-fit: cover; display: block; }
.tile.mirror video { transform: scaleX(-1); }
.tile-name {
  position: absolute; left: 8px; bottom: 8px;
  padding: 2px 8px; border-radius: 4px; font-size: 12px; color: #fff;
  background: rgba(0, 0, 0, .52);
}
.tile-flags { position: absolute; right: 8px; bottom: 8px; display: flex; gap: 6px; }
/* 网络质量：三格信号，绿=优 黄=良 橙=中 红=差 */
.tile-net { position: absolute; right: 8px; top: 8px; display: flex; align-items: flex-end; gap: 2px; height: 14px; }
.tile-net i { width: 3px; background: rgba(255, 255, 255, .28); border-radius: 1px; }
.tile-net i:nth-child(1) { height: 6px; }
.tile-net i:nth-child(2) { height: 10px; }
.tile-net i:nth-child(3) { height: 14px; }
.tile-net.q3 i { background: #4ade80; }
.tile-net.q2 i:nth-child(-n+2) { background: #facc15; }
.tile-net.q1 i:nth-child(1) { background: #fb923c; }
.tile-net.q0 i:nth-child(1) { background: #f87171; }
.flag { font-size: 15px; color: #fff; }
.flag.off { color: #f87171; }
.flag.on { color: #4ade80; }
.tile-placeholder {
  position: absolute; inset: 0; display: flex; align-items: center; justify-content: center;
  font-size: 13px; color: var(--oa-muted); background: #06101f;
}
</style>
