#!/usr/bin/env python3
"""
Generate Samay's Google Play Store graphics without AI slop:
  - icon-512x512.png            (512x512 opaque PNG, exact vector geometry from ic_launcher_foreground.xml)
  - feature-graphic-1024x500.png (1024x500 opaque PNG, pure flat M3 Expressive geometry + Google Sans Flex)
  - screenshot-01..06.png       (1080x1920 opaque PNGs, clean Pixel-style editorial framing around real UI)

Also mirrors outputs directly into fastlane/metadata/android/en-US/images/ so `fastlane supply`
can upload everything in one command.

Usage:
  python3 tools/frame_store_assets.py --inputs shot1.png shot2.png ...
"""

from __future__ import annotations

import argparse
import math
import shutil
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parent.parent
FONT_PATH = ROOT / "app/src/main/res/font/google_sans_flex.ttf"
OUT_DIR = ROOT / "play-store-assets"
FASTLANE_IMAGES = ROOT / "fastlane/metadata/android/en-US/images"

# Samay Palette.CONCEPT exact tokens (from Palettes.kt)
PLUM_DEEP = (0x1C, 0x04, 0x24)
PLUM_CARD = (0x2B, 0x0C, 0x36)
PLUM_CARD_HI = (0x35, 0x13, 0x44)
PLUM_OUTLINE = (0x4A, 0x2A, 0x57)
LAVENDER_BG = (0xF2, 0xE7, 0xFA)
LAVENDER_SOFT = (0xF8, 0xF2, 0xFB)
LAVENDER_CONTAINER = (0xEA, 0xDE, 0xFF)
ON_DARK = (0xF1, 0xDF, 0xFF)
ON_DARK_MUTED = (0xB7, 0xA4, 0xC7)
ON_LIGHT = (0x21, 0x00, 0x5D)
ON_LIGHT_BODY = (0x3D, 0x2A, 0x51)
PRIMARY_LIGHT = (0x67, 0x50, 0xA4)
PRIMARY_DARK = (0xE5, 0x98, 0xFE)
CORAL = (0xFB, 0x7B, 0x88)
ON_CORAL = (0x39, 0x01, 0x0E)
SAGE = (0x4D, 0x66, 0x45)
WHITE = (0xFF, 0xFF, 0xFF)


def make_font(size: int, wght: int = 500, wdth: int = 100, opsz: int | None = None, rond: int = 0) -> ImageFont.FreeTypeFont:
    font = ImageFont.truetype(str(FONT_PATH), size)
    # Variation axes in google_sans_flex.ttf: [Optical Size, Width, Weight, Grade, Roundness, Slant]
    op = opsz if opsz is not None else max(6, min(144, size))
    font.set_variation_by_axes([op, wdth, wght, 0, rond, 0])
    return font


def lerp_rgb(c0: tuple[int, int, int], c1: tuple[int, int, int], t: float) -> tuple[int, int, int]:
    t = max(0.0, min(1.0, t))
    return tuple(int(round(c0[i] + (c1[i] - c0[i]) * t)) for i in range(3))


def _draw_capsule(draw: ImageDraw.ImageDraw, x0: float, y0: float, x1: float, y1: float, width: float, fill: tuple[int, int, int, int]) -> None:
    r = width / 2.0
    dx, dy = x1 - x0, y1 - y0
    length = math.hypot(dx, dy)
    if length > 0:
        nx, ny = -dy / length * r, dx / length * r
        draw.polygon([(x0 + nx, y0 + ny), (x1 + nx, y1 + ny), (x1 - nx, y1 - ny), (x0 - nx, y0 - ny)], fill=fill)
    draw.ellipse([x0 - r, y0 - r, x0 + r, y0 + r], fill=fill)
    draw.ellipse([x1 - r, y1 - r, x1 + r, y1 + r], fill=fill)


def render_app_icon_rgba(size: int, bg_rgb: tuple[int, int, int] = WHITE, rounded_radius: int = 0) -> Image.Image:
    """
    Exact supersampled render of Samay's launcher icon geometry (ic_launcher_foreground.xml):
      source 200x200 frame (maps 1:1 to 72dp visible icon viewport, optically centered via
      blurred perceptual Center-of-Weight so front blue disc sits balanced instead of high):
        back disc:   center (100.0, 116.0), r 59.0, flat #BBE2FE
        front disc:  center (100.5, 100.5), r 61.5, vertical linear gradient #3186FF -> #949DFF
                     clamped from y=65 to y=159
        hour hand:   4:00 (+30 deg), len 0.45*r, width 0.20*r, #C9E2FF
        minute hand: 12:00 (-90 deg), len 0.68*r, width 0.16*r, #FFFFFF
    """
    ss = 4
    s = size * ss
    scale = s / 200.0

    canvas = Image.new("RGBA", (s, s), bg_rgb + (255,))
    draw = ImageDraw.Draw(canvas)

    # Back disc (#BBE2FE)
    bx, by, br = 100.0 * scale, 116.0 * scale, 59.0 * scale
    draw.ellipse([bx - br, by - br, bx + br, by + br], fill=(0xBB, 0xE2, 0xFE, 255))

    # Front disc with clamped linear vertical gradient (#3186FF -> #949DFF)
    fx, fy, fr = 100.5 * scale, 100.5 * scale, 61.5 * scale
    y0, y1 = 65.0 * scale, 159.0 * scale
    grad = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    gdraw = ImageDraw.Draw(grad)
    c_top = (0x31, 0x86, 0xFF)
    c_bot = (0x94, 0x9D, 0xFF)
    ymin = max(0, int(math.floor(fy - fr)) - 2)
    ymax = min(s - 1, int(math.ceil(fy + fr)) + 2)
    for y in range(ymin, ymax + 1):
        t = (y - y0) / (y1 - y0)
        rgb = lerp_rgb(c_top, c_bot, t)
        gdraw.line([(0, y), (s, y)], fill=rgb + (255,))

    mask = Image.new("L", (s, s), 0)
    mdraw = ImageDraw.Draw(mask)
    mdraw.ellipse([fx - fr, fy - fr, fx + fr, fy + fr], fill=255)
    canvas.paste(grad, (0, 0), mask)

    # Crisp 4:00 clock hands centered on the front disc
    hdraw = ImageDraw.Draw(canvas)
    hr = math.radians(30.0)
    _draw_capsule(hdraw, fx, fy, fx + math.cos(hr) * fr * 0.45, fy + math.sin(hr) * fr * 0.45, fr * 0.20, (0xC9, 0xE2, 0xFF, 255))
    mr = math.radians(-90.0)
    _draw_capsule(hdraw, fx, fy, fx + math.cos(mr) * fr * 0.68, fy + math.sin(mr) * fr * 0.68, fr * 0.16, (0xFF, 0xFF, 0xFF, 255))

    if rounded_radius > 0:
        clip = Image.new("L", (s, s), 0)
        cdraw = ImageDraw.Draw(clip)
        cdraw.rounded_rectangle([0, 0, s - 1, s - 1], radius=rounded_radius * ss, fill=255)
        canvas.putalpha(clip)

    return canvas.resize((size, size), Image.Resampling.LANCZOS)


def generate_play_icon(out_path: Path) -> None:
    """512x512 opaque PNG for Google Play Console (Play applies its own squircle mask)."""
    icon = render_app_icon_rgba(512, bg_rgb=WHITE, rounded_radius=0).convert("RGB")
    icon.save(out_path, format="PNG", optimize=True)


def cookie_polygon(cx: float, cy: float, r_outer: float, r_inner: float, lobes: int = 12, samples: int = 360) -> list[tuple[float, float]]:
    """Smooth Material 3 Cookie12Sided scalloped silhouette."""
    pts: list[tuple[float, float]] = []
    mid = (r_outer + r_inner) * 0.5
    amp = (r_outer - r_inner) * 0.5
    for i in range(samples):
        a = (2.0 * math.pi * i) / samples
        r = mid + amp * math.cos(lobes * a)
        pts.append((cx + r * math.cos(a), cy + r * math.sin(a)))
    return pts


def draw_pill_tag(draw: ImageDraw.ImageDraw, x: int, y: int, text: str, font: ImageFont.FreeTypeFont,
                  bg: tuple[int, int, int], fg: tuple[int, int, int],
                  outline: tuple[int, int, int] | None = None, pad_x: int = 24, pad_y: int = 12, ss: int = 1) -> int:
    bbox = draw.textbbox((0, 0), text, font=font)
    tw, th = bbox[2] - bbox[0], bbox[3] - bbox[1]
    w = tw + pad_x * 2
    h = th + pad_y * 2
    r = h // 2
    draw.rounded_rectangle([x, y, x + w, y + h], radius=r, fill=bg, outline=outline, width=max(1, ss) if outline else 0)
    tx = x + pad_x - bbox[0]
    ty = y + (h - th) // 2 - bbox[1]
    draw.text((tx, ty), text, font=font, fill=fg)
    return w


def generate_feature_graphic(out_path: Path) -> None:
    """1024x500 flat Material 3 Expressive editorial banner (2x supersampled)."""
    ss = 2
    W, H = 1024 * ss, 500 * ss
    img = Image.new("RGBA", (W, H), PLUM_DEEP + (255,))
    draw = ImageDraw.Draw(img)

    # Subtle architectural tonal circle backdrop on far right (flat color, zero glossy AI gradients)
    draw.ellipse([540 * ss, -120 * ss, 1180 * ss, 520 * ss], fill=(0x24, 0x08, 0x2F, 255))
    draw.ellipse([650 * ss, 180 * ss, 1160 * ss, 690 * ss], fill=(0x2A, 0x0B, 0x36, 255))

    # --- LEFT COLUMN: Brand + Copy ---
    lx = 68 * ss

    # App icon squircle + eyebrow
    icon_sz = 56 * ss
    icon_img = render_app_icon_rgba(icon_sz, bg_rgb=WHITE, rounded_radius=16 * ss)
    img.alpha_composite(icon_img, (lx, 58 * ss))

    f_eyebrow = make_font(15 * ss, wght=650, wdth=105, opsz=18)
    draw.text((lx + icon_sz + 18 * ss, 76 * ss), "FREE · AD-FREE · OPEN SOURCE", font=f_eyebrow, fill=CORAL)

    # Hero title
    f_hero = make_font(96 * ss, wght=640, wdth=104, opsz=144, rond=25)
    draw.text((lx - 4 * ss, 134 * ss), "Samay", font=f_hero, fill=ON_DARK)

    # Clean concise tagline
    f_sub = make_font(27 * ss, wght=450, wdth=100, opsz=28)
    draw.text((lx, 260 * ss), "Expressive alarms, timers &", font=f_sub, fill=LAVENDER_CONTAINER)
    draw.text((lx, 298 * ss), "widgets — without the noise.", font=f_sub, fill=LAVENDER_CONTAINER)

    # Clean M3 tonal pills at bottom left
    f_pill = make_font(16 * ss, wght=580, wdth=100, opsz=18)
    py = 382 * ss
    w1 = draw_pill_tag(draw, lx, py, "Material 3 Expressive", f_pill, PLUM_CARD_HI, ON_DARK, outline=PLUM_OUTLINE,
                       pad_x=20 * ss, pad_y=12 * ss, ss=ss)
    draw_pill_tag(draw, lx + w1 + 12 * ss, py, "100% Offline", f_pill, PLUM_CARD_HI, ON_DARK_MUTED, outline=PLUM_OUTLINE,
                  pad_x=20 * ss, pad_y=12 * ss, ss=ss)

    # --- RIGHT VISUAL CLUSTER: Genuine Samay Components ---
    rx = 574 * ss

    # 1. Top card: 24h Alarm Horizon card
    hx0, hy0, hx1, hy1 = rx, 54 * ss, 964 * ss, 224 * ss
    draw.rounded_rectangle([hx0, hy0, hx1, hy1], radius=28 * ss, fill=PLUM_CARD, outline=PLUM_OUTLINE, width=1 * ss)

    f_card_lbl = make_font(14 * ss, wght=620, wdth=104, opsz=16)
    draw.text((hx0 + 24 * ss, hy0 + 20 * ss), "24H SOLAR HORIZON", font=f_card_lbl, fill=ON_DARK_MUTED)

    f_badge = make_font(14 * ss, wght=650, wdth=100, opsz=16)
    draw_pill_tag(draw, hx1 - 122 * ss, hy0 + 14 * ss, "6:45 AM", f_badge, CORAL, ON_CORAL,
                  pad_x=14 * ss, pad_y=7 * ss, ss=ss)

    # Draw smooth cosine solar wave across horizon card
    wx0, wx1 = hx0 + 24 * ss, hx1 - 24 * ss
    w_mid_y = hy0 + 106 * ss
    w_amp = 32 * ss
    # Horizon baseline
    draw.line([(wx0, w_mid_y), (wx1, w_mid_y)], fill=PLUM_OUTLINE, width=2 * ss)

    wave_pts = []
    steps = 120
    for i in range(steps + 1):
        t = i / steps
        x = wx0 + (wx1 - wx0) * t
        # Solar elevation cosine: peak at noon (t=0.5), trough at midnight (t=0, 1)
        y = w_mid_y + w_amp * math.cos(2.0 * math.pi * t)
        wave_pts.append((x, y))
    draw.line(wave_pts, fill=PRIMARY_DARK, width=4 * ss, joint="curve")

    # Armed alarm pins along the curve (6:45 AM -> t=0.281, 8:30 AM -> t=0.354, 10:30 PM -> t=0.937)
    for t_pin, is_next in [(0.281, True), (0.354, False), (0.937, False)]:
        px = wx0 + (wx1 - wx0) * t_pin
        py_pin = w_mid_y + w_amp * math.cos(2.0 * math.pi * t_pin)
        if is_next:
            draw.line([(px, py_pin), (px, hy1 - 36 * ss)], fill=CORAL, width=2 * ss)
            r_outer = 10 * ss
            draw.ellipse([px - r_outer, py_pin - r_outer, px + r_outer, py_pin + r_outer], fill=CORAL)
            r_in = 4 * ss
            draw.ellipse([px - r_in, py_pin - r_in, px + r_in, py_pin + r_in], fill=ON_CORAL)
        else:
            r_dot = 6 * ss
            draw.ellipse([px - r_dot, py_pin - r_dot, px + r_dot, py_pin + r_dot], fill=LAVENDER_CONTAINER)

    # Time axis markers
    f_axis = make_font(12 * ss, wght=500, wdth=100, opsz=14)
    for lbl, frac in [("12a", 0.0), ("6a", 0.25), ("12p", 0.5), ("6p", 0.75), ("12a", 1.0)]:
        ax = wx0 + (wx1 - wx0) * frac
        tb = draw.textbbox((0, 0), lbl, font=f_axis)
        tw = tb[2] - tb[0]
        if frac == 0.0:
            tx = ax
        elif frac == 1.0:
            tx = ax - tw
        else:
            tx = ax - tw / 2
        draw.text((tx, hy1 - 28 * ss), lbl, font=f_axis, fill=ON_DARK_MUTED)

    # 2. Bottom-left mini tile: Signature Coral Armed Alarm Tile
    ax0, ay0, ax1, ay1 = rx, 244 * ss, rx + 194 * ss, 446 * ss
    draw.rounded_rectangle([ax0, ay0, ax1, ay1], radius=32 * ss, fill=CORAL)
    f_alarm_h = make_font(104 * ss, wght=580, wdth=44, opsz=144)
    f_alarm_m = make_font(62 * ss, wght=540, wdth=50, opsz=96)
    f_am = make_font(18 * ss, wght=650, wdth=92, opsz=18)
    draw.text((ax0 + 20 * ss, ay0 + 8 * ss), "06", font=f_alarm_h, fill=ON_CORAL)
    draw.text((ax0 + 114 * ss, ay0 + 18 * ss), "45", font=f_alarm_m, fill=ON_CORAL)
    draw.text((ax0 + 120 * ss, ay0 + 90 * ss), "AM", font=f_am, fill=ON_CORAL)

    # Days row + pill switch ON
    f_days = make_font(14 * ss, wght=720, wdth=90, opsz=16)
    draw.text((ax0 + 22 * ss, ay1 - 44 * ss), "M T W T F", font=f_days, fill=ON_CORAL)
    # Minimal M3 switch ON
    sw_x0, sw_y0, sw_x1, sw_y1 = ax1 - 62 * ss, ay1 - 50 * ss, ax1 - 18 * ss, ay1 - 24 * ss
    draw.rounded_rectangle([sw_x0, sw_y0, sw_x1, sw_y1], radius=13 * ss, fill=ON_CORAL)
    draw.ellipse([sw_x1 - 22 * ss, sw_y0 + 4 * ss, sw_x1 - 4 * ss, sw_y1 - 4 * ss], fill=CORAL)

    # 3. Bottom-right mini widget: 12-Sided Cookie Stacked Digital Clock
    cx = rx + 296 * ss
    cy = 345 * ss
    poly = cookie_polygon(cx, cy, r_outer=102 * ss, r_inner=91 * ss, lobes=12)
    draw.polygon(poly, fill=LAVENDER_CONTAINER)
    f_ck = make_font(56 * ss, wght=760, wdth=96, opsz=144, rond=45)
    # Center "09" and "41" cleanly inside cookie
    for txt, dy in [("09", -58 * ss), ("41", 2 * ss)]:
        bb = draw.textbbox((0, 0), txt, font=f_ck)
        tw = bb[2] - bb[0]
        draw.text((cx - tw / 2 - bb[0], cy + dy - bb[1] + 4 * ss), txt, font=f_ck, fill=ON_LIGHT)
    f_ck_sub = make_font(13 * ss, wght=650, wdth=95, opsz=14)
    sub_txt = "Thu 24 · 6:45a"
    bb = draw.textbbox((0, 0), sub_txt, font=f_ck_sub)
    draw.text((cx - (bb[2] - bb[0]) / 2, cy + 54 * ss), sub_txt, font=f_ck_sub, fill=PRIMARY_LIGHT)

    out = img.resize((1024, 500), Image.Resampling.LANCZOS).convert("RGB")
    out.save(out_path, format="PNG", optimize=True)


def draw_pixel_framed_screenshot(
    shot_path: Path,
    out_path: Path,
    eyebrow: str,
    headline: str,
    dark_backdrop: bool,
    accent: tuple[int, int, int],
) -> None:
    """
    Frame a real Android screenshot at 1080x1920 with restrained flat Material 3 studio framing.
    Zero tilted 3D renders, zero AI gradients, zero clipart — huge readable screen, crisp typography.
    """
    W, H = 1080, 1920
    bg = PLUM_DEEP if dark_backdrop else LAVENDER_BG
    fg = ON_DARK if dark_backdrop else ON_LIGHT

    canvas = Image.new("RGBA", (W, H), bg + (255,))
    draw = ImageDraw.Draw(canvas)

    # Subtle tonal architectural arc in background (flat, whisper-quiet)
    arc_color = (0x24, 0x08, 0x2F, 255) if dark_backdrop else (0xE8, 0xD9, 0xF7, 255)
    draw.ellipse([-140, 620, W + 140, H + 520], fill=arc_color)

    # Top editorial typography block (y: 92..340)
    f_eye = make_font(26, wght=700, wdth=106, opsz=24)
    eb = draw.textbbox((0, 0), eyebrow, font=f_eye)
    ew = eb[2] - eb[0]
    draw.text(((W - ew) // 2 - eb[0], 86 - eb[1]), eyebrow, font=f_eye, fill=accent)

    f_head = make_font(66, wght=630, wdth=100, opsz=72, rond=20)
    lines = headline.split("\n")
    y_cursor = 140
    for line in lines:
        lb = draw.textbbox((0, 0), line, font=f_head)
        lw = lb[2] - lb[0]
        draw.text(((W - lw) // 2 - lb[0], y_cursor - lb[1]), line, font=f_head, fill=fg)
        y_cursor += 78

    # Load and fit screenshot into sleek modern Pixel phone slab
    raw = Image.open(shot_path).convert("RGBA")
    rw, rh = raw.size
    aspect = rw / rh

    # Keep the ENTIRE app UI (including floating ClockDock!) cleanly visible with generous scale
    target_screen_h = 1438
    target_screen_w = int(round(target_screen_h * aspect))
    max_screen_w = 720
    if target_screen_w > max_screen_w:
        target_screen_w = max_screen_w
        target_screen_h = int(round(target_screen_w / aspect))

    screen = raw.resize((target_screen_w, target_screen_h), Image.Resampling.LANCZOS)

    bezel = 16
    phone_w = target_screen_w + bezel * 2
    phone_h = target_screen_h + bezel * 2
    px0 = (W - phone_w) // 2
    py0 = 374 + max(0, (1470 - phone_h) // 2)
    px1 = px0 + phone_w
    py1 = py0 + phone_h

    outer_r = 68
    inner_r = outer_r - bezel

    # Soft diffused elevation shadow behind phone (clean studio lighting)
    shadow_layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    sdraw = ImageDraw.Draw(shadow_layer)
    shadow_alpha = 115 if dark_backdrop else 56
    sdraw.rounded_rectangle(
        [px0 - 2, py0 + 26, px1 + 2, py1 + 30],
        radius=outer_r,
        fill=(12, 4, 20, shadow_alpha),
    )
    shadow_layer = shadow_layer.filter(ImageFilter.GaussianBlur(radius=34))
    canvas.alpha_composite(shadow_layer)

    # Hardware chassis (matte obsidian + hairline titanium rim)
    draw = ImageDraw.Draw(canvas)
    rim_col = (0x46, 0x3A, 0x54, 255) if dark_backdrop else (0x2E, 0x29, 0x35, 255)
    body_col = (0x14, 0x12, 0x18, 255)
    draw.rounded_rectangle([px0 - 2, py0 - 2, px1 + 2, py1 + 2], radius=outer_r + 2, fill=rim_col)
    draw.rounded_rectangle([px0, py0, px1, py1], radius=outer_r, fill=body_col)

    # Side hardware buttons (subtle Pixel power + volume rockers on right edge)
    btn_col = (0x3A, 0x31, 0x45, 255) if dark_backdrop else (0x26, 0x22, 0x2D, 255)
    draw.rounded_rectangle([px1 + 1, py0 + 260, px1 + 6, py0 + 345], radius=3, fill=btn_col)
    draw.rounded_rectangle([px1 + 1, py0 + 390, px1 + 6, py0 + 540], radius=3, fill=btn_col)

    # Rounded mask for screen image
    sx0, sy0 = px0 + bezel, py0 + bezel
    smask = Image.new("L", (target_screen_w, target_screen_h), 0)
    ImageDraw.Draw(smask).rounded_rectangle([0, 0, target_screen_w - 1, target_screen_h - 1], radius=inner_r, fill=255)
    canvas.paste(screen, (sx0, sy0), smask)

    # Subtle Pixel punch-hole camera centered cleanly in top status-bar padding
    cam_cx = sx0 + target_screen_w // 2
    cam_cy = sy0 + 26
    cam_r = 10
    draw.ellipse([cam_cx - cam_r, cam_cy - cam_r, cam_cx + cam_r, cam_cy + cam_r], fill=(0x11, 0x0F, 0x15, 255))
    draw.ellipse([cam_cx - 4, cam_cy - 4, cam_cx + 4, cam_cy + 4], fill=(0x24, 0x21, 0x30, 255))

    # Subtle gesture pill indicator at bottom center of screen
    bar_w, bar_h = 148, 7
    bx0 = sx0 + (target_screen_w - bar_w) // 2
    by0 = sy0 + target_screen_h - 20
    # Sample bottom-center screen pixel luminance to pick light or dark pill
    sample = screen.getpixel((target_screen_w // 2, target_screen_h - 32))
    lum = 0.2126 * sample[0] + 0.7152 * sample[1] + 0.0722 * sample[2]
    bar_col = (245, 238, 255, 140) if lum < 128 else (38, 24, 56, 110)
    bar_overlay = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    ImageDraw.Draw(bar_overlay).rounded_rectangle([bx0, by0, bx0 + bar_w, by0 + bar_h], radius=4, fill=bar_col)
    canvas.alpha_composite(bar_overlay)

    canvas.convert("RGB").save(out_path, format="PNG", optimize=True)


DEFAULT_SLIDES = [
    ("24H SOLAR HORIZON", "See your whole day\nat a glance", True, CORAL),
    ("TACTILE TIMERS", "Tap, wind, or swipe\nright on the digits", False, PRIMARY_LIGHT),
    ("MULTI-TIMERS", "Wavy progress rings\nwith live notifications", True, PRIMARY_DARK),
    ("WORLD CLOCK", "Compare cities on\none analog face", False, SAGE),
    ("5 HOME WIDGETS", "Cookie clocks & live\nhorizon widgets", True, CORAL),
    ("FREE · AD-FREE · FOSS", "Material You, AMOLED\n& zero network access", False, PRIMARY_LIGHT),
]


def main() -> None:
    parser = argparse.ArgumentParser(description="Generate Samay Google Play Store assets.")
    parser.add_argument("--inputs", nargs="+", required=True, help="Ordered list of raw phone screenshot PNGs (up to 6).")
    parser.add_argument("--out", default=str(OUT_DIR), help="Output directory (default: play-store-assets/).")
    parser.add_argument("--sync-fastlane", action="store_true", default=True, help="Mirror generated graphics into fastlane/metadata.")
    args = parser.parse_args()

    out_dir = Path(args.out)
    out_dir.mkdir(parents=True, exist_ok=True)

    icon_path = out_dir / "icon-512x512.png"
    feature_path = out_dir / "feature-graphic-1024x500.png"
    generate_play_icon(icon_path)
    generate_feature_graphic(feature_path)
    print(f"Generated {icon_path}")
    print(f"Generated {feature_path}")

    shot_outputs: list[Path] = []
    for idx, raw_str in enumerate(args.inputs[: len(DEFAULT_SLIDES)], start=1):
        eyebrow, headline, dark_bg, accent = DEFAULT_SLIDES[idx - 1]
        out_shot = out_dir / f"screenshot-{idx:02d}.png"
        draw_pixel_framed_screenshot(Path(raw_str), out_shot, eyebrow, headline, dark_bg, accent)
        shot_outputs.append(out_shot)
        print(f"Generated {out_shot} <- {raw_str}")

    if args.sync_fastlane:
        FASTLANE_IMAGES.mkdir(parents=True, exist_ok=True)
        phones_dir = FASTLANE_IMAGES / "phoneScreenshots"
        phones_dir.mkdir(parents=True, exist_ok=True)
        shutil.copy2(icon_path, FASTLANE_IMAGES / "icon.png")
        shutil.copy2(feature_path, FASTLANE_IMAGES / "featureGraphic.png")
        for idx, shot in enumerate(shot_outputs, start=1):
            shutil.copy2(shot, phones_dir / f"{idx}.png")
        print(f"Synced graphics to {FASTLANE_IMAGES}")


if __name__ == "__main__":
    main()
