"""Arma las novedades de una versión a partir de los commits que tocan la app.

Reglas (git log desde el commit de la versión anterior, sin merges, solo app/ core/ data/ config/):
- Si algún commit del tramo trae líneas "Novedad: ...", las novedades son solo esas líneas (texto escrito
  para el usuario); los asuntos de los demás commits del tramo se omiten.
- Si ninguno las trae, cada asunto es un cambio, salvo que empiece con Interno:, Docs:, CI: o Pruebas:, o
  lleve [skip ci] o [interno].

Escribe:
- OUT (novedades.json, va dentro del APK): {"schema", "entries": [esta versión, anteriores...]}.
- NOTES (texto plano con un cambio por línea "- ..."), para update.json y la Release.

Uso:
  python3 tools/release/changelog.py --code 100021 --name 0.1.21-prueba --since <sha|vacío> \
      [--prev-manifest prev-update.json] --out data/release/novedades.json --notes dist/notes.txt
"""
from __future__ import annotations

import argparse
import datetime as dt
import json
import subprocess
from pathlib import Path

SCHEMA = "app-pesca/novedades-v1"
PATHS = ["app", "core", "data", "config"]
SKIP_PREFIXES = ("interno:", "docs:", "ci:", "pruebas:", "tests:")
SKIP_TAGS = ("[skip ci]", "[interno]")
KEEP = 30
MAX_ITEM = 200


def changes_from_commits(commits: list[tuple[str, str]]) -> list[str]:
    """commits: (asunto, cuerpo), del más nuevo al más viejo. Devuelve cambios del más viejo al más nuevo, sin repetir."""
    out: list[str] = []
    any_explicit = any(l.strip().lower().startswith("novedad:") for _, b in commits for l in b.splitlines())
    for subject, body in reversed(commits):
        s = subject.strip()
        low = s.lower()
        explicit = [l.strip()[len("novedad:"):].strip() for l in body.splitlines() if l.strip().lower().startswith("novedad:")]
        if explicit:
            items = explicit
        elif any_explicit:
            items = []
        elif low.startswith(SKIP_PREFIXES) or any(t in low for t in SKIP_TAGS):
            items = []
        else:
            items = [s]
        for i in items:
            i = i[:MAX_ITEM].rstrip(". ")
            if i and i not in out:
                out.append(i)
    return out


def git_commits(repo: Path, since: str | None) -> list[tuple[str, str]]:
    def run(*args: str) -> str:
        return subprocess.run(["git", "-C", str(repo), *args], check=True, capture_output=True, text=True).stdout

    rng = ["-1", "HEAD"]
    if since:
        try:
            run("merge-base", "--is-ancestor", since, "HEAD")
            rng = [f"{since}..HEAD"]
        except subprocess.CalledProcessError:
            rng = ["-1", "HEAD"]  # commit anterior desconocido o fuera de la historia: solo el último
    raw = run("log", "--no-merges", "--format=%s%x1f%b%x1e", *rng, "--", *PATHS)
    commits = []
    for rec in raw.split("\x1e"):
        rec = rec.strip("\n")
        if not rec.strip():
            continue
        subject, _, body = rec.partition("\x1f")
        commits.append((subject, body))
    return commits


def merge_history(prev: list[dict], entry: dict) -> list[dict]:
    rest = [e for e in prev if isinstance(e, dict) and e.get("versionCode") != entry["versionCode"]]
    rest = [e for e in rest if isinstance(e.get("versionCode"), int) and e["versionCode"] < entry["versionCode"]]
    return ([entry] + rest)[:KEEP]


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--repo", default=".")
    ap.add_argument("--code", type=int, required=True)
    ap.add_argument("--name", required=True)
    ap.add_argument("--since", default="")
    ap.add_argument("--prev-manifest", default="")
    ap.add_argument("--out", required=True)
    ap.add_argument("--notes", required=True)
    a = ap.parse_args(argv)

    prev_history: list[dict] = []
    if a.prev_manifest and Path(a.prev_manifest).is_file():
        try:
            prev = json.loads(Path(a.prev_manifest).read_text(encoding="utf-8"))
            prev_history = prev.get("history") or []
        except (ValueError, AttributeError):
            prev_history = []

    changes = changes_from_commits(git_commits(Path(a.repo), a.since.strip() or None))
    entry = {
        "versionCode": a.code,
        "versionName": a.name,
        "date": dt.date.today().isoformat(),
        "changes": changes,
    }
    data = {"schema": SCHEMA, "entries": merge_history(prev_history, entry)}
    Path(a.out).parent.mkdir(parents=True, exist_ok=True)
    Path(a.out).write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")
    Path(a.notes).parent.mkdir(parents=True, exist_ok=True)
    Path(a.notes).write_text("".join(f"- {c}\n" for c in changes), encoding="utf-8")
    print(json.dumps(entry, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
