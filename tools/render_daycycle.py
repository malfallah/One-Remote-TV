"""Render a desert scene at several times of day, 1920x1080, as a quality proof for a day/night background.

Usage: python -I tools/render_daycycle.py themes/desert/wallpapers --frames
Needs numpy and Pillow. Everything is drawn in float, then dithered to 8 bit so gradients do not band.
"""
import math
import os
import sys

import numpy as np
from PIL import Image, ImageFilter

W, H = 1920, 1080
HORIZON = 0.62  # horizon height as a fraction of the screen
rng = np.random.default_rng(7)
yy, xx = np.mgrid[0:H, 0:W].astype(np.float32)
u, v = xx / W, yy / H


def c(hexs):
    return np.array([int(hexs[i:i + 2], 16) for i in (1, 3, 5)], np.float32) / 255


def lerp(a, b, t):
    return a + (b - a) * t


def smooth(a, sigma):
    """Gaussian blur of a 1D array, edges held."""
    r = int(sigma * 3)
    k = np.exp(-0.5 * (np.arange(-r, r + 1) / sigma) ** 2)
    k /= k.sum()
    return np.convolve(np.pad(a, r, mode="edge"), k, mode="valid")


def fbm(x, octaves, seed):
    """1D fractal noise from random sine sums: smooth, natural-looking ridge lines."""
    r = np.random.default_rng(seed)
    out = np.zeros_like(x)
    amp, freq = 1.0, 1.0
    for _ in range(octaves):
        ph = r.uniform(0, 6.3)
        out += amp * np.sin(x * freq * 2 * math.pi + ph) * (0.6 + 0.4 * np.sin(x * freq * 0.7 + ph * 2))
        amp *= 0.5
        freq *= 2.1
    return out


# Times of day: sky zenith/horizon colours, sun (x, y, colour, glow strength), sand light, night amount
TIMES = {
    "1-night": dict(zen=c("#03061a"), hor=c("#1a2347"), glow=c("#3a4a8a"), sun=(0.72, 0.18), body="moon",
                    sunc=c("#f4f1e6"), glowk=0.35, sand=c("#2b3150"), shadow=c("#090c1c"), light=0.25, stars=1.0),
    "2-sunrise": dict(zen=c("#24305e"), hor=c("#ffb38a"), glow=c("#ff8a5c"), sun=(0.22, 0.585), body="sun",
                      sunc=c("#fff1d0"), glowk=1.0, sand=c("#e0956a"), shadow=c("#5a2c3a"), light=0.75, stars=0.08),
    "3-day": dict(zen=c("#2f6fd0"), hor=c("#bcd9f2"), glow=c("#fff3dc"), sun=(0.58, 0.16), body="sun",
                  sunc=c("#fffaf0"), glowk=0.55, sand=c("#e7b77e"), shadow=c("#9a6644"), light=1.0, stars=0.0),
    "4-sunset": dict(zen=c("#2a1d52"), hor=c("#ff9b54"), glow=c("#ff6a3d"), sun=(0.78, 0.6), body="sun",
                     sunc=c("#ffe2a8"), glowk=1.15, sand=c("#c9704a"), shadow=c("#3d1a2e"), light=0.8, stars=0.05),
}


def render(t):
    img = np.zeros((H, W, 3), np.float32)
    # Sky: zenith to horizon with a soft exponential curve
    k = np.clip(v / HORIZON, 0, 1) ** 1.6
    img[:] = lerp(t["zen"], t["hor"], k[..., None])
    gx, gy = t.get("glow_at", t["sun"])
    d = np.sqrt(((u - gx) * W / H) ** 2 + (v - gy) ** 2)
    # Glow around the sun (Mie-like) plus a wide warm band along the horizon on that side
    img += t["glow"] * (np.exp(-d / 0.09) * 0.55 + np.exp(-d / 0.32) * 0.35)[..., None] * t["glowk"]
    band = np.exp(-((v - HORIZON) / 0.07) ** 2) * np.exp(-np.abs(u - gx) / 0.6)
    sx, sy = t["sun"]
    d = np.sqrt(((u - sx) * W / H) ** 2 + (v - sy) ** 2)
    img += t["glow"] * (band * 0.35 * t["glowk"])[..., None]
    # Stars and a faint milky way
    if t["stars"] > 0:
        n = 1400
        fixed = np.random.default_rng(99)   # the same sky in every frame, so stars hold still across fades
        px, py = fixed.integers(0, W, n), fixed.integers(0, int(H * HORIZON), n)
        mag = fixed.random(n) ** 3
        star = np.zeros((H, W), np.float32)
        star[py, px] = mag * 1.6
        star = np.array(Image.fromarray((np.clip(star, 0, 1) * 255).astype(np.uint8)).filter(
            ImageFilter.GaussianBlur(0.7)), np.float32) / 255 * 2.2
        mw = np.exp(-((v - (0.55 - 0.5 * u)) / 0.09) ** 2) * (0.5 + 0.5 * np.sin(u * 40 + v * 13) * np.sin(u * 17))
        sky_mask = (v < HORIZON).astype(np.float32)
        img += ((star + mw * 0.06) * t["stars"] * sky_mask)[..., None] * np.array([0.9, 0.95, 1.0], np.float32)
    # Sun or moon disc with a soft edge
    r = 0.045 if t["body"] == "sun" else 0.035
    disc = np.clip((r - d) / 0.004, 0, 1)
    if t["body"] == "moon":
        d2 = np.sqrt(((u - sx - 0.012) * W / H) ** 2 + (v - sy + 0.006) ** 2)
        disc *= np.clip(0.35 + (d2 - r * 0.85) / 0.02, 0.18, 1)  # gibbous shading
    img = lerp(img, np.broadcast_to(t["sunc"] * (1.25 if t["body"] == "sun" else 1.0), img.shape), disc[..., None])
    # Dunes: far to near, each layer hazier with distance, lit faces towards the sun
    layers = [(0.635, 0.018, 3, 11, 0.70), (0.68, 0.03, 2.2, 23, 0.48), (0.75, 0.045, 1.6, 31, 0.28),
              (0.85, 0.06, 1.1, 41, 0.12), (0.95, 0.05, 0.8, 53, 0.0)]
    ground = None
    for base, amp, scale, seed, haze in layers:
        ridge = base + amp * fbm(u[0] * scale, 3, seed)
        ridge = smooth(ridge, 6)
        # Which way each stretch of dune faces, judged over a wide window so faces read as whole planes
        below = v >= ridge[None, :]
        gap = v - ridge[None, :]
        # Contact shadow: this dune darkens the strip of the dune behind it, just above its crest
        if ground is not None:
            occl = np.exp(-np.clip(-gap, 0, None) / 0.018) * (~below) * ground
            img *= (1 - 0.24 * occl)[..., None]
        depth = np.clip(gap / 0.11, 0, 1)
        near_sun = np.exp(-np.abs(u[0] - sx) / 0.45)[None, :]
        light = t["light"] * (0.92 - 0.55 * depth ** 0.8) * (0.72 + 0.28 * near_sun)
        lit = lerp(t["shadow"], t["sand"], np.clip(light, 0, 1)[..., None])
        rim = np.exp(-(gap / 0.0035) ** 2) * below * t["light"] * (0.10 + 0.25 * near_sun)
        lit = lit + t["sunc"] * rim[..., None]
        fogged = lerp(lit, lerp(t["hor"], t["sand"], 0.4) * 0.9 + t["glow"] * 0.1, haze)
        img = np.where(below[..., None], fogged, img)
        ground = below if ground is None else (ground | below)
    # Gentle vignette, then dither to 8 bit
    vig = 1 - 0.28 * (((u - 0.5) * 1.2) ** 2 + ((v - 0.45) * 1.4) ** 2)
    img *= vig[..., None]
    img = np.clip(img, 0, 1) * 255 + rng.uniform(-0.75, 0.75, img.shape)
    return Image.fromarray(np.clip(img, 0, 255).astype(np.uint8))


# The reference day of wallpaper_day_cycle: sunrise 06:00, sunset 18:00. Looks are held, then blended in between.
KEYS = [(0, "1-night"), (300, "1-night"), (375, "2-sunrise"), (480, "3-day"), (960, "3-day"),
        (1065, "4-sunset"), (1140, "1-night"), (1440, "1-night")]
BLEND = ("zen", "hor", "glow", "sunc", "glowk", "sand", "shadow", "light", "stars")


def look(ref):
    for (m0, a), (m1, b) in zip(KEYS, KEYS[1:]):
        if m0 <= ref <= m1:
            f = 0 if m1 == m0 else (ref - m0) / (m1 - m0)
            f = f * f * (3 - 2 * f)   # ease, so colours settle into each look
            t = {k: lerp(TIMES[a][k], TIMES[b][k], f) for k in BLEND}
            break
    day = (ref - 360) / 720
    if 0 <= day <= 1:   # the sun's arc, from just under the left horizon to just under the right
        t["sun"] = (0.06 + 0.88 * day, 0.645 - 0.50 * math.sin(math.pi * day))
        t["body"] = "sun"
    else:
        night = ((ref - 1080) % 1440) / 720
        t["sun"] = (0.06 + 0.88 * night, 0.66 - 0.48 * math.sin(math.pi * night))
        t["body"] = "moon"
        t["sunc"] = TIMES["1-night"]["sunc"]
        # Twilight: the glow stays where the sun went down (or will come up) for about 90 minutes, then follows
        # the moon. Beyond the horizon the sun keeps sinking, so the glow fades down into the dunes.
        after, before = (ref - 1080) % 1440, (360 - ref) % 1440
        if after <= before:
            sun_at, w = (0.94, 0.66 + after / 900), max(0.0, 1 - after / 90)
        else:
            sun_at, w = (0.06, 0.66 + before / 900), max(0.0, 1 - before / 90)
        t["glow_at"] = (lerp(t["sun"][0], sun_at[0], w), lerp(t["sun"][1], sun_at[1], w))
    return t


if __name__ == "__main__":
    out = sys.argv[1]
    os.makedirs(out, exist_ok=True)
    if len(sys.argv) > 2 and sys.argv[2] == "--frames":
        count = 48
        for i in range(count):
            ref = i * 1440 / count + 1440 / count / 2   # the middle of each half-hour slot
            render(look(ref)).save(os.path.join(out, f"desert-{i:02d}.jpg"), quality=90, optimize=True)
            print("frame", i, f"{int(ref) // 60:02d}:{int(ref) % 60:02d}")
    else:
        for name, t in TIMES.items():
            render(t).save(os.path.join(out, f"desert-{name}.jpg"), quality=92, optimize=True)
            print("wrote", name)
