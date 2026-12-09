/**
 * 会议录音转写工具：麦克风/音频文件 → 16kHz 单声道 WAV → 分片调 ASR → 拼接文本。
 *
 * 三个绕不开的约束（都是实测踩过的坑）：
 * 1. 智谱 /audio/transcriptions 只认 wav/mp3/m4a，浏览器 MediaRecorder 产出的
 *    webm/opus 会被拒（code 1214 不支持当前文件格式），所以统一转码成 WAV；
 * 2. 后端 AiSpeechService 有 10MB 硬上限，长会议录音必然超限，所以按时间分片；
 * 3. 录音依赖安全上下文（HTTPS / localhost），http + 局域网 IP 下 mediaDevices 为 undefined。
 */
import { aiSpeechTranscribeApi } from '@/api/process'

export const ASR_SAMPLE_RATE = 16000
/** 单片时长：16kHz×16bit 单声道 = 32KB/s，180s ≈ 5.6MB，base64 后约 7.6MB，卡在后端 10MB 上限内 */
const CHUNK_SECONDS = 180

/** 录音环境自检：返回空串表示可用，否则返回给用户的中文原因 */
export function voiceBlockReason () {
  if (typeof window === 'undefined') return '当前环境不支持语音输入'
  if (!window.isSecureContext) {
    return `语音输入需要 HTTPS 或 localhost 环境，当前访问地址是 ${window.location.protocol}//${window.location.host}（非安全上下文）。请改用 http://localhost:5173 访问`
  }
  if (!navigator.mediaDevices?.getUserMedia) return '当前浏览器不支持录音，请直接输入文字'
  if (!window.MediaRecorder) return '当前浏览器不支持音频编码，请直接输入文字'
  return ''
}

/** Safari 只支持 audio/mp4，Chrome/Firefox 走 audio/webm，按浏览器能力依次探测 */
export function pickAudioMimeType () {
  if (!window.MediaRecorder?.isTypeSupported) return ''
  const candidates = ['audio/webm;codecs=opus', 'audio/webm', 'audio/mp4', 'audio/ogg;codecs=opus']
  return candidates.find(type => MediaRecorder.isTypeSupported(type)) || ''
}

export function describeMicError (error) {
  switch (error?.name) {
    case 'NotAllowedError':
    case 'SecurityError':
      return '麦克风权限被拒绝，请点击地址栏左侧的权限图标允许麦克风后重试'
    case 'NotFoundError':
    case 'DevicesNotFoundError':
      return '未检测到麦克风设备，请检查设备是否连接'
    case 'NotReadableError':
      return '麦克风被其他程序占用，请关闭占用的程序后重试'
    default:
      return `无法访问麦克风：${error?.message || '未知错误'}`
  }
}

/** 把任意浏览器可解码的音频解码并重采样成 16kHz 单声道采样点 */
export async function decodeToMono16k (blob) {
  const AudioCtx = window.AudioContext || window.webkitAudioContext
  const OfflineCtx = window.OfflineAudioContext || window.webkitOfflineAudioContext
  if (!AudioCtx || !OfflineCtx) throw new Error('当前浏览器不支持音频转码，请更换 Chrome/Edge')
  const ctx = new AudioCtx()
  try {
    const decoded = await ctx.decodeAudioData(await blob.arrayBuffer())
    const frames = Math.max(1, Math.ceil(decoded.duration * ASR_SAMPLE_RATE))
    const offline = new OfflineCtx(1, frames, ASR_SAMPLE_RATE)
    const source = offline.createBufferSource()
    source.buffer = decoded
    source.connect(offline.destination)
    source.start()
    const rendered = await offline.startRendering()
    return rendered.getChannelData(0)
  } finally {
    try { ctx.close() } catch { /* 关闭失败不影响结果 */ }
  }
}

/** 录音峰值振幅，用来判断到底有没有采到声音 */
export function peakAmplitude (samples) {
  let peak = 0
  for (let i = 0; i < samples.length; i++) {
    const value = samples[i] < 0 ? -samples[i] : samples[i]
    if (value > peak) peak = value
  }
  return peak
}

/** 采样点编码成 16bit PCM WAV（ASR 认的标准容器） */
export function encodeWav (samples, sampleRate) {
  const dataSize = samples.length * 2
  const view = new DataView(new ArrayBuffer(44 + dataSize))
  const writeAscii = (offset, value) => {
    for (let i = 0; i < value.length; i++) view.setUint8(offset + i, value.charCodeAt(i))
  }
  writeAscii(0, 'RIFF')
  view.setUint32(4, 36 + dataSize, true)
  writeAscii(8, 'WAVE')
  writeAscii(12, 'fmt ')
  view.setUint32(16, 16, true)               // fmt 块长度
  view.setUint16(20, 1, true)                // 编码：PCM
  view.setUint16(22, 1, true)                // 声道数：单声道
  view.setUint32(24, sampleRate, true)       // 采样率
  view.setUint32(28, sampleRate * 2, true)   // 字节率
  view.setUint16(32, 2, true)                // 块对齐
  view.setUint16(34, 16, true)               // 位深
  writeAscii(36, 'data')
  view.setUint32(40, dataSize)
  for (let i = 0, offset = 44; i < samples.length; i++, offset += 2) {
    const s = Math.max(-1, Math.min(1, samples[i]))
    view.setInt16(offset, s < 0 ? s * 0x8000 : s * 0x7fff, true)
  }
  return new Blob([view], { type: 'audio/wav' })
}

export function blobToBase64 (blob) {
  return new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onload = () => resolve(String(reader.result).split(',')[1] || '')
    reader.onerror = reject
    reader.readAsDataURL(blob)
  })
}

/**
 * 音频转文字。长录音自动切片，逐片转写后拼接。
 * @param {Blob} blob 音频（录音产物或用户上传的文件）
 * @param {(done:number, total:number)=>void} [onProgress] 分片进度回调
 * @returns {Promise<{text:string, seconds:number, chunks:number}>}
 */
export async function transcribeAudio (blob, onProgress) {
  const samples = await decodeToMono16k(blob)
  const seconds = samples.length / ASR_SAMPLE_RATE
  // 智谱靠静音检测切分人声片段，全程无声会回 1210「no audio segment found」，
  // 这里先本地拦一道，省掉一次无意义的网络往返
  if (seconds < 0.3) throw new Error('录音太短，请至少录 1 秒以上')
  if (peakAmplitude(samples) < 0.005) {
    throw new Error('这段录音没有人声。请检查系统麦克风是否被静音、输入音量是否为 0，或被其他程序占用')
  }

  const perChunk = CHUNK_SECONDS * ASR_SAMPLE_RATE
  const total = Math.max(1, Math.ceil(samples.length / perChunk))
  const parts = []
  for (let i = 0; i < total; i++) {
    onProgress?.(i + 1, total)
    const slice = samples.subarray(i * perChunk, Math.min((i + 1) * perChunk, samples.length))
    const wav = encodeWav(slice, ASR_SAMPLE_RATE)
    const base64 = await blobToBase64(wav)
    const res = await aiSpeechTranscribeApi(base64, `meeting-part-${i + 1}.wav`, 'zh')
    if (res?.text) parts.push(res.text)
  }
  return { text: parts.join('\n'), seconds, chunks: total }
}

/** 麦克风录制器：start() 开始，stop() 结束并返回录音 Blob */
export function createRecorder () {
  let recorder = null
  let stream = null
  const chunks = []
  return {
    async start () {
      stream = await navigator.mediaDevices.getUserMedia({ audio: true })
      chunks.length = 0
      const mimeType = pickAudioMimeType()
      recorder = new MediaRecorder(stream, mimeType ? { mimeType } : undefined)
      recorder.ondataavailable = e => { if (e.data.size) chunks.push(e.data) }
      recorder.start()
    },
    stop () {
      return new Promise(resolve => {
        if (!recorder) { resolve(null); return }
        recorder.onstop = () => {
          stream?.getTracks().forEach(t => t.stop())
          recorder = null
          stream = null
          resolve(chunks.length ? new Blob(chunks, { type: chunks[0]?.type || 'audio/webm' }) : null)
        }
        recorder.stop()
      })
    },
    /** 页面卸载/关闭抽屉时兜底释放麦克风 */
    cancel () {
      if (recorder && recorder.state !== 'inactive') recorder.stop()
      stream?.getTracks().forEach(t => t.stop())
      recorder = null
      stream = null
    }
  }
}
