#!/usr/bin/env python3
"""
Convert OpenCellID MCC-520 dump (520.csv.gz) into a NOC / Android cell-sites.js CSV.

Supported output columns:
  site_name,lat,lon,azimuth,pci,beamwidth,radius_m,band,operator
"""

import argparse
import csv
import gzip
from pathlib import Path

PROVINCE_BOXES = {
    "nongkhai": ("NK", 17.55, 18.30, 102.08, 103.40),
    "udonthani": ("UDN", 16.80, 17.95, 102.00, 103.65),
    "buengkan": ("BKN", 17.75, 18.48, 103.22, 104.22),
    "nakhonphanom": ("NKP", 16.75, 17.98, 104.00, 104.82),
}

OPERATOR_MAP = {
    "0": "NT",
    "1": "AIS",
    "2": "NT",
    "3": "AIS",
    "4": "TrueMove H",
    "5": "dtac",
    "15": "NT",
    "18": "dtac",
    "19": "NT",
    "23": "TrueMove H",
    "47": "NT",
    "99": "TrueMove H",
}

BAND_MAP = {
    "LTE": "LTE",
    "NR": "5G NR",
    "UMTS": "3G UMTS",
    "GSM": "2G GSM",
}


def match_province(lat: float, lon: float, selected: list[str]) -> str | None:
    if "all" in selected:
        return "TH"
    for key in selected:
        box = PROVINCE_BOXES.get(key)
        if not box:
            continue
        code, lat_min, lat_max, lon_min, lon_max = box
        if lat_min <= lat <= lat_max and lon_min <= lon <= lon_max:
            return code
    return None


def clamp_radius(raw_range: str) -> int:
    try:
        val = int(float(raw_range))
    except (TypeError, ValueError):
        return 400
    if val < 50:
        return 50
    if val > 10000:
        return 10000
    return val


def parse_pci(raw_unit: str) -> str:
    try:
        val = int(float(raw_unit))
    except (TypeError, ValueError):
        return ""
    return str(val) if val > 0 else ""


def convert(
    input_path: Path,
    output_path: Path,
    provinces: list[str],
    radios: set[str],
    beamwidth: int,
) -> tuple[int, dict[str, int]]:
    output_path.parent.mkdir(parents=True, exist_ok=True)

    counts_by_prov: dict[str, int] = {}
    written = 0
    seen: set[tuple[str, str, str, str]] = set()

    with gzip.open(input_path, "rt", encoding="utf-8", errors="replace") as fin, output_path.open(
        "w", newline="", encoding="utf-8"
    ) as fout:
        reader = csv.reader(fin)
        writer = csv.writer(fout)
        writer.writerow(
            ["site_name", "lat", "lon", "azimuth", "pci", "beamwidth", "radius_m", "band", "operator"]
        )

        for row in reader:
            if len(row) < 9:
                continue
            radio = row[0].strip().upper()
            if radio not in radios:
                continue

            try:
                lon = float(row[6])
                lat = float(row[7])
            except ValueError:
                continue

            prov_code = match_province(lat, lon, provinces)
            if prov_code is None:
                continue

            mnc = row[2].strip()
            area = row[3].strip()
            cell = row[4].strip()
            dedup_key = (radio, mnc, area, cell)
            if dedup_key in seen:
                continue
            seen.add(dedup_key)

            operator = OPERATOR_MAP.get(mnc, f"MCC520-MNC{mnc}")
            band = BAND_MAP.get(radio, radio)
            site_name = f"{prov_code}_{operator.replace(' ', '')}_{radio}_TAC{area}_CID{cell}"
            pci = parse_pci(row[5])
            radius_m = clamp_radius(row[8])

            writer.writerow([site_name, f"{lat:.6f}", f"{lon:.6f}", 0, pci, beamwidth, radius_m, band, operator])
            written += 1
            counts_by_prov[prov_code] = counts_by_prov.get(prov_code, 0) + 1

    return written, counts_by_prov


def main() -> None:
    parser = argparse.ArgumentParser(description="Convert OpenCellID 520.csv.gz to NOC cell-sites CSV.")
    parser.add_argument("--input", default="520.csv.gz", help="Path to 520.csv.gz")
    parser.add_argument(
        "--output",
        default="exports/cell_sites_nongkhai_udon_buengkan_nakhonphanom.csv",
        help="Output CSV path",
    )
    parser.add_argument(
        "--provinces",
        default="nongkhai,udonthani,buengkan,nakhonphanom",
        help="Comma-separated province keys (nongkhai,udonthani,buengkan,nakhonphanom,all)",
    )
    parser.add_argument("--radios", default="LTE,NR", help="Comma-separated radio types (e.g. LTE,NR)")
    parser.add_argument(
        "--beamwidth",
        type=int,
        default=360,
        help="Default beamwidth in degrees (360 for omni when azimuth is unknown)",
    )
    args = parser.parse_args()

    provinces = [p.strip().lower() for p in args.provinces.split(",") if p.strip()]
    radios = {r.strip().upper() for r in args.radios.split(",") if r.strip()}

    written, counts = convert(Path(args.input), Path(args.output), provinces, radios, args.beamwidth)
    print(f"Wrote {written} cell sites to {args.output}")
    print("Breakdown:", counts)


if __name__ == "__main__":
    main()
