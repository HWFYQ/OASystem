/**
 * 浏览器端人脸识别工具（@vladmandic/face-api，MIT）
 *
 * 设计取舍：
 *  - 模型放在 public/models/face-api，不走 CDN，断网也能用；首次加载约 12MB，之后走浏览器缓存。
 *  - face-api 连同 tfjs 有一兆多，这里用动态 import，让它单独成一个异步 chunk：
 *    没启用人脸打卡的人不会为它付出任何加载代价。
 *  - 追踪阶段只跑"检测 + 68 个关键点"（轻量），只有在要提交时才跑一次特征提取，
 *    6MB 的 recognition 模型没必要每帧都跑。
 *  - 提取出的 descriptor 是 128 维 Float32Array，按原始字节转 Base64 发给后端，
 *    比传图片省得多，后端也因此拿不到人脸照片。
 */
const MODEL_URL = '/models/face-api'
let apiPromise = null
let modelsPromise = null

/** 按需加载识别库：只有真的要刷脸时才把这个大块头拉下来 */
function loadFaceApi() {
  if (!apiPromise) {
    apiPromise = import('@vladmandic/face-api')
  }
  return apiPromise
}

/** 摄像头能不能用：非安全上下文（http + 局域网 IP）下浏览器直接禁用 getUserMedia */
export function isCameraSupported() {
  return !!(window.isSecureContext && navigator.mediaDevices?.getUserMedia)
}

/** 模型加载做成本次会话只跑一次的单例，避免每次打开采集框都重新下 12MB */
export async function loadFaceModels() {
  const faceapi = await loadFaceApi()
  if (!modelsPromise) {
    modelsPromise = Promise.all([
      faceapi.nets.ssdMobilenetv1.loadFromUri(MODEL_URL),
      faceapi.nets.faceLandmark68Net.loadFromUri(MODEL_URL),
      faceapi.nets.faceRecognitionNet.loadFromUri(MODEL_URL)
    ])
  }
  return modelsPromise
}

export async function startCamera(videoEl) {
  const stream = await navigator.mediaDevices.getUserMedia({
    video: { facingMode: 'user', width: { ideal: 640 }, height: { ideal: 480 } },
    audio: false
  })
  videoEl.srcObject = stream
  await videoEl.play()
  return stream
}

export function stopCamera(stream) {
  if (!stream) return
  stream.getTracks().forEach(track => track.stop())
}

const detectorOptions = faceapi => new faceapi.SsdMobilenetv1Options({ minConfidence: 0.5 })

/** 检测人脸 + 关键点：用于画面指引、人脸占比打分和眨眼判定 */
export async function detectFace(input) {
  const faceapi = await loadFaceApi()
  return faceapi
    .detectSingleFace(input, detectorOptions(faceapi))
    .withFaceLandmarks()
}

/** 检测人脸 + 128 维特征：真正要比对时调用这一层 */
export async function describeFace(input) {
  const faceapi = await loadFaceApi()
  return faceapi
    .detectSingleFace(input, detectorOptions(faceapi))
    .withFaceLandmarks()
    .withFaceDescriptor()
}

/**
 * 眼睛纵横比（EAR）：睁眼约 0.25~0.35，闭眼掉到 0.1 左右。
 * 用它判断"眨没眨眼"，是最省事的活体手段——照片和手机屏幕里的脸不会自己眨眼。
 */
export function averageEar(result) {
  if (!result?.landmarks) return null
  const ear = eye => {
    const dist = (a, b) => Math.hypot(a.x - b.x, a.y - b.y)
    return (dist(eye[1], eye[5]) + dist(eye[2], eye[4])) / (2 * dist(eye[0], eye[3]))
  }
  const left = ear(result.landmarks.getLeftEye())
  const right = ear(result.landmarks.getRightEye())
  return (left + right) / 2
}

/**
 * 画面质量分（0~1）：人脸占画面比例为主，检测置信度为辅。
 * 占比太小说明人离镜头太远，特征提取出来也不稳。
 */
export function scoreQuality(result, video) {
  if (!result?.detection) return 0
  const videoWidth = video?.videoWidth || 640
  const videoHeight = video?.videoHeight || 480
  const box = result.detection.box
  const ratio = (box.width * box.height) / (videoWidth * videoHeight)
  const sizeScore = Math.min(1, ratio / 0.08)
  return Math.round((sizeScore * 0.7 + result.detection.score * 0.3) * 100) / 100
}

/** 128 维 Float32Array 按原始字节转 Base64：体积小、无精度损失 */
export function descriptorToBase64(descriptor) {
  const bytes = new Uint8Array(descriptor.buffer, descriptor.byteOffset, descriptor.byteLength)
  let binary = ''
  for (let i = 0; i < bytes.length; i++) {
    binary += String.fromCharCode(bytes[i])
  }
  return btoa(binary)
}
