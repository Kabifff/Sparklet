#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""
Auto-updates catalog/firmware-catalog.json from tracked open-source ESP32 repositories
(GitHub Releases, GitHub repo release directories, and official MicroPython feeds).

Supports both single-image entries and multi-part flashing profiles (bootloader +
partitions + boot_app0 + application).

Runs automatically via GitHub Actions (.github/workflows/update-catalog.yml) every 6 hours,
and can also be executed locally with `python3 scripts/update_catalog.py`.
"""

from __future__ import annotations

import json
import os
import re
import sys
import urllib.error
import urllib.request
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

ROOT = Path(__file__).resolve().parent.parent
SOURCES_PATH = ROOT / "catalog" / "sources.json"
OUTPUT_PATH = ROOT / "catalog" / "firmware-catalog.json"


def http_get_text(url: str, extra_headers: dict[str, str] | None = None) -> str:
    headers = {"User-Agent": "Sparklet-Catalog-Updater/1.0"}
    if extra_headers:
        headers.update(extra_headers)
    req = urllib.request.Request(url, headers=headers)
    with urllib.request.urlopen(req, timeout=30) as resp:
        return resp.read().decode("utf-8", errors="replace")


def github_get_json(api_path: str) -> Any:
    clean_path = api_path.lstrip("/")
    url = f"https://api.github.com/{clean_path}"
    headers = {
        "Accept": "application/vnd.github+json",
        "X-GitHub-Api-Version": "2022-11-28",
    }
    token = os.environ.get("GITHUB_TOKEN") or os.environ.get("GH_TOKEN")
    if token:
        headers["Authorization"] = f"Bearer {token}"
    try:
        return json.loads(http_get_text(url, extra_headers=headers))
    except urllib.error.HTTPError as exc:
        if exc.code == 403 and not token:
            import shutil
            import subprocess

            if shutil.which("gh"):
                out = subprocess.check_output(["gh", "api", clean_path], text=True)
                return json.loads(out)
        raise


def extract_sha256(asset: dict[str, Any]) -> str:
    digest = asset.get("digest") or ""
    if isinstance(digest, str) and digest.startswith("sha256:"):
        return digest.split(":", 1)[1].strip()
    return ""


def process_github_release(source: dict[str, Any]) -> list[dict[str, Any]]:
    repo = source["repo"]
    release = github_get_json(f"repos/{repo}/releases/latest")
    tag = release.get("tag_name") or release.get("name") or "latest"
    published_at = release.get("published_at") or datetime.now(timezone.utc).isoformat()
    assets = release.get("assets") or []
    license_id = source.get("license", "")

    entries: list[dict[str, Any]] = []
    for build in source.get("builds", []):
        pattern = re.compile(build["assetRegex"])
        matched = next((a for a in assets if pattern.search(a.get("name", ""))), None)
        if not matched:
            print(f"[warn] No matching asset for {build['id']} in {repo}@{tag}", file=sys.stderr)
            continue

        app_sha = extract_sha256(matched)
        entry: dict[str, Any] = {
            "id": build["id"],
            "name": build["name"],
            "version": tag,
            "chip": build["chip"],
            "boardModel": build.get("boardModel", source.get("boardModel", "Generic DevKit")),
            "editionTier": build.get("editionTier", source.get("editionTier", "core")),
            "category": source.get("category", "Utility"),
            "summary": build["summary"],
            "downloadUrl": matched["browser_download_url"],
            "fileName": matched["name"],
            "sizeBytes": int(matched.get("size") or 0),
            "flashOffset": build.get("flashOffset", "0x10000"),
            "sha256": app_sha,
            "projectUrl": source.get("projectUrl", f"https://github.com/{repo}"),
            "license": build.get("license", license_id),
            "sourceRepo": repo,
            "publishedAt": published_at,
        }

        if build.get("zipEntryRegex"):
            entry["zipEntryRegex"] = build["zipEntryRegex"]

        # Optional multi-part profile: prepend bootloader/partitions/boot_app0 before app binary
        extra_parts = build.get("extraParts") or []
        if extra_parts:
            parts = []
            extra_missing = False
            for p in extra_parts:
                part_url = p.get("downloadUrl", "")
                part_sha = p.get("sha256", "")
                part_size = 0
                if not part_url and p.get("assetRegex"):
                    p_pat = re.compile(p["assetRegex"])
                    p_match = next((a for a in assets if p_pat.search(a.get("name", ""))), None)
                    if not p_match:
                        print(f"[warn] Missing extraPart asset {p['assetRegex']} for {build['id']} in {repo}@{tag}", file=sys.stderr)
                        extra_missing = True
                        break
                    part_url = p_match["browser_download_url"]
                    part_sha = extract_sha256(p_match)
                    part_size = int(p_match.get("size") or 0)
                elif not part_url and p.get("zipEntryRegex"):
                    # Extract another segment from the same matched release zip archive
                    part_url = matched["browser_download_url"]
                    part_sha = app_sha
                part_obj: dict[str, Any] = {
                    "label": p["label"],
                    "flashOffset": p["flashOffset"],
                    "downloadUrl": part_url,
                    "sha256": part_sha,
                }
                if part_size > 0:
                    part_obj["sizeBytes"] = part_size
                if p.get("zipEntryRegex"):
                    part_obj["zipEntryRegex"] = p["zipEntryRegex"]
                parts.append(part_obj)
            if extra_missing:
                continue
            app_part: dict[str, Any] = {
                "label": "Application",
                "flashOffset": build.get("flashOffset", "0x10000"),
                "downloadUrl": matched["browser_download_url"],
                "sha256": app_sha,
                "sizeBytes": int(matched.get("size") or 0),
            }
            if build.get("zipEntryRegex"):
                app_part["zipEntryRegex"] = build["zipEntryRegex"]
            parts.append(app_part)
            entry["parts"] = parts

        entries.append(entry)
    return entries


def process_github_repo_files(source: dict[str, Any]) -> list[dict[str, Any]]:
    repo = source["repo"]
    branch = source.get("branch", "main")
    directory = source["directory"].strip("/")
    license_id = source.get("license", "")
    files = github_get_json(f"repos/{repo}/contents/{directory}?ref={branch}")
    commits = github_get_json(f"repos/{repo}/commits?path={directory}&sha={branch}&per_page=1")

    latest_commit = commits[0] if isinstance(commits, list) and commits else {}
    commit_sha = (latest_commit.get("sha") or "latest")[:7]
    commit_date = (
        latest_commit.get("commit", {}).get("committer", {}).get("date")
        or datetime.now(timezone.utc).isoformat()
    )

    by_name = {f.get("name"): f for f in files if isinstance(f, dict)}
    entries: list[dict[str, Any]] = []

    for build in source.get("builds", []):
        file_name = build["fileName"]
        item = by_name.get(file_name)
        if not item:
            print(f"[warn] Missing file {file_name} in {repo}/{directory}", file=sys.stderr)
            continue

        download_url = (
            item.get("download_url")
            or f"https://raw.githubusercontent.com/{repo}/{branch}/{directory}/{file_name}"
        )
        entries.append(
            {
                "id": build["id"],
                "name": build["name"],
                "version": f"release-{commit_sha}",
                "chip": build["chip"],
                "boardModel": build.get("boardModel", source.get("boardModel", "Generic DevKit")),
                "editionTier": build.get("editionTier", source.get("editionTier", "core")),
                "category": source.get("category", "Home IoT"),
                "summary": build["summary"],
                "downloadUrl": download_url,
                "fileName": file_name,
                "sizeBytes": int(item.get("size") or 0),
                "flashOffset": build.get("flashOffset", "0x0"),
                "sha256": "",
                "projectUrl": source.get("projectUrl", f"https://github.com/{repo}"),
                "license": build.get("license", license_id),
                "sourceRepo": repo,
                "publishedAt": commit_date,
            }
        )
    return entries


def process_micropython_boards(source: dict[str, Any]) -> list[dict[str, Any]]:
    license_id = source.get("license", "MIT")
    entries: list[dict[str, Any]] = []

    for build in source.get("builds", []):
        board = build["board"]
        page_url = f"https://micropython.org/download/{board}/"
        html = http_get_text(page_url)
        match = re.search(rf"(/resources/firmware/{re.escape(board)}-(\d{{8}})-(v[\d.]+)\.bin)", html)
        if not match:
            print(f"[warn] Could not locate latest MicroPython .bin on {page_url}", file=sys.stderr)
            continue

        rel_path, date_ymd, version = match.groups()
        download_url = f"https://micropython.org{rel_path}"
        published_iso = f"{date_ymd[0:4]}-{date_ymd[4:6]}-{date_ymd[6:8]}T00:00:00Z"

        # Grab exact byte length via HEAD request if available
        size_bytes = 0
        try:
            head_req = urllib.request.Request(
                download_url, method="HEAD", headers={"User-Agent": "Sparklet-Catalog-Updater/1.0"}
            )
            with urllib.request.urlopen(head_req, timeout=15) as resp:
                size_bytes = int(resp.headers.get("Content-Length") or 0)
        except Exception:
            pass

        entries.append(
            {
                "id": build["id"],
                "name": build["name"],
                "version": version,
                "chip": build["chip"],
                "boardModel": build.get("boardModel", source.get("boardModel", "Generic DevKit")),
                "editionTier": build.get("editionTier", source.get("editionTier", "core")),
                "category": source.get("category", "REPL & Dev"),
                "summary": build["summary"],
                "downloadUrl": download_url,
                "fileName": Path(rel_path).name,
                "sizeBytes": size_bytes,
                "flashOffset": build.get("flashOffset", "0x0"),
                "sha256": "",
                "projectUrl": page_url,
                "license": build.get("license", license_id),
                "sourceRepo": "micropython/micropython",
                "publishedAt": published_iso,
            }
        )
    return entries


def process_circuitpython_boards(source: dict[str, Any]) -> list[dict[str, Any]]:
    license_id = source.get("license", "MIT")
    entries: list[dict[str, Any]] = []

    for build in source.get("builds", []):
        board = build["board"]
        page_url = f"https://circuitpython.org/board/{board}/"
        html = http_get_text(page_url)
        pattern = (
            rf"(https://downloads\.circuitpython\.org/bin/{re.escape(board)}/"
            rf"en_US/adafruit-circuitpython-{re.escape(board)}-en_US-([0-9]+\.[0-9]+\.[0-9]+)\.bin)"
        )
        match = re.search(pattern, html)
        if not match:
            print(f"[warn] Could not locate latest CircuitPython .bin on {page_url}", file=sys.stderr)
            continue

        download_url, version = match.groups()
        size_bytes = 0
        published_iso = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
        try:
            head_req = urllib.request.Request(
                download_url, method="HEAD", headers={"User-Agent": "Sparklet-Catalog-Updater/1.0"}
            )
            with urllib.request.urlopen(head_req, timeout=15) as resp:
                size_bytes = int(resp.headers.get("Content-Length") or 0)
        except Exception:
            pass

        entries.append(
            {
                "id": build["id"],
                "name": build["name"],
                "version": f"v{version}",
                "chip": build["chip"],
                "boardModel": build.get("boardModel", source.get("boardModel", "Generic DevKit")),
                "editionTier": build.get("editionTier", source.get("editionTier", "core")),
                "category": source.get("category", "REPL & Dev"),
                "summary": build["summary"],
                "downloadUrl": download_url,
                "fileName": Path(download_url).name,
                "sizeBytes": size_bytes,
                "flashOffset": build.get("flashOffset", "0x0"),
                "sha256": "",
                "projectUrl": page_url,
                "license": build.get("license", license_id),
                "sourceRepo": "adafruit/circuitpython",
                "publishedAt": published_iso,
            }
        )
    return entries


def main() -> int:
    sources_doc = json.loads(SOURCES_PATH.read_text(encoding="utf-8"))
    all_entries: list[dict[str, Any]] = []

    for source in sources_doc.get("sources", []):
        src_type = source.get("type")
        try:
            if src_type == "github_release":
                all_entries.extend(process_github_release(source))
            elif src_type == "github_repo_files":
                all_entries.extend(process_github_repo_files(source))
            elif src_type == "micropython_boards":
                all_entries.extend(process_micropython_boards(source))
            elif src_type == "circuitpython_boards":
                all_entries.extend(process_circuitpython_boards(source))
            else:
                print(f"[warn] Unknown source type: {src_type}", file=sys.stderr)
        except urllib.error.URLError as exc:
            print(f"[error] Failed fetching {source.get('repo', src_type)}: {exc}", file=sys.stderr)

    if not all_entries:
        print("[error] No firmware entries resolved; refusing to overwrite catalog.", file=sys.stderr)
        return 1

    catalog = {
        "schemaVersion": 2,
        "catalogName": sources_doc.get("catalogName", "Sparklet Live ESP32 Firmware Database"),
        "generatedAt": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "entryCount": len(all_entries),
        "entries": all_entries,
    }

    OUTPUT_PATH.write_text(json.dumps(catalog, indent=2) + "\n", encoding="utf-8")
    print(f"Updated {OUTPUT_PATH} with {len(all_entries)} ESP32 firmware builds.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
