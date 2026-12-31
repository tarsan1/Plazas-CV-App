#!/usr/bin/env python3
"""
Proceso servidor con permisos de administrador (Firebase Admin SDK) para:
1. Comprobar la web oficial de la GVA (ceice.gva.es) de lunes a jueves (08:00-22:00 Europe/Madrid,
   incluyendo resolución de profesores martes y jueves, o URL manual).
2. Descargar el PDF oficial de adjudicaciones provisionales y/o resolución de Maestros.
3. Filtrar EXCLUSIVAMENTE las 4 especialidades de Maestros:
   - 120 (Educación Infantil)
   - 121 (Inglés - Maestros)
   - 128 (Educación Primaria)
   - 153 / 156 (FPA - Maestros / Comunicación - Inglés)
4. Escribir en Firestore (plan gratuito Spark, en lotes de máx. 150 plazas/documento)
   evitando duplicados por SHA-256 para no gastar cuota innecesaria.
"""

from __future__ import annotations

import base64
import datetime
import hashlib
import json
import os
import re
import sys
import urllib.parse
import urllib.request
from html.parser import HTMLParser
from typing import Any
from zoneinfo import ZoneInfo

OFFICIAL_URL = "https://ceice.gva.es/es/web/rrhh-educacion/convocatoria-y-peticion-telematica"
RESOLUCION_URL = "https://ceice.gva.es/es/web/rrhh-educacion/resolucion"
DEFAULT_DATABASE_ID = "ai-studio-android-7a682c60-c9bc-4a06-9529-50549b6416c9"
DEFAULT_PUBLIC_COLLECTION = "convocatorias_publicas"
MAX_PLAZAS_PER_CHUNK = 150
TMP_PDF = "/tmp/gva_admin_current.pdf"
UA = "PlazasDocentesCV-AdminSync/1.0 (GitHub Actions)"
DNI_NIE_RE = re.compile(r"\b[XYZxyz]?\d{7,8}[A-Za-z]\b|\b[A-Za-z]\d{7}[A-Za-z0-9]\b")

ALLOWED_SPECS: dict[str, tuple[str, str, str]] = {
    "120": ("INFANTIL", "EDUCACIÓN INFANTIL", "CUERPO DE MAESTROS"),
    "121": ("INGLES", "INGLÉS (MAESTROS)", "CUERPO DE MAESTROS"),
    "128": ("PRIMARIA", "EDUCACIÓN PRIMARIA", "CUERPO DE MAESTROS"),
    "153": ("FPA", "FPA - MAESTROS", "CUERPO DE MAESTROS"),
}

FORBIDDEN_TEXT = [
    "definitiv", "resultado", "adjudicado", "participantes",
    "admitidos", "excluidos", "bolsa", "calendario",
    "baremo", "resolucion", "renuncia", "dificil",
]
FORBIDDEN_URL = ["adj_def", "definit", "result", "particip", "adjudicats", "dificil", "lis_sec"]

RESOLUCION_FORBIDDEN_TEXT = [
    "secundaria", "otros cuerpos", "altres cossos", "dificil",
    "participantes", "puestos ofertados", "llocs oferits", "vacantes ofertadas",
]
RESOLUCION_FORBIDDEN_URL = ["lis_sec", "sec_", "dificil", "_par", "pue_def", "pue_prov"]

COL_CENTRO_START = 0.049
COL_LLOC_START = 0.343
COL_HORES_START = 0.385
COL_REQ_START = 0.419
COL_ITI_START = 0.535
COL_OBS_START = 0.578
COL_TIPO_START = 0.726
COL_BOUNDARIES = [
    COL_CENTRO_START,
    COL_LLOC_START,
    COL_HORES_START,
    COL_REQ_START,
    COL_ITI_START,
    COL_OBS_START,
    COL_TIPO_START,
]

ROW_NUM_RE = re.compile(r"^\d{1,5}$")
LLOC_RE = re.compile(r"^\d{6}$")
SPEC_RE = re.compile(r"^([0-9A-Z]+)\s*-\s*(.+)$")
RES_SPEC_RE = re.compile(r"^(120|121|128|153)\s*[/\-]\s*(.+)$")
RES_CENTRO_RE = re.compile(r"(?<!\d)(\d{6})(?!\d)\s+(.+?)\((\d{8})\)\s*(.+)$")
CENTRO_FIELD_RE = re.compile(r"^(.+?)\s*-\s*(\d{8})\s*-\s*(.+)$")
ADJ_DATE_RE = re.compile(r"D[ÍI]A\s+(\d{1,2}/\d{1,2}/\d{4})", re.IGNORECASE)
DOC_DATE_ONLY_RE = re.compile(r"^\d{1,2}/\d{1,2}/\d{4}$")
DATE_ANY_RE = re.compile(r"\d{1,2}/\d{1,2}/\d{4}")
PAGE_FOOTER_RE = re.compile(r"^P[àa]g\.?\s+\d+\s+de\s+\d+$", re.IGNORECASE)
ITI_SUBROW_RE = re.compile(r"^(\d{8})\s*:\s*(.+)$")
HORAS_SUBROW_RE = re.compile(r"(\d+[.,]\d+\s*hores)", re.IGNORECASE)
HORAS_RES_RE = re.compile(r"\b(\d+(?:[.,]\d+)?)\s*hor(?:as|es)\b", re.IGNORECASE)


def norm(s: str) -> str:
    s = s.lower()
    for a, b in [
        ("á", "a"), ("à", "a"), ("é", "e"), ("è", "e"),
        ("í", "i"), ("ì", "i"), ("ó", "o"), ("ò", "o"),
        ("ú", "u"), ("ù", "u"),
    ]:
        s = s.replace(a, b)
    return re.sub(r"\s+", " ", s).strip()


def strip_pii(text: str) -> str:
    if not text:
        return ""
    return DNI_NIE_RE.sub("[redacted]", text).strip()


class LinkParser(HTMLParser):
    def __init__(self) -> None:
        super().__init__()
        self.in_a = False
        self.href = ""
        self.text_parts: list[str] = []
        self.links: list[tuple[str, str]] = []

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        if tag.lower() == "a":
            d = dict(attrs)
            href = (d.get("href") or "").strip()
            if href:
                self.in_a = True
                self.href = href
                self.text_parts = []

    def handle_data(self, data: str) -> None:
        if self.in_a:
            self.text_parts.append(data)

    def handle_endtag(self, tag: str) -> None:
        if tag.lower() == "a" and self.in_a:
            self.links.append((self.href, "".join(self.text_parts).strip()))
            self.in_a = False
            self.href = ""
            self.text_parts = []


def parse_spanish_date_iso(raw: str) -> str | None:
    m = re.match(r"^\s*(\d{1,2})/(\d{1,2})/(\d{4})\s*$", raw)
    if not m:
        return None
    d, mo, y = int(m.group(1)), int(m.group(2)), int(m.group(3))
    try:
        return datetime.date(y, mo, d).isoformat()
    except ValueError:
        return None


def format_display_date(iso: str) -> str:
    try:
        return datetime.date.fromisoformat(iso).strftime("%d/%m/%Y")
    except Exception:
        return iso


def doc_id_for_sha(sha256: str) -> str:
    clean = re.sub(r"[^a-z0-9_-]", "", sha256.lower())
    return f"conv_{clean[:24] or 'doc'}"


def load_service_account_dict(raw_secret: str) -> dict[str, Any]:
    cleaned = raw_secret.strip()
    if not cleaned:
        raise ValueError("El secreto FIREBASE_SERVICE_ACCOUNT está vacío.")
    if cleaned.startswith("{"):
        return json.loads(cleaned)
    decoded = base64.b64decode(re.sub(r"\s+", "", cleaned)).decode("utf-8")
    return json.loads(decoded)


def init_firestore_client(service_account_info: dict[str, Any], database_id: str):
    import firebase_admin
    from firebase_admin import credentials, firestore as admin_firestore

    cred = credentials.Certificate(service_account_info)
    if not firebase_admin._apps:
        firebase_admin.initialize_app(cred)

    try:
        return admin_firestore.client(database_id=database_id)
    except TypeError:
        from google.cloud import firestore as gcp_firestore

        project_id = service_account_info.get("project_id")
        return gcp_firestore.Client(
            project=project_id,
            credentials=cred.get_credential(),
            database=database_id,
        )


def resolve_target_destinations(
    db: Any,
    raw_uid: str,
    raw_email: str,
    public_collection: str,
) -> list[tuple[Any, str, str]]:
    """
    Returns [(collection_ref, owner_uid, dest_label), ...].
    When FIREBASE_TARGET_UID is omitted, automatically discovers UID(s) from
    FIREBASE_TARGET_EMAIL, Firebase Auth, or existing Firestore users/ documents
    so GitHub Actions populates users/<uid>/convocatorias without manual UID lookup.
    """
    explicit_uids = [u.strip() for u in raw_uid.split(",") if u.strip()]
    if explicit_uids:
        return [
            (db.collection("users").document(u).collection("convocatorias"), u, f"users/{u}/convocatorias")
            for u in dict.fromkeys(explicit_uids)
        ]

    discovered_uids: list[str] = []
    if raw_email.strip():
        try:
            from firebase_admin import auth as admin_auth

            for em in [e.strip() for e in raw_email.split(",") if e.strip()]:
                user_rec = admin_auth.get_user_by_email(em)
                if user_rec.uid:
                    discovered_uids.append(user_rec.uid)
        except Exception as exc:
            print(f"::warning::No se pudo resolver FIREBASE_TARGET_EMAIL ({raw_email}): {exc}")

    if not discovered_uids:
        try:
            from firebase_admin import auth as admin_auth

            page = admin_auth.list_users(max_results=20)
            for u in page.users:
                if u.uid:
                    discovered_uids.append(u.uid)
        except Exception as exc:
            print(f"::warning::No se pudieron listar usuarios de Firebase Auth: {exc}")

        try:
            for doc_ref in db.collection("users").list_documents():
                if doc_ref.id and doc_ref.id != "gva_admin_sync":
                    discovered_uids.append(doc_ref.id)
        except Exception as exc:
            print(f"::warning::No se pudieron listar documentos de users/: {exc}")

    unique_uids = list(dict.fromkeys(discovered_uids))[:10]
    if unique_uids:
        print(f"UID(s) detectados automáticamente desde Firebase: {', '.join(unique_uids)}")
        return [
            (db.collection("users").document(u).collection("convocatorias"), u, f"users/{u}/convocatorias")
            for u in unique_uids
        ]

    print(
        f"::warning::No se encontró ningún UID en Firebase Auth ni en users/; "
        f"se usará la colección pública '{public_collection}'."
    )
    return [(db.collection(public_collection), "gva_admin_sync", public_collection)]


def discover_official_pdf() -> tuple[str, str, str] | None:
    req = urllib.request.Request(
        OFFICIAL_URL,
        headers={
            "User-Agent": UA,
            "Accept": "text/html,application/xhtml+xml",
            "Accept-Language": "es-ES,es;q=0.9,ca;q=0.8",
        },
    )
    with urllib.request.urlopen(req, timeout=30) as resp:
        html = resp.read().decode("utf-8", errors="replace")
        final_url = resp.geturl()

    parser = LinkParser()
    parser.feed(html)

    best: tuple[int, str, str] | None = None
    for href, text in parser.links:
        abs_url = urllib.parse.urljoin(final_url, href)
        if not abs_url.lower().startswith("https://"):
            continue
        t_norm = norm(text)
        u_low = abs_url.lower()
        if any(w in t_norm for w in FORBIDDEN_TEXT):
            continue
        if any(w in u_low for w in FORBIDDEN_URL):
            continue
        if ".pdf" not in u_low and "/documents/" not in u_low:
            continue
        score = 0
        if "listado provisional de puestos ofertados" in t_norm:
            score += 100
        if "maestros" in t_norm and "secundaria" in t_norm:
            score += 40
        if "puestos ofertados" in t_norm and "provisional" in t_norm:
            score += 60
        if "llistat provisional de llocs oferits" in t_norm:
            score += 90
        if "pue_prov" in u_low:
            score += 50
        if score < 60:
            continue
        if best is None or score > best[0]:
            best = (score, abs_url, text)

    if best is None:
        return None
    _, url, anchor = best
    file_name = url.rsplit("/", 1)[-1].split("?", 1)[0] or "pue_prov.pdf"
    return url, file_name, anchor


def discover_resolucion_maestros_pdf() -> tuple[str, str, str] | None:
    """
    Descubre en https://ceice.gva.es/es/web/rrhh-educacion/resolucion el PDF oficial
    'Listado de adjudicación Maestros - Lista única' (*_lis_mae*.pdf),
    rechazando estrictamente lis_sec / Secundaria y otros cuerpos / difícil cobertura.
    """
    req = urllib.request.Request(
        RESOLUCION_URL,
        headers={
            "User-Agent": UA,
            "Accept": "text/html,application/xhtml+xml",
            "Accept-Language": "es-ES,es;q=0.9,ca;q=0.8",
        },
    )
    with urllib.request.urlopen(req, timeout=30) as resp:
        html = resp.read().decode("utf-8", errors="replace")
        final_url = resp.geturl()

    parser = LinkParser()
    parser.feed(html)

    best: tuple[int, str, str] | None = None
    for href, text in parser.links:
        abs_url = urllib.parse.urljoin(final_url, href)
        if not abs_url.lower().startswith("https://"):
            continue
        t_norm = norm(text)
        u_low = abs_url.lower()
        if any(w in t_norm for w in RESOLUCION_FORBIDDEN_TEXT):
            continue
        if any(w in u_low for w in RESOLUCION_FORBIDDEN_URL):
            continue
        if ".pdf" not in u_low and "/documents/" not in u_low:
            continue

        score = 0
        if "listado de adjudicacion maestros" in t_norm or "llistat d'adjudicacio mestres" in t_norm or "llistat d adjudicacio mestres" in t_norm:
            score += 120
        elif "adjudicacion" in t_norm and ("maestros" in t_norm or "mestres" in t_norm):
            score += 80
        if "lista unica" in t_norm or "llista unica" in t_norm:
            score += 30
        if "lis_mae" in u_low:
            score += 70
        if score < 80:
            continue
        if best is None or score > best[0]:
            best = (score, abs_url, text)

    if best is None:
        return None
    _, url, anchor = best
    file_name = url.rsplit("/", 1)[-1].split("?", 1)[0] or "lis_mae.pdf"
    return url, file_name, anchor


def head_check(pdf_url: str) -> tuple[str, str, int]:
    try:
        req = urllib.request.Request(pdf_url, method="HEAD", headers={"User-Agent": UA})
        with urllib.request.urlopen(req, timeout=20) as resp:
            etag = resp.headers.get("ETag", "") or ""
            last_mod = resp.headers.get("Last-Modified", "") or ""
            cl = resp.headers.get("Content-Length", "")
            content_len = int(cl) if cl and cl.isdigit() else -1
            return etag, last_mod, content_len
    except Exception:
        return "", "", -1


def crossed_column(prev_r: float, cur_r: float) -> bool:
    for b in COL_BOUNDARIES:
        if prev_r < b - 0.002 and cur_r >= b - 0.002:
            return True
    return False


def collect_chars(obj: Any, out: list[Any], ltchar_cls: type) -> None:
    if isinstance(obj, ltchar_cls):
        if obj.get_text():
            out.append(obj)
    elif hasattr(obj, "__iter__"):
        for child in obj:
            collect_chars(child, out, ltchar_cls)


def extract_page_lines(lt_page: Any, ltchar_cls: type) -> list[list[tuple[float, float, str]]]:
    pw = lt_page.width if lt_page.width > 1 else 841.9
    ph = lt_page.height if lt_page.height > 1 else 595.3
    chars: list[Any] = []
    collect_chars(lt_page, chars, ltchar_cls)
    if not chars:
        return []

    positioned = []
    for c in chars:
        ch = c.get_text()
        if not ch:
            continue
        top_y = ph - c.y1
        positioned.append((top_y, c.x0, c.x1, ch))
    positioned.sort(key=lambda item: (round(item[0] / 2.6), item[1]))

    y_lines = []
    cur_y = None
    bucket = []
    for top_y, x0, x1, ch in positioned:
        if cur_y is None or abs(top_y - cur_y) > 2.6:
            if bucket:
                y_lines.append((cur_y, bucket))
            cur_y = top_y
            bucket = [(x0, x1, ch, top_y)]
        else:
            bucket.append((x0, x1, ch, top_y))
    if bucket:
        y_lines.append((cur_y, bucket))

    raw_lines = []
    for line_y, glyphs in y_lines:
        glyphs.sort(key=lambda g: g[0])
        chunks: list[tuple[float, float, str]] = []
        chunk_txt: list[str] = []
        chunk_start_x = -1.0
        last_end_x = -1.0

        def commit() -> None:
            nonlocal chunk_txt, chunk_start_x, last_end_x
            s = "".join(chunk_txt).strip()
            if s and chunk_start_x >= 0:
                ratio = max(0.0, min(1.0, chunk_start_x / pw))
                chunks.append((ratio, line_y, s))
            chunk_txt = []
            chunk_start_x = -1.0
            last_end_x = -1.0

        for x0, x1, ch, _ in glyphs:
            ratio = max(0.0, min(1.0, x0 / pw))
            prev_ratio = (last_end_x / pw) if last_end_x >= 0 else ratio
            crossed = crossed_column(prev_ratio, ratio)
            gap = (x0 - last_end_x) if last_end_x >= 0 else 0.0
            if chunk_start_x >= 0 and (gap > 3.2 or crossed):
                commit()
            elif (
                chunk_start_x >= 0
                and gap > 1.15
                and (not chunk_txt or chunk_txt[-1] != " ")
                and not ch.startswith(" ")
            ):
                chunk_txt.append(" ")
            if chunk_start_x < 0:
                chunk_start_x = x0
            chunk_txt.append(ch)
            last_end_x = x1
        commit()
        if chunks:
            chunks.sort(key=lambda c: c[0])
            raw_lines.append(chunks)
    return raw_lines


def extract_centro_and_lloc(centro_raw: str, lloc_raw: str) -> tuple[str, str]:
    cc = centro_raw.strip()
    ll = lloc_raw.strip()
    if LLOC_RE.match(ll):
        return cc, ll
    glued = re.match(r"^(.*?)(\d{6})$", ll)
    if glued:
        stray, digits = glued.group(1), glued.group(2)
        if not stray.strip():
            return cc, digits
        sep = " " if stray[0].isspace() else ""
        return f"{cc}{sep}{stray.strip()}".strip(), digits
    if not ll:
        tail = re.match(r"^(.*?)(\d{6})$", cc)
        if tail:
            return tail.group(1).strip(), tail.group(2)
    any_lloc = re.search(r"(?<!\d)(\d{6})(?!\d)", ll)
    if any_lloc:
        pref = ll[:any_lloc.start()].strip()
        restored = cc if not pref else f"{cc} {pref}"
        return restored.strip(), any_lloc.group(1)
    tail_no_sp = ll.replace(" ", "")
    if 7 <= len(tail_no_sp) <= 40:
        digits = "".join(ch for ch in tail_no_sp if ch.isdigit())
        if len(digits) == 6 and any(ch.isalpha() for ch in tail_no_sp):
            letters = "".join(ch for ch in tail_no_sp if ch.isalpha())
            return (f"{cc}{letters}" if cc else letters).strip(), digits
    combined = f"{cc} {ll}".strip()
    after = re.match(r"^(.+?\s*-\s*\d{8}\s*-\s*)(.+)$", combined)
    if after:
        head, rest = after.group(1), after.group(2)
        spans = list(re.finditer(r"\S*\d(?:\S*\s+){0,3}\S*\d\S*", rest))
        if spans:
            sp = spans[-1]
            s_txt = sp.group(0)
            digits = "".join(ch for ch in s_txt if ch.isdigit())
            if len(digits) == 6:
                letters = re.sub(r"\s+", " ", re.sub(r"\d", "", s_txt))
                restored = re.sub(r"\s+", " ", rest[:sp.start()] + letters + rest[sp.end():]).strip()
                return f"{head}{restored}".strip(), digits
    return cc, ll


def parse_centro_field(raw: str) -> tuple[str, str, str, str]:
    clean = re.sub(r"\s+", " ", raw).strip()
    m = CENTRO_FIELD_RE.match(clean)
    if m:
        loc_part, code, name = m.group(1).strip(), m.group(2).strip(), m.group(3).strip()
        if " - " in loc_part:
            idx = loc_part.index(" - ")
            return loc_part[:idx].strip(), loc_part[idx + 3:].strip(), code, name
        return loc_part, "", code, name
    return clean, "", "", clean


def normalize_prov(raw: str) -> str:
    low = raw.lower()
    if "alacant" in low or "alicante" in low:
        return "Alacant"
    if "castell" in low:
        return "Castelló"
    if "val" in low:
        return "València"
    return raw.strip()


def infer_prov(codigo: str) -> str:
    if codigo.startswith("03"):
        return "Alacant"
    if codigo.startswith("12"):
        return "Castelló"
    if codigo.startswith("46"):
        return "València"
    return ""


def normalize_tipo(raw: str) -> str:
    c = re.sub(r"\s+", " ", raw).strip().upper()
    if not c:
        return "SIN ESPECIFICAR"
    if "VACANT" in c:
        return "VACANTE"
    if "INDETERMINAD" in c:
        return "SUSTITUCIÓN INDETERMINADA"
    if "DETERMINAD" in c:
        return "SUSTITUCIÓN DETERMINADA"
    return c


def parse_horas(raw: str) -> float | None:
    c = raw.strip().replace(",", ".")
    if not c:
        return None
    m = re.search(r"(\d+(?:\.\d+)?)", c)
    if not m:
        return None
    v = float(m.group(1))
    return v if 0.5 <= v <= 40.0 else None


def parse_iti_subrow(chunks: list[tuple[float, float, str]], full_text: str) -> dict[str, str] | None:
    m = ITI_SUBROW_RE.match(full_text)
    if not m:
        return None
    codigo, rest = m.group(1), m.group(2).strip()
    hm = HORAS_SUBROW_RE.search(rest)
    horas = hm.group(1).strip() if hm else ""
    before = rest[:hm.start()].strip() if hm else rest
    esp = rest[hm.end():].strip() if hm else ""
    lm = re.match(r"^(.+?)\s*\(([^)]+)\)\s*$", before)
    nombre = lm.group(1).strip() if lm else before
    loc = lm.group(2).strip() if lm else ""
    if not esp:
        obs_txt = " ".join(c[2] for c in chunks if c[0] >= COL_OBS_START)
        esp = HORAS_SUBROW_RE.sub("", obs_txt).strip()
    return {
        "codigo": codigo,
        "nombre": nombre,
        "localidad": loc,
        "horas": horas,
        "especialidad": esp,
    }


def extract_filtered_plazas(pdf_path: str, pdf_url: str) -> dict[str, Any]:
    from pdfminer.high_level import extract_pages
    from pdfminer.layout import LAParams, LTChar

    today_iso = datetime.datetime.now(ZoneInfo("Europe/Madrid")).date().isoformat()
    ctx_date = ""
    m_url = re.search(r"(\d{2})(\d{2})(\d{2})_pue_prov", pdf_url, re.IGNORECASE)
    if m_url:
        y, mo, d = 2000 + int(m_url.group(1)), int(m_url.group(2)), int(m_url.group(3))
        if 1 <= mo <= 12 and 1 <= d <= 31:
            ctx_date = f"{y:04d}-{mo:02d}-{d:02d}"

    detected_adj = ""
    detected_doc = ""
    cur_cuerpo = ""
    cur_spec_code = ""
    cur_spec_name = ""
    cur_prov = ""
    total_rows = 0
    page_count = 0
    plazas: list[dict[str, Any]] = []
    dup_counter: dict[str, int] = {}
    pending_iti: list[dict[str, str]] = []
    pending_obs: list[str] = []
    pending_req: list[str] = []

    def flush_extras() -> None:
        nonlocal pending_iti, pending_obs, pending_req
        if plazas:
            prev = plazas[-1]
            if pending_obs:
                prev["observaciones"] = strip_pii(re.sub(
                    r"\s+", " ", f"{prev['observaciones']} {' '.join(pending_obs)}"
                ))
            if pending_req:
                prev["reqLing"] = re.sub(
                    r"\s+", " ", f"{prev['reqLing']} {' '.join(pending_req)}"
                ).strip()
            if pending_iti:
                cur_list = json.loads(prev["itineranteDetalleJson"])
                cur_list.extend(pending_iti)
                prev["itineranteDetalleJson"] = json.dumps(cur_list, ensure_ascii=False)
                prev["itinerante"] = True
        pending_iti = []
        pending_obs = []
        pending_req = []

    laparams = LAParams(char_margin=2.0, line_margin=0.5, boxes_flow=None)
    for page_idx, lt_page in enumerate(extract_pages(pdf_path, laparams=laparams), start=1):
        page_count = page_idx
        for chunks in extract_page_lines(lt_page, LTChar):
            full_text = re.sub(r"\s+", " ", " ".join(c[2] for c in chunks)).strip()
            if not full_text:
                continue
            if PAGE_FOOTER_RE.match(full_text) or "avgda.campanar" in full_text.lower():
                continue
            if not detected_adj:
                am = ADJ_DATE_RE.search(full_text)
                if am:
                    detected_adj = parse_spanish_date_iso(am.group(1)) or ""
            if not detected_doc and DOC_DATE_ONLY_RE.match(full_text):
                detected_doc = parse_spanish_date_iso(full_text) or ""
                continue
            if "adjudicaci" in full_text.lower() and not detected_doc:
                dates = DATE_ANY_RE.findall(full_text)
                if dates:
                    iso = parse_spanish_date_iso(dates[-1])
                    if iso and iso != detected_adj:
                        detected_doc = iso
                continue
            if full_text.upper().startswith("CUERPO/COS"):
                flush_extras()
                val = full_text.split(":", 1)[1].strip() if ":" in full_text else ""
                if val:
                    cur_cuerpo = val
                continue
            if full_text.upper().startswith("ESPECIALIDAD/ESPECIALITAT"):
                flush_extras()
                val = full_text.split(":", 1)[1].strip() if ":" in full_text else ""
                sm = SPEC_RE.match(val)
                if sm:
                    cur_spec_code = sm.group(1).strip().upper()
                    cur_spec_name = sm.group(2).strip()
                elif val:
                    cur_spec_code = val[:6].strip().upper()
                    cur_spec_name = val
                continue
            if full_text.upper().startswith("PROVINCIA/PROVINCIA"):
                flush_extras()
                val = full_text.split(":", 1)[1].strip() if ":" in full_text else ""
                if val:
                    cur_prov = normalize_prov(val)
                continue
            if "LOCALIDAD / LOCALITAT" in full_text.upper() or (
                "LLOC" in full_text.upper() and "TIPUS/TIPO" in full_text.upper()
            ):
                continue
            if ITI_SUBROW_RE.match(full_text):
                if plazas:
                    sub = parse_iti_subrow(chunks, full_text)
                    if sub:
                        pending_iti.append(sub)
                continue

            cols: list[list[str]] = [[], [], [], [], [], [], [], []]
            for ratio, _, txt in chunks:
                if ratio < COL_CENTRO_START:
                    idx = 0
                elif ratio < COL_LLOC_START:
                    idx = 1
                elif ratio < COL_HORES_START:
                    idx = 2
                elif ratio < COL_REQ_START:
                    idx = 3
                elif ratio < COL_ITI_START:
                    idx = 4
                elif ratio < COL_OBS_START:
                    idx = 5
                elif ratio < COL_TIPO_START:
                    idx = 6
                else:
                    idx = 7
                cols[idx].append(txt)

            row_num_s = " ".join(cols[0]).strip()
            centro_raw = " ".join(cols[1]).strip()
            lloc_raw = " ".join(cols[2]).strip()
            horas_s = " ".join(cols[3]).strip()
            req_s = " ".join(cols[4]).strip()
            iti_s = " ".join(cols[5]).strip()
            obs_s = " ".join(cols[6]).strip()
            tipo_s = " ".join(cols[7]).strip()

            clean_centro, resolved_lloc = extract_centro_and_lloc(centro_raw, lloc_raw)
            if ROW_NUM_RE.match(row_num_s) and LLOC_RE.match(resolved_lloc):
                flush_extras()
                total_rows += 1
                spec_meta = ALLOWED_SPECS.get(cur_spec_code)
                if not spec_meta:
                    continue
                esp_grupo, default_esp_name, default_cuerpo = spec_meta
                loc, ped, cc, cn = parse_centro_field(clean_centro)
                parsed_h = parse_horas(horas_s)
                h_inf = parsed_h is None
                h_val = parsed_h if parsed_h is not None else 23.0
                is_iti = iti_s.upper() in ("SI", "SÍ")
                norm_tipo = normalize_tipo(tipo_s)
                is_sust = ("SUSTITU" in norm_tipo) or ("SUBSTITU" in norm_tipo)
                eff_date = detected_adj or detected_doc or ctx_date or today_iso

                base_key = "|".join([
                    eff_date,
                    esp_grupo,
                    cur_spec_code,
                    cc or cn,
                    resolved_lloc,
                    "FULL23" if h_inf else f"{h_val:.2f}",
                    req_s.upper(),
                    norm_tipo,
                ])
                occ = dup_counter.get(base_key, 0) + 1
                dup_counter[base_key] = occ
                dedup_key = base_key if occ == 1 else f"{base_key}#{occ}"

                plazas.append({
                    "dedupKey": dedup_key,
                    "especialidadGrupo": esp_grupo,
                    "especialidadCodigo": cur_spec_code,
                    "especialidadNombre": cur_spec_name or default_esp_name,
                    "cuerpo": cur_cuerpo or default_cuerpo,
                    "provincia": cur_prov or infer_prov(cc),
                    "localidad": loc,
                    "pedania": ped,
                    "centroCodigo": cc,
                    "centroNombre": cn,
                    "lloc": resolved_lloc,
                    "horasRaw": horas_s,
                    "horas": h_val,
                    "horasInferidaCompleta": h_inf,
                    "reqLing": req_s.strip(),
                    "itinerante": is_iti,
                    "itineranteDetalleJson": "[]",
                    "observaciones": strip_pii(obs_s),
                    "tipoPlaza": norm_tipo,
                    "esSustitucionConfirmada": is_sust,
                    "pdfPage": page_idx,
                    "pdfRowNumber": int(row_num_s),
                    "fechaAdjudicacion": eff_date,
                    "fueAdjudicada": False,
                    "situacionPlaza": "OFERTADA",
                    "esAnonimizado": True,
                })
            elif plazas:
                if req_s and not clean_centro and not resolved_lloc and not tipo_s:
                    pending_req.append(req_s.strip())
                obs_cont = (
                    obs_s
                    if obs_s
                    else (full_text if (not req_s and not clean_centro and not resolved_lloc and not tipo_s) else "")
                ).strip()
                if obs_cont and obs_cont.upper() != "NO":
                    pending_obs.append(obs_cont)

    flush_extras()

    final_adj = detected_adj or detected_doc or ctx_date or today_iso
    final_doc = detected_doc or final_adj
    useful_pages = len({p["pdfPage"] for p in plazas})
    return {
        "fechaAdjudicacion": final_adj,
        "fechaDocumento": final_doc,
        "titulo": f"Adjudicación continua {format_display_date(final_adj)}",
        "tipoProcedimiento": "CONTINUA",
        "tipoDocumento": "PUESTOS_PROVISIONALES",
        "caracter": "PROVISIONAL",
        "cuerpoDocente": "CUERPO DE MAESTROS",
        "totalPagesInPdf": page_count,
        "usefulPages": useful_pages,
        "totalRowsInPdf": total_rows,
        "plazas": plazas,
    }


def extract_resolucion_maestros(pdf_path: str, pdf_url: str) -> dict[str, Any]:
    """
    Extrae de forma ESTRICTAMENTE ANONIMIZADA las plazas adjudicadas (status 'Adjudicat')
    de las 4 especialidades de Maestros (120, 121, 128, 153) en *_lis_mae*.pdf.
    NUNCA lee ni almacena nombres, apellidos, DNI, NIF ni NIE.
    """
    from pdfminer.high_level import extract_pages
    from pdfminer.layout import LAParams, LTChar

    today_iso = datetime.datetime.now(ZoneInfo("Europe/Madrid")).date().isoformat()
    ctx_date = ""
    m_url = re.search(r"(\d{2})(\d{2})(\d{2})_lis_mae", pdf_url, re.IGNORECASE)
    if m_url:
        y, mo, d = 2000 + int(m_url.group(1)), int(m_url.group(2)), int(m_url.group(3))
        if 1 <= mo <= 12 and 1 <= d <= 31:
            ctx_date = f"{y:04d}-{mo:02d}-{d:02d}"

    detected_adj = ""
    detected_doc = ""
    page_count = 0
    total_adjudicadas = 0
    plazas: list[dict[str, Any]] = []
    dup_counter: dict[str, int] = {}

    laparams = LAParams(char_margin=2.0, line_margin=0.5, boxes_flow=None)
    for page_idx, lt_page in enumerate(extract_pages(pdf_path, laparams=laparams), start=1):
        page_count = page_idx
        raw_chars: list[Any] = []
        collect_chars(lt_page, raw_chars, LTChar)
        raw_page_str = "".join(c.get_text() for c in raw_chars)

        if not detected_adj:
            am = ADJ_DATE_RE.search(raw_page_str)
            if am:
                detected_adj = parse_spanish_date_iso(am.group(1)) or ""

        # Skip sorting & clustering on pages with no target specialty or Adjudicat marker
        if page_idx > 1 and not any(c in raw_page_str for c in ("120", "121", "128", "153")):
            if "Adjudicat" in raw_page_str or "ADJUDICAT" in raw_page_str.upper():
                total_adjudicadas += len(re.findall(r"\bAdjudicat\b", raw_page_str))
            continue

        lines = extract_page_lines(lt_page, LTChar)
        # Re-read lines strictly ignoring personal-name column blocks
        card: dict[str, Any] = {}

        def commit_card(c: dict[str, Any]) -> None:
            nonlocal total_adjudicadas
            if not c.get("adjudicat"):
                return
            cc = c.get("centroCodigo", "")
            lloc = c.get("lloc", "")
            if not (cc and lloc):
                return
            total_adjudicadas += 1
            spec_code = c.get("especialidadCodigo", "")
            spec_meta = ALLOWED_SPECS.get(spec_code)
            if not spec_meta:
                return
            esp_grupo, default_esp_name, default_cuerpo = spec_meta
            eff_date = detected_adj or detected_doc or ctx_date or today_iso
            horas_raw = c.get("horasRaw", "")
            parsed_h = parse_horas(horas_raw)
            h_inf = parsed_h is None
            h_val = parsed_h if parsed_h is not None else 23.0
            norm_tipo = normalize_tipo(c.get("tipoPlaza", ""))
            is_sust = ("SUSTITU" in norm_tipo) or ("SUBSTITU" in norm_tipo)
            prov = infer_prov(cc)

            base_key = "|".join([
                "ADJ",
                eff_date,
                esp_grupo,
                spec_code,
                cc,
                lloc,
                "FULL23" if h_inf else f"{h_val:.2f}",
                norm_tipo,
            ])
            occ = dup_counter.get(base_key, 0) + 1
            dup_counter[base_key] = occ
            dedup_key = base_key if occ == 1 else f"{base_key}#{occ}"

            plazas.append({
                "dedupKey": dedup_key,
                "especialidadGrupo": esp_grupo,
                "especialidadCodigo": spec_code,
                "especialidadNombre": c.get("especialidadNombre") or default_esp_name,
                "cuerpo": default_cuerpo,
                "provincia": prov,
                "localidad": c.get("localidad", ""),
                "pedania": "",
                "centroCodigo": cc,
                "centroNombre": c.get("centroNombre", ""),
                "lloc": lloc,
                "horasRaw": horas_raw,
                "horas": h_val,
                "horasInferidaCompleta": h_inf,
                "reqLing": "",
                "itinerante": False,
                "itineranteDetalleJson": "[]",
                "observaciones": "Adjudicada en resolución oficial GVA (datos anonimizados).",
                "tipoPlaza": norm_tipo,
                "esSustitucionConfirmada": is_sust,
                "pdfPage": page_idx,
                "pdfRowNumber": total_adjudicadas,
                "fechaAdjudicacion": eff_date,
                "fueAdjudicada": True,
                "situacionPlaza": "ADJUDICADA",
                "esAnonimizado": True,
            })

        for chunks in lines:
            full_line = re.sub(r"\s+", " ", " ".join(ch[2] for ch in chunks)).strip()
            if not full_line:
                continue
            if not detected_adj:
                am = ADJ_DATE_RE.search(full_line)
                if am:
                    detected_adj = parse_spanish_date_iso(am.group(1)) or ""
            if not detected_doc and DOC_DATE_ONLY_RE.match(full_line):
                detected_doc = parse_spanish_date_iso(full_line) or ""

            # Filter out name/DNI column before matching any plaza pattern
            non_name_text = re.sub(
                r"\s+",
                " ",
                " ".join(
                    ch[2]
                    for ch in chunks
                    if (ch[0] >= 0.115 or re.search(r"\d{6}|\d{8}|hor[ae]s|VACANT|SUSTITU|SUBSTITU", ch[2], re.I))
                ),
            ).strip()

            low_line = full_line.lower()
            if any(marker in low_line for marker in ("no adjudicat", "desactivat", "ha participat", "no ha participat")):
                commit_card(card)
                card = {}
                continue

            if "petici" in low_line:
                # Start of a new participant block; commit any pending complete card
                commit_card(card)
                card = {}
                continue

            cm = RES_CENTRO_RE.search(non_name_text) or RES_CENTRO_RE.search(full_line)
            if cm:
                if card.get("centroCodigo") and card.get("adjudicat"):
                    commit_card(card)
                    card = {}
                card["lloc"] = cm.group(1).strip()
                card["localidad"] = strip_pii(cm.group(2).strip())
                card["centroCodigo"] = cm.group(3).strip()
                card["centroNombre"] = strip_pii(cm.group(4).strip())

            # Search specialty in each chunk (in case center + spec share y) or stripped line
            spec_matched = False
            for _, _, c_txt in chunks:
                sm = RES_SPEC_RE.match(c_txt.strip())
                if sm:
                    card["especialidadCodigo"] = sm.group(1).strip()
                    card["especialidadNombre"] = strip_pii(sm.group(2).strip())
                    spec_matched = True
                    break
            if not spec_matched:
                sm2 = re.search(r"\b(120|121|128|153)\s*[/\-]\s*([^\n\r]+)$", non_name_text)
                if sm2:
                    card["especialidadCodigo"] = sm2.group(1).strip()
                    card["especialidadNombre"] = strip_pii(sm2.group(2).strip())

            hm = HORAS_RES_RE.search(full_line)
            if hm:
                card["horasRaw"] = hm.group(0).strip()

            up_line = full_line.upper()
            if "VACANT" in up_line or "DETERMINAD" in up_line or "INDETERMINAD" in up_line:
                for _, _, c_txt in chunks:
                    cu = c_txt.upper()
                    if "VACANT" in cu or "DETERMINAD" in cu or "INDETERMINAD" in cu:
                        card["tipoPlaza"] = c_txt.strip()
                        break

            # Detect status "Adjudicat" cleanly without matching "No adjudicat" or header "ADJUDICACI..."
            has_adj_status = any(
                re.fullmatch(r"adjudicats?", c_txt.strip(), re.IGNORECASE)
                for _, _, c_txt in chunks
            )
            if has_adj_status:
                card["adjudicat"] = True
                commit_card(card)
                card = {}

        commit_card(card)

    final_adj = detected_adj or detected_doc or ctx_date or today_iso
    final_doc = detected_doc or final_adj
    useful_pages = len({p["pdfPage"] for p in plazas})
    return {
        "fechaAdjudicacion": final_adj,
        "fechaDocumento": final_doc,
        "titulo": f"Resolución Maestros {format_display_date(final_adj)}",
        "tipoProcedimiento": "CONTINUA",
        "tipoDocumento": "ADJUDICACION_MAESTROS",
        "caracter": "DEFINITIVO",
        "cuerpoDocente": "CUERPO DE MAESTROS",
        "totalPagesInPdf": page_count,
        "usefulPages": useful_pages,
        "totalRowsInPdf": total_adjudicadas,
        "plazas": plazas,
    }


def write_convocatoria_to_firestore(
    db: Any,
    collection_ref: Any,
    owner_uid: str,
    sha256: str,
    pdf_url: str,
    file_name: str,
    etag: str,
    last_mod: str,
    extracted: dict[str, Any],
) -> tuple[bool, int, int]:
    from google.cloud import firestore

    doc_id = doc_id_for_sha(sha256)
    doc_ref = collection_ref.document(doc_id)
    existing_snap = doc_ref.get()
    plazas: list[dict[str, Any]] = extracted["plazas"]
    chunks = [plazas[i:i + MAX_PLAZAS_PER_CHUNK] for i in range(0, len(plazas), MAX_PLAZAS_PER_CHUNK)]
    tipo_doc = extracted.get("tipoDocumento") or "PUESTOS_PROVISIONALES"
    caracter = extracted.get("caracter") or "PROVISIONAL"
    tipo_proc = extracted.get("tipoProcedimiento") or "CONTINUA"
    cuerpo_doc = extracted.get("cuerpoDocente") or "CUERPO DE MAESTROS"

    if existing_snap.exists:
        data = existing_snap.to_dict() or {}
        if data.get("sha256") == sha256 and data.get("chunkCount") == len(chunks):
            print(f"Convocatoria {doc_id} ({tipo_doc}) ya existe completa en Firestore ({len(plazas)} plazas). 0 escrituras extra.")
            return False, 0, len(plazas)

    # Calcular versionNumber para la misma fecha + tipoDocumento + caracter (sin mezclar provisional y definitivo)
    fecha_adj = extracted["fechaAdjudicacion"]
    same_date_snaps = list(collection_ref.where("fechaAdjudicacion", "==", fecha_adj).stream())
    max_ver = 0
    for snap in same_date_snaps:
        if snap.id == doc_id:
            continue
        sdata = snap.to_dict() or {}
        other_tipo = sdata.get("tipoDocumento") or "PUESTOS_PROVISIONALES"
        other_car = sdata.get("caracter") or "PROVISIONAL"
        if other_tipo == tipo_doc and other_car == caracter:
            max_ver = max(max_ver, int(sdata.get("versionNumber") or 1))
            if sdata.get("activeVersion") is True:
                snap.reference.update({
                    "activeVersion": False,
                    "updatedAt": firestore.SERVER_TIMESTAMP,
                })

    version_number = max(1, max_ver + 1)
    conv_payload: dict[str, Any] = {
        "userId": owner_uid,
        "sha256": sha256,
        "fechaAdjudicacion": fecha_adj,
        "fechaDocumento": extracted["fechaDocumento"],
        "fechaPublicacion": extracted["fechaDocumento"],
        "titulo": extracted["titulo"][:300],
        "pdfUrl": pdf_url[:1000],
        "nombreArchivo": file_name[:200],
        "pageCount": int(extracted["usefulPages"]),
        "versionNumber": version_number,
        "activeVersion": True,
        "source": "GVA_ADMIN_SYNC",
        "tipoProcedimiento": tipo_proc[:64],
        "tipoDocumento": tipo_doc[:64],
        "caracter": caracter[:32],
        "cuerpoDocente": cuerpo_doc[:128],
        "esDificilCobertura": False,
        "totalRowsInPdf": int(extracted["totalRowsInPdf"]),
        "matchingRowsExtracted": len(plazas),
        "chunkCount": 0,
        "createdAt": firestore.SERVER_TIMESTAMP,
        "updatedAt": firestore.SERVER_TIMESTAMP,
    }
    if etag.strip():
        conv_payload["etag"] = etag.strip()[:256]
    if last_mod.strip():
        conv_payload["lastModifiedHeader"] = last_mod.strip()[:128]

    doc_ref.set(conv_payload)

    for idx, chunk_plazas in enumerate(chunks):
        chunk_ref = doc_ref.collection("chunks").document(f"chunk_{idx}")
        chunk_ref.set({
            "userId": owner_uid,
            "convSha256": sha256,
            "chunkIndex": idx,
            "plazas": chunk_plazas,
            "createdAt": firestore.SERVER_TIMESTAMP,
            "updatedAt": firestore.SERVER_TIMESTAMP,
        })

    if chunks:
        doc_ref.update({
            "chunkCount": len(chunks),
            "updatedAt": firestore.SERVER_TIMESTAMP,
        })

    print(
        f"Escrita convocatoria {doc_id} ({tipo_doc}/{caracter}) en Firestore: {len(plazas)} plazas de las 4 especialidades "
        f"({len(chunks)} lotes, versión v{version_number}, {extracted['usefulPages']}/{extracted['totalPagesInPdf']} págs útiles)."
    )
    return True, len(chunks), len(plazas)


def process_single_pdf_target(
    db: Any,
    collection_ref: Any,
    owner_uid: str,
    dest_label: str,
    pdf_url: str,
    file_name: str,
    is_resolucion: bool,
    force_download: bool,
    skip_url_cache: bool,
) -> tuple[bool, int, int, str]:
    etag, last_mod, _ = head_check(pdf_url)

    if not force_download and not skip_url_cache:
        try:
            existing_by_url = list(collection_ref.where("pdfUrl", "==", pdf_url).limit(1).stream())
            if existing_by_url:
                edata = existing_by_url[0].to_dict() or {}
                same_etag = bool(etag) and edata.get("etag") == etag
                same_lm = bool(last_mod) and edata.get("lastModifiedHeader") == last_mod
                if same_etag or same_lm or (not etag and not last_mod):
                    print(f"PDF ya sincronizado en {dest_label} ({file_name}). Sin descarga ni escrituras.")
                    return False, 0, int(edata.get("matchingRowsExtracted") or 0), file_name
        except Exception as e:
            print(f"Aviso en comprobación previa por URL ({file_name}): {e}")

    req = urllib.request.Request(pdf_url, headers={"User-Agent": UA, "Accept": "application/pdf,*/*"})
    with urllib.request.urlopen(req, timeout=90) as resp:
        data = resp.read()

    if not data.startswith(b"%PDF"):
        print(f"::warning::La respuesta descargada de {file_name} no tiene cabecera %PDF; se omite.")
        return False, 0, 0, file_name

    sha256 = hashlib.sha256(data).hexdigest()
    with open(TMP_PDF, "wb") as f:
        f.write(data)

    try:
        if is_resolucion:
            extracted = extract_resolucion_maestros(TMP_PDF, pdf_url)
        else:
            extracted = extract_filtered_plazas(TMP_PDF, pdf_url)
    finally:
        if os.path.exists(TMP_PDF):
            os.remove(TMP_PDF)

    wrote, chunk_count, plaza_count = write_convocatoria_to_firestore(
        db=db,
        collection_ref=collection_ref,
        owner_uid=owner_uid,
        sha256=sha256,
        pdf_url=pdf_url,
        file_name=file_name,
        etag=etag,
        last_mod=last_mod,
        extracted=extracted,
    )
    return wrote, chunk_count, plaza_count, file_name


def set_output(name: str, value: str) -> None:
    out_path = os.environ.get("GITHUB_OUTPUT", "")
    if out_path:
        with open(out_path, "a", encoding="utf-8") as f:
            f.write(f"{name}={value}\n")


def main() -> int:
    sa_raw = os.environ.get("FIREBASE_SERVICE_ACCOUNT", "")
    if not sa_raw.strip():
        print("::error::Falta el secret FIREBASE_SERVICE_ACCOUNT en GitHub Actions.")
        return 1

    database_id = os.environ.get("FIRESTORE_DATABASE_ID", "").strip() or DEFAULT_DATABASE_ID
    target_uid = os.environ.get("FIREBASE_TARGET_UID", "").strip()
    target_email = os.environ.get("FIREBASE_TARGET_EMAIL", "").strip()
    target_col_name = os.environ.get("FIRESTORE_TARGET_COLLECTION", "").strip() or DEFAULT_PUBLIC_COLLECTION
    manual_pdf_url = os.environ.get("GVA_PDF_URL", "").strip()
    force_download = os.environ.get("FORCE_DOWNLOAD", "").strip().lower() == "true"
    event_name = os.environ.get("GITHUB_EVENT_NAME", "").strip().lower()

    if event_name == "schedule" and not manual_pdf_url and not force_download:
        now_mad = datetime.datetime.now(ZoneInfo("Europe/Madrid"))
        in_hours = (8 <= now_mad.hour < 22) or (now_mad.hour == 22 and now_mad.minute <= 10)
        if not in_hours:
            print(f"Fuera de ventana Europe/Madrid 08:00-22:00 ({now_mad.strftime('%Y-%m-%d %H:%M %Z')}). Se omite ejecución programada.")
            set_output("wrote_firestore", "false")
            set_output("wrote_oferta", "false")
            set_output("wrote_resolucion", "false")
            return 0

    sa_info = load_service_account_dict(sa_raw)
    db = init_firestore_client(sa_info, database_id)
    destinations = resolve_target_destinations(db, target_uid, target_email, target_col_name)

    targets: list[tuple[str, str, bool]] = []
    if manual_pdf_url:
        if not manual_pdf_url.startswith("https://"):
            print("::error::GVA_PDF_URL debe empezar por https://")
            return 1
        low = manual_pdf_url.lower()
        if "lis_sec" in low or "dificil" in low:
            print("::error::URL rechazada: no se permiten lis_sec ni difícil cobertura.")
            return 1
        file_name = manual_pdf_url.rsplit("/", 1)[-1].split("?", 1)[0] or "gva.pdf"
        targets.append((manual_pdf_url, file_name, "lis_mae" in low))
    else:
        found_pue = discover_official_pdf()
        if found_pue is not None:
            targets.append((found_pue[0], found_pue[1], False))
        else:
            print("Sin enlace provisional de puestos ofertados en convocatoria-y-peticion-telematica.")

        found_res = discover_resolucion_maestros_pdf()
        if found_res is not None:
            targets.append((found_res[0], found_res[1], True))
        else:
            print("Sin enlace de resolución de adjudicación de Maestros en resolucion.")

    if not targets:
        set_output("wrote_firestore", "false")
        set_output("wrote_oferta", "false")
        set_output("wrote_resolucion", "false")
        return 0

    any_wrote = False
    total_chunks = 0
    total_plazas = 0
    last_url = ""
    written_files: list[str] = []

    wrote_oferta = False
    oferta_url = ""
    oferta_file_name = ""
    oferta_count = 0

    wrote_resolucion = False
    resolucion_url = ""
    resolucion_file_name = ""
    resolucion_count = 0

    for collection_ref, owner_uid, dest_label in destinations:
        for pdf_url, file_name, is_resolucion in targets:
            wrote, chunk_count, plaza_count, fname = process_single_pdf_target(
                db=db,
                collection_ref=collection_ref,
                owner_uid=owner_uid,
                dest_label=dest_label,
                pdf_url=pdf_url,
                file_name=file_name,
                is_resolucion=is_resolucion,
                force_download=force_download,
                skip_url_cache=bool(manual_pdf_url),
            )
            if wrote:
                any_wrote = True
                total_chunks += chunk_count
                total_plazas += plaza_count
                last_url = pdf_url
                written_files.append(fname)
                if is_resolucion:
                    wrote_resolucion = True
                    resolucion_url = pdf_url
                    resolucion_file_name = fname
                    resolucion_count += plaza_count
                else:
                    wrote_oferta = True
                    oferta_url = pdf_url
                    oferta_file_name = fname
                    oferta_count += plaza_count

    set_output("wrote_firestore", "true" if any_wrote else "false")
    set_output("pdf_url", last_url or targets[0][0])
    set_output("file_name", ", ".join(written_files) if written_files else targets[0][1])
    set_output("plaza_count", str(total_plazas))
    set_output("chunk_count", str(total_chunks))
    set_output("wrote_oferta", "true" if wrote_oferta else "false")
    set_output("oferta_url", oferta_url)
    set_output("oferta_file_name", oferta_file_name)
    set_output("oferta_count", str(oferta_count))
    set_output("wrote_resolucion", "true" if wrote_resolucion else "false")
    set_output("resolucion_url", resolucion_url)
    set_output("resolucion_file_name", resolucion_file_name)
    set_output("resolucion_count", str(resolucion_count))
    set_output("dest_path", ", ".join(d[2] for d in destinations))
    return 0


if __name__ == "__main__":
    sys.exit(main())
