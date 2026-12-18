#!/usr/bin/env python3
"""Verifica el catálogo de especies (borrador de la IA de investigación) contra fuentes abiertas.

Etapas (cada una guarda su caché en WORK/raw y se puede repetir sin volver a consultar):
  nombres    WoRMS (REST), GBIF backbone, Eschmeyer's Catalog of Fishes
  gbif       presencia en Chile y rango de latitud (percentiles 2,5 y 97,5 con conteos por rango)
  fotos      Commons (categoría, Wikidata P18, búsqueda) e iNaturalist de respaldo, solo CC0 / CC BY / CC BY-SA
  cons       nómina RCE del MMA, categoría UICN (vía GBIF) y Decreto Ex. 202600181/2026
  armar      une todo y escribe out/catalogo.json + out/informe.json
Uso: verificar.py <etapa|todo> [--solo id1,id2] [--reintentar]
  --reintentar  en la etapa fotos, vuelve a buscar las especies que quedaron sin foto
Solo biblioteca estándar de Python.
"""
import hashlib, html, json, math, os, re, sys, time, unicodedata, urllib.error, urllib.parse, urllib.request, xml.etree.ElementTree as ET, zipfile

UA = "app-pesca-server/verificar-especies (+https://github.com/panchex/app-pesca)"
WORK = os.environ.get("ESPWORK", os.path.expanduser("~/espwork"))
RAW, OUT = f"{WORK}/raw", f"{WORK}/out"
BORRADOR = os.environ.get("BORRADOR", os.path.expanduser("~/app-pesca/data/species/investigacion/catalogo-borrador.json"))
HOY = time.strftime("%Y-%m-%d", time.gmtime())
for d in (RAW, OUT, f"{OUT}/fotos", f"{OUT}/evidencia"):
    os.makedirs(d, exist_ok=True)

RCE_XLSX = f"{RAW}/rce.xlsx"
RCE_URL = "https://clasificacionespecies.mma.gob.cl/wp-content/uploads/2026/10/NominaDeEspecies_SegunEstadoConservacion-Chile_actualizado_20mProcesoRCE_20octubre2026.xlsx"
DECRETO_URL = "https://www.sernapesca.cl/app/uploads/2026/10/Dto.-No202600181.pdf"
DECRETO_PAGINA = "https://www.sernapesca.cl/normativas/d-ex-n-202600181-06-10-2026-renueva-veda-extractiva-de-especies-icticas-nativas-en-aguas-terrestres-por-periodo-que-indica/"
# Lista del artículo 1 del decreto (leída del PDF y comprobada sobre la imagen de la página 2; el texto OCR trae erratas).
DECRETO_ESPECIES = """Mordacia lapicida|Cheirodon pisciculus|Cheirodon australe|Cheirodon kiliani|Cheirodon galusdae|Nematogenys inermis|
Bullockia maldonadoi|Trichomycterus areolatus|Trichomycterus chiltoni|Trichomycterus rivulatus|Trichomycterus chungaraensis|
Trichomycterus laucaensis|Diplomystes chilensis|Diplomystes nahuelbutaensis|Diplomystes camposensis|Galaxias globiceps|Aplochiton zebra|
Aplochiton taeniatus|Orestias agassii|Orestias chungarensis|Orestias laucaensis|Orestias ascotanensis|Orestias parinacotensis|
Basilichthys microlepidotus|Basilichthys semotilus|Odontesthes mauleanum|Odontesthes brevianalis|Percichthys melanops|Percilia irwini|
Percilia gillissi""".replace("\n", "").split("|")


def log(*a):
    print(time.strftime("%H:%M:%S"), *a, flush=True)


def http(url, accept_json=True, tries=4, pause=0.25, binary=False):
    """GET con reintentos. Devuelve (status, cuerpo)."""
    last = None
    for i in range(tries):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "application/json" if accept_json else "*/*"})
            with urllib.request.urlopen(req, timeout=60) as r:
                data = r.read()
                time.sleep(pause)
                return r.status, (data if binary else data.decode("utf-8", "replace"))
        except urllib.error.HTTPError as e:
            if e.code in (204, 404):
                return e.code, ""
            last = e
            if e.code in (429, 500, 502, 503, 504):
                time.sleep(2 * (i + 1))
                continue
            return e.code, ""
        except Exception as e:  # red caída, tiempo agotado…
            last = e
            time.sleep(2 * (i + 1))
    raise RuntimeError(f"{url}: {last}")


def cache_json(ns, key, fn):
    p = f"{RAW}/{ns}/{re.sub(r'[^A-Za-z0-9._-]', '_', key)}.json"
    os.makedirs(os.path.dirname(p), exist_ok=True)
    if os.path.exists(p):
        return json.load(open(p, encoding="utf-8"))
    v = fn()
    json.dump(v, open(p, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    return v


def q(s):
    return urllib.parse.quote(s, safe="")


def cargar():
    d = json.load(open(BORRADOR, encoding="utf-8"))
    return d


def select(d, solo):
    sp = d["species"]
    return [s for s in sp if not solo or s["id"] in solo]


# ---------------------------------------------------------------- nombres
def worms(name):
    def go():
        out = {"consultado": name, "exacto": None, "aproximado": None}
        for like, key in (("false", "exacto"), ("true", "aproximado")):
            st, body = http(f"https://www.marinespecies.org/rest/AphiaRecordsByName/{q(name)}?like={like}&marine_only=false")
            if st == 200 and body.strip():
                recs = json.loads(body)
                pick = next((r for r in recs if r.get("scientificname") == name), None) if like == "false" else (recs[0] if recs else None)
                if pick:
                    out[key] = {k: pick.get(k) for k in ("AphiaID", "scientificname", "status", "unacceptreason", "valid_AphiaID", "valid_name", "valid_authority", "family", "isFreshwater", "isMarine", "isBrackish", "url")}
                    if like == "false":
                        break
        return out
    return cache_json("worms", name, go)


def gbif_match(name):
    def go():
        st, body = http(f"https://api.gbif.org/v1/species/match?name={q(name)}&kingdom=Animalia&strict=false", pause=0.1)
        m = json.loads(body) if st == 200 else {}
        res = {k: m.get(k) for k in ("usageKey", "scientificName", "canonicalName", "rank", "status", "confidence", "matchType", "family", "speciesKey", "acceptedUsageKey")}
        if m.get("acceptedUsageKey"):
            st2, b2 = http(f"https://api.gbif.org/v1/species/{m['acceptedUsageKey']}", pause=0.1)
            if st2 == 200:
                a = json.loads(b2)
                res["aceptado"] = {"key": a.get("key"), "canonicalName": a.get("canonicalName"), "family": a.get("family")}
        return res
    return cache_json("gbif_match", name, go)


def eschmeyer(name):
    def go():
        g, s = name.split(" ", 1)
        url = f"https://researcharchive.calacademy.org/research/ichthyology/catalog/fishcatget.asp?tbl=species&genus={q(g)}&species={q(s)}"
        st, body = http(url, accept_json=False, pause=0.6)
        res = {"url": url, "http": st, "estado": None, "valido": None, "texto": None}
        if st != 200:
            return res
        t = re.sub(r"(?is)<(script|style).*?</\1>", " ", body)
        t = html.unescape(re.sub(r"\s+", " ", re.sub(r"<[^>]+>", " ", t)))
        m = re.search(rf"\b{re.escape(s)}\s*,\s*{re.escape(g)}\b", t)
        if not m:
            # el epíteto puede figurar bajo otro género (combinación antigua): se usa ese registro y se anota
            m = re.search(rf"\b{re.escape(s)}\s*,\s*([A-Z][a-z]+)\b", t)
            if m:
                res["registroBajoGenero"] = m.group(1)
        if not m:
            res["estado"] = "no_encontrado"
            return res
        seg = t[m.start():m.start() + 4000]
        cs = re.search(r"Current status:\s*(Valid as|Synonym of|Misspelling of|Questionable synonym of|Unavailable name|[A-Za-z ]{3,40}? of)\s+(?:\()?([A-Z][a-z]+)(?:\))?\s+(?:\([A-Z][a-z]+\)\s+)?([a-z-]+)", seg)
        if cs:
            res["estado"] = cs.group(1)
            res["valido"] = f"{cs.group(2)} {cs.group(3)}"
            res["texto"] = seg[cs.start():cs.start() + 160]
        else:
            res["estado"] = "sin_estado"
            res["texto"] = seg[:200]
        return res
    return cache_json("eschmeyer", name, go)


def es_pez_con_eschmeyer(s):
    return not re.match(r"(Mordacia|Geotria)\b", s["scientificName"])  # lampreas: fuera del catálogo de Eschmeyer


def decide_nombre(given, w, g, e):
    """Devuelve (estado, nombre_final, motivos, votos)."""
    votos = {}
    if w:
        rec = w.get("exacto") or w.get("aproximado")
        if rec and rec.get("valid_name"):
            votos["worms"] = rec["valid_name"]
    if g and g.get("matchType") in ("EXACT", "FUZZY") and (g.get("confidence") or 0) >= 90:
        nom = (g.get("aceptado") or {}).get("canonicalName") if g.get("acceptedUsageKey") else g.get("canonicalName")
        if nom and g.get("rank") == "SPECIES":
            votos["gbif"] = nom
    if e and e.get("valido"):
        votos["eschmeyer"] = e["valido"]
    motivos = []
    if not votos:
        return "revision", given, ["ninguna fuente (WoRMS, GBIF, Eschmeyer) reconoce el nombre"], votos
    cuenta = {}
    for fuente, n in votos.items():
        cuenta.setdefault(n, []).append(fuente)
    if len(cuenta) == 1:
        n = next(iter(cuenta))
        if n == given and len(votos) >= 1:
            return "verificada", given, [], votos
        return "corregida", n, [f"{', '.join(cuenta[n])} dan como vigente '{n}'"], votos
    ordenados = sorted(cuenta.items(), key=lambda kv: -len(kv[1]))
    if len(ordenados[0][1]) > len(ordenados[1][1]):
        n, fuentes = ordenados[0]
        resto = "; ".join(f"{', '.join(f)}: {x}" for x, f in ordenados[1:])
        if n == given:
            return "verificada", given, [f"discrepa {resto}"], votos
        return "corregida", n, [f"mayoría ({', '.join(fuentes)}) da '{n}'; discrepa {resto}"], votos
    return "revision", given, ["las fuentes discrepan: " + "; ".join(f"{', '.join(f)} → {x}" for x, f in ordenados)], votos


def etapa_nombres(sp):
    for i, s in enumerate(sp, 1):
        n = s["scientificName"]
        w = worms(n)
        g = gbif_match(n)
        e = eschmeyer(n) if es_pez_con_eschmeyer(s) else None
        est, fin, mot, votos = decide_nombre(n, w, g, e)
        # si cambió el nombre, consulta también el nuevo para confirmar que existe y es aceptado
        log(f"[{i}/{len(sp)}] {s['id']}: {n} → {est} {fin if fin != n else ''} {votos}")


# ---------------------------------------------------------------- gbif
BASIS = ["HUMAN_OBSERVATION", "PRESERVED_SPECIMEN", "OBSERVATION", "MACHINE_OBSERVATION", "MATERIAL_SAMPLE", "OCCURRENCE"]


def gcount(key, extra=""):
    base = f"https://api.gbif.org/v1/occurrence/search?taxonKey={key}&country=CL&limit=0" + extra
    st, body = http(base, pause=0.05)
    return json.loads(body)["count"] if st == 200 else None


def rango(key):
    filt = "&hasCoordinate=true&hasGeospatialIssue=false" + "".join(f"&basisOfRecord={b}" for b in BASIS)
    total_cl = gcount(key)
    n = gcount(key, filt)
    res = {"taxonKey": key, "registrosCL": total_cl, "registros": n, "latMin": None, "latMax": None}
    if not n:
        return res

    def cnt_le(L):
        return gcount(key, filt + f"&decimalLatitude=-90,{L:.4f}")

    def buscar(objetivo):
        lo, hi = -90.0, 0.0
        while hi - lo > 0.01:
            mid = (lo + hi) / 2
            if cnt_le(mid) >= objetivo:
                hi = mid
            else:
                lo = mid
        return hi
    res["latMin"] = round(buscar(max(1, math.ceil(0.025 * n))), 2)
    res["latMax"] = round(buscar(max(1, math.ceil(0.975 * n))), 2)
    return res


def gbif_buscar(nombre):
    """Respaldo cuando match falla: busca el binomio y toma la especie aceptada (resuelve sinónimos de género)."""
    def go():
        st, body = http(f"https://api.gbif.org/v1/species/search?q={q(nombre)}&rank=SPECIES&limit=10", pause=0.1)
        epi = nombre.split()[-1]
        for r in (json.loads(body).get("results", []) if st == 200 else []):
            if (r.get("canonicalName") or "").split()[-1:] == [epi] and r.get("kingdom") == "Animalia" and r.get("taxonomicStatus") in ("ACCEPTED", "SYNONYM", "HETEROTYPIC_SYNONYM", "HOMOTYPIC_SYNONYM"):
                return {"key": r.get("acceptedKey") or r.get("key"), "nombre": r.get("canonicalName"), "estado": r.get("taxonomicStatus")}
        return {}
    return cache_json("gbif_buscar", nombre, go)


def clave_gbif(nombre, alternativos=()):
    """Clave de GBIF del primer nombre que GBIF reconozca como especie."""
    for nom in dict.fromkeys([nombre, *alternativos]):
        m = gbif_match(nom)
        if m.get("matchType") in ("EXACT", "FUZZY") and m.get("rank") == "SPECIES":
            return m.get("acceptedUsageKey") or m.get("usageKey"), m
    b = gbif_buscar(nombre)
    if b.get("key"):
        return b["key"], dict(gbif_match(nombre), respaldoBusqueda=b)
    return None, gbif_match(nombre)


# ---------------------------------------------------------------- fotos
LIC_OK = re.compile(r"^(CC0|CC[ -]BY(?:[ -]SA)?)\b", re.I)
EXCLUIR = re.compile(r"cuvier|alevin|market|mercado|carcass|cooked|salado|pescados|aquarium|acuario|museu|museo|zoo|tournament|torneo|branquia|gill|image from page|page \d+ of|bait|dpa|chimbote|engraving|sale|fillet|food|dish|exhibit|model|tank|skull|map|mapa|drawing|illustration|diagram|fossil|egg|larva|label|logo|distribution|range|lithograph|plate|stamp|coin|bone|otolith|dissect|scheme|graph|chart|jar|sketch|painting|engraving|cartoon", re.I)


def norm_licencia(corta):
    c = re.sub(r"\s+", " ", (corta or "").upper().replace("-", " ")).strip()
    if c.startswith("CC0") or "PUBLIC DOMAIN DEDICATION" in c:
        return "CC0"
    m = re.match(r"CC BY( SA)?( \d\.\d)?", c)
    if m and not re.search(r"\b(NC|ND)\b", c):
        return "CC BY-SA" if m.group(1) else "CC BY"
    return None


COMMONS_II = "prop=imageinfo&iiprop=url|mime|size|extmetadata&iiurlwidth=1200&format=json"


def commons_parse(pages, nombre, nombre_comun="", exigir_nombre=True):
    """Fotos JPEG con licencia libre y autor de una respuesta de imageinfo de Commons.
    exigir_nombre: el título debe nombrar la especie (no se exige si la imagen viene de Wikidata P18)."""
    out = []
    for p in (pages or {}).values():
        ii = (p.get("imageinfo") or [None])[0]
        if not ii or ii.get("mime") != "image/jpeg":
            continue
        meta = ii.get("extmetadata") or {}
        g = lambda k: re.sub(r"\s+", " ", html.unescape(re.sub(r"<[^>]+>", " ", (meta.get(k) or {}).get("value", "")))).strip()
        lic = norm_licencia(g("LicenseShortName"))
        autor = g("Artist")
        if not lic or not autor or autor.lower() in ("unknown", "anonymous", "desconocido") or EXCLUIR.search(p.get("title", "")):
            continue
        if (ii.get("width") or 0) < 800:
            continue
        if exigir_nombre:
            tl = p.get("title", "").lower()
            genero, epiteto_ = nombre.lower().split()[0], nombre.lower().split()[-1]
            comun = [w for w in re.split(r"\W+", nombre_comun.lower()) if len(w) >= 5]
            if not (genero in tl or epiteto_ in tl or any(w in tl for w in comun)):
                continue  # el título no nombra la especie: riesgo de foto de otra especie
        out.append({"titulo": p["title"], "licencia": lic, "licenciaDetalle": g("LicenseShortName"), "licenciaUrl": g("LicenseUrl"), "autor": autor[:160],
                    "paginaUrl": ii.get("descriptionurl"), "miniatura": ii.get("thumburl"), "ancho": ii.get("width")})
    return out


def commons_candidatos(titulo_cat, nombre_comun=""):
    url = ("https://commons.wikimedia.org/w/api.php?action=query&generator=categorymembers&gcmtype=file&gcmlimit=60"
           f"&gcmtitle={q('Category:' + titulo_cat)}&{COMMONS_II}")
    st, body = http(url, pause=0.3)
    if st != 200:
        return []
    return commons_parse((json.loads(body).get("query") or {}).get("pages"), titulo_cat, nombre_comun)


def commons_busqueda(nombre, nombre_comun=""):
    """Búsqueda de texto en archivos de Commons por el nombre científico exacto (para especies sin categoría)."""
    url = ("https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrnamespace=6&gsrlimit=30"
           f"&gsrsearch={q(chr(34) + nombre + chr(34) + ' filetype:bitmap')}&{COMMONS_II}")
    st, body = http(url, pause=0.3)
    if st != 200:
        return []
    return commons_parse((json.loads(body).get("query") or {}).get("pages"), nombre, nombre_comun)


def wikidata_p18(nombre):
    """Imagen principal (P18) del ítem de Wikidata cuyo nombre de taxón (P225) es exactamente `nombre`."""
    st, body = http("https://www.wikidata.org/w/api.php?action=query&list=search&format=json&srlimit=3"
                    f"&srsearch={q('haswbstatement:P225=' + chr(34) + nombre + chr(34))}", pause=0.3)
    if st != 200:
        return []
    out = []
    for hit in (json.loads(body).get("query") or {}).get("search", [])[:2]:
        st, body = http(f"https://www.wikidata.org/w/api.php?action=wbgetclaims&format=json&property=P18&entity={q(hit['title'])}", pause=0.3)
        if st != 200:
            continue
        for c in (json.loads(body).get("claims") or {}).get("P18", [])[:2]:
            archivo = ((c.get("mainsnak") or {}).get("datavalue") or {}).get("value")
            if not archivo:
                continue
            st, body = http(f"https://commons.wikimedia.org/w/api.php?action=query&titles={q('File:' + archivo)}&{COMMONS_II}", pause=0.3)
            if st == 200:
                out += commons_parse((json.loads(body).get("query") or {}).get("pages"), nombre, exigir_nombre=False)
    return out


LADO_MAX = 1600


def limitar_lado(ruta):
    """El servidor rechaza imágenes con lado mayor > 1600 px: se reduce aquí (requiere python3-pil)."""
    try:
        from PIL import Image
    except ImportError:
        return
    im = Image.open(ruta)
    if max(im.size) > LADO_MAX:
        im.thumbnail((LADO_MAX, LADO_MAX), Image.LANCZOS)
        im.save(ruta, "JPEG", quality=88, optimize=True)


def es_jpeg(b):
    return len(b) > 2000 and b[:2] == b"\xff\xd8" and b[-2:] == b"\xff\xd9"


def inat_foto(nombre):
    st, body = http(f"https://api.inaturalist.org/v1/taxa?q={q(nombre)}&rank=species&per_page=3", pause=1.0)
    if st != 200:
        return None
    for t in json.loads(body).get("results", []):
        if t.get("name") != nombre:
            continue
        p = t.get("default_photo") or {}
        lic = {"cc0": "CC0", "cc-by": "CC BY", "cc-by-sa": "CC BY-SA"}.get((p.get("license_code") or "").lower())
        url = (p.get("medium_url") or "").replace("/medium.", "/large.")
        autor = p.get("attribution_name") or ""
        if lic and url and autor:
            return {"titulo": f"iNaturalist taxon {t['id']}", "licencia": lic, "licenciaDetalle": p.get("license_code"), "licenciaUrl": None, "autor": autor,
                    "paginaUrl": f"https://www.inaturalist.org/photos/{p['id']}", "miniatura": url, "ancho": None, "origen": "inaturalist"}
    return None


INAT_LIC = {"cc0": "CC0", "cc-by": "CC BY", "cc-by-sa": "CC BY-SA"}


def inat_obs_parse(data, nombre):
    """Primera foto con licencia libre de observaciones de grado investigación del taxón exacto."""
    for o in (data or {}).get("results", []):
        if ((o.get("taxon") or {}).get("name")) != nombre:
            continue
        u = o.get("user") or {}
        autor = (u.get("name") or u.get("login") or "").strip()
        for ph in o.get("photos") or []:
            lic = INAT_LIC.get((ph.get("license_code") or "").lower())
            url = (ph.get("url") or "").replace("/square.", "/large.")
            if lic and url and autor and ph.get("id"):
                return {"titulo": f"iNaturalist observación {o.get('id')}", "licencia": lic, "licenciaDetalle": ph.get("license_code"), "licenciaUrl": None,
                        "autor": autor[:160], "paginaUrl": f"https://www.inaturalist.org/photos/{ph['id']}", "miniatura": url, "ancho": None, "origen": "inaturalist"}
    return None


def inat_observaciones(nombre):
    st, body = http("https://api.inaturalist.org/v1/observations?quality_grade=research&photo_license=cc0,cc-by,cc-by-sa&order_by=votes&per_page=10"
                    f"&taxon_name={q(nombre)}", pause=1.0)
    return inat_obs_parse(json.loads(body), nombre) if st == 200 else None


def bajar(c, destino):
    st, data = http(c["miniatura"], accept_json=False, binary=True, pause=0.5)
    if st == 200 and es_jpeg(data) and len(data) < 1_500_000:
        open(destino, "wb").write(data)
        limitar_lado(destino)
        return True
    return False


def etapa_fotos(sp, finales, reintentar=False):
    """Fuentes en orden: categoría de Commons, Wikidata P18, búsqueda en Commons, iNaturalist (taxón y observaciones).
    reintentar: vuelve a buscar las especies que quedaron sin foto (no toca las que ya tienen: son write-once)."""
    for i, s in enumerate(sp, 1):
        nombre = finales[s["id"]]["nombre"]
        destino = f"{OUT}/fotos/{s['id']}.jpg"
        meta_p = f"{RAW}/fotos/{s['id']}.json"
        if os.path.exists(meta_p):
            previa = json.load(open(meta_p, encoding="utf-8"))
            if previa or not reintentar:
                continue
        os.makedirs(f"{RAW}/fotos", exist_ok=True)
        nombres = list(dict.fromkeys([nombre, s["scientificName"]]))
        epiteto = nombre.split()[-1].lower()
        escogida = None
        try:
            fuentes = [lambda n=n: commons_candidatos(n, s.get('commonName', '')) for n in nombres]
            fuentes += [lambda n=n: wikidata_p18(n) for n in nombres]
            fuentes += [lambda n=n: commons_busqueda(n, s.get('commonName', '')) for n in nombres]
            for fuente in fuentes:
                cands = fuente()
                cands.sort(key=lambda c: (epiteto not in c["titulo"].lower(), -min(c["ancho"] or 0, 2400)))
                for c in cands[:6]:
                    if bajar(c, destino):
                        escogida = dict(c, origen=c.get("origen", "commons"))
                        break
                if escogida:
                    break
            for n in nombres if not escogida else []:
                for c in (inat_foto(n), inat_observaciones(n)):
                    if c and bajar(c, destino):
                        escogida = c
                        break
                if escogida:
                    break
        except RuntimeError as e:  # red caída: no se guarda "sin foto" para poder reintentar
            log(f"[{i}/{len(sp)}] foto {s['id']}: error de red, se reintenta en otra corrida ({e})")
            continue
        json.dump(escogida, open(meta_p, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
        log(f"[{i}/{len(sp)}] foto {s['id']}: {escogida['origen'] + ' ' + escogida['licencia'] + ' ' + escogida['titulo'] if escogida else 'sin foto con licencia libre'}")


# ---------------------------------------------------------------- conservación
def leer_rce():
    if not os.path.exists(RCE_XLSX):
        st, data = http(RCE_URL, accept_json=False, binary=True)
        assert st == 200
        open(RCE_XLSX, "wb").write(data)
    z = zipfile.ZipFile(RCE_XLSX)
    M = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    ns = {"m": M}
    ss = ["".join(t.text or "" for t in si.iter(f"{{{M}}}t")) for si in ET.fromstring(z.read("xl/sharedStrings.xml")).findall("m:si", ns)]
    filas = []
    for r in ET.fromstring(z.read("xl/worksheets/sheet2.xml")).find("m:sheetData", ns).findall("m:row", ns):
        d = {}
        for c in r.findall("m:c", ns):
            col = "".join(ch for ch in c.get("r") if ch.isalpha())
            v = c.find("m:v", ns)
            d[col] = (ss[int(v.text)] if c.get("t") == "s" else v.text) if v is not None else ""
        filas.append(d)
    por_nombre = {}
    for d in filas[1:]:
        nombre = d.get("A", "").strip()
        if not nombre:
            continue
        rec = {"nombre": nombre, "comun": d.get("B", ""), "sinonimia": d.get("C", ""), "categoria": d.get("AG", "").strip(), "fuenteCategoria": d.get("AH", "").strip(),
               "criterio": d.get("AI", "").strip(), "proceso": d.get("AJ", "").strip(), "decreto": d.get("AK", "").strip(), "endemica": d.get("J", "").strip(),
               "distribucion": d.get("K", "").strip(), "clase": d.get("G", "")}
        por_nombre[nombre.lower()] = rec
        for sin in re.split(r"[;\n]", d.get("C", "")):
            sin = re.sub(r"\(.*?\)", "", sin).strip().lower()
            if sin and sin not in por_nombre:
                por_nombre[sin] = dict(rec, _porSinonimo=True)
    return por_nombre


def iucn(key):
    def go():
        st, body = http(f"https://api.gbif.org/v1/species/{key}/iucnRedListCategory", pause=0.1)
        return json.loads(body) if st == 200 and body.strip() else {}
    return cache_json("iucn", str(key), go) if key else {}


# ---------------------------------------------------------------- armado
CAT_RCE = {"CR": "En Peligro Crítico", "EN": "En Peligro", "VU": "Vulnerable", "NT": "Casi Amenazada", "LC": "Preocupación Menor", "DD": "Datos Insuficientes",
           "EW": "Extinta en estado silvestre", "EX": "Extinta", "R": "Rara", "EN-R": "En Peligro (rara)"}
CAT_IUCN = {"CR": "En Peligro Crítico", "EN": "En Peligro", "VU": "Vulnerable", "NT": "Casi Amenazada", "LC": "Preocupación Menor", "DD": "Datos Insuficientes", "NE": "No Evaluada"}
REG = re.compile(r"talla|veda|cuota|cupo|temporada|regulad|administraci|prohib|captura|medida|pesquer|ejemplares?\s*(/|por)\s*d[ií]a|l[ií]mite|tama[ñn]o m[ií]nimo", re.I)
CITA = re.compile(r"(D\.?\s?S\.?|D\.?\s?Ex\.?|Decreto|Res\.?\s?Ex\.?|Resoluci[oó]n|Ley)\s*(N[°º.]?\s*)?\d", re.I)


def limpiar_afirmaciones(texto):
    """Quita del texto del borrador las afirmaciones de regulación sin norma citada. Devuelve (texto_nuevo, reemplazos)."""
    if not texto:
        return texto, 0
    partes = re.split(r"(?<=[.;])\s+", texto)
    out, cambios = [], 0
    for p in partes:
        if REG.search(p) and not CITA.search(p):
            cambios += 1
            continue
        out.append(p)
    return " ".join(out), cambios


def armar(d, sp, solo=None):
    rce = leer_rce()
    decreto = {n.lower() for n in DECRETO_ESPECIES}
    finales, informe = {}, {"fecha": HOY, "especies": [], "cambiosNombre": [], "revision": [], "decreto": {}, "otros": []}
    catalogo_out = []
    nombres_finales = {}
    for s in sp:
        n = s["scientificName"]
        w, g = worms(n), gbif_match(n)
        e = eschmeyer(n) if es_pez_con_eschmeyer(s) else None
        est, fin, mot, votos = decide_nombre(n, w, g, e)
        motivos = list(mot)
        en_decreto_antes = n.lower() in {x.lower() for x in DECRETO_ESPECIES}
        if est == "corregida" and en_decreto_antes:
            # el decreto es la norma: su grafía manda. Se deja el nombre del decreto y se avisa.
            motivos.append(f"el nombre del decreto es '{n}'; las fuentes taxonómicas dan '{fin}'. Se conserva el del decreto y '{fin}' queda como alias")
            alias_extra = fin
            est, fin = "revision", n
        else:
            alias_extra = None
        # presencia/rango con el nombre final
        key, gm = clave_gbif(fin, [n, *votos.values()])
        r = cache_json("rango", f"{s['id']}_{key}", lambda: rango(key)) if key else {"taxonKey": None, "registrosCL": None, "registros": None, "latMin": None, "latMax": None}
        if key is None:
            motivos.append("GBIF no reconoce el nombre: no hay rango")
        elif not r["registrosCL"]:
            est = "revision"
            motivos.append("GBIF no tiene registros con country=CL")
        # familia
        rec_w = (w.get("exacto") or w.get("aproximado") or {}) if w else {}
        fam_nueva = rec_w.get("family") or (gm or {}).get("family") or s.get("family")
        # RCE
        ficha = rce.get(fin.lower()) or rce.get(n.lower())
        # veda
        en_decreto = fin.lower() in decreto or n.lower() in decreto
        # conservación
        u = iucn(key) if key else {}
        uc = u.get("code") or u.get("category")
        cons = {"iucn": {"categoria": uc, "nombre": CAT_IUCN.get(uc), "fuente": "IUCN Red List vía GBIF"} if uc else None,
                "rce": ({"categoria": ficha["categoria"], "nombre": CAT_RCE.get(ficha["categoria"]), "proceso": ficha["proceso"], "decreto": ficha["decreto"], "criterio": ficha["criterio"],
                         "endemica": ficha["endemica"], "distribucion": ficha["distribucion"], "fuente": "Nómina de especies según estado de conservación, MMA (actualizada 20-10-2026)", "fuenteUrl": RCE_URL}
                        if ficha and ficha["categoria"] else None),
                "veda": ({"norma": "D.Ex. 202600181/2026 (renueva el D.Ex. 878/2011)", "desde": "2026-10-06", "hasta": "2046-10-05", "vigente": True,
                          "alcance": "Prohibida la captura, transporte, posesión, mera tenencia, almacenamiento y comercialización en aguas terrestres de todo el país (arts. 1 y 3)",
                          "fuenteUrl": DECRETO_URL} if en_decreto else None)}
        partes = []
        if cons["veda"]:
            partes.append("Veda extractiva vigente: captura y tenencia prohibidas (D.Ex. 202600181/2026, 20 años desde el 06-10-2026).")
        if cons["rce"]:
            partes.append(f"RCE: {cons['rce']['nombre'] or cons['rce']['categoria']} ({cons['rce']['decreto'] or 'proceso ' + cons['rce']['proceso']}).")
        else:
            partes.append("Sin categoría RCE vigente en la nómina del MMA.")
        if cons["iucn"]:
            partes.append(f"UICN: {cons['iucn']['nombre'] or cons['iucn']['categoria']}.")
        partes.append("Medidas de pesca recreativa: sin medida verificada (la normativa vigente está en el tipo normativa).")
        cons["texto"] = " ".join(partes)
        # alias: nombre anterior pasa a aliases
        aliases = list(s.get("aliases", []))
        if fin != n and n not in aliases:
            aliases.append(n)
        if alias_extra and alias_extra not in aliases:
            aliases.append(alias_extra)
        # notas sin afirmaciones de regulación sin fuente
        notas, c_notas = limpiar_afirmaciones(s.get("notes", ""))
        notas = re.sub(r"\s*(Nombre (no reverificado|válido verificado en turno anterior)[^.]*\.|NOMBRE NO VERIFICADO[^.]*\.)", "", notas).strip()
        foto = None
        mp = f"{RAW}/fotos/{s['id']}.json"
        if os.path.exists(mp):
            m = json.load(open(mp, encoding="utf-8"))
            if m:
                foto = {"url": f"/datos/especies/fotos/{s['id']}.jpg", "license": m["licencia"], "author": m["autor"], "sourceUrl": m["paginaUrl"],
                        "licenseDetail": m["licenciaDetalle"], "licenseUrl": m["licenciaUrl"], "title": m["titulo"], "origin": m["origen"]}
        estimated = bool(r["registros"] is not None and r["registros"] < 20)
        if r["registros"] is None:
            estimated = True
        # confianza
        if est == "revision" or key is None:
            conf = "baja"
        elif len(votos) >= 2 and (r["registros"] or 0) >= 20:
            conf = "alta"
        elif len(votos) >= 2 or (r["registros"] or 0) >= 1:
            conf = "media"
        else:
            conf = "baja"
        if est == "corregida" and conf == "alta":
            conf = "media"
        nuevo = dict(s)
        nuevo.update({
            "scientificName": fin, "aliases": aliases, "family": fam_nueva,
            "latMin": r["latMin"], "latMax": r["latMax"], "estimated": estimated,
            "gbifRecords": r["registros"], "gbifRecordsCL": r["registrosCL"],
            "distributionSource": (f"GBIF, registros con country=CL, hasCoordinate=true y sin problemas geoespaciales; latMin y latMax = percentiles 2,5 y 97,5 (n={r['registros']}), consultado {HOY}. "
                                   f"https://www.gbif.org/occurrence/search?taxon_key={key}&country=CL&has_coordinate=true&has_geospatial_issue=false") if key and r["registros"] else s.get("distributionSource"),
            "photo": foto, "conservation": cons, "confidence": conf, "notes": notas,
            "status": "revision" if est == "revision" else "por-validar",
            "verification": {"name": est, "nameSources": votos, "reasons": motivos, "checkedAt": HOY,
                             "worms": (rec_w or {}).get("url"), "gbifKey": key, "eschmeyer": (e or {}).get("url"),
                             "rceRegistered": bool(ficha), "inDecree": en_decreto},
        })
        if fin != n:
            informe["cambiosNombre"].append({"id": s["id"], "antes": n, "ahora": fin, "motivo": "; ".join(mot), "fuentes": votos})
        nombres_finales.setdefault(fin, []).append(s["id"])
        if est == "revision" or motivos and est != "verificada":
            pass
        informe["especies"].append({"id": s["id"], "antes": n, "ahora": fin, "estado": est, "motivos": motivos, "gbifCL": r["registrosCL"], "n": r["registros"],
                                    "latMin": r["latMin"], "latMax": r["latMax"], "foto": bool(foto), "rce": cons["rce"]["categoria"] if cons["rce"] else None, "enDecreto": en_decreto, "confianza": conf})
        catalogo_out.append(nuevo)
    # duplicados tras corregir nombres
    for n, ids in nombres_finales.items():
        if len(ids) > 1:
            informe["otros"].append(f"Nombre duplicado tras corregir: {n} ({', '.join(ids)})")
    # decreto: cobertura
    cat_decreto = [x["id"] for x in informe["especies"] if x["enDecreto"]]
    presentes = {x["ahora"].lower() for x in informe["especies"] if x["enDecreto"]} | {x["antes"].lower() for x in informe["especies"] if x["enDecreto"]}
    informe["decreto"] = {"norma": "D.Ex. N° 202600181, 06-10-2026, Ministerio de Economía, Fomento y Turismo (Subpesca)", "renueva": "D.Ex. N° 878/2011", "vigencia": "20 años desde el 06-10-2026 (hasta el 05-10-2046, calculado)",
                          "fuentePdf": DECRETO_URL, "fuentePagina": DECRETO_PAGINA, "especiesEnDecreto": len(DECRETO_ESPECIES), "especiesDelCatalogoEnDecreto": len(cat_decreto),
                          "decretoSinEntradaEnCatalogo": [n for n in DECRETO_ESPECIES if n.lower() not in presentes]}
    d2 = dict(d)
    d2.update({"status": "borrador-verificado", "label": "SIN VALIDAR POR EL DUEÑO: verificado automáticamente (WoRMS, GBIF, Eschmeyer, RCE-MMA, Commons)", "generatedAt": HOY,
               "note": "Nada de esto es vigente. Los campos verification.* indican qué se comprobó y qué quedó para revisión. La normativa de pesca recreativa sale del tipo normativa.",
               "species": catalogo_out})
    json.dump(d2, open(f"{OUT}/catalogo.json", "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    json.dump(informe, open(f"{OUT}/informe.json", "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    log("catálogo e informe escritos en", OUT)


def main():
    etapa = sys.argv[1] if len(sys.argv) > 1 else "todo"
    solo = None
    if "--solo" in sys.argv:
        solo = set(sys.argv[sys.argv.index("--solo") + 1].split(","))
    d = cargar()
    sp = select(d, solo)
    log(f"{len(sp)} especies; etapa {etapa}")
    if etapa in ("nombres", "todo"):
        etapa_nombres(sp)
    finales = {}
    for s in sp:
        w, g = worms(s["scientificName"]), gbif_match(s["scientificName"])
        e = eschmeyer(s["scientificName"]) if es_pez_con_eschmeyer(s) else None
        est, fin, mot, votos = decide_nombre(s["scientificName"], w, g, e)
        finales[s["id"]] = {"nombre": fin, "estado": est, "votos": votos}
    if etapa in ("gbif", "todo"):
        for i, s in enumerate(sp, 1):
            key, _ = clave_gbif(finales[s["id"]]["nombre"], [s["scientificName"], *finales[s["id"]]["votos"].values()])
            r = cache_json("rango", f"{s['id']}_{key}", lambda: rango(key)) if key else None
            log(f"[{i}/{len(sp)}] gbif {s['id']}: {r}")
    if etapa in ("fotos", "todo"):
        etapa_fotos(sp, finales, reintentar="--reintentar" in sys.argv)
    if etapa in ("cons", "todo"):
        rce = leer_rce()
        log("nómina RCE:", len(rce), "nombres")
    if etapa in ("armar", "todo"):
        armar(d, sp)


if __name__ == "__main__":
    main()
