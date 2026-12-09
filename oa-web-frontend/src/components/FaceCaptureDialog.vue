<template>
  <el-dialog
    v-model="visible"
    :title="mode === 'enroll' ? '录入人脸' : '人脸打卡'"
    width="520px"
    :close-on-click-modal="false"
    @closed="handleClosed"
  >
    <div class="face-capture">
      <div class="stage">
        <video ref="videoRef" class="video" autoplay muted playsinline />
        <div class="frame" :class="{ ready: qualityOk }" />
        <div v-if="busyText" class="stage-tip">{{ busyText }}</div>
      </div>

      <p class="hint" :class="{ warn: !qualityOk }">{{ hintText }}</p>

      <div class="meters">
        <span>画面质量</span>
        <el-progress :percentage="Math.round(quality * 100)" :stroke-width="6" class="meter" :show-text="false" />
        <span class="num">{{ Math.round(quality * 100) }}</span>
      </div>
      <p class="note">
        <template v-if="livenessRequired">
          需要先眨一次眼完成活体检测，防止用照片代替。这个过程中不会上传视频，
          只把最后一张人脸算出的特征（一串数字）发给服务端。
        </template>
        <template v-else>
          当前未要求活体检测，采集到清晰人脸即可提交。
        </template>
      </p>
    </div>

    <template #footer>
      <el-button @click="close">取消</el-button>
      <el-button type="primary" :loading="capturing" @click="handleManualCapture">立即采集</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  averageEar,
  describeFace,
  descriptorToBase64,
  detectFace,
  isCameraSupported,
  loadFaceModels,
  scoreQuality,
  startCamera,
  stopCamera
} from '@/utils/face'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  /** verify=打卡校验 enroll=录入底库，只是文案不同 */
  mode: { type: String, default: 'verify' },
  livenessRequired: { type: Boolean, default: true }
})
const emit = defineEmits(['update:modelValue', 'success'])

const visible = computed({
  get: () => props.modelValue,
  set: value => emit('update:modelValue', value)
})

/** 质量分低于这个值不采集：人脸太小的时候算出来的特征不稳 */
const MIN_QUALITY = 0.5
/** 采集超时（毫秒）：一直没到合格状态就退出，别让人举着手机干等 */
const TIMEOUT_MS = 20000

const videoRef = ref(null)
const busyText = ref('')
const hintText = ref('正在准备摄像头…')
const quality = ref(0)
const qualityOk = computed(() => quality.value >= MIN_QUALITY)
const capturing = ref(false)

let stream = null
let timer = null
let startedAt = 0
/** 睁眼基线：取采样过程中的最大值，闭眼时 EAR 会明显低于它 */
let openEar = 0
let blinked = false

watch(visible, open => {
  if (open) {
    start()
  } else {
    stop()
  }
})

onBeforeUnmount(stop)

async function start() {
  resetState()
  if (!isCameraSupported()) {
    ElMessage.error('当前环境无法调用摄像头，请通过 http://localhost 或 HTTPS 访问后重试')
    visible.value = false
    return
  }
  busyText.value = '正在加载人脸模型…'
  try {
    await loadFaceModels()
    busyText.value = '正在打开摄像头…'
    stream = await startCamera(videoRef.value)
  } catch (error) {
    ElMessage.error('摄像头打开失败：' + (error?.message || '请检查摄像头权限'))
    stop()
    visible.value = false
    return
  }
  busyText.value = ''
  hintText.value = props.livenessRequired ? '请正对摄像头，眨一下眼' : '请正对摄像头'
  startedAt = Date.now()
  timer = setInterval(sample, 250)
}

async function sample() {
  if (capturing.value) return
  try {
    const result = await detectFace(videoRef.value)
    if (!result) {
      quality.value = 0
      hintText.value = '未检测到人脸，请把脸移到画面中央'
      checkTimeout()
      return
    }
    quality.value = scoreQuality(result, videoRef.value)
    const ear = averageEar(result)
    if (ear) {
      if (ear > openEar) openEar = ear
      // 眨眼的那一瞬 EAR 会掉到睁眼基线的七成以下
      if (openEar > 0 && ear < openEar * 0.7) blinked = true
    }
    if (props.livenessRequired && !blinked) {
      hintText.value = qualityOk.value ? '请眨一下眼完成活体检测' : '请把脸再靠近一点，然后眨眼'
    } else if (!qualityOk.value) {
      hintText.value = '画面里的人脸太小，请靠近摄像头一些'
    } else {
      hintText.value = '正在采集…'
      if (!props.livenessRequired || blinked) {
        clearInterval(timer)
        await capture()
      }
    }
    checkTimeout()
  } catch (error) {
    ElMessage.error('人脸检测失败：' + (error?.message || '请重试'))
  }
}

function handleManualCapture() {
  if (props.livenessRequired && !blinked) {
    ElMessage.warning('请先眨一次眼完成活体检测')
    return
  }
  if (!qualityOk.value) {
    ElMessage.warning('人脸太小或不够清晰，请靠近摄像头后再试')
    return
  }
  capture()
}

async function capture() {
  capturing.value = true
  try {
    const result = await describeFace(videoRef.value)
    if (!result?.descriptor) {
      ElMessage.warning('没有提取到人脸特征，请换个角度重试')
      capturing.value = false
      if (!timer) timer = setInterval(sample, 250)
      return
    }
    emit('success', {
      descriptorBase64: descriptorToBase64(result.descriptor),
      quality: quality.value,
      liveness: props.livenessRequired ? blinked : true
    })
    visible.value = false
  } catch (error) {
    ElMessage.error('人脸特征提取失败：' + (error?.message || '请重试'))
  } finally {
    capturing.value = false
  }
}

function checkTimeout() {
  if (Date.now() - startedAt > TIMEOUT_MS) {
    clearInterval(timer)
    timer = null
    ElMessage.warning('没有采集到符合要求的人脸，请调整光线和角度后重试')
    visible.value = false
  }
}

function stop() {
  if (timer) {
    clearInterval(timer)
    timer = null
  }
  stopCamera(stream)
  stream = null
}

function resetState() {
  quality.value = 0
  openEar = 0
  blinked = false
  capturing.value = false
  busyText.value = ''
  hintText.value = '正在准备摄像头…'
}

function close() {
  visible.value = false
}

function handleClosed() {
  stop()
  resetState()
}
</script>

<style scoped>
.face-capture { padding: 4px 2px 0; }
.stage { position: relative; width: 100%; aspect-ratio: 4 / 3; background: var(--oa-surface-muted); border-radius: 8px; overflow: hidden; }
.video { width: 100%; height: 100%; object-fit: cover; transform: scaleX(-1); }
.frame {
  position: absolute; inset: 12%; border: 2px dashed var(--oa-border); border-radius: 50%;
  pointer-events: none; transition: border-color .2s;
}
.frame.ready { border-color: var(--oa-success, #22c55e); }
.stage-tip {
  position: absolute; inset: 0; display: flex; align-items: center; justify-content: center;
  background: var(--oa-surface-muted); color: var(--oa-muted); font-size: 13px;
}
.hint { margin: 10px 0 8px; font-size: 13px; color: var(--oa-text); text-align: center; min-height: 20px; }
.hint.warn { color: var(--oa-warning, #f2a33a); }
.meters { display: flex; align-items: center; gap: 10px; font-size: 12px; color: var(--oa-muted); }
.meter { flex: 1 1 auto; }
.num { width: 28px; text-align: right; color: var(--oa-text); }
.note { margin: 10px 0 0; font-size: 12px; line-height: 1.7; color: var(--oa-muted); }
</style>
