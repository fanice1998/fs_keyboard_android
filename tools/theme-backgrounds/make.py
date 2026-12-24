"""飛雪鍵盤的十張預設背景。全部由這支程式算出來，沒有用到任何照片或別人的圖。
用法：python3 make.py 輸出資料夾 [寬度] [場景…]
需要 numpy、scipy、Pillow。輸出 PNG，放進 App 前轉成 2048×1536 的 WebP（quality 88）。"""
import sys, os, json
import numpy as np
from scipy.ndimage import map_coordinates, gaussian_filter, zoom
from PIL import Image

OUT = sys.argv[1] if len(sys.argv) > 1 else '.'
W = int(sys.argv[2]) if len(sys.argv) > 2 else 1600
H = W * 3 // 4
SS = 2
N = 2048

def rgb(h): return np.array([int(h[i:i+2], 16) / 255 for i in (1, 3, 5)]) ** 2.2
def ss(a, b, x): t = np.clip((x - a) / (b - a), 0, 1); return t * t * (3 - 2 * t)
def mix(a, b, t):
    t = np.asarray(t)
    return a + (b - a) * (t[..., None] if t.ndim else t)

def fbm(seed, first=3, octs=8, gain=.5, ridged=False, n=N):
    r = np.random.default_rng(seed); out = np.zeros((n, n)); amp = 1; tot = 0; prev = 1
    for o in range(octs):
        g = first * 2 ** o
        if g > n: break
        a = r.standard_normal((g, g)); a = np.pad(a, 2, mode='wrap')
        z = zoom(a, n / g, order=3, mode='grid-wrap', grid_mode=True)
        p = 2 * n // g; z = z[p:p + n, p:p + n] / 1.6
        if ridged:
            z = (1 - np.abs(np.clip(z, -1.4, 1.4))) ; z = np.clip(z, 0, 1) ** 2 * prev; prev = np.clip(z * 1.7, .15, 1)
        out += z * amp; tot += amp; amp *= gain
    out /= tot
    return (out - out.min()) / (out.max() - out.min())

def take(m, x, z, order=1): return map_coordinates(m, [z * N % N, x * N % N], order=order, mode='grid-wrap')

def terrain(hmap, cam, horizon, f=1.15, zn=.06, zf=1.3, steps=1100, x0=.5):
    """從近到遠走訪高度圖，回傳每個像素打到的位置。"""
    w, h = W * SS, H * SS
    zs = np.geomspace(zn, zf, steps)
    u = (np.arange(w) + .5) / w - .5
    X = x0 + zs[:, None] * u[None] / f * 1.0
    Z = np.repeat(zs[:, None], w, 1)
    hh = take(hmap, X, Z, 3 if steps > 1500 else 1)
    ys = horizon * h - (hh - cam) * f * w / zs[:, None]
    yc = np.minimum.accumulate(ys, 0)
    rows = np.arange(h) + .5
    idx = np.empty((h, w), np.int32)
    for c in range(w): idx[:, c] = np.searchsorted(-yc[:, c], -rows, 'left')
    hit = idx < steps; i = np.minimum(idx, steps - 1); col = np.arange(w)[None].repeat(h, 0)
    return hit, X[i, col], Z[i, col], hh[i, col]

def normals(hmap, k):
    gz, gx = np.gradient(hmap); gx = gx * N * k; gz = gz * N * k
    l = np.sqrt(gx**2 + gz**2 + 1); return -gx / l, 1 / l, -gz / l

def cast(hmap, slope):
    """太陽在左邊時落在地形上的影子。"""
    step = slope / N; s = hmap.copy()
    ramp = np.arange(N) * step
    s = np.maximum.accumulate(np.concatenate([hmap, hmap], 1) + np.concatenate([ramp, ramp + N * step])[None], 1)[:, N:] - (ramp + N * step)[None]
    return gaussian_filter(1 - ss(.0005, .006, s - hmap), 1)

def sky(stops, horizon):
    y = (np.arange(H * SS) + .5) / (H * SS) / horizon
    ps = [p for p, _ in stops]; cs = np.array([rgb(c) for _, c in stops])
    return np.stack([np.interp(y, ps, cs[:, i]) for i in range(3)], 1)[:, None].repeat(W * SS, 1)

def grid():
    y, x = np.mgrid[0:H * SS, 0:W * SS]; return (x + .5) / (W * SS), (y + .5) / (W * SS)

def orb(img, cx, cy, r, core, glow, gr, ga):
    x, y = grid(); d = np.hypot(x - cx, y - cy)
    img = img + rgb(glow) * (np.exp(-(d / gr) ** 1.3) * ga)[..., None]
    return mix(img, np.maximum(rgb(core), img) if gr > .105 else rgb(core), 1 - ss(r - .0012, r + .0012, d)) if r else img

def stars(img, seed, n, top):
    r = np.random.default_rng(seed); a = np.zeros((H * SS, W * SS))
    ys = (r.random(n) ** 1.3 * top * H * SS).astype(int); xs = r.integers(0, W * SS, n); a[ys, xs] = r.pareto(2.2, n).clip(0, 6) + .35
    a = gaussian_filter(a, SS * .75) * (SS * .75) ** 2 * 5
    return img + a[..., None] * np.array([.85, .9, 1]) * .5

def clouds(img, seed, horizon, lit, dark, amt, cover=.5):
    m = fbm(seed, 2, 8, .55); x, y = grid(); d = np.clip(horizon * .75 - y, .004, None)
    v = take(m, (x - .5) * .11 / (d + .05) + .3, .035 / (d + .05), 3); v2 = take(m, (x - .5) * .11 / (d + .05) + .3, .035 / (d + .05) - .012, 3)
    a = ss(cover, cover + .28, v) * ss(0, .05, d) * amt
    return mix(img, mix(rgb(lit), rgb(dark), ss(-.03, .05, v2 - v + .01)), a)

def finish(name, img, vig=.12):
    img = img[:H * SS, :W * SS].reshape(H, SS, W, SS, 3).mean((1, 3))
    y, x = np.mgrid[0:H, 0:W]; d = ((x / W - .5) ** 2 + (y / H - .5) ** 2) * 2
    img = img * (1 - vig * d)[..., None]
    img = np.clip(img, 0, 1) ** (1 / 2.2)
    img += np.random.default_rng(1).normal(0, .006, (H, W, 1))
    Image.fromarray((np.clip(img, 0, 1) * 255 + .5).astype(np.uint8)).save(f'{OUT}/{name}.png'); print(name, flush=True)

SUN = np.array([-.66, .52, -.54])
def lamb(n, X, Z, l=SUN): return np.clip(sum(take(a, X, Z) * b for a, b in zip(n, l / np.linalg.norm(l))), 0, 1)

# ---------- 雪山 ----------
def snow():
    m = fbm(23, 8, 8, .5, True) * .62 + fbm(21, 4, 6, .5, True) * .38; lowm = fbm(5, 2, 4, .5)
    z = np.linspace(0, 1, N)[:, None]; x = np.linspace(0, 1, N)[None]
    env = np.exp(-((z - .66) / .17) ** 2) * (.42 + .78 * np.exp(-((x - .57) / .085) ** 2) + .50 * np.exp(-((x - .36) / .07) ** 2) + .42 * np.exp(-((x - .78) / .07) ** 2))
    hm = (.30 + m) * .215 * env + lowm * .035 + fbm(8, 12, 6, .5) * .004; hm = gaussian_filter(hm, 1.3)
    n = normals(hm, 1.0); sh = cast(hm, .55)
    hor = .60; hit, X, Z, hh = terrain(hm, .062, hor, steps=2200)
    ny = take(n[1], X, Z); dif = lamb(n, X, Z); s = take(sh, X, Z)
    rock = ss(.60, .40, ny + (take(fbm(9, 40, 5), X, Z) - .5) * .45) * ss(.035, .10, hh + (take(m, X, Z) - .5) * .08) * .9
    for name, S in dict(
        day=dict(sky=[(0, '#4f8fcb'), (.6, '#a9d0ea'), (1, '#f3ead9')], sun='#fff1da', amb='#9dbce0', snow='#fbfcff', rock='#6d7587', haze='#dfe9f1', k=.95, a=.62, hz=.55),
        night=dict(sky=[(0, '#050a1e'), (.6, '#132450'), (1, '#3a4b7e')], sun='#b9cdfb', amb='#24386d', snow='#cfdcff', rock='#1c2444', haze='#2c3d70', k=.42, a=.36, hz=.6)).items():
        img = sky(S['sky'], hor)
        if name == 'day': img = clouds(img, 31, hor, '#ffffff', '#b9cbe0', .75, .5)
        else: img = orb(stars(img, 3, 420, .5), .12, .07, 0, '#f4f2e4', '#9db2ee', .17, .34)
        alb = mix(rgb(S['snow']), rgb(S['rock']), rock)
        c = alb * (rgb(S['sun']) * (dif * s * S['k'] * 1.25)[..., None] + rgb(S['amb']) * S['a'])
        c = mix(c, rgb(S['haze']), 1 - np.exp(-np.clip(Z - .2, 0, 9) * S['hz']))
        img = np.where(hit[..., None], c, img)
        # 前景的樹
        img = pines(img, 77, S, name)
        finish('snow-' + name, img)

def pines(img, seed, S, name):
    r = np.random.default_rng(seed); h, w = H * SS, W * SS
    base, lit = (rgb('#2f4a5e'), rgb('#e9f1fa')) if name == 'day' else (rgb('#070d20'), rgb('#41558f'))
    items = []
    for cx, spread, cnt in ((.06, .07, 9), (.95, .08, 11), (.30, .05, 4), (.74, .05, 4)):
        for _ in range(cnt):
            near = r.random(); items.append((near, cx + r.normal(0, spread), .86 + .13 * near, (.06 + .10 * near) * (1 if cnt > 5 else .55) * r.uniform(.6, 1.15)))
    yy, xx = np.mgrid[0:h, 0:w]
    for near, tx, ty, th in sorted(items):
        x0, y0, t = tx * w, ty * h, th * h * 1.3
        a, b = int(max(0, y0 - t)), int(min(h, y0 + 4)); l, q = int(max(0, x0 - t * .3)), int(min(w, x0 + t * .3))
        if l >= q: continue
        v = (yy[a:b, l:q] - (y0 - t)) / t; u = (xx[a:b, l:q] - x0) / t
        e = ((xx[a:b, l:q] - x0) / (t * .22)) ** 2 + ((yy[a:b, l:q] - y0 + t * .03) / (t * .035)) ** 2; img[a:b, l:q] = mix(img[a:b, l:q], base * 1.6, np.exp(-e) * .55)
        tier = v * 8 % 1; jag = .5 + .5 * np.sin(xx[a:b, l:q] * .11 * 1600 / W + v * 60 + near * 9)
        wid = (.02 + .20 * v) * (.55 + .45 * tier) + .012 * jag * v
        m = ss(.006, -.006, np.abs(u) - wid) * ss(0, .02, v)
        sn = ss(.55, .15, tier + .25 * jag) * ss(.03, -.05, u) * (.75 if name == 'day' else .5)
        col = mix(np.broadcast_to(base * (1.25 - .35 * near), m.shape + (3,)), lit, sn)
        img[a:b, l:q] = mix(img[a:b, l:q], col, m)
    return img

# ---------- 海岸 ----------
def coast():
    hor = .50; x, y = grid(); wave = fbm(41, 6, 8, .6); fine = fbm(43, 24, 6, .6); hy = hor * .75
    m = fbm(52, 4, 9, .52, True); zz = np.linspace(0, 1, N)[:, None]; xx = np.linspace(0, 1, N)[None]
    env = np.exp(-(((xx - .12) / .19) ** 2 + ((zz - .72) / .16) ** 2)) * .19 + np.exp(-(((xx - .86) / .09) ** 2 + ((zz - .86) / .08) ** 2)) * .10
    hm = np.where(env > .004, env * (.55 + .75 * m) - .028, -.02); n = normals(hm, 1); sh = cast(hm, .5)
    hit, X, Z, hh = terrain(gaussian_filter(hm, 1.2), .030, hor, zf=1.0, steps=2000); land = hit & (hh > 0) & (y < hy + .1)
    dif = lamb(n, X, Z) * take(sh, X, Z); ny = take(n[1], X, Z)
    for name, S in dict(
        day=dict(sky=[(0, '#58aede'), (.65, '#bfe3f0'), (1, '#fdf0dc')], sun='#fff2dc', amb='#8fb2cc', g='#7da06a', r='#b9a58d', haze='#d9ebf0', deep='#1d86a6', k=1.1, a=.6, orb=('#fffef8', '#fff0cf', .11, .55, .024)),
        night=dict(sky=[(0, '#060b1f'), (.65, '#1b2a57'), (1, '#54507f')], sun='#c0cdf6', amb='#26335f', g='#1c2b45', r='#2c3357', haze='#38406f', deep='#08142e', k=.4, a=.35, orb=('#fbf4df', '#b9c2f4', .13, .50, .034))).items():
        img = sky(S['sky'], hor)
        img = clouds(img, 64, hor, '#ffffff' if name == 'day' else '#55619b', '#b7cfde' if name == 'day' else '#1f2b56', .7, .54)
        o = S['orb']; cx = .60
        img = orb(img, cx, .17, 0, o[0], o[1], o[2], o[3])
        c = mix(rgb(S['r']), rgb(S['g']), ss(.55, .8, ny) * ss(.006, .02, hh)) * (rgb(S['sun']) * (dif * S['k'])[..., None] + rgb(S['amb']) * S['a'])
        c = mix(c, rgb(S['haze']), 1 - np.exp(-np.clip(Z - .1, 0, 9) * 1.0)); img = np.where(land[..., None], c, img)
        glow = img; img = img if name == 'night' else orb(img, cx, .17, o[4], o[0], o[1], o[2], .001)
        # 水面：倒影加波紋
        d = np.clip(y - hy, .0006, None); wx = (x - .5) / d * .02 + .5; wz = .02 / d
        a = take(wave, wx * 1.3, wz * 2.4) - .5; b = take(wave, wx * 4 + .3, wz * 9) - .5; rip = (a * .7 + b * .5) * ss(0, .06, d)
        ry = np.clip(hy - d * .85 - np.abs(rip) * .16, 0, hy - .001); rx = x + rip * .02
        ref = np.stack([map_coordinates(gaussian_filter(glow[..., i], (W * SS / 70, W * SS / 260)), [ry * W * SS, np.clip(rx, 0, .9999) * W * SS], order=1, mode='nearest') for i in range(3)], -1)
        depth = ss(0, .34, d); wat = mix(ref, rgb(S['deep']), .18 + .55 * depth + np.clip(rip, -.3, .3) * .9)
        gl = np.exp(-((x - cx) / (.02 + .30 * d)) ** 2) * ss(-.03, .16, take(fine, wx * 5, wz * 16) - .5 + rip * .35) * (1.0 if name == 'day' else .8) * ss(.33, .02, d)
        wat = wat + rgb(o[0]) * (gl * (.75 if name == 'day' else .55))[..., None]
        if name == 'night': img = np.where((land | (y > hy) | (y < 0))[..., None], img, stars(img, 9, 380, .42))
        img = np.where((y >= hy)[..., None] & ~land[..., None], wat, img); finish('coast-' + name, img)

# ---------- 雲海 ----------
def cloudsea():
    m = fbm(33, 14, 7, .52, True) * .7 + fbm(34, 5, 5, .5) * .3; zz = np.linspace(0, 1, N)[:, None]; xx = np.linspace(0, 1, N)[None]
    env = sum(a * np.exp(-(((xx - cx) / sx) ** 2 + ((zz - cz) / sz) ** 2)) for a, cx, cz, sx, sz in ((.185, .37, .62, .085, .06), (.125, .47, .66, .07, .05), (.150, .69, .80, .08, .05), (.105, .79, .84, .09, .05), (.125, .17, .95, .12, .05), (.13, .98, .97, .10, .05), (.105, .55, 1.0, .16, .05)))
    hm = env * (.42 + .95 * m); cl = fbm(12, 5, 5, .45); bil = 1 - np.abs(fbm(13, 13, 5, .45) * 2 - 1); cm = .046 + .038 * cl + .014 * bil ** 2
    tot = np.maximum(hm, cm); n = normals(hm, 1); nc = normals(gaussian_filter(cm, 5), 1.0); sh = cast(tot, .38)
    hor = .46; hit, X, Z, hh = terrain(tot, .135, hor, zf=1.6)
    L = np.array([-.75, .42, .35]); d1 = lamb(n, X, Z, L); d2 = lamb(nc, X, Z, L); s = take(gaussian_filter(sh, 3), X, Z); th = take(hm, X, Z); tc = take(cm, X, Z); isc = ss(-.030, .004, tc - th); low = ss(.35, .75, take(gaussian_filter((cm - cm.min()) / np.ptp(cm), 4), X, Z))
    for name, S in dict(
        day=dict(sky=[(0, '#7fb1dd'), (.6, '#f3cfc0'), (1, '#ffe6c4')], sun='#ffdcb0', amb='#a9b9dc', m='#55698a', c='#ffffff', haze='#fde3cf', k=1.05, a=.66),
        night=dict(sky=[(0, '#040817'), (.6, '#15204a'), (1, '#3d3a72')], sun='#aab9f2', amb='#27336a', m='#10172f', c='#a9b6ea', haze='#46467f', k=.85, a=.62)).items():
        img = sky(S['sky'], hor)
        img = clouds(img, 90, hor, '#fff6ec', '#e8b9b0', .5, .6) if name == 'day' else stars(img, 12, 620, .46)
        if name == 'night':
            x, y = grid(); mw = fbm(70, 4, 8, .55); t = (x - .1) * .55 + .02 - y; band = np.exp(-(t / .055) ** 2) * (.35 + .9 * take(mw, x * .9, y * .9 + t * .3)); img += np.array([.55, .6, 1]) * (band * .07 * ss(.30, .1, y))[..., None]
            img = orb(img, .80, .08, 0, '#f6f1e0', '#9dabee', .16, .32)
        light = lambda d: rgb(S['sun']) * (d * (.25 + .75 * s) * S['k'])[..., None] + rgb(S['amb']) * S['a']
        c = mix(rgb(S['m']) * light(d1) * 1.15, mix(rgb(S['amb']) * .95, rgb(S['c']), .35 + .65 * low) * light(d2), isc)
        c = mix(c, rgb(S['haze']), 1 - np.exp(-np.clip(Z - .12, 0, 9) * 1.5)); img = np.where(hit[..., None], c, img)
        soft = np.stack([gaussian_filter(img[..., i], W * SS / 150) for i in range(3)], -1); img = mix(img, soft, isc * hit * .75); finish('cloudsea-' + name, img)

# ---------- 茶園 ----------
def tea():
    base = gaussian_filter(fbm(18, 3, 3, .45), 14); base = (base - base.min()) / np.ptp(base); zz = np.linspace(0, 1, N)[:, None]
    far = fbm(24, 4, 7, .5); hm0 = base * .13 * ss(.02, .3, zz) + ss(.55, .95, zz) * (.05 + .10 * far)
    K = 330; ph = hm0 * K; hedge = np.abs(np.sin(np.pi * ph)) ** .55; field = ss(.60, .52, zz + (far - .5) * .15)
    hm = hm0 + hedge * .0021 * field; n = normals(hm, 1); sh = cast(gaussian_filter(hm0, 2), .3)
    hor = .40; hit, X, Z, hh = terrain(hm, .125, hor, zf=1.25, x0=.42)
    L = np.array([-.72, .5, -.2]); dif = lamb(n, X, Z, L); s = take(sh, X, Z); hg = take(hedge, X, Z); fl = take(field, X, Z); leaf = take(fbm(6, 128, 4), X * 3 % 1, Z * 3 % 1)
    for name, S in dict(
        day=dict(sky=[(0, '#8fc4dc'), (.7, '#e6f0dc'), (1, '#fff3d6')], sun='#fff0c4', amb='#a8c4b4', a1='#5f9b3c', a2='#93bf52', soil='#6d7a3e', wood='#4f7f58', haze='#e8f1dc', k=1.0, a=.55),
        night=dict(sky=[(0, '#04101a'), (.7, '#12333f'), (1, '#2f5a5c')], sun='#a9d8d6', amb='#123a40', a1='#1d4a3e', a2='#2f6a50', soil='#0b211f', wood='#0f2f30', haze='#1e4448', k=.55, a=.7)).items():
        img = sky(S['sky'], hor)
        img = clouds(img, 15, hor, '#ffffff', '#d5e3da', .6, .55) if name == 'day' else orb(stars(img, 22, 360, .36), .72, .10, 0, '#f3f3df', '#8fcdd0', .17, .34)
        green = mix(rgb(S['soil']), mix(rgb(S['a1']), rgb(S['a2']), leaf), ss(.35, .75, hg)); alb = mix(rgb(S['wood']), green, fl) if True else green
        c = alb * (rgb(S['sun']) * (dif * (.35 + .65 * s) * S['k'])[..., None] + rgb(S['amb']) * S['a']) * 1.25
        c = mix(c, rgb(S['haze']), 1 - np.exp(-np.clip(Z - .15, 0, 9) * 1.7)); img = np.where(hit[..., None], c, img)
        if name == 'night':
            r = np.random.default_rng(4); a = np.zeros((H * SS, W * SS)); k = 64; gx = r.choice([.12, .22, .34, .62, .83, .94], k); ys = (.80 + r.normal(0, .10, k)).clip(.5, .97) * H * SS; xs = (gx + r.normal(0, .06, k)).clip(.01, .99) * W * SS
            for p, q, b in zip(ys, xs, .15 + r.random(k) ** 2): a[int(min(p, H * SS - 1)), int(q)] = b
            g = gaussian_filter(a, SS * 1.6 * W / 1600) * 90 + gaussian_filter(a, SS * 9 * W / 1600) * 420; img = img + g[..., None] * np.array([.85, 1, .30]) * (W / 1600) ** 2
        finish('tea-' + name, img)

# ---------- 光斑 ----------
def bokeh():
    x, y = grid(); big = fbm(61, 2, 4, .5); v = take(big, x * .55, y * .55, 3); v2 = take(big, x * .5 + .5, y * .5 + .2, 3)
    for name in ('day', 'night'):
        day = name == 'day'; r = np.random.default_rng(14 if day else 15)
        if day: img = mix(mix(rgb('#bfe0a8'), rgb('#6fae83'), v), rgb('#fff3c9'), ss(.55, .0, np.hypot(x - .22, y - .05)) * .9); img = mix(img, rgb('#8fc7c2'), ss(.45, .8, v2) * .5)
        else: img = mix(mix(rgb('#0a1030'), rgb('#231a4a'), v), rgb('#0a2a40'), ss(.4, .8, v2) * .8); img = mix(img, rgb('#4a2440'), ss(.30, 0, np.abs(y - .42)) * .55)
        cols = ['#fffbe0', '#f4f7b8', '#d9f2c4', '#ffffff'] if day else ['#ffb35c', '#ff9068', '#ffd9a0', '#ffc477', '#6f9fff', '#e08bd0']
        items = sorted([(r.random() ** 1.6) for _ in range(120)])
        for t in items:
            rad = .010 + .050 * t; cx = r.random(); cy = r.random() * .75 if day else np.clip(r.normal(.42, .13), 0, .75); a = (.10 + .20 * r.random()) * (1.1 if day else .42) * (1.25 - t * .7); c = rgb(cols[r.integers(len(cols))])
            l, q = int(max(0, (cx - rad * 1.2) * W * SS)), int(min(W * SS, (cx + rad * 1.2) * W * SS)); p, b = int(max(0, (cy - rad * 1.2) * W * SS)), int(min(H * SS, (cy + rad * 1.2) * W * SS))
            d = np.hypot(x[p:b, l:q] - cx, y[p:b, l:q] - cy) / rad; m = ss(1.03, .93, d) * (.72 + .28 * ss(.55, 1, d)) * a
            img[p:b, l:q] = mix(img[p:b, l:q], c, m) if day else 1 - (1 - np.clip(img[p:b, l:q], 0, 1)) * (1 - c * m[..., None] * 1.6)
        img = np.stack([gaussian_filter(img[..., i], W * SS / 500) for i in range(3)], -1); finish('bokeh-' + name, img, .18)

if __name__ == '__main__':
    os.makedirs(OUT, exist_ok=True)
    for f in (snow, coast, cloudsea, tea, bokeh):
        if len(sys.argv) < 4 or f.__name__ in sys.argv[3:]: f()
