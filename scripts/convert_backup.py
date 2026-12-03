"""Convert drive-test NOC backup JSON into combined CSV and KMZ (matching KmlExporter.kt)."""

from __future__ import annotations

import argparse
import csv
import datetime as dt
import html
import io
import json
import sys
import zipfile
from pathlib import Path
from typing import Any

SCRIPT_DIR = Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

from kml_legend import (  # noqa: E402
    LEGEND_ENTRY_PATH,
    build_legend_screen_overlay_xml,
    compute_rsrp_tier_stats,
    render_legend_png,
)

TZ_BANGKOK = dt.timezone(dt.timedelta(hours=7))

# Unified standard green -> red RSRP palette (matches KmlExporter.kt v1.15.0)
SIM1_KML_COLORS = ("ff81b910", "ff5ec522", "ff08b3ea", "ff1673f9", "ff4444ef")
SIM2_KML_COLORS = SIM1_KML_COLORS
SIM1_HTML_COLORS = ("#10b981", "#22c55e", "#eab308", "#f97316", "#ef4444")
SIM2_HTML_COLORS = SIM1_HTML_COLORS
SIM1_LINE_WIDTH = 6
SIM2_LINE_WIDTH = 14


def tier_index(rsrp: int | float | None) -> int:
    val = int(rsrp) if rsrp is not None else -140
    if val >= -85:
        return 1
    if val >= -95:
        return 2
    if val >= -105:
        return 3
    if val >= -115:
        return 4
    return 5


def format_times(ts_ms: int) -> tuple[str, str, str]:
    utc_dt = dt.datetime.fromtimestamp(ts_ms / 1000.0, tz=dt.timezone.utc)
    local_dt = utc_dt.astimezone(TZ_BANGKOK)
    return (
        utc_dt.strftime("%Y-%m-%dT%H:%M:%SZ"),
        local_dt.strftime("%Y-%m-%d %H:%M:%S"),
        local_dt.strftime("%Y-%m-%d"),
    )


def v_str(val: Any) -> str:
    return "" if val is None else str(val)


def v_num(val: Any, fmt: str = ".1f") -> str:
    return "" if val is None else format(float(val), fmt)


def write_csv(sessions: list[dict[str, Any]], out_path: Path) -> int:
    out_path.parent.mkdir(parents=True, exist_ok=True)
    row_count = 0
    with out_path.open("w", encoding="utf-8-sig", newline="") as fh:
        writer = csv.writer(fh)
        writer.writerow(
            [
                "SessionId",
                "SessionName",
                "VehicleId",
                "SampleKey",
                "Timestamp_ms",
                "DateTime_TH",
                "DateTime_UTC",
                "Latitude",
                "Longitude",
                "Altitude_m",
                "Speed_kmh",
                "Bearing",
                "Accuracy_m",
                "Cadence_s",
                "SIM1_Name",
                "SIM1_RAT",
                "SIM1_Operator",
                "SIM1_PLMN",
                "SIM1_PCI",
                "SIM1_ARFCN",
                "SIM1_Band",
                "SIM1_RSRP_dBm",
                "SIM1_RSRP_Tier",
                "SIM1_RSRQ_dB",
                "SIM1_SINR_dB",
                "SIM1_CQI",
                "SIM1_TAC",
                "SIM1_CellID",
                "SIM2_Name",
                "SIM2_RAT",
                "SIM2_Operator",
                "SIM2_PLMN",
                "SIM2_PCI",
                "SIM2_ARFCN",
                "SIM2_Band",
                "SIM2_RSRP_dBm",
                "SIM2_RSRP_Tier",
                "SIM2_RSRQ_dB",
                "SIM2_SINR_dB",
                "SIM2_CQI",
                "SIM2_TAC",
                "SIM2_CellID",
            ]
        )
        for sess in sessions:
            meta = sess.get("metadata", {})
            sid = meta.get("sessionId", "")
            sname = meta.get("sessionName", "")
            vid = meta.get("vehicleId", "")
            samples = sorted(sess.get("samples", []), key=lambda p: (p.get("ts") or 0, p.get("sampleKey") or ""))
            for p in samples:
                lat = p.get("lat")
                lon = p.get("lon")
                ts = p.get("ts")
                if lat is None or lon is None or ts is None:
                    continue
                utc_str, local_str, _ = format_times(int(ts))
                rsrp1 = p.get("rsrp")
                rsrp2 = p.get("sim2Rsrp")
                writer.writerow(
                    [
                        sid,
                        sname,
                        vid,
                        v_str(p.get("sampleKey")),
                        int(ts),
                        local_str,
                        utc_str,
                        f"{float(lat):.7f}",
                        f"{float(lon):.7f}",
                        v_num(p.get("alt"), ".1f"),
                        v_num(p.get("speedKmh"), ".1f"),
                        v_num(p.get("bearing"), ".1f"),
                        v_num(p.get("accuracyM"), ".1f"),
                        v_str(p.get("cadenceSec")),
                        v_str(p.get("simName")),
                        v_str(p.get("rat")),
                        v_str(p.get("operator")),
                        v_str(p.get("plmn")),
                        v_str(p.get("pci")),
                        v_str(p.get("arfcn")),
                        v_str(p.get("band")),
                        v_str(rsrp1),
                        tier_index(rsrp1) if rsrp1 is not None else "",
                        v_str(p.get("rsrq")),
                        v_str(p.get("sinr")),
                        v_str(p.get("cqi")),
                        v_str(p.get("tac")),
                        v_str(p.get("cellId")),
                        v_str(p.get("sim2Name")),
                        v_str(p.get("sim2Rat")),
                        v_str(p.get("sim2Operator")),
                        v_str(p.get("sim2Plmn")),
                        v_str(p.get("sim2Pci")),
                        v_str(p.get("sim2Arfcn")),
                        v_str(p.get("sim2Band")),
                        v_str(rsrp2),
                        tier_index(rsrp2) if rsrp2 is not None else "",
                        v_str(p.get("sim2Rsrq")),
                        v_str(p.get("sim2Sinr")),
                        v_str(p.get("sim2Cqi")),
                        v_str(p.get("sim2Tac")),
                        v_str(p.get("sim2CellId")),
                    ]
                )
                row_count += 1
    return row_count


def write_kml_header(w: io.TextIOBase, doc_name: str, description: str, has_sim2: bool) -> None:
    w.write(
        f'<?xml version="1.0" encoding="UTF-8"?>\n'
        f'<kml xmlns="http://www.opengis.net/kml/2.2">\n'
        f'<Document>\n'
        f'  <name>{html.escape(doc_name)}</name>\n'
        f'  <description>{html.escape(description)}</description>\n'
    )
    for idx, color in enumerate(SIM1_KML_COLORS, start=1):
        w.write(f'  <Style id="line_tier{idx}"><LineStyle><color>{color}</color><width>{SIM1_LINE_WIDTH}</width></LineStyle></Style>\n')
        w.write(
            f'  <Style id="point_tier{idx}"><IconStyle><color>{color}</color><scale>0.6</scale>'
            f'<Icon><href>http://maps.google.com/mapfiles/kml/shapes/placemark_circle.png</href></Icon></IconStyle></Style>\n'
        )
    if has_sim2:
        for idx, color in enumerate(SIM2_KML_COLORS, start=1):
            w.write(f'  <Style id="line_s2_tier{idx}"><LineStyle><color>{color}</color><width>{SIM2_LINE_WIDTH}</width></LineStyle></Style>\n')
            w.write(
                f'  <Style id="point_s2_tier{idx}"><IconStyle><color>{color}</color><scale>0.6</scale>'
                f'<Icon><href>http://maps.google.com/mapfiles/kml/shapes/placemark_circle.png</href></Icon></IconStyle></Style>\n'
            )
    w.write(
        '  <Style id="marker_start"><IconStyle><scale>1.1</scale>'
        '<Icon><href>http://maps.google.com/mapfiles/kml/paddle/grn-circle.png</href></Icon></IconStyle></Style>\n'
        '  <Style id="marker_end"><IconStyle><scale>1.1</scale>'
        '<Icon><href>http://maps.google.com/mapfiles/kml/paddle/red-circle.png</href></Icon></IconStyle></Style>\n'
        '  <Style id="marker_weak_signal"><IconStyle><color>ff4444ef</color><scale>0.95</scale>'
        '<Icon><href>http://maps.google.com/mapfiles/kml/shapes/caution.png</href></Icon></IconStyle>'
        '<LabelStyle><scale>0.75</scale></LabelStyle></Style>\n'
        '  <Style id="marker_handover"><IconStyle><color>fff8bd38</color><scale>0.85</scale>'
        '<Icon><href>http://maps.google.com/mapfiles/kml/shapes/placemark_square.png</href></Icon></IconStyle>'
        '<LabelStyle><scale>0.75</scale></LabelStyle></Style>\n'
    )


def write_sim_layer(
    w: io.TextIOBase,
    samples: list[dict[str, Any]],
    sim_index: int,
    session_label: str,
) -> None:
    is_s2 = sim_index == 2
    rsrp_key = "sim2Rsrp" if is_s2 else "rsrp"
    rat_key = "sim2Rat" if is_s2 else "rat"
    pci_key = "sim2Pci" if is_s2 else "pci"
    band_key = "sim2Band" if is_s2 else "band"
    arfcn_key = "sim2Arfcn" if is_s2 else "arfcn"
    rsrq_key = "sim2Rsrq" if is_s2 else "rsrq"
    sinr_key = "sim2Sinr" if is_s2 else "sinr"
    op_key = "sim2Operator" if is_s2 else "operator"
    name_key = "sim2Name" if is_s2 else "simName"
    cell_key = "sim2CellId" if is_s2 else "cellId"
    line_prefix = "line_s2_tier" if is_s2 else "line_tier"
    point_prefix = "point_s2_tier" if is_s2 else "point_tier"
    palette = SIM2_HTML_COLORS if is_s2 else SIM1_HTML_COLORS
    hdr_bg = "#312e81" if is_s2 else "#1e293b"

    sim_samples = [p for p in samples if p.get(rsrp_key) is not None or p.get(rat_key) is not None]
    if not sim_samples:
        return

    w.write(f"      <Folder><name>SIM {sim_index}</name>\n")
    w.write(f"        <Folder><name>SIM {sim_index} · Route Track</name>\n")
    for i in range(len(sim_samples) - 1):
        p1, p2 = sim_samples[i], sim_samples[i + 1]
        if (p2["ts"] - p1["ts"]) > 300_000:
            continue
        rsrp = p1.get(rsrp_key) if p1.get(rsrp_key) is not None else p2.get(rsrp_key)
        rsrp_val = int(rsrp) if rsrp is not None else -120
        tier = tier_index(rsrp_val)
        alt1 = float(p1.get("alt") or 0.0)
        alt2 = float(p2.get("alt") or 0.0)
        w.write(
            f'<Placemark><name>S{sim_index} #{i} ({rsrp_val} dBm)</name>'
            f'<styleUrl>#{line_prefix}{tier}</styleUrl>'
            f'<LineString><tessellate>1</tessellate><altitudeMode>clampToGround</altitudeMode><coordinates>'
            f'{p1["lon"]},{p1["lat"]},{alt1:.1f} {p2["lon"]},{p2["lat"]},{alt2:.1f}'
            f'</coordinates></LineString></Placemark>\n'
        )
    w.write("        </Folder>\n")

    w.write(f"        <Folder><name>SIM {sim_index} · Survey Points</name>\n")
    for p in sim_samples:
        utc_str, local_str, _ = format_times(int(p["ts"]))
        rsrp_val = int(p[rsrp_key]) if p.get(rsrp_key) is not None else -140
        tier = tier_index(rsrp_val)
        color_hex = palette[tier - 1]
        rat = html.escape(str(p.get(rat_key) or "Unknown"))
        pci = p.get(pci_key) if p.get(pci_key) is not None else 0
        band = html.escape(str(p.get(band_key) or "N/A"))
        arfcn = p.get(arfcn_key) if p.get(arfcn_key) is not None else ""
        rsrq = p.get(rsrq_key) if p.get(rsrq_key) is not None else ""
        sinr = p.get(sinr_key) if p.get(sinr_key) is not None else ""
        op = html.escape(str(p.get(op_key) or ""))
        sim_name = html.escape(str(p.get(name_key) or f"SIM {sim_index}"))
        cell_id = html.escape(str(p.get(cell_key) or ""))
        spd = float(p.get("speedKmh") or 0.0)
        acc = float(p.get("accuracyM") or 0.0)
        alt = float(p.get("alt") or 0.0)

        w.write(
            f'<Placemark><name>SIM {sim_index} · {rat} PCI:{pci} ({rsrp_val}dBm)</name>'
            f'<styleUrl>#{point_prefix}{tier}</styleUrl>'
            f'<description><![CDATA[<div style="font-family:Arial,sans-serif;min-width:230px;color:#0f172a;">'
            f'<div style="background:{hdr_bg};color:#fff;padding:6px 10px;">'
            f'<b>{sim_name} — {rat}</b><br/><span style="font-size:11px;color:#94a3b8;">{local_str} · {op} · {html.escape(session_label)}</span></div>'
            f'<table border="1" cellpadding="4" cellspacing="0" style="border-collapse:collapse;width:100%;font-size:12px;">'
            f'<tr><td><b>RSRP</b></td><td><b style="color:{color_hex};">{rsrp_val} dBm</b></td></tr>'
            f'<tr><td><b>RSRQ / SINR</b></td><td>{rsrq} dB / {sinr} dB</td></tr>'
            f'<tr><td><b>Band / ARFCN</b></td><td>{band} / {arfcn}</td></tr>'
            f'<tr><td><b>PCI / CellID</b></td><td>{pci} / {cell_id}</td></tr>'
            f'<tr><td><b>Speed / Acc</b></td><td>{spd:.1f} km/h / ±{acc:.1f} m</td></tr>'
            f'</table></div>]]></description>'
            f'<TimeStamp><when>{utc_str}</when></TimeStamp>'
            f'<Point><coordinates>{p["lon"]},{p["lat"]},{alt:.1f}</coordinates></Point>'
            f'<ExtendedData>'
            f'<Data name="RAT"><value>{rat}</value></Data>'
            f'<Data name="PCI"><value>{pci}</value></Data>'
            f'<Data name="Band"><value>{band}</value></Data>'
            f'<Data name="RSRP_dBm"><value>{rsrp_val}</value></Data>'
            f'<Data name="RSRQ_dB"><value>{rsrq}</value></Data>'
            f'<Data name="SINR_dB"><value>{sinr}</value></Data>'
            f'<Data name="Speed_kmh"><value>{spd:.1f}</value></Data>'
            f'</ExtendedData></Placemark>\n'
        )
    w.write("        </Folder>\n")

    # Clustered Weak-Signal Hotspots (RSRP < -105 dBm, hidden by default)
    hotspots: list[tuple[dict[str, Any], int, int]] = []
    worst_p: dict[str, Any] | None = None
    worst_rsrp = 999
    run_count = 0
    for p in sim_samples:
        rv = p.get(rsrp_key)
        if rv is not None and int(rv) < -105:
            run_count += 1
            if int(rv) < worst_rsrp:
                worst_rsrp = int(rv)
                worst_p = p
        elif run_count > 0 and worst_p is not None:
            hotspots.append((worst_p, worst_rsrp, run_count))
            worst_p, worst_rsrp, run_count = None, 999, 0
    if run_count > 0 and worst_p is not None:
        hotspots.append((worst_p, worst_rsrp, run_count))

    if hotspots:
        w.write(f"        <Folder><name>SIM {sim_index} · Weak-Signal Hotspots (&lt; -105 dBm)</name><visibility>0</visibility>\n")
        for idx, (hp, wrsrp, cnt) in enumerate(hotspots, start=1):
            utc_str, local_str, _ = format_times(int(hp["ts"]))
            alt = float(hp.get("alt") or 0.0)
            w.write(
                f'<Placemark><name>Weak #{idx}: {wrsrp} dBm ({cnt} pts)</name><visibility>0</visibility>'
                f'<styleUrl>#marker_weak_signal</styleUrl>'
                f'<TimeStamp><when>{utc_str}</when></TimeStamp>'
                f'<Point><coordinates>{hp["lon"]},{hp["lat"]},{alt:.1f}</coordinates></Point></Placemark>\n'
            )
        w.write("        </Folder>\n")

    # PCI Handover Events (hidden by default)
    handovers: list[tuple[dict[str, Any], int, int]] = []
    prev_pci: int | None = None
    for p in sim_samples:
        pci_raw = p.get(pci_key)
        if pci_raw is None:
            continue
        pci_val = int(pci_raw)
        if pci_val <= 0:
            continue
        if prev_pci is not None and prev_pci != pci_val:
            handovers.append((p, prev_pci, pci_val))
        prev_pci = pci_val

    if handovers:
        w.write(f"        <Folder><name>SIM {sim_index} · PCI Handover Events ({len(handovers)})</name><visibility>0</visibility>\n")
        for idx, (hp, old_pci, new_pci) in enumerate(handovers, start=1):
            utc_str, _, _ = format_times(int(hp["ts"]))
            alt = float(hp.get("alt") or 0.0)
            w.write(
                f'<Placemark><name>HO #{idx}: PCI {old_pci} → {new_pci}</name><visibility>0</visibility>'
                f'<styleUrl>#marker_handover</styleUrl>'
                f'<TimeStamp><when>{utc_str}</when></TimeStamp>'
                f'<Point><coordinates>{hp["lon"]},{hp["lat"]},{alt:.1f}</coordinates></Point></Placemark>\n'
            )
        w.write("        </Folder>\n")

    w.write("      </Folder>\n")


def write_kmz(
    sessions: list[dict[str, Any]],
    out_path: Path,
    doc_name: str,
    description: str,
) -> None:
    out_path.parent.mkdir(parents=True, exist_ok=True)
    has_sim2 = any(
        p.get("sim2Rsrp") is not None or p.get("sim2Rat") is not None
        for s in sessions
        for p in s.get("samples", [])
    )

    by_day: dict[str, list[dict[str, Any]]] = {}
    for sess in sessions:
        samples = [
            p
            for p in sess.get("samples", [])
            if p.get("lat") is not None and p.get("lon") is not None and p.get("ts") is not None
        ]
        if not samples:
            continue
        samples.sort(key=lambda p: (int(p["ts"]), str(p.get("sampleKey") or "")))
        _, _, day_str = format_times(int(samples[0]["ts"]))
        by_day.setdefault(day_str, []).append({"metadata": sess.get("metadata", {}), "samples": samples})

    sim1_rsrps: list[int] = []
    sim2_rsrps: list[int] = []
    sim1_op = ""
    sim2_op = ""
    for day_list in by_day.values():
        for sess in day_list:
            for p in sess["samples"]:
                if p.get("rsrp") is not None:
                    sim1_rsrps.append(int(p["rsrp"]))
                if not sim1_op and p.get("operator"):
                    sim1_op = str(p["operator"])
                if p.get("sim2Rsrp") is not None:
                    sim2_rsrps.append(int(p["sim2Rsrp"]))
                if not sim2_op and p.get("sim2Operator"):
                    sim2_op = str(p["sim2Operator"])

    sim1_label = f"SIM 1 — {sim1_op}" if sim1_op else "SIM 1"
    sim2_label = (f"SIM 2 — {sim2_op}" if sim2_op else "SIM 2") if has_sim2 else None
    tier_stats = compute_rsrp_tier_stats(sim1_rsrps, sim2_rsrps if has_sim2 else None)
    legend_w, legend_h, legend_png = render_legend_png(
        sim1_label=sim1_label,
        sim2_label=sim2_label,
        has_sim2=has_sim2,
        tier_stats=tier_stats,
    )

    with zipfile.ZipFile(out_path, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as zf:
        with zf.open("doc.kml", "w") as raw_out:
            w = io.TextIOWrapper(raw_out, encoding="utf-8", newline="\n")
            write_kml_header(w, doc_name, description, has_sim2)
            w.write(
                build_legend_screen_overlay_xml(
                    sim1_label=sim1_label,
                    sim2_label=sim2_label,
                    has_sim2=has_sim2,
                    tier_stats=tier_stats,
                    width=legend_w,
                    height=legend_h,
                )
            )
            for day_str in sorted(by_day.keys()):
                w.write(f"  <Folder><name>{html.escape(day_str)}</name>\n")
                day_sessions = sorted(by_day[day_str], key=lambda s: int(s["samples"][0]["ts"]))
                for sess in day_sessions:
                    meta = sess["metadata"]
                    samples = sess["samples"]
                    sname = meta.get("sessionName") or meta.get("sessionId") or "Session"
                    vid = meta.get("vehicleId") or ""
                    label = f"{sname} [{vid}]" if vid else sname
                    w.write(f"    <Folder><name>{html.escape(label)} ({len(samples)} pts)</name>\n")
                    first, last = samples[0], samples[-1]
                    _, first_local, _ = format_times(int(first["ts"]))
                    _, last_local, _ = format_times(int(last["ts"]))
                    w.write(
                        f'      <Placemark><name>START ({first_local})</name><styleUrl>#marker_start</styleUrl>'
                        f'<Point><coordinates>{first["lon"]},{first["lat"]},{float(first.get("alt") or 0.0):.1f}</coordinates></Point></Placemark>\n'
                        f'      <Placemark><name>END ({last_local})</name><styleUrl>#marker_end</styleUrl>'
                        f'<Point><coordinates>{last["lon"]},{last["lat"]},{float(last.get("alt") or 0.0):.1f}</coordinates></Point></Placemark>\n'
                    )
                    if has_sim2:
                        write_sim_layer(w, samples, 2, label)
                    write_sim_layer(w, samples, 1, label)
                    w.write("    </Folder>\n")
                w.write("  </Folder>\n")
            w.write("</Document>\n</kml>\n")
            w.flush()
        zf.writestr(LEGEND_ENTRY_PATH, legend_png)


def main() -> None:
    parser = argparse.ArgumentParser(description="Convert drive-test NOC backup JSON to CSV and KMZ.")
    parser.add_argument("input_json", help="Path to NOC backup JSON")
    parser.add_argument("--out-dir", default="exports", help="Output directory")
    parser.add_argument("--stem", default=None, help="Output filename stem")
    args = parser.parse_args()

    in_path = Path(args.input_json)
    stem = args.stem or in_path.stem
    out_dir = Path(args.out_dir)

    with in_path.open("r", encoding="utf-8") as fh:
        data = json.load(fh)

    sessions = data.get("sessions", [])
    sessions.sort(key=lambda s: int(s.get("metadata", {}).get("startTime") or 0))

    csv_path = out_dir / f"{stem}.csv"
    kmz_path = out_dir / f"{stem}.kmz"

    row_count = write_csv(sessions, csv_path)
    meta = data.get("backupMetadata", {})
    province = meta.get("exportOptions", {}).get("filters", {}).get("province") or "Nong Khai"
    date_range = meta.get("exportOptions", {}).get("filters", {}).get("buddhistEraDateRange") or stem
    write_kmz(
        sessions,
        kmz_path,
        f"Drive Test Backup — {date_range}",
        f"{row_count} points across {len(sessions)} sessions ({province})",
    )
    print(
        f"{stem}: {row_count} pts ({len(sessions)} sessions) -> "
        f"{csv_path} ({csv_path.stat().st_size:,} B), {kmz_path} ({kmz_path.stat().st_size:,} B)"
    )


if __name__ == "__main__":
    main()
