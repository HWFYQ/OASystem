import { createSSRApp } from 'vue'
import * as Pinia from 'pinia'
import App from './App.vue'

/**
 * uni-app Vue3 入口
 * 必须导出 createApp，uni-app 运行时靠它创建应用实例。
 */
export function createApp() {
  const app = createSSRApp(App)
  app.use(Pinia.createPinia())
  return { app, Pinia }
}
