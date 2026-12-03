"""Shared RSRP Signal Level legend PNG renderer & KML ScreenOverlay builder."""

from __future__ import annotations

import html
import io
from pathlib import Path
from typing import Any

from PIL import Image, ImageDraw, ImageFont

LEGEND_ENTRY_PATH = "files/rsrp_legend.png"

RSRP_TIERS: tuple[tuple[int, str, str, str], ...] = (
    (1, "≥ -85 dBm (Excellent)", "#10b981", "ff81b910"),
    (2, "-85 to -95 dBm (Good)", "#22c55e", "ff5ec522"),
    (3, "-95 to -105 dBm (Fair)", "#eab308", "ff08b3ea"),
    (4, "-105 to -115 dBm (Poor)", "#f97316", "ff1673f9"),
    (5, "< -115 dBm (Bad)", "#ef4444", "ff4444ef"),
)

LEGACY_SIM2_TO_STANDARD_KML: dict[str, str] = {
    "fff8bd38": "ff81b910",
    "fff88c81": "ff5ec522",
    "fffa8ba7": "ff08b3ea",
    "fff979e8": "ff1673f9",
    "ffb672f4": "ff4444ef",
}

LEGACY_SIM2_TO_STANDARD_HTML: dict[str, str] = {
    "#38bdf8": "#10b981",
    "#818cf8": "#22c55e",
    "#a78bfa": "#eab308",
    "#e879f9": "#f97316",
    "#f472b6": "#ef4444",
}

RENDER_SCALE = 2
ROW_STEP = 28


def rsrp_tier_key(rsrp: int | float) -> int:
    if rsrp >= -85:
        return 1
    if rsrp >= -95:
        return 2
    if rsrp >= -105:
        return 3
    if rsrp >= -115:
        return 4
    return 5


def compute_rsrp_tier_stats(
    sim1_rsrps: list[int | float],
    sim2_rsrps: list[int | float] | None = None,
) -> list[dict[str, Any]]:
    c1 = {k: 0 for k, _, _, _ in RSRP_TIERS}
    c2 = {k: 0 for k, _, _, _ in RSRP_TIERS}
    for v in sim1_rsrps:
        c1[rsrp_tier_key(v)] += 1
    s2 = sim2_rsrps or []
    for v in s2:
        c2[rsrp_tier_key(v)] += 1

    t1 = len(sim1_rsrps)
    t2 = len(s2)
    stats: list[dict[str, Any]] = []
    for key, label, html_hex, kml_color in RSRP_TIERS:
        stats.append(
            {
                "key": key,
                "label": label,
                "html_hex": html_hex,
                "kml_color": kml_color,
                "sim1_count": c1[key],
                "sim1_pct": (c1[key] * 100.0 / t1) if t1 > 0 else 0.0,
                "sim2_count": c2[key],
                "sim2_pct": (c2[key] * 100.0 / t2) if t2 > 0 else 0.0,
            }
        )
    return stats


def _hex_to_rgba(hex_color: str, alpha: int = 255) -> tuple[int, int, int, int]:
    h = hex_color.lstrip("#")
    return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), alpha)


def _load_font(size: int, bold: bool = False) -> ImageFont.FreeTypeFont | ImageFont.ImageFont:
    candidates = (
        [
            "C:/Windows/Fonts/segoeuib.ttf",
            "C:/Windows/Fonts/arialbd.ttf",
            "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
        ]
        if bold
        else [
            "C:/Windows/Fonts/segoeui.ttf",
            "C:/Windows/Fonts/arial.ttf",
            "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
        ]
    )
    for fp in candidates:
        if Path(fp).exists():
            try:
                return ImageFont.truetype(fp, size=size)
            except OSError:
                continue
    return ImageFont.load_default()


def _truncate(text: str, max_len: int) -> str:
    return text if len(text) <= max_len else text[: max_len - 1] + "…"


def render_legend_png(
    sim1_label: str,
    sim2_label: str | None,
    has_sim2: bool,
    tier_stats: list[dict[str, Any]],
    title: str = "RSRP SIGNAL LEVEL (dBm)",
) -> tuple[int, int, bytes]:
    rows = max(len(tier_stats), 1)
    logical_w = 432 if has_sim2 else 352
    header_h = 96 if has_sim2 else 76
    logical_h = header_h + rows * ROW_STEP + 16

    s = RENDER_SCALE
    img = Image.new("RGBA", (logical_w * s, logical_h * s), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)

    # Dark rounded card + border (matches KmlLegendRenderer.kt)
    draw.rounded_rectangle(
        [1 * s, 1 * s, (logical_w - 1) * s, (logical_h - 1) * s],
        radius=14 * s,
        fill=(15, 23, 42, 235),
        outline=(51, 65, 85, 255),
        width=max(2, int(1.5 * s)),
    )

    f_title = _load_font(int(12.5 * s), bold=True)
    f_sub = _load_font(int(11 * s), bold=True)
    f_col = _load_font(int(10 * s), bold=True)
    f_row = _load_font(int(12.5 * s), bold=False)
    f_pct = _load_font(int(11.5 * s), bold=True)

    draw.text((18 * s, 16 * s), title, fill=(148, 163, 184, 255), font=f_title)
    subtitle = (
        f"{_truncate(sim1_label, 22)}  |  {_truncate(sim2_label or 'SIM 2', 22)}"
        if has_sim2
        else _truncate(sim1_label, 36)
    )
    draw.text((18 * s, 35 * s), subtitle, fill=(203, 213, 225, 255), font=f_sub)

    if has_sim2:
        draw.text((44 * s, 56 * s), "RANGE", fill=(148, 163, 184, 255), font=f_col)
        draw.text(((logical_w - 86) * s, 56 * s), "SIM 1", fill=(148, 163, 184, 255), font=f_col, anchor="ra")
        draw.text(((logical_w - 18) * s, 56 * s), "SIM 2", fill=(148, 163, 184, 255), font=f_col, anchor="ra")
        draw.line([(18 * s, 74 * s), ((logical_w - 18) * s, 74 * s)], fill=(30, 41, 59, 255), width=s)
        first_row_top = 86
    else:
        draw.line([(18 * s, 56 * s), ((logical_w - 18) * s, 56 * s)], fill=(30, 41, 59, 255), width=s)
        first_row_top = 66

    for idx, stat in enumerate(tier_stats):
        row_top = first_row_top + idx * ROW_STEP
        swatch_rgba = _hex_to_rgba(stat["html_hex"], 255)
        draw.rounded_rectangle(
            [18 * s, (row_top + 3) * s, 32 * s, (row_top + 17) * s],
            radius=3 * s,
            fill=swatch_rgba,
        )
        draw.text((44 * s, (row_top + 2) * s), stat["label"], fill=(248, 250, 252, 255), font=f_row)
        p1_str = f'{stat["sim1_pct"]:.1f}%'
        if has_sim2:
            p2_str = f'{stat["sim2_pct"]:.1f}%'
            draw.text(((logical_w - 86) * s, (row_top + 3) * s), p1_str, fill=(226, 232, 240, 255), font=f_pct, anchor="ra")
            draw.text(((logical_w - 18) * s, (row_top + 3) * s), p2_str, fill=(226, 232, 240, 255), font=f_pct, anchor="ra")
        else:
            draw.text(((logical_w - 18) * s, (row_top + 3) * s), p1_str, fill=(226, 232, 240, 255), font=f_pct, anchor="ra")

    buf = io.BytesIO()
    img.save(buf, format="PNG", optimize=True)
    return logical_w, logical_h, buf.getvalue()


def build_legend_screen_overlay_xml(
    sim1_label: str,
    sim2_label: str | None,
    has_sim2: bool,
    tier_stats: list[dict[str, Any]],
    width: int,
    height: int,
    title: str = "RSRP SIGNAL LEVEL (dBm)",
) -> str:
    rows_html = []
    for stat in tier_stats:
        safe_label = html.escape(stat["label"])
        p1 = f'{stat["sim1_pct"]:.1f}% ({stat["sim1_count"]})'
        sim2_cell = f'<td style="text-align:right;">{stat["sim2_pct"]:.1f}% ({stat["sim2_count"]})</td>' if has_sim2 else ""
        rows_html.append(
            f'<tr><td style="text-align:center;"><span style="display:inline-block;width:12px;height:12px;'
            f'background:{stat["html_hex"]};border-radius:2px;"></span></td>'
            f'<td>{safe_label}</td><td style="text-align:right;">{p1}</td>{sim2_cell}</tr>'
        )
    pct_headers = "<th>SIM 1</th><th>SIM 2</th>" if has_sim2 else "<th>Share</th>"
    subtitle = html.escape(f"{sim1_label} | {sim2_label or 'SIM 2'}" if has_sim2 else sim1_label)
    return (
        "  <ScreenOverlay>\n"
        "    <name>RSRP Signal Legend</name>\n"
        "    <description><![CDATA[\n"
        '      <div style="font-family:Arial,sans-serif; color:#0f172a;">\n'
        f"        <b>{html.escape(title)}</b><br/>\n"
        f'        <span style="font-size:11px; color:#475569;">{subtitle}</span>\n'
        '        <table border="1" cellpadding="4" cellspacing="0" style="border-collapse:collapse; margin-top:6px; font-size:12px;">\n'
        f"          <tr><th>Color</th><th>Range</th>{pct_headers}</tr>\n"
        f"          {''.join(rows_html)}\n"
        "        </table>\n"
        "      </div>\n"
        "    ]]></description>\n"
        f"    <Icon><href>{LEGEND_ENTRY_PATH}</href></Icon>\n"
        '    <overlayXY x="0" y="0" xunits="fraction" yunits="fraction"/>\n'
        '    <screenXY x="16" y="44" xunits="pixels" yunits="pixels"/>\n'
        '    <rotationXY x="0" y="0" xunits="fraction" yunits="fraction"/>\n'
        f'    <size x="{width}" y="{height}" xunits="pixels" yunits="pixels"/>\n'
        "  </ScreenOverlay>\n"
    )
