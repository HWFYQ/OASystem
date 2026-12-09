<template>
  <div class="e404 flex-center" style="flex-direction: column; height: 100vh;">
    <h1 style="font-size: 120px; margin: 0; color: #409EFF;">404</h1>
    <p style="color:#909399; font-size: 16px; margin: 8px 0 32px;">抱歉，您访问的页面不存在</p>
    <el-button type="primary" @click="goHome">返回首页</el-button>
  </div>
</template>

<script setup>
import { useRouter } from 'vue-router'
const router = useRouter()
function goHome() {
  router.replace('/dashboard').catch(() => router.replace('/'))
}
</script>
