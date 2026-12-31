#!/usr/bin/env python3
"""
Backfill histórico GVA (2020-2026) — SOLO CUERPO DE MAESTROS (excluye lis_sec).
Procesa todos los enlaces de gva_historical_urls.json (y opcionalmente STEPV),
verifica cada URL y cabecera %PDF, analiza cada documento (con IA Gemini opcional si
existe GEMINI_API_KEY en GitHub Secrets), conserva versiones distintas sin mezclar
provisionales/definitivos, detecta duplicados por SHA-256 y escribe directamente en
Firestore + genera un informe JSON auditable con cada éxito y cada error.
"""

from __future__ import annotations

import hashlib
import json
import os
import re
import sys
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any

SCRIPT_DIR = Path(__file__).resolve().parent
sys.path.insert(0, str(SCRIPT_DIR))

import sync_gva_to_firestore as core

MANIFEST_PATH = SCRIPT_DIR / "gva_historical_urls.json"
STEPV_URL = "https://stepv.intersindical.org/guies/adjudicacions"
STEPV_TELEGRAM_URL = "https://t.me/s/STEPVinforma"
GVA_RRHH_URLS = (
    core.OFFICIAL_URL,
    core.RESOLUCION_URL,
)
REPORT_PATH = os.environ.get("BACKFILL_REPORT_PATH", "/tmp/gva_backfill_report.json")
HIST_MAX_CHUNK = 100
UA = "PlazasDocentesCV-HistoricalBackfill/1.0 (GitHub Actions)"
DNI_NIE_RE = re.compile(r"\b[XYZxyz]?\d{7,8}[A-Za-z]\b|\b[A-Za-z]\d{7}[A-Za-z0-9]\b")


def strip_dni_nif(text: str) -> str:
    if not text:
        return ""
    return DNI_NIE_RE.sub("[redacted]", text).strip()


def download_pdf_with_fallback(original_url: str) -> tuple[str, bytes | None, str, str, str]:
    candidates: list[str] = []
    if original_url.lower().startswith("http://"):
        candidates.append("https://" + original_url[7:])
    candidates.append(original_url)

    last_err = ""
    for url in dict.fromkeys(candidates):
        try:
            req = urllib.request.Request(
                url,
                headers={"User-Agent": UA, "Accept": "application/pdf,*/*"},
            )
            with urllib.request.urlopen(req, timeout=45) as resp:
                status = getattr(resp, "status", 200)
                if status >= 400:
                    last_err = f"HTTP {status}"
                    continue
                data = resp.read()
                if not data:
                    last_err = "Respuesta vacía"
                    continue
                return (
                    resp.geturl(),
                    data,
                    resp.headers.get("ETag", "") or "",
                    resp.headers.get("Last-Modified", "") or "",
                    "",
                )
        except Exception as exc:
            last_err = f"{type(exc).__name__}: {exc}"
    return original_url, None, "", "", last_err


def _extract_maestros_links_from_html(
    html: str,
    base_url: str,
    source_label: str,
    seen: set[str],
) -> list[dict[str, Any]]:
    discovered: list[dict[str, Any]] = []
    parser = core.LinkParser()
    parser.feed(html)
    for href, text in parser.links:
        abs_url = urllib.parse.urljoin(base_url, href)
        low = abs_url.lower()
        if "ceice.gva.es" not in low or ".pdf" not in low:
            continue
        if "lis_sec" in low:
            continue
        if "dificil" in core.norm(text) or "dificil" in low or "_par" in low or "pue_def" in low:
            continue
        if not any(tag in low for tag in ("pue_prov", "lis_mae", "anexo_adj")):
            continue
        if abs_url in seen:
            continue
        seen.add(abs_url)
        fname = abs_url.rsplit("/", 1)[-1].split("?", 1)[0] or "gva_discovered.pdf"
        m_date = re.search(r"(\d{2})(\d{2})(\d{2})", fname)
        decl_date = ""
        year = 0
        if m_date:
            yy, mm, dd = 2000 + int(m_date.group(1)), int(m_date.group(2)), int(m_date.group(3))
            if 2020 <= yy <= 2026 and 1 <= mm <= 12 and 1 <= dd <= 31:
                decl_date = f"{yy:04d}-{mm:02d}-{dd:02d}"
                year = yy
        if year < 2020:
            continue
        if "lis_mae" in low:
            doc_type, caracter = "ADJUDICACION_MAESTROS", "DEFINITIVO"
        elif "anexo_adj" in low:
            doc_type, caracter = "ANEXO_ADJUDICACION", "DEFINITIVO"
        else:
            doc_type, caracter = "PUESTOS_PROVISIONALES", "PROVISIONAL"
        discovered.append({
            "id": f"{source_label.lower()}_{fname}",
            "year": year,
            "declaredDate": decl_date,
            "procedure": "CONTINUA",
            "docType": doc_type,
            "caracter": caracter,
            "fileName": fname,
            "url": abs_url,
            "note": f"Descubierto desde {source_label} ({text[:100]})",
        })
    return discovered


def discover_stepv_maestros_links(existing_urls: set[str]) -> list[dict[str, Any]]:
    seen = set(existing_urls)
    all_discovered: list[dict[str, Any]] = []
    sources = [
        ("STEPV", STEPV_URL),
        ("STEPV_TG", STEPV_TELEGRAM_URL),
        ("GVA_RRHH_CONT", GVA_RRHH_URLS[0]),
        ("GVA_RRHH_RES", GVA_RRHH_URLS[1]),
    ]
    for label, src_url in sources:
        try:
            req = urllib.request.Request(
                src_url,
                headers={"User-Agent": UA, "Accept": "text/html,application/xhtml+xml"},
            )
            with urllib.request.urlopen(req, timeout=30) as resp:
                html = resp.read().decode("utf-8", errors="replace")
                final_url = resp.geturl()
            found = _extract_maestros_links_from_html(html, final_url, label, seen)
            print(f"{label}: {len(found)} enlaces nuevos de Maestros detectados.")
            all_discovered.extend(found)
        except Exception as exc:
            print(f"::warning::No se pudo consultar {label} ({src_url}): {exc}")
    return all_discovered


def canonical_doc_classification(entry: dict[str, Any], fname: str) -> tuple[str | None, str | None]:
    low = fname.lower()
    if entry.get("docType") == "ADJUDICACION_MAESTROS" or "lis_mae" in low:
        return "ADJUDICACION_MAESTROS", "DEFINITIVO"
    if entry.get("docType") == "PUESTOS_PROVISIONALES" or "pue_prov" in low:
        return "PUESTOS_PROVISIONALES", "PROVISIONAL"
    return None, None


def call_gemini_analyze(
    entry: dict[str, Any],
    sample_text: str,
    extract_rows: bool,
    extracted_stats: dict[str, Any] | None,
    api_key: str,
    model_name: str,
) -> tuple[dict[str, Any] | None, str]:
    if not api_key:
        return None, ""
    if extract_rows:
        prompt = (
            f"Archivo: {entry['fileName']}\n"
            f"URL: {entry['url']}\n"
            f"Fecha declarada: {entry.get('declaredDate', '')}\n"
            f"Tipo declarado: {entry.get('procedure', '')} / {entry.get('docType', '')} / {entry.get('caracter', '')}\n"
            f"Nota: {entry.get('note', '')}\n"
            "IMPORTANTE: Si el documento incluye Maestros JUNTO con Secundaria u otros cuerpos, marca esMaestros=true y extrae SOLO las filas del Cuerpo de Maestros (120, 121, 128, 153).\n"
            "Un archivo *_lis_mae*.pdf es SIEMPRE tipoDocumento=ADJUDICACION_MAESTROS y caracter=DEFINITIVO. "
            "Un archivo *_pue_prov*.pdf es SIEMPRE tipoDocumento=PUESTOS_PROVISIONALES y caracter=PROVISIONAL.\n"
            "Devuelve SOLO un JSON válido con claves: esMaestros (bool), cuerpoDocente, "
            "tipoProcedimiento (CONTINUA|DIFICIL_COBERTURA|DEFINITIVA|OTRO), "
            "tipoDocumento (PUESTOS_PROVISIONALES|ADJUDICACION_MAESTROS|PARTICIPANTES|PUESTOS_DEFINITIVOS|ANEXO_ADJUDICACION|OTRO), "
            "caracter (PROVISIONAL|DEFINITIVO|NO_ESPECIFICADO), fechaAdjudicacion (YYYY-MM-DD), "
            "fechaPublicacion (YYYY-MM-DD), titulo, resumen, notaValidacion, "
            "filas (array de registros ANÓNIMOS literales del Cuerpo de Maestros con especialidadCodigo, especialidadNombre, lloc, nombrePuesto, centroCodigo, centroNombre, localidad, provincia, jornada, horas, tipoPlaza, fueAdjudicada (bool), numeroOrden, situacionPlaza (OFERTADA|ADJUDICADA|NO_ADJUDICADA|DESIERTA|RETIRADA), observaciones).\n"
            "PRIVACIDAD OBLIGATORIA: PROHIBIDO devolver nombres, apellidos, DNI, NIF o NIE de docentes en ningún campo.\n"
            "No inventes datos.\n\nTEXTO DEL PDF:\n"
            + sample_text[:20000]
        )
        max_tokens = 8192
    else:
        stats_json = json.dumps(extracted_stats or {}, ensure_ascii=False)
        prompt = (
            f"Archivo: {entry['fileName']}\n"
            f"Fecha declarada: {entry.get('declaredDate', '')}\n"
            f"Tipo declarado: {entry.get('procedure', '')} / {entry.get('docType', '')} / {entry.get('caracter', '')}\n"
            f"ESTADISTICAS YA EXTRAIDAS DE MAESTROS (120/121/128/153, anonimizadas): {stats_json}\n"
            "IMPORTANTE: Las filas YA están extraídas correctamente; responde rápido y conciso.\n"
            "Si el documento incluye Maestros aunque también tenga Secundaria, esMaestros=true.\n"
            "Un archivo *_lis_mae*.pdf es SIEMPRE tipoDocumento=ADJUDICACION_MAESTROS y caracter=DEFINITIVO. "
            "Un archivo *_pue_prov*.pdf es SIEMPRE tipoDocumento=PUESTOS_PROVISIONALES y caracter=PROVISIONAL.\n"
            "Devuelve SOLO un JSON válido con claves: esMaestros (true), cuerpoDocente, "
            "tipoProcedimiento (CONTINUA|DIFICIL_COBERTURA|DEFINITIVA|OTRO), "
            "tipoDocumento, caracter, fechaAdjudicacion (YYYY-MM-DD), fechaPublicacion (YYYY-MM-DD), "
            "titulo, resumen (2 frases claras en español de España sin DNI ni nombres), "
            "notaValidacion (breve o vacío), filas ([]).\n"
            "No inventes cifras ni incluyas nombres ni DNI.\n\nCABECERA DEL PDF:\n"
            + sample_text[:3500]
        )
        max_tokens = 1024
    return core.call_gemini_smart(
        prompt=prompt,
        api_key=api_key,
        primary_model=model_name or core.DEFAULT_PRIMARY_GEMINI_MODEL,
        fallback_model=core.DEFAULT_FALLBACK_GEMINI_MODEL,
        max_output_tokens=max_tokens,
    )


def write_historical_doc(
    collection_ref: Any,
    owner_uid: str,
    sha256: str,
    entry: dict[str, Any],
    resolved_url: str,
    etag: str,
    last_mod: str,
    page_count: int,
    total_rows: int,
    ai_meta: dict[str, Any] | None,
    ai_model_used: str,
    rows: list[dict[str, Any]],
    trimmed_pdf_bytes: bytes = b"",
    trimmed_pdf_pages: int = 0,
    upgrade_to_primary: bool = False,
    target_primary_model: str = core.DEFAULT_PRIMARY_GEMINI_MODEL,
) -> tuple[str, int, str]:
    from google.cloud import firestore

    doc_id = core.doc_id_for_sha(sha256)
    doc_ref = collection_ref.document(doc_id)
    existing_snap = doc_ref.get()
    expected_chunks = (len(rows) + HIST_MAX_CHUNK - 1) // HIST_MAX_CHUNK if rows else 0
    ai = ai_meta or {}
    canon_type, canon_car = canonical_doc_classification(entry, entry.get("fileName", ""))
    fecha_adj = (ai.get("fechaAdjudicacion") or entry.get("declaredDate") or "2020-01-01").strip()
    fecha_pub = (ai.get("fechaPublicacion") or fecha_adj).strip()
    proc = (ai.get("tipoProcedimiento") or entry.get("procedure") or "CONTINUA").strip()
    doc_type = canon_type or (ai.get("tipoDocumento") or entry.get("docType") or "OTRO").strip()
    caracter = canon_car or (ai.get("caracter") or entry.get("caracter") or "NO_ESPECIFICADO").strip()
    cuerpo = "CUERPO DE MAESTROS" if (canon_type or rows) else (ai.get("cuerpoDocente") or "CUERPO DE MAESTROS").strip()
    titulo = strip_dni_nif(str(ai.get("titulo") or f"{doc_type} {fecha_adj}"))[:300]
    resumen = strip_dni_nif(str(ai.get("resumen") or ""))[:600]
    nota_parts = [p for p in [entry.get("note", "").strip(), strip_dni_nif(str(ai.get("notaValidacion") or ""))] if p]
    nota_val = " · ".join(nota_parts)[:400]

    if existing_snap.exists:
        edata = existing_snap.to_dict() or {}
        if int(edata.get("chunkCount") or 0) == expected_chunks:
            updates: dict[str, Any] = {}
            notes: list[str] = []
            if not edata.get("hasTrimmedPdf") and trimmed_pdf_bytes:
                core.upload_trimmed_pdf_chunks(doc_ref, owner_uid, sha256, trimmed_pdf_bytes, trimmed_pdf_pages)
                notes.append(f"PDF recortado añadido ({trimmed_pdf_pages} págs)")
            if canon_type and edata.get("tipoDocumento") != canon_type:
                updates["tipoDocumento"] = canon_type
            if canon_car and edata.get("caracter") != canon_car:
                updates["caracter"] = canon_car
                notes.append(f"carácter corregido a {canon_car}")
            if canon_type and edata.get("cuerpoDocente") != "CUERPO DE MAESTROS":
                updates["cuerpoDocente"] = "CUERPO DE MAESTROS"
            if ai_meta is not None:
                prev_model = str(edata.get("aiModelUsed") or "")
                should_update_ai = (not edata.get("aiAnalyzed")) or (
                    upgrade_to_primary and ai_model_used == target_primary_model and prev_model != target_primary_model
                )
                if should_update_ai:
                    updates.update({
                        "aiAnalyzed": True,
                        "aiSummary": resumen,
                        "notaValidacion": nota_val,
                        "aiModelUsed": ai_model_used[:64],
                        "titulo": titulo,
                    })
                    notes.append(f"IA actualizada ({ai_model_used})")
            if updates:
                updates["updatedAt"] = firestore.SERVER_TIMESTAMP
                doc_ref.update(updates)
                return "SAVED", len(rows), f"{doc_id}: " + ", ".join(notes) + "."
            return "DUPLICATE", 0, f"Ya existe completo como {doc_id} (duplicado SHA-256)."

    # Preserve distinct versions for the same date, docType, and caracter (never mix provisional & definitive).
    same_date = list(collection_ref.where("fechaAdjudicacion", "==", fecha_adj).stream())
    max_ver = 0
    for snap in same_date:
        sdata = snap.to_dict() or {}
        if sdata.get("tipoDocumento") == doc_type and sdata.get("caracter") == caracter:
            max_ver = max(max_ver, int(sdata.get("versionNumber") or 1))
    version_number = max(1, max_ver + 1)

    conv_payload: dict[str, Any] = {
        "userId": owner_uid,
        "sha256": sha256,
        "fechaAdjudicacion": fecha_adj,
        "fechaDocumento": fecha_pub,
        "fechaPublicacion": fecha_pub,
        "titulo": titulo,
        "pdfUrl": resolved_url[:1000],
        "nombreArchivo": entry["fileName"][:200],
        "pageCount": int(page_count),
        "versionNumber": version_number,
        "activeVersion": True,
        "source": "HISTORICO_GVA_BACKFILL",
        "tipoProcedimiento": proc[:64],
        "tipoDocumento": doc_type[:64],
        "caracter": caracter[:32],
        "cuerpoDocente": cuerpo[:128],
        "esDificilCobertura": proc == "DIFICIL_COBERTURA",
        "aiAnalyzed": bool(ai_meta is not None),
        "aiSummary": resumen,
        "notaValidacion": nota_val,
        "aiModelUsed": ai_model_used[:64],
        "hasTrimmedPdf": False,
        "trimmedPdfChunkCount": 0,
        "trimmedPdfSizeBytes": 0,
        "trimmedPdfPageCount": 0,
        "totalRowsInPdf": int(total_rows),
        "matchingRowsExtracted": len(rows),
        "chunkCount": 0,
        "createdAt": firestore.SERVER_TIMESTAMP,
        "updatedAt": firestore.SERVER_TIMESTAMP,
    }
    if etag.strip():
        conv_payload["etag"] = etag.strip()[:256]
    if last_mod.strip():
        conv_payload["lastModifiedHeader"] = last_mod.strip()[:128]

    doc_ref.set(conv_payload)
    chunks = [rows[i:i + HIST_MAX_CHUNK] for i in range(0, len(rows), HIST_MAX_CHUNK)]
    for idx, ch in enumerate(chunks):
        enriched = []
        for r in ch:
            item = dict(r)
            item.pop("personaAdjudicataria", None)
            if "observaciones" in item:
                item["observaciones"] = strip_dni_nif(str(item.get("observaciones") or ""))
            item.setdefault("fueAdjudicada", doc_type in ("ADJUDICACION_MAESTROS", "PARTICIPANTES", "ANEXO_ADJUDICACION"))
            item.setdefault("situacionPlaza", "ADJUDICADA" if item["fueAdjudicada"] else "OFERTADA")
            item["esAnonimizado"] = True
            item.setdefault("tipoProcedimiento", proc)
            item.setdefault("tipoDocumento", doc_type)
            item.setdefault("caracter", caracter)
            item.setdefault("fechaPublicacion", fecha_pub)
            item.setdefault("urlOriginal", resolved_url)
            item.setdefault("nombreArchivo", entry["fileName"])
            item["versionDocumento"] = version_number
            enriched.append(item)
        doc_ref.collection("chunks").document(f"chunk_{idx}").set({
            "userId": owner_uid,
            "convSha256": sha256,
            "chunkIndex": idx,
            "plazas": enriched,
            "createdAt": firestore.SERVER_TIMESTAMP,
            "updatedAt": firestore.SERVER_TIMESTAMP,
        })
    if chunks:
        doc_ref.update({"chunkCount": len(chunks), "updatedAt": firestore.SERVER_TIMESTAMP})

    if trimmed_pdf_bytes:
        core.upload_trimmed_pdf_chunks(doc_ref, owner_uid, sha256, trimmed_pdf_bytes, trimmed_pdf_pages)

    return "SAVED", len(rows), f"{doc_type} ({caracter}) v{version_number}: {len(rows)} filas ({trimmed_pdf_pages} págs PDF)"


def main() -> int:
    sa_raw = os.environ.get("FIREBASE_SERVICE_ACCOUNT", "")
    if not sa_raw.strip():
        print("::error::Falta el secret FIREBASE_SERVICE_ACCOUNT en GitHub Actions.")
        return 1

    database_id = os.environ.get("FIRESTORE_DATABASE_ID", "").strip() or core.DEFAULT_DATABASE_ID
    target_uid = os.environ.get("FIREBASE_TARGET_UID", "").strip()
    target_email = os.environ.get("FIREBASE_TARGET_EMAIL", "").strip()
    target_col = os.environ.get("FIRESTORE_TARGET_COLLECTION", "").strip() or core.DEFAULT_PUBLIC_COLLECTION
    gemini_key = os.environ.get("GEMINI_API_KEY", "").strip()
    gemini_model = os.environ.get("GEMINI_MODEL", core.DEFAULT_PRIMARY_GEMINI_MODEL).strip() or core.DEFAULT_PRIMARY_GEMINI_MODEL
    discover_stepv = os.environ.get("DISCOVER_STEPV", "false").strip().lower() == "true"
    upgrade_to_primary = os.environ.get("UPGRADE_TO_HELIUM", "false").strip().lower() == "true"
    ai_pacing_s = float(os.environ.get("GEMINI_PACING_SECONDS", "2.5") or "2.5")

    entries: list[dict[str, Any]] = json.loads(MANIFEST_PATH.read_text(encoding="utf-8"))
    if discover_stepv:
        entries.extend(discover_stepv_maestros_links({e["url"] for e in entries}))

    sa_info = core.load_service_account_dict(sa_raw)
    db = core.init_firestore_client(sa_info, database_id)
    destinations = core.resolve_target_destinations(db, target_uid, target_email, target_col)

    from pdfminer.high_level import extract_text

    report: list[dict[str, Any]] = []
    saved = dup = excl = err = working_urls = prov_count = def_count = 0
    seen_months: set[str] = set()

    for idx, entry in enumerate(entries, start=1):
        fname = entry.get("fileName", "")
        url = entry.get("url", "")
        if "lis_sec" in url.lower() or "lis_sec" in fname.lower():
            excl += 1
            report.append({"id": entry.get("id"), "url": url, "status": "EXCLUDED_LIS_SEC"})
            continue
        if entry.get("procedure") == "DIFICIL_COBERTURA" or "dificil" in core.norm(entry.get("note", "")):
            excl += 1
            report.append({"id": entry.get("id"), "url": url, "status": "EXCLUDED_DIFICIL_COBERTURA"})
            continue

        print(f"[{idx}/{len(entries)}] {entry.get('declaredDate')} · {fname}")
        resolved_url, data, etag, last_mod, dl_err = download_pdf_with_fallback(url)
        if data is None:
            err += 1
            report.append({"id": entry.get("id"), "url": url, "status": "ERROR", "reason": dl_err})
            continue
        if not data.startswith(b"%PDF"):
            err += 1
            report.append({"id": entry.get("id"), "url": resolved_url, "status": "ERROR", "reason": "No es un PDF (%PDF ausente)"})
            continue
        working_urls += 1

        sha256 = hashlib.sha256(data).hexdigest()
        tmp_path = f"/tmp/gva_hist_{idx}.pdf"
        Path(tmp_path).write_bytes(data)
        try:
            plain_text = ""
            try:
                plain_text = extract_text(tmp_path, maxpages=25) or ""
            except Exception as exc:
                print(f"::warning::extract_text falló en {fname}: {exc}")

            is_pue_prov = entry.get("docType") == "PUESTOS_PROVISIONALES" or "pue_prov" in fname.lower()
            is_lis_mae = entry.get("docType") == "ADJUDICACION_MAESTROS" or "lis_mae" in fname.lower()
            rows: list[dict[str, Any]] = []
            total_rows = 0
            page_count = 0
            if is_pue_prov:
                try:
                    ext = core.extract_filtered_plazas(tmp_path, resolved_url)
                    rows = ext["plazas"]
                    total_rows = ext["totalRowsInPdf"]
                    page_count = ext["totalPagesInPdf"]
                except Exception as exc:
                    print(f"::warning::Extractor determinista falló en {fname}: {exc}")
            elif is_lis_mae:
                try:
                    ext = core.extract_resolucion_maestros(tmp_path, resolved_url)
                    rows = ext["plazas"]
                    total_rows = ext["totalRowsInPdf"]
                    page_count = ext["totalPagesInPdf"]
                except Exception as exc:
                    print(f"::warning::Extractor resolución falló en {fname}: {exc}")

            # Check primary destination first to avoid unnecessary Gemini calls on already-complete docs
            canon_type, canon_car = canonical_doc_classification(entry, fname)
            primary_col_ref = destinations[0][0]
            existing_primary = primary_col_ref.document(core.doc_id_for_sha(sha256)).get()
            need_ai_call = bool(gemini_key)
            if existing_primary.exists and len(rows) > 0:
                edata = existing_primary.to_dict() or {}
                exp_chunks = (len(rows) + HIST_MAX_CHUNK - 1) // HIST_MAX_CHUNK
                has_all_rows = int(edata.get("chunkCount") or 0) == exp_chunks
                has_pdf = bool(edata.get("hasTrimmedPdf"))
                already_ai = bool(edata.get("aiAnalyzed"))
                prev_model = str(edata.get("aiModelUsed") or "")
                needs_model_upgrade = upgrade_to_primary and (prev_model != gemini_model)
                needs_car_fix = bool((canon_car and edata.get("caracter") != canon_car) or (canon_type and edata.get("tipoDocumento") != canon_type))
                if has_all_rows and has_pdf and already_ai and not needs_model_upgrade:
                    need_ai_call = False
                    if not needs_car_fix:
                        dup += 1
                        report.append({
                            "id": entry.get("id"),
                            "url": resolved_url,
                            "caracter": str(edata.get("caracter") or canon_car or entry.get("caracter") or ""),
                            "status": "DUPLICATE",
                            "rows": 0,
                            "trimmedPdfPages": int(edata.get("trimmedPdfPageCount") or 0),
                            "trimmedPdfBytes": int(edata.get("trimmedPdfSizeBytes") or 0),
                            "aiAnalyzed": True,
                            "aiModelUsed": prev_model,
                            "message": f"Ya completo en Firestore ({prev_model}).",
                        })
                        continue

            extracted_stats: dict[str, Any] | None = None
            if rows:
                by_spec: dict[str, int] = {}
                by_prov: dict[str, int] = {}
                for r in rows:
                    sg = str(r.get("especialidadGrupo") or "")
                    pv = str(r.get("provincia") or "Sin prov.")
                    by_spec[sg] = by_spec.get(sg, 0) + 1
                    by_prov[pv] = by_prov.get(pv, 0) + 1
                extracted_stats = {
                    "totalRowsInPdf": total_rows,
                    "matchingRowsExtracted": len(rows),
                    "porEspecialidad": by_spec,
                    "porProvincia": by_prov,
                }

            ai_meta: dict[str, Any] | None = None
            ai_model_used = ""
            if need_ai_call:
                import time

                ai_meta, ai_model_used = call_gemini_analyze(
                    entry=entry,
                    sample_text=plain_text,
                    extract_rows=(len(rows) == 0),
                    extracted_stats=extracted_stats,
                    api_key=gemini_key,
                    model_name=gemini_model,
                )
                if ai_pacing_s > 0:
                    time.sleep(ai_pacing_s)

            # Never discard multi-body PDFs (e.g., Maestros + Secundaria) when deterministic Maestros rows were already extracted!
            if not rows and ai_meta and ai_meta.get("esMaestros") is False:
                excl += 1
                report.append({
                    "id": entry.get("id"),
                    "url": resolved_url,
                    "status": "EXCLUDED_NON_MAESTROS",
                    "reason": ai_meta.get("cuerpoDocente", ""),
                })
                continue
            if (ai_meta and ai_meta.get("tipoProcedimiento") == "DIFICIL_COBERTURA") or "dificil cobertura" in core.norm(plain_text[:2500]):
                excl += 1
                report.append({
                    "id": entry.get("id"),
                    "url": resolved_url,
                    "status": "EXCLUDED_DIFICIL_COBERTURA",
                    "reason": "Procedimiento de difícil cobertura excluido por preferencia del usuario",
                })
                continue

            if not rows and ai_meta and isinstance(ai_meta.get("filas"), list):
                for r_idx, raw_r in enumerate(ai_meta["filas"], start=1):
                    if not isinstance(raw_r, dict):
                        continue
                    spec = str(raw_r.get("especialidadCodigo", "")).strip()
                    rows.append({
                        "dedupKey": f"{entry.get('declaredDate')}|{entry.get('docType')}|{spec}|{raw_r.get('centroCodigo', '')}|{raw_r.get('lloc', '')}|{r_idx}",
                        "especialidadGrupo": {"120": "INFANTIL", "121": "INGLES", "128": "PRIMARIA", "153": "FPA"}.get(spec, f"MAESTROS_{spec}"),
                        "especialidadCodigo": spec,
                        "especialidadNombre": str(raw_r.get("especialidadNombre", "")).strip(),
                        "cuerpo": str(ai_meta.get("cuerpoDocente", "CUERPO DE MAESTROS")),
                        "provincia": str(raw_r.get("provincia", "")).strip(),
                        "localidad": str(raw_r.get("localidad", "")).strip(),
                        "pedania": "",
                        "centroCodigo": str(raw_r.get("centroCodigo", "")).strip(),
                        "centroNombre": str(raw_r.get("centroNombre", "")).strip(),
                        "lloc": str(raw_r.get("lloc", "")).strip(),
                        "nombrePuesto": str(raw_r.get("nombrePuesto", "")).strip(),
                        "jornada": str(raw_r.get("jornada", "")).strip(),
                        "horasRaw": "",
                        "horas": float(raw_r.get("horas") or 0.0),
                        "horasInferidaCompleta": False,
                        "reqLing": "",
                        "itinerante": False,
                        "itineranteDetalleJson": "[]",
                        "observaciones": strip_dni_nif(str(raw_r.get("observaciones", ""))),
                        "tipoPlaza": str(raw_r.get("tipoPlaza", "NO ESPECIFICADO")).strip(),
                        "esSustitucionConfirmada": "SUSTITU" in str(raw_r.get("tipoPlaza", "")).upper(),
                        "fueAdjudicada": bool(
                            raw_r.get(
                                "fueAdjudicada",
                                entry.get("docType") in ("ADJUDICACION_MAESTROS", "PARTICIPANTES", "ANEXO_ADJUDICACION"),
                            )
                        ),
                        "esAnonimizado": True,
                        "numeroOrden": str(raw_r.get("numeroOrden", "")).strip(),
                        "situacionPlaza": str(
                            raw_r.get("situacionPlaza")
                            or (
                                "ADJUDICADA"
                                if entry.get("docType") in ("ADJUDICACION_MAESTROS", "PARTICIPANTES", "ANEXO_ADJUDICACION")
                                else "OFERTADA"
                            )
                        ).strip().upper(),
                        "fechaAdjudicacion": str(ai_meta.get("fechaAdjudicacion") or entry.get("declaredDate") or ""),
                        "pdfPage": 0,
                        "pdfRowNumber": r_idx,
                    })
                total_rows = len(rows)

            target_pages = sorted({int(r.get("pdfPage") or 0) for r in rows if int(r.get("pdfPage") or 0) >= 1})
            trimmed_pdf_bytes, trimmed_pdf_pages = core.trim_pdf_to_pages(tmp_path, target_pages)

            any_saved_this_doc = False
            last_status = "DUPLICATE"
            last_count = 0
            last_msg = ""
            for collection_ref, owner_uid, _dest_label in destinations:
                status, count, msg = write_historical_doc(
                    collection_ref=collection_ref,
                    owner_uid=owner_uid,
                    sha256=sha256,
                    entry=entry,
                    resolved_url=resolved_url,
                    etag=etag,
                    last_mod=last_mod,
                    page_count=page_count,
                    total_rows=total_rows,
                    ai_meta=ai_meta,
                    ai_model_used=ai_model_used,
                    rows=rows,
                    trimmed_pdf_bytes=trimmed_pdf_bytes,
                    trimmed_pdf_pages=trimmed_pdf_pages,
                    upgrade_to_primary=upgrade_to_primary,
                    target_primary_model=gemini_model,
                )
                last_status, last_count, last_msg = status, count, msg
                if status == "SAVED":
                    any_saved_this_doc = True

            if any_saved_this_doc:
                status, count, msg = "SAVED", last_count, last_msg
            else:
                status, count, msg = last_status, last_count, last_msg
            eff_car = canon_car or str((ai_meta or {}).get("caracter") or entry.get("caracter") or "").upper()
            if status == "SAVED":
                saved += 1
                if eff_car == "PROVISIONAL":
                    prov_count += 1
                elif eff_car == "DEFINITIVO":
                    def_count += 1
                eff = str((ai_meta or {}).get("fechaAdjudicacion") or entry.get("declaredDate") or "")
                if len(eff) >= 7:
                    seen_months.add(eff[:7])
            else:
                dup += 1
            report.append({
                "id": entry.get("id"),
                "url": resolved_url,
                "caracter": eff_car,
                "status": status,
                "rows": count,
                "trimmedPdfPages": trimmed_pdf_pages,
                "trimmedPdfBytes": len(trimmed_pdf_bytes),
                "aiAnalyzed": ai_meta is not None or (existing_primary.exists and bool((existing_primary.to_dict() or {}).get("aiAnalyzed"))),
                "aiModelUsed": ai_model_used or (str((existing_primary.to_dict() or {}).get("aiModelUsed") or "") if existing_primary.exists else ""),
                "message": msg,
            })
        finally:
            if os.path.exists(tmp_path):
                os.remove(tmp_path)

    all_months = [f"{y:04d}-{m:02d}" for y in range(2020, 2027) for m in range(1, 13)]
    months_without_docs = [m for m in all_months if m not in seen_months]

    Path(REPORT_PATH).write_text(
        json.dumps(
            {
                "summary": {
                    "total_urls_checked": len(entries),
                    "working_urls": working_urls,
                    "failed_urls": err,
                    "saved_maestros_docs": saved,
                    "duplicates_sha256": dup,
                    "excluded_non_maestros": excl,
                    "secundaria_imported": 0,
                    "dificil_cobertura_imported": 0,
                    "anonymized_no_pii": True,
                    "provisional_vs_definitive": {
                        "provisional": prov_count,
                        "definitive": def_count,
                    },
                    "months_with_saved_docs": sorted(seen_months),
                    "months_without_saved_docs": months_without_docs,
                },
                "items": report,
            },
            ensure_ascii=False,
            indent=2,
        ),
        encoding="utf-8",
    )
    print(f"Resumen backfill: total={len(entries)}, validos={working_urls}, guardados={saved}, duplicados={dup}, excluidos={excl}, errores={err}, secundaria=0")
    return 0


if __name__ == "__main__":
    sys.exit(main())
