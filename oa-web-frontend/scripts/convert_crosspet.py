"""
把 crosspet 的静态 webp 姿态图转成"活起来"的 animated WebP。
crosspet 素材：CC BY-NC-SA 4.0，来源 lokicorvus/crosspet

动画思路（A 方案）：
- 收集每个状态的多张姿态画稿（idle/idle-2/idle-3、thinking/thinking-2 ...）
- 每张画稿做 4 帧微动：上下浮动 + 左右摇摆 + 轻微倾斜 + 呼吸缩放
  （不是单纯放大缩小，身体整体在动）
- 眨眼帧（idle-blink）插进 idle 序列
- 全部串成一个 animated WebP，循环播放

输出：public/pet/crosspet/{role}/{state}.webp
"""
import os, sys, json, math
from PIL import Image

SRC = os.path.join(os.environ['TEMP'], 'crosspet-src', '_zip', 'crosspet-main', 'characters')
OUT = os.path.join(os.path.dirname(__file__), '..', 'public', 'pet', 'crosspet')
ROLES = ['claude', 'gpt', 'gemini', 'glm']

# 状态 -> 姿态画稿名（多个变体串成动作序列）
STATE_POSES = {
    'idle':        ['idle', 'idle-2', 'idle-3'],
    'thinking':    ['thinking', 'thinking-2'],
    'working':     ['writing', 'running', 'searching'],
    'remind':      ['asking', 'listening'],
    'sleep':       ['sleeping', 'sleeping-2'],
    'celebrate':   ['happy', 'happy-2', 'proud'],
    'click':       ['listening', 'greet_morning'],
    'wave':        ['roll_call', 'greet_noon'],
    'archive':     ['compact', 'writing'],
    'angry':       ['annoyed', 'puffed', 'redhot'],
    'drink':       ['drink'],
    'eat':         ['pat', 'pat-2'],
    'hello':       ['greet_morning', 'proud', 'happy'],
    'shy':         ['coaxed', 'coaxed-2', 'sorry'],
    'sleep-start': ['bye', 'yawn'],
    'sleep-end':   ['greet_dawn', 'stretch'],
}

MICRO_FRAMES = 4       # 每张画稿的微动帧数
MICRO_MS = 260         # 每帧时长 -> 每张画稿约 1 秒
BLINK_MS = 140
W = 640                # 统一画布（帧宽各异，取足够宽）
H = 640


def load_rgba(path):
    return Image.open(path).convert('RGBA')


def to_canvas(img):
    """把任意宽度的画稿贴到统一画布，脚底对齐"""
    c = Image.new('RGBA', (W, H), (0, 0, 0, 0))
    x = (W - img.width) // 2
    y = H - img.height
    c.paste(img, (x, y))
    return c


def micro_motion(img, phase):
    """对一张画稿做微动：浮动 + 左右摇摆 + 呼吸缩放。
    只做平移和缩放（不旋转），速度快很多。"""
    t = phase / MICRO_FRAMES * 2 * math.pi
    dy = int(6 * math.sin(t))                       # 上下浮动 6px
    dx = int(4 * math.sin(t + 0.6))                 # 左右摇摆 4px
    s = 1.0 + 0.02 * math.sin(t)                    # 呼吸缩放 2%
    nw, nh = int(W * s), int(H * s)
    out = Image.new('RGBA', (W, H), (0, 0, 0, 0))
    if s == 1.0:
        out.paste(img, ((W - nw) // 2 + dx, (H - nh) + dy))
    else:
        r = img.resize((nw, nh), Image.BILINEAR)
        out.paste(r, ((W - nw) // 2 + dx, (H - nh) + dy))
    return out


def gather(src_dir, state):
    """返回 [(帧图, 时长), ...]"""
    frames = []
    poses = STATE_POSES[state]
    for name in poses:
        p = os.path.join(src_dir, name + '.webp')
        if not os.path.exists(p):
            continue
        base = to_canvas(load_rgba(p))
        for k in range(MICRO_FRAMES):
            frames.append((micro_motion(base, k), MICRO_MS))
    # idle 插入眨眼帧（保持原画，不微动）
    if state == 'idle':
        p = os.path.join(src_dir, 'idle-blink.webp')
        if os.path.exists(p) and frames:
            blink = to_canvas(load_rgba(p))
            frames.insert(MICRO_FRAMES, (blink, BLINK_MS))
    if not frames:
        p = os.path.join(src_dir, 'idle.webp')
        if os.path.exists(p):
            base = to_canvas(load_rgba(p))
            for k in range(MICRO_FRAMES):
                frames.append((micro_motion(base, k), MICRO_MS))
    return frames


def convert_state(src_dir, state, dst):
    frames = gather(src_dir, state)
    if not frames:
        return False
    images = [f for f, _ in frames]
    durations = [d for _, d in frames]
    images[0].save(dst, save_all=True, append_images=images[1:],
                   duration=durations, loop=0, quality=68, method=6)
    return True


def convert_role(role):
    src_dir = os.path.join(SRC, role)
    dst_dir = os.path.join(OUT, role)
    os.makedirs(dst_dir, exist_ok=True)
    cfg = json.load(open(os.path.join(src_dir, 'character.json'), encoding='utf-8'))
    with open(os.path.join(dst_dir, 'manifest.json'), 'w', encoding='utf-8') as f:
        json.dump({
            'id': role, 'name': cfg.get('name', role),
            'accent': cfg.get('accent', '#409eff'),
            'greeting': cfg.get('greeting', ''),
        }, f, ensure_ascii=False, indent=2)
    avatar = os.path.join(src_dir, 'avatar.webp')
    if os.path.exists(avatar):
        load_rgba(avatar).save(os.path.join(dst_dir, 'avatar.webp'))

    ok = 0
    for state in STATE_POSES:
        if convert_state(src_dir, state, os.path.join(dst_dir, state + '.webp')):
            ok += 1
    print('%s: %d/16 states OK' % (role, ok), flush=True)


if __name__ == '__main__':
    for role in (sys.argv[1:] or ROLES):
        convert_role(role)
