import json
import subprocess
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "release"))
import changelog  # noqa: E402


def test_reglas_de_commits():
    commits = [  # del más nuevo al más viejo, como git log
        ("Ficha de especie: arreglo de compilación", "Novedad: Ficha de cada especie con foto\nNovedad: Aviso de veda al registrar"),
        ("Interno: ordenar código", ""),
        ("data: borrador [skip ci]", ""),
        ("Marea por día", "detalle técnico"),
        ("Marea por día", ""),
    ]
    # Con líneas "Novedad:" en el tramo, solo cuentan esas.
    assert changelog.changes_from_commits(commits) == [
        "Ficha de cada especie con foto",
        "Aviso de veda al registrar",
    ]
    # Sin ellas, los asuntos (sin los internos ni repetidos).
    assert changelog.changes_from_commits(commits[1:]) == ["Marea por día"]


def test_historial_reemplaza_y_ordena():
    prev = [{"versionCode": 5, "changes": ["a"]}, {"versionCode": 7, "changes": ["vieja"]}, {"versionCode": 9}, "basura"]
    out = changelog.merge_history(prev, {"versionCode": 7, "changes": ["nueva"]})
    assert [e["versionCode"] for e in out] == [7, 5]
    assert out[0]["changes"] == ["nueva"]


def _git(repo, *a):
    subprocess.run(["git", "-C", str(repo), "-c", "user.name=t", "-c", "user.email=t@t", *a], check=True, capture_output=True)


def test_desde_commit_anterior(tmp_path):
    repo = tmp_path / "r"
    (repo / "app").mkdir(parents=True)
    (repo / "server").mkdir()
    _git(repo, "init", "-q")
    (repo / "app" / "a.txt").write_text("1")
    _git(repo, "add", ".")
    _git(repo, "commit", "-q", "-m", "Primera")
    base = subprocess.run(["git", "-C", str(repo), "rev-parse", "HEAD"], capture_output=True, text=True).stdout.strip()
    (repo / "server" / "s.txt").write_text("1")
    _git(repo, "add", ".")
    _git(repo, "commit", "-q", "-m", "Cambio del servidor")
    (repo / "app" / "a.txt").write_text("2")
    _git(repo, "add", ".")
    _git(repo, "commit", "-q", "-m", "Pantalla nueva", "-m", "Novedad: Pantalla de marea nueva")
    prev = tmp_path / "prev.json"
    prev.write_text(json.dumps({"history": [{"versionCode": 1, "versionName": "0.1.1", "changes": ["Primera"]}]}))
    out, notes = tmp_path / "n.json", tmp_path / "notes.txt"
    changelog.main(["--repo", str(repo), "--code", "2", "--name", "0.1.2", "--since", base,
                    "--prev-manifest", str(prev), "--out", str(out), "--notes", str(notes)])
    data = json.loads(out.read_text())
    assert [e["versionCode"] for e in data["entries"]] == [2, 1]
    assert data["entries"][0]["changes"] == ["Pantalla de marea nueva"]
    assert notes.read_text() == "- Pantalla de marea nueva\n"
    # commit anterior desconocido: solo el último commit de la app
    changelog.main(["--repo", str(repo), "--code", "3", "--name", "0.1.3", "--since", "0" * 40,
                    "--out", str(out), "--notes", str(notes)])
    assert json.loads(out.read_text())["entries"][0]["changes"] == ["Pantalla de marea nueva"]
