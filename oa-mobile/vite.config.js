import { defineConfig } from 'vite'
import uni from '@dcloudio/vite-plugin-uni'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath, URL } from 'node:url'

const projectRoot = fileURLToPath(new URL('.', import.meta.url))

/**
 * 【仅开发环境】手机外壳入口插件
 *
 * 目的：点 HBuilderX「运行到内置浏览器」后，根路径直接显示带 iPhone 外壳的预览页，
 * 不需要再手动输入 /preview/phone-shell.html。
 *
 * 实现：
 * - 访问 / 或 /index.html（且不带 raw=1）→ 返回 preview/phone-shell.html
 * - 外壳页内部用 /?raw=1 加载真正的 H5 应用，避免无限嵌套
 * - 只对 dev server 生效（apply: 'serve'），打包产物不受影响
 */
function phoneShellEntry() {
  return {
    name: 'oa-phone-shell-entry',
    apply: 'serve',
    configureServer(server) {
      server.middlewares.use((req, res, next) => {
        if (req.method !== 'GET') return next()

        const [pathname, search = ''] = (req.url || '/').split('?')
        if (pathname !== '/' && pathname !== '/index.html') return next()
        // raw=1 表示请求真正的 H5 应用，直接放行给 uni-app
        if (new URLSearchParams(search).has('raw')) return next()

        try {
          const html = fs.readFileSync(
            path.resolve(projectRoot, 'preview/phone-shell.html'),
            'utf-8'
          )
          res.setHeader('Content-Type', 'text/html; charset=utf-8')
          res.end(html)
        } catch (e) {
          // 外壳文件不存在时退回正常 H5，不影响开发
          next()
        }
      })
    }
  }
}

/**
 * 移动端构建配置
 * - H5 开发时把 /api 代理到网关（默认 8080），前端代码里只写 /api/xxx，不写死域名
 * - App 打包时通过 .env.production 里的 VITE_API_BASE 指定后端地址
 */
export default defineConfig({
  plugins: [phoneShellEntry(), uni()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url))
    }
  },
  server: {
    host: '0.0.0.0',
    port: 5180,
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true
      }
    }
  }
})
