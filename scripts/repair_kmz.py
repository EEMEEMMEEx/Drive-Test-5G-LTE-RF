"""Repair legacy Drive Test KMZ files: clamp floating LineStrings to ground,
unify SIM 2 colors to standard green->red RSRP palette, and bundle RSRP % legend.

Usage:
    python scripts/repair_kmz.py "path/to/ทดสอบ 4G.kmz"
    python scripts/repair_kmz.py --dir exports/
    python scripts/repair_kmz.py "file.kmz" --in-place
"""

from __future__ import annotations

import argparse
import re
import sys
import tempfile
import zipfile
from pathlib import Path

SCRIPT_DIR = Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

from kml_legend import (  # noqa: E402
    LEGACY_SIM2_TO_STANDARD_HTML,
    LEGACY_SIM2_TO_STANDARD_KML,
    LEGEND_ENTRY_PATH,
    build_legend_screen_overlay_xml,
    compute_rsrp_tier_stats,
    render_legend_png,
)

LINESTRING_RE = re.compile(r"<LineString\b[^>]*>.*?</LineString>", re.IGNORECASE | re.DOTALL)
ALTITUDE_MODE_RE = re.compile(r"<altitudeMode>\s*relativeToGround\s*</altitudeMode>", re.IGNORECASE)
ANY_ALTITUDE_MODE_RE = re.compile(r"<altitudeMode>.*?</altitudeMode>", re.IGNORECASE | re.DOTALL)
TESSELLATE_RE = re.compile(r"<tessellate>\s*1\s*</tessellate>", re.IGNORECASE)
SCREEN_OVERLAY_RE = re.compile(
    r"\s*<ScreenOverlay\b[^>]*>\s*<name>\s*RSRP Signal Legend\s*</name>.*?</ScreenOverlay>\s*",
    re.IGNORECASE | re.DOTALL,
)
PLACEMARK_RE = re.compile(r"<Placemark\b[^>]*>.*?</Placemark>", re.IGNORECASE | re.DOTALL)
EXT_RSRP_RE = re.compile(r'<Data\s+name="RSRP_dBm"\s*>\s*<value>\s*(-?\d+)\s*</value>\s*</Data>', re.IGNORECASE)
EXT_SIM_RE = re.compile(r'<Data\s+name="SIM_Slot"\s*>\s*<value>\s*SIM\s*([12])\s*</value>\s*</Data>', re.IGNORECASE)
NAME_RSRP_RE = re.compile(r"<name>[^<]*?(-?\d+)\s*dBm[^<]*?</name>", re.IGNORECASE)
SIM2_HINT_RE = re.compile(r"(?:SIM\s*2|line_s2_tier|point_s2_tier|\bS2\s*#)", re.IGNORECASE)
SIM_FOLDER_LABEL_RE = re.compile(r"<Folder>\s*<name>\s*(SIM\s*([12])[^<]*?)\s*</name>", re.IGNORECASE)


def _fix_linestring_block(match: re.Match[str]) -> str:
    block = match.group(0)
    if ALTITUDE_MODE_RE.search(block):
        block = ALTITUDE_MODE_RE.sub("<altitudeMode>clampToGround</altitudeMode>", block)
    elif not ANY_ALTITUDE_MODE_RE.search(block):
        block = re.sub(
            r"(<LineString\b[^>]*>)",
            r"\1<altitudeMode>clampToGround</altitudeMode>",
            block,
            count=1,
            flags=re.IGNORECASE,
        )

    if not TESSELLATE_RE.search(block):
        block = re.sub(
            r"(<LineString\b[^>]*>)",
            r"\1<tessellate>1</tessellate>",
            block,
            count=1,
            flags=re.IGNORECASE,
        )
    return block


def _extract_rsrp_samples(kml_text: str) -> tuple[list[int], list[int], str, str | None]:
    sim1_rsrps: list[int] = []
    sim2_rsrps: list[int] = []

    for pm_match in PLACEMARK_RE.finditer(kml_text):
        pm = pm_match.group(0)
        # Skip route segments when survey points with ExtendedData exist; count Point placemarks primarily
        is_point = "<Point>" in pm or "<point>" in pm
        m_ext = EXT_RSRP_RE.search(pm)
        if m_ext:
            rsrp_val = int(m_ext.group(1))
            m_sim = EXT_SIM_RE.search(pm)
            is_s2 = (m_sim and m_sim.group(1) == "2") or (not m_sim and bool(SIM2_HINT_RE.search(pm)))
            if is_s2:
                sim2_rsrps.append(rsrp_val)
            else:
                sim1_rsrps.append(rsrp_val)
        elif is_point:
            m_name = NAME_RSRP_RE.search(pm)
            if m_name:
                rsrp_val = int(m_name.group(1))
                if SIM2_HINT_RE.search(pm):
                    sim2_rsrps.append(rsrp_val)
                else:
                    sim1_rsrps.append(rsrp_val)

    # Fallback: if file only contains LineString placemarks (no Point placemarks), parse segment names
    if not sim1_rsrps and not sim2_rsrps:
        for pm_match in PLACEMARK_RE.finditer(kml_text):
            pm = pm_match.group(0)
            m_name = NAME_RSRP_RE.search(pm)
            if m_name:
                rsrp_val = int(m_name.group(1))
                if SIM2_HINT_RE.search(pm):
                    sim2_rsrps.append(rsrp_val)
                else:
                    sim1_rsrps.append(rsrp_val)

    sim1_label = "SIM 1"
    sim2_label: str | None = None
    for fm in SIM_FOLDER_LABEL_RE.finditer(kml_text):
        full_label = fm.group(1).strip()
        slot = fm.group(2)
        if slot == "1" and sim1_label == "SIM 1" and "·" not in full_label:
            sim1_label = full_label
        elif slot == "2" and sim2_label is None and "·" not in full_label:
            sim2_label = full_label

    if sim2_rsrps and sim2_label is None:
        sim2_label = "SIM 2"
    return sim1_rsrps, sim2_rsrps, sim1_label, sim2_label


def repair_kml_text(kml_text: str) -> tuple[str, bytes, dict[str, int]]:
    stats = {
        "linestrings_fixed": 0,
        "colors_remapped": 0,
    }

    def _counting_fix(m: re.Match[str]) -> str:
        before = m.group(0)
        after = _fix_linestring_block(m)
        if after != before:
            stats["linestrings_fixed"] += 1
        return after

    repaired = LINESTRING_RE.sub(_counting_fix, kml_text)

    for old_c, new_c in LEGACY_SIM2_TO_STANDARD_KML.items():
        repaired, n = re.subn(re.escape(old_c), new_c, repaired, flags=re.IGNORECASE)
        stats["colors_remapped"] += n

    for old_h, new_h in LEGACY_SIM2_TO_STANDARD_HTML.items():
        repaired, n = re.subn(re.escape(old_h), new_h, repaired, flags=re.IGNORECASE)
        stats["colors_remapped"] += n

    sim1_rsrps, sim2_rsrps, sim1_label, sim2_label = _extract_rsrp_samples(repaired)
    has_sim2 = bool(sim2_rsrps) or sim2_label is not None
    tier_stats = compute_rsrp_tier_stats(sim1_rsrps, sim2_rsrps if has_sim2 else None)
    legend_w, legend_h, legend_png = render_legend_png(
        sim1_label=sim1_label,
        sim2_label=sim2_label,
        has_sim2=has_sim2,
        tier_stats=tier_stats,
    )
    overlay_xml = build_legend_screen_overlay_xml(
        sim1_label=sim1_label,
        sim2_label=sim2_label,
        has_sim2=has_sim2,
        tier_stats=tier_stats,
        width=legend_w,
        height=legend_h,
    )

    # Remove any previous RSRP Signal Legend overlay to stay idempotent
    repaired = SCREEN_OVERLAY_RE.sub("\n", repaired)

    # Insert right after <Document> (and optional <name>/<description>)
    doc_match = re.search(r"<Document\b[^>]*>", repaired, flags=re.IGNORECASE)
    if doc_match:
        insert_at = doc_match.end()
        repaired = repaired[:insert_at] + "\n" + overlay_xml + repaired[insert_at:]
    else:
        repaired = overlay_xml + repaired

    stats["sim1_points"] = len(sim1_rsrps)
    stats["sim2_points"] = len(sim2_rsrps)
    return repaired, legend_png, stats


def repair_kmz_file(src_path: Path, dst_path: Path) -> dict[str, int]:
    if not src_path.exists():
        raise FileNotFoundError(f"KMZ file not found: {src_path}")

    with zipfile.ZipFile(src_path, "r") as zin:
        entries = zin.infolist()
        kml_entry = next((e for e in entries if e.filename.lower().endswith(".kml")), None)
        if kml_entry is None:
            raise ValueError(f"No .kml entry found inside {src_path}")
        raw_kml = zin.read(kml_entry.filename).decode("utf-8", errors="replace")
        repaired_kml, legend_png, stats = repair_kml_text(raw_kml)

        other_files: list[tuple[zipfile.ZipInfo, bytes]] = []
        for info in entries:
            if info.filename == kml_entry.filename or info.filename == LEGEND_ENTRY_PATH:
                continue
            other_files.append((info, zin.read(info.filename)))

    dst_path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=dst_path.parent, suffix=".kmz.tmp", delete=False) as tmp:
        tmp_path = Path(tmp.name)

    try:
        with zipfile.ZipFile(tmp_path, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as zout:
            zout.writestr(kml_entry.filename, repaired_kml.encode("utf-8"))
            zout.writestr(LEGEND_ENTRY_PATH, legend_png)
            for info, data in other_files:
                zout.writestr(info.filename, data)
        tmp_path.replace(dst_path)
    finally:
        if tmp_path.exists():
            tmp_path.unlink(missing_ok=True)

    return stats


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Repair legacy Drive Test KMZ files (clampToGround, unified green->red SIM 2 colors, RSRP % legend)."
    )
    parser.add_argument("files", nargs="*", help="One or more .kmz files to repair")
    parser.add_argument("--dir", dest="directory", help="Repair all .kmz files in a directory")
    parser.add_argument(
        "--in-place",
        action="store_true",
        help="Overwrite source .kmz files instead of writing <stem>_fixed.kmz",
    )
    args = parser.parse_args()

    targets: list[Path] = [Path(f) for f in args.files]
    if args.directory:
        dir_path = Path(args.directory)
        targets.extend(sorted(p for p in dir_path.glob("*.kmz") if not p.stem.endswith("_fixed")))

    if not targets:
        parser.error("Provide at least one .kmz path or --dir <folder>.")

    for src in targets:
        dst = src if args.in_place else src.with_name(f"{src.stem}_fixed.kmz")
        stats = repair_kmz_file(src, dst)
        print(
            f"[OK] {src.name} -> {dst.name} | "
            f"lines_fixed={stats['linestrings_fixed']} colors_remapped={stats['colors_remapped']} "
            f"sim1_pts={stats['sim1_points']} sim2_pts={stats['sim2_points']}"
        )


if __name__ == "__main__":
    main()
