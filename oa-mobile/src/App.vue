<script>
/**
 * 应用根组件
 * 这里只放全局生命周期和全局样式；页面逻辑都在 pages 下。
 */
export default {
  onLaunch() {
    console.log('[OA Mobile] 应用启动')
  },
  onShow() {},
  onHide() {}
}
</script>

<style>
/* ===== 全局基础样式 ===== */
/* 浅蓝底：参考模板的清爽配色，无渐变模糊，保证清晰度 */
page {
  background: #f2f6fd;
  color: #1f2937;
  font-size: 28rpx;
  font-family: -apple-system, BlinkMacSystemFont, 'PingFang SC', 'Helvetica Neue', Arial, sans-serif;
  -webkit-font-smoothing: antialiased;
}

view,
text,
input,
textarea,
button {
  box-sizing: border-box;
}

/* 卡片：纯白 + 大圆角 + 轻投影（模板同款） */
.card {
  background: #ffffff;
  border-radius: 24rpx;
  padding: 28rpx;
  margin: 0 24rpx 24rpx;
  box-shadow: 0 8rpx 24rpx rgba(25, 55, 110, 0.06);
}

/* 主按钮 */
.btn-primary {
  height: 92rpx;
  line-height: 92rpx;
  text-align: center;
  border-radius: 46rpx;
  background: linear-gradient(135deg, #4d8bff, #2f6bff);
  color: #ffffff;
  font-size: 32rpx;
  font-weight: 600;
  box-shadow: 0 10rpx 24rpx rgba(47, 107, 255, 0.25);
}
.btn-primary:active {
  opacity: 0.85;
}
.btn-primary.disabled {
  opacity: 0.55;
}

/* 标签 */
.tag {
  display: inline-block;
  padding: 4rpx 14rpx;
  border-radius: 999rpx;
  font-size: 22rpx;
  line-height: 1.6;
}
.tag-blue {
  background: #e8f0ff;
  color: #2f6bff;
}
.tag-green {
  background: #e7f7ee;
  color: #16a34a;
}
.tag-orange {
  background: #fff4e5;
  color: #d97706;
}
.tag-red {
  background: #feecec;
  color: #dc2626;
}
.tag-gray {
  background: #f1f3f9;
  color: #6b7280;
}

/* 空状态 */
.empty {
  padding: 120rpx 0;
  text-align: center;
  color: #9aa3b2;
  font-size: 26rpx;
}
</style>
