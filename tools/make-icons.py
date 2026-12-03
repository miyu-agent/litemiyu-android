#!/usr/bin/env python3
"""从 Miyu 的 logo 生成应用图标（D-2）。生成的文件进仓库；logo 换了、要调位置时重跑这个脚本。

用法：python3 -I tools/make-icons.py <logo-1024.png> [<预览输出目录>]
  logo 是 miyu-homepage/assets/logo/logo-1024.png（米白圆角方块上的纸雕少女剪影，1024×1024，带透明的四角）。
  要的程序：python3 的 Pillow、numpy；potrace（描成矢量）；cwebp（压位图）。都只在生成时用，不进安装包。

做法：
  1. 剪影：logo 里的人物（黑色的纸和米色的蝴蝶结边）比米白的底暗，按 CIELAB 的明度 L* 分开：L* < 77 的、和画面中间连着的那一块
     是人物；边上 77～81 之间做成半透明的软边。
  2. 自适应图标（Android 8 起）：背景层是米白的渐变（矢量，照 logo 方块的光：左上亮、右下暗）；前景层是人物（各密度的 WebP），
     整个人物放进直径 65dp 的圆（108dp 的画布里系统保证不裁的安全区是直径 66dp 的圆），圆形、圆角方形、水滴形的裁切都切不到；
     人物下面一层很淡的投影，像 logo 里纸雕的影子。
  3. 主题图标（Android 13 起的 monochrome 层）：人物里黑色的纸（L* < 45），蝴蝶结的米色边、领口的蝴蝶结成了镂空，描成矢量。
  4. 通知的小图标：整个人物的剪影（不分黑纸和米色边：24dp 太小，镂空的细线会糊成噪点），描成矢量。
  5. Android 7 用的普通图标：logo 原图缩小（ic_launcher），和圆的那一版（ic_launcher_round，米白的圆里放人物）。
"""
import os
import re
import subprocess
import sys
import tempfile

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "app", "src", "main", "res")
DENSITIES = {"mdpi": 1.0, "hdpi": 1.5, "xhdpi": 2.0, "xxhdpi": 3.0, "xxxhdpi": 4.0}

# 人物放进的圆的半径（dp，108dp 的画布、圆心在正中）。安全区是半径 33dp 的圆，留 0.5dp。
FIT_RADIUS = 32.5
# 背景渐变的两头（取自 logo 方块左上、右下的颜色）。
BG_FROM = "#FFFCF8F1"
BG_TO = "#FFEFE2D1"


def lightness(rgba):
    rgb = rgba[..., :3] / 255.0
    lin = np.where(rgb <= 0.04045, rgb / 12.92, ((rgb + 0.055) / 1.055) ** 2.4)
    y = lin @ np.array([0.2126, 0.7152, 0.0722])
    return np.where(y > 216 / 24389, 116 * np.cbrt(y) - 16, y * 24389 / 27)


def segment(path):
    src = np.asarray(Image.open(path).convert("RGBA")).astype(np.float64)
    if src.shape[:2] != (1024, 1024):
        sys.exit("logo 要是 1024×1024 的（logo-1024.png）")
    lstar = lightness(src)
    opaque = src[..., 3] > 250
    core = Image.fromarray(((lstar < 77) & opaque).astype(np.uint8) * 255).copy()
    ImageDraw.floodfill(core, (512, 600), 128)  # 画面中间是人物的身子
    comp = np.asarray(core) == 128
    near = np.asarray(Image.fromarray(comp.astype(np.uint8) * 255).filter(ImageFilter.MaxFilter(7))) > 0
    alpha = np.clip((81 - lstar) / 8.0, 0, 1) * near * opaque
    figure = np.dstack([src[..., :3], alpha * 255]).astype(np.uint8)
    dark = (lstar < 45) & comp
    return Image.fromarray(figure, "RGBA"), comp, dark


def enclosing(mask):
    """人物的外接圆：圆心、半径（源图的像素）。在包围盒中间一带找让最远一点最近的圆心。"""
    edge = mask & ~(np.asarray(Image.fromarray(mask.astype(np.uint8) * 255).filter(ImageFilter.MinFilter(3))) > 0)
    ys, xs = np.nonzero(edge)
    pts = np.stack([xs, ys], axis=1).astype(np.float64)
    cx, cy = (xs.min() + xs.max()) / 2, (ys.min() + ys.max()) / 2
    best = None
    for step in (16, 4, 1):
        for dx in range(-8, 9):
            for dy in range(-8, 9):
                x, y = cx + dx * step, cy + dy * step
                r = np.sqrt(((pts - (x, y)) ** 2).sum(axis=1)).max()
                if best is None or r < best[2]:
                    best = (x, y, r)
        cx, cy = best[0], best[1]
    return best


def place(img, center, scale, size):
    """把源图按 scale（输出像素/源像素）缩放，源图的 center 落到输出画布（size×size）的正中。预乘透明度再缩，边上不发黑。"""
    w = max(1, round(img.width * scale))
    small = img.convert("RGBa").resize((w, w), Image.LANCZOS).convert("RGBA")
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    ox = round(size / 2 - center[0] * scale)
    oy = round(size / 2 - center[1] * scale)
    assert ox >= 0 and oy >= 0, "缩小后的源图要整个落在画布里"
    out.alpha_composite(small, (ox, oy))
    return out


def with_shadow(fg, dp):
    """人物下面加一层很淡的投影（纸雕的影子）：往下 0.8dp、糊 1.2dp。"""
    a = fg.getchannel("A")
    shadow = Image.new("RGBA", fg.size, (70, 50, 30, 0))
    shadow.putalpha(a.point(lambda v: int(v * 0.30)))
    shadow = shadow.filter(ImageFilter.GaussianBlur(1.2 * dp))
    moved = Image.new("RGBA", fg.size, (0, 0, 0, 0))
    moved.paste(shadow, (0, round(0.8 * dp)))
    moved.alpha_composite(fg)
    return moved


def webp(img, path, quality=90):
    with tempfile.TemporaryDirectory() as t:
        png = os.path.join(t, "a.png")
        img.save(png)
        subprocess.run(["cwebp", "-quiet", "-q", str(quality), "-alpha_q", "100", "-m", "6", "-exact", png, "-o", path], check=True)


def trace(mask, turd, smooth, size=1024):
    """potrace 把黑白的掩码（先缩到 size×size：越小路径越短、细节越少）描成路径，交回（路径、size）。
    路径的坐标是缩过的像素的 10 倍、y 朝上（potrace 的习惯）。"""
    small = Image.fromarray(mask.astype(np.uint8) * 255).resize((size, size), Image.LANCZOS)
    with tempfile.TemporaryDirectory() as t:
        pbm = os.path.join(t, "m.pbm")
        svg = os.path.join(t, "m.svg")
        small.point(lambda v: 0 if v >= 128 else 255).convert("1").save(pbm)
        subprocess.run(["potrace", "-s", "-t", str(turd), "-a", str(smooth), "-O", "0.4", "-o", svg, pbm], check=True)
        text = open(svg, encoding="utf-8").read()
    paths = re.findall(r'<path d="([^"]+)"', text)
    d = " ".join(" ".join(p.split()) for p in paths)
    return d, size


def vector(d, src_h, center, scale_dp, size_dp, color, note):
    """potrace 的路径放进 size_dp 的画布：源图的 center 落在正中，源图一个像素是 scale_dp。"""
    # potrace：源像素 = (x/10, H - y/10)。再缩放、平移到画布。
    sx = scale_dp / 10.0
    tx = size_dp / 2 - center[0] * scale_dp
    ty = size_dp / 2 - center[1] * scale_dp + src_h * scale_dp
    return f"""<?xml version="1.0" encoding="utf-8"?>
<!-- {note}由 tools/make-icons.py 从 Miyu 的 logo 生成，不要手改。 -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="{size_dp}dp"
    android:height="{size_dp}dp"
    android:viewportWidth="{size_dp}"
    android:viewportHeight="{size_dp}">
    <group
        android:scaleX="{sx:.6f}"
        android:scaleY="{-sx:.6f}"
        android:translateX="{tx:.4f}"
        android:translateY="{ty:.4f}">
        <path
            android:fillColor="{color}"
            android:pathData="{d}" />
    </group>
</vector>
"""


def write(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        f.write(text)


def circle_mask(size, diameter):
    m = Image.new("L", (size * 4, size * 4), 0)
    o = (size - diameter) / 2 * 4
    ImageDraw.Draw(m).ellipse([o, o, o + diameter * 4, o + diameter * 4], fill=255)
    return m.resize((size, size), Image.LANCZOS)


def gradient(size):
    a = np.array([int(BG_FROM[3 + 2 * k:5 + 2 * k], 16) for k in range(3)], dtype=np.float64)
    b = np.array([int(BG_TO[3 + 2 * k:5 + 2 * k], 16) for k in range(3)], dtype=np.float64)
    yy, xx = np.mgrid[0:size, 0:size] / max(1, size - 1)
    t = ((xx + yy) / 2)[..., None]
    rgb = a + (b - a) * t
    return Image.fromarray(np.dstack([rgb, np.full((size, size), 255.0)]).astype(np.uint8), "RGBA")


def main():
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    preview = sys.argv[2] if len(sys.argv) > 2 else None
    figure, comp, dark = segment(sys.argv[1])
    cx, cy, r = enclosing(comp)
    scale_dp = FIT_RADIUS / r  # 源图一个像素是多少 dp
    print(f"人物外接圆：圆心 ({cx:.0f}, {cy:.0f})，半径 {r:.0f} 像素；一像素 = {scale_dp:.4f} dp")

    for name, k in DENSITIES.items():
        d = os.path.join(RES, f"mipmap-{name}")
        os.makedirs(d, exist_ok=True)
        size = round(108 * k)
        fg = with_shadow(place(figure, (cx, cy), scale_dp * k, size), k)
        webp(fg, os.path.join(d, "ic_launcher_foreground.webp"))
        # Android 7 的普通图标：logo 原图缩到 48dp。
        legacy = round(48 * k)
        src = Image.open(sys.argv[1]).convert("RGBa").resize((legacy, legacy), Image.LANCZOS).convert("RGBA")
        webp(src, os.path.join(d, "ic_launcher.webp"))
        # 圆的那一版：直径 44dp 的米白渐变圆里放人物，比例照自适应图标（可见的 72dp 对 44dp）。
        k2 = k * 44 / 72
        big = round(108 * k2)
        disc = gradient(big)
        disc.alpha_composite(with_shadow(place(figure, (cx, cy), scale_dp * k2, big), k2))
        disc.putalpha(circle_mask(big, round(72 * k2)))
        roundi = Image.new("RGBA", (legacy, legacy), (0, 0, 0, 0))
        off = (legacy - big) // 2
        roundi.paste(disc, (off, off), disc)
        webp(roundi, os.path.join(d, "ic_launcher_round.webp"))

    write(os.path.join(RES, "drawable", "ic_launcher_background.xml"), f"""<?xml version="1.0" encoding="utf-8"?>
<!-- 自适应图标的背景层：米白的渐变（logo 方块的光，左上亮、右下暗）。由 tools/make-icons.py 生成，不要手改。 -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path android:pathData="M0,0h108v108h-108z">
        <aapt:attr name="android:fillColor">
            <gradient
                android:type="linear"
                android:startX="0"
                android:startY="0"
                android:endX="108"
                android:endY="108"
                android:startColor="{BG_FROM}"
                android:endColor="{BG_TO}" />
        </aapt:attr>
    </path>
</vector>
""")
    # 单色层在 108dp 里，人物大约 50dp 宽：描 512 像素的就够细（xxxhdpi 上人物也只有 200 像素宽）。
    d, h = trace(dark, turd=30, smooth=1.0, size=512)
    k = h / 1024
    write(os.path.join(RES, "drawable", "ic_launcher_monochrome.xml"),
          vector(d, h, (cx * k, cy * k), scale_dp / k, 108, "#FF000000", "主题图标（Android 13 起）的单色层：人物里黑色的纸，蝴蝶结的米色边是镂空。"))
    # 通知的小图标：整个剪影放进 24dp 里、四周留 1dp。
    small = comp
    # 24dp 在 xxxhdpi 上是 96 像素：描 256 像素的就够。
    sd, sh = trace(small, turd=20, smooth=1.2, size=256)
    k = sh / 1024
    ys, xs = np.nonzero(small)
    ncx, ncy = (xs.min() + xs.max()) / 2, (ys.min() + ys.max()) / 2
    nscale = 22.0 / max(xs.max() - xs.min(), ys.max() - ys.min())
    write(os.path.join(RES, "drawable", "ic_notify.xml"),
          vector(sd, sh, (ncx * k, ncy * k), nscale / k, 24, "#FFFFFFFF", "通知栏的小图标：logo 人物的剪影（系统只用它的形状，颜色由系统定）。"))
    for name in ("ic_launcher", "ic_launcher_round"):
        write(os.path.join(RES, "mipmap-anydpi-v26", f"{name}.xml"), """<?xml version="1.0" encoding="utf-8"?>
<!-- 自适应图标（Android 8 起）：背景是米白的渐变，前景是 logo 的人物，Android 13 起的主题图标用单色层。由 tools/make-icons.py 生成。 -->
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_background" />
    <foreground android:drawable="@mipmap/ic_launcher_foreground" />
    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />
</adaptive-icon>
""")

    if preview:
        os.makedirs(preview, exist_ok=True)
        size = 432
        fg = with_shadow(place(figure, (cx, cy), scale_dp * 4, size), 4)
        bg = gradient(size)
        bg.alpha_composite(fg)
        guide = bg.copy()
        g = ImageDraw.Draw(guide)
        g.ellipse([size / 2 - 33 * 4, size / 2 - 33 * 4, size / 2 + 33 * 4, size / 2 + 33 * 4], outline=(255, 0, 0, 255), width=2)
        g.rectangle([18 * 4, 18 * 4, 90 * 4, 90 * 4], outline=(0, 0, 255, 255), width=2)
        guide.save(os.path.join(preview, "full-guide.png"))
        crop = bg.crop((72, 72, 360, 360))
        shapes = []
        for kind in ("circle", "squircle", "rounded", "teardrop"):
            m = Image.new("L", (288 * 4, 288 * 4), 0)
            dr = ImageDraw.Draw(m)
            s4 = 288 * 4
            if kind == "circle":
                dr.ellipse([0, 0, s4, s4], fill=255)
            elif kind == "rounded":
                dr.rounded_rectangle([0, 0, s4, s4], radius=s4 * 0.2, fill=255)
            elif kind == "teardrop":
                dr.rounded_rectangle([0, 0, s4, s4], radius=s4 * 0.5, fill=255)
                dr.rectangle([s4 / 2, s4 / 2, s4, s4], fill=255)
            else:
                yy, xx = np.mgrid[0:s4, 0:s4]
                u, v = np.abs(xx / s4 * 2 - 1), np.abs(yy / s4 * 2 - 1)
                m = Image.fromarray(((u ** 4 + v ** 4) <= 1).astype(np.uint8) * 255)
            m = m.resize((288, 288), Image.LANCZOS)
            t = Image.new("RGBA", (300, 300), (60, 60, 60, 255))
            c = crop.copy()
            c.putalpha(m)
            t.alpha_composite(c, (6, 6))
            shapes.append(t)
        row = Image.new("RGBA", (1200, 300))
        for k, t in enumerate(shapes):
            row.paste(t, (k * 300, 0))
        row.save(os.path.join(preview, "shapes.png"))


if __name__ == "__main__":
    main()
