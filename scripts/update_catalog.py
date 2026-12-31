#!/usr/bin/env python3
"""
Auto-updates catalog/firmware-catalog.json from tracked open-source ESP32 repositories.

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


def github_get_json(api_path: str) -> Any:
    url = f"https://api.github.com/{api_path.lstrip('/')}"
    headers = {
        "Accept": "application/vnd.github+json",
        "User-Agent": "Sparklet-Catalog-Updater/1.0",
        "X-GitHub-Api-Version": "2022-11-28",
    }
    token = os.environ.get("GITHUB_TOKEN") or os.environ.get("GH_TOKEN")
    if token:
        headers["Authorization"] = f"Bearer {token}"

    req = urllib.request.Request(url, headers=headers)
    with urllib.request.urlopen(req, timeout=30) as resp:
        return json.loads(resp.read().decode("utf-8"))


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

    entries: list[dict[str, Any]] = []
    for build in source.get("builds", []):
        pattern = re.compile(build["assetRegex"])
        matched = next((a for a in assets if pattern.search(a.get("name", ""))), None)
        if not matched:
            print(f"[warn] No matching asset for {build['id']} in {repo}@{tag}", file=sys.stderr)
            continue

        entries.append(
            {
                "id": build["id"],
                "name": build["name"],
                "version": tag,
                "chip": build["chip"],
                "category": source.get("category", "Utility"),
                "summary": build["summary"],
                "downloadUrl": matched["browser_download_url"],
                "fileName": matched["name"],
                "sizeBytes": int(matched.get("size") or 0),
                "flashOffset": build.get("flashOffset", "0x10000"),
                "sha256": extract_sha256(matched),
                "projectUrl": source.get("projectUrl", f"https://github.com/{repo}"),
                "sourceRepo": repo,
                "publishedAt": published_at,
            }
        )
    return entries


def process_github_repo_files(source: dict[str, Any]) -> list[dict[str, Any]]:
    repo = source["repo"]
    branch = source.get("branch", "main")
    directory = source["directory"].strip("/")
    files = github_get_json(f"repos/{repo}/contents/{directory}?ref={branch}")
    commits = github_get_json(f"repos/{repo}/commits?path={directory}&per_page=1")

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
                "category": source.get("category", "Home IoT"),
                "summary": build["summary"],
                "downloadUrl": download_url,
                "fileName": file_name,
                "sizeBytes": int(item.get("size") or 0),
                "flashOffset": build.get("flashOffset", "0x0"),
                "sha256": "",
                "projectUrl": source.get("projectUrl", f"https://github.com/{repo}"),
                "sourceRepo": repo,
                "publishedAt": commit_date,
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
            else:
                print(f"[warn] Unknown source type: {src_type}", file=sys.stderr)
        except urllib.error.URLError as exc:
            print(f"[error] Failed fetching {source.get('repo')}: {exc}", file=sys.stderr)

    if not all_entries:
        print("[error] No firmware entries resolved; refusing to overwrite catalog.", file=sys.stderr)
        return 1

    catalog = {
        "schemaVersion": 1,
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
