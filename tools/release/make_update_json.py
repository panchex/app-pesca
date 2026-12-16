"""Escribe update.json (esquema app-pesca/update-v1) para un APK publicado en una GitHub Release.

Uso: python3 tools/release/make_update_json.py DIR APK APPLICATION_ID VERSION_CODE VERSION_NAME TAG [NOTAS] [NOVEDADES_JSON]

NOVEDADES_JSON (de changelog.py) se copia como `history`. El commit sale de la variable GITHUB_SHA.
"""
from __future__ import annotations

import hashlib
import json
import os
import sys
from pathlib import Path


def build(apk_path: Path, application_id: str, code: int, name: str, tag: str, notes: str = "",
          history: list | None = None, commit: str = "") -> dict:
    data = apk_path.read_bytes()
    m = {
        "schema": "app-pesca/update-v1",
        "applicationId": application_id,
        "versionCode": code,
        "versionName": name,
        "tag": tag,
        "apk": apk_path.name,
        "sha256": hashlib.sha256(data).hexdigest(),
        "sizeBytes": len(data),
        "notes": notes.strip()[:4000],
    }
    if commit:
        m["commit"] = commit
    if history:
        m["history"] = history
    return m


def main(argv: list[str]) -> int:
    d, apk, app_id, code, name, tag = argv[1:7]
    notes_arg = argv[7] if len(argv) > 7 else ""
    notes = Path(notes_arg).read_text(encoding="utf-8") if notes_arg and Path(notes_arg).is_file() else notes_arg
    hist_arg = argv[8] if len(argv) > 8 else ""
    history = None
    if hist_arg and Path(hist_arg).is_file():
        history = json.loads(Path(hist_arg).read_text(encoding="utf-8")).get("entries")
    m = build(Path(d) / apk, app_id, int(code), name, tag, notes, history, os.environ.get("GITHUB_SHA", ""))
    (Path(d) / "update.json").write_text(json.dumps(m, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps(m, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
