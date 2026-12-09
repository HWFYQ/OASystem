/** 负责人首字头像：按姓名哈希取柔和底色，同一人颜色固定 */
const AVATAR_TONES = ['#6366f1', '#0ea5e9', '#10b981', '#f59e0b', '#f43f5e', '#8b5cf6', '#14b8a6', '#ec4899']

export function avatarOf(name) {
  const n = String(name || '').trim()
  if (!n) return { initials: '—', bg: '#cbd5e1' }
  const initials = /[a-zA-Z]/.test(n[0])
    ? n.split(/\s+/).map(w => w[0].toUpperCase()).slice(0, 2).join('')
    : n.slice(0, 1)
  const bg = AVATAR_TONES[[...n].reduce((sum, ch) => sum + ch.codePointAt(0), 0) % AVATAR_TONES.length]
  return { initials, bg }
}

export default avatarOf
