"use client";

import { FileText, Pencil, PenLine, Printer, Siren } from "lucide-react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { MlcForm } from "@/components/legal/MlcForm";
import { Badge, ErrorBanner, Loading, PageHeader, SuccessBanner } from "@/components/ui";
import { api } from "@/lib/api";
import { messageOf } from "@/lib/clinical";
import { ageGender, formatDate, formatDateTime, formatShortDateTime } from "@/lib/format";
import { broughtByLabel, injuryNatureLabel, intimationModeLabel, mlcOutcomeLabel } from "@/lib/legal";
import { useSession } from "@/lib/session";
import type { ClinicalAmendment, MlcDetail } from "@/lib/types";

export default function MlcPage() {
  const { id } = useParams<{ id: string }>();
  const me = useSession();
  const [m, setM] = useState<MlcDetail | null>(null);
  const [editing, setEditing] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [history, setHistory] = useState<ClinicalAmendment[] | null>(null);
  const [confirmSign, setConfirmSign] = useState(false);

  const load = useCallback(() => {
    api<MlcDetail>(`/mlc/${id}`).then(setM).catch((err) => setError(messageOf(err, "Could not load the MLC")));
  }, [id]);
  useEffect(() => {
    load();
    if (window.location.search.includes("created=1")) setNotice("MLC registered. Inform the police and write the time below if not done yet.");
  }, [load]);

  async function sign() {
    setError(null);
    try {
      setM(await api<MlcDetail>(`/mlc/${id}/sign`, { method: "POST" }));
      setNotice("MLC signed. From now on, changes are amendments with a reason.");
      setConfirmSign(false);
    } catch (err) { setError(messageOf(err, "Could not sign the MLC")); }
    window.scrollTo({ top: 0, behavior: "smooth" });
  }

  async function showHistory() {
    setHistory(await api<ClinicalAmendment[]>(`/mlc/${id}/amendments`).catch(() => []));
  }

  if (!m) return error ? <ErrorBanner message={error} /> : <Loading />;
  const signed = m.status === "SIGNED";
  const clinicalReader = me.role === "DOCTOR" || me.role === "ADMIN";

  return (
    <div className="max-w-5xl">
      <PageHeader
        title={`${m.mlcNumber}: ${m.caseType === "OTHER" && m.caseTypeOther ? m.caseTypeOther : m.caseTypeLabel}`}
        subtitle={<span className="inline-flex flex-wrap gap-x-4 gap-y-1">
          <Link href={`/patients/${m.patientId}`} className="font-medium text-brand-600 hover:underline">{m.patientName}</Link>
          <span>{m.uhid}, {ageGender(m.age, m.gender)}</span><span>Arrived {formatDateTime(m.arrivedAt)}</span></span>}
        actions={!editing && <>
          <Link href={`/print/mlc-police/${m.id}`} className="btn-secondary"><Printer className="h-4 w-4" aria-hidden />Police letter</Link>
          {clinicalReader && <Link href={`/print/mlc/${m.id}`} className="btn-secondary"><FileText className="h-4 w-4" aria-hidden />Print MLC record</Link>}
          <button className="btn-secondary" onClick={() => { setEditing(true); setNotice(null); }}><Pencil className="h-4 w-4" aria-hidden />{signed ? "Make an amendment" : "Edit"}</button>
          {m.canSign && <button className="btn-primary" onClick={() => setConfirmSign(true)}><PenLine className="h-4 w-4" aria-hidden />Sign MLC</button>}
        </>}
      />
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />
      {confirmSign && (
        <div className="card mb-5 space-y-3 border-marigold-200 bg-marigold-50 text-sm">
          <p><b>Sign this MLC as the examining doctor?</b> After signing, the record cannot be edited or deleted. Any correction is an amendment with a reason, and the earlier version is kept.</p>
          <div className="flex gap-2">
            <button className="btn-primary" onClick={sign}>Sign MLC</button>
            <button className="btn-secondary" onClick={() => setConfirmSign(false)}>Not yet</button>
          </div>
        </div>
      )}

      {editing ? (
        <MlcForm existing={m} canWriteFindings={m.canWriteFindings} onCancel={() => setEditing(false)}
                 onSaved={(saved) => { setM(saved); setEditing(false); setNotice(signed ? "Amendment saved. The earlier version is kept." : "Changes saved."); window.scrollTo({ top: 0, behavior: "smooth" }); }} />
      ) : (
        <div className="grid items-start gap-6 lg:grid-cols-[1fr_300px]">
          <div className="min-w-0 space-y-5">
            {m.unknownPatient && (
              <p className="alert-strip"><Siren className="mt-0.5 h-4 w-4 shrink-0 text-red-700" aria-hidden />
                <span>Registered as an unknown patient. When someone identifies the patient, correct the name and mobile number on the <Link className="underline" href={`/patients/${m.patientId}`}>patient&apos;s record</Link>; the MLC follows.</span></p>
            )}
            <section className="card space-y-3 text-sm">
              <h2 className="font-semibold">Arrival and history</h2>
              <dl className="grid gap-3 sm:grid-cols-2">
                <Item label="Brought by" value={`${broughtByLabel[m.broughtBy]}${m.broughtByName ? `: ${m.broughtByName}` : ""}${m.broughtByPhone ? `, ${m.broughtByPhone}` : ""}`} />
                <Item label="When and where it happened" value={[m.incidentAt ? formatDateTime(m.incidentAt) : null, m.incidentPlace].filter(Boolean).join(", ") || null} />
                <Item label="History as told" value={m.history} wide />
                {m.admissionNumber && <Item label="Admission" value={m.admissionNumber} />}
                {m.visitDate && <Item label="OPD visit" value={`${formatDate(m.visitDate)}${m.tokenNumber ? `, token ${m.tokenNumber}` : ""}`} />}
              </dl>
            </section>
            <section className="card space-y-3 text-sm">
              <h2 className="font-semibold">Examination</h2>
              {m.clinicalHidden ? (
                <p className="text-slate-500">The examination findings and injuries are seen by doctors and the admin only.</p>
              ) : (
                <>
                  <Item label="Findings" value={m.findings} wide />
                  {m.injuries.length === 0 ? <p className="text-slate-500">No injuries written.</p> : (
                    <table className="w-full text-left text-sm">
                      <thead className="register-head"><tr><th className="px-3">#</th><th className="px-3">Site</th><th className="px-3">Size</th><th className="px-3">Nature</th><th className="px-3">Notes</th></tr></thead>
                      <tbody className="divide-y divide-rule">
                        {m.injuries.map((i, n) => (
                          <tr key={n}><td className="px-3 py-2 tabular-nums">{n + 1}</td><td className="px-3 py-2">{i.site}</td><td className="whitespace-nowrap px-3 py-2">{i.size ?? "—"}</td>
                            <td className="px-3 py-2">{injuryNatureLabel[i.nature] ?? i.nature}</td><td className="px-3 py-2">{i.notes ?? ""}</td></tr>
                        ))}
                      </tbody>
                    </table>
                  )}
                </>
              )}
              <p className="text-slate-600">Examining doctor: <b>{m.examiningDoctorName ?? "not chosen yet"}</b></p>
            </section>
            {history && (
              <section className="card space-y-2 text-sm">
                <h2 className="font-semibold">Earlier versions</h2>
                {history.length === 0 ? <p className="text-slate-500">None.</p> : history.map((h) => (
                  <div key={h.id} className="rounded-md bg-paper px-3 py-2">
                    <p>{formatShortDateTime(h.createdAt)}, {h.amendedByName}: <span className="text-slate-600">{h.reason}</span></p>
                    <p className="mt-1 text-xs text-slate-500">{Object.entries(h.previous).filter(([, v]) => v !== null && v !== "" && !(Array.isArray(v) && v.length === 0))
                      .map(([k, v]) => `${k}: ${typeof v === "object" ? JSON.stringify(v) : String(v)}`).join(" · ")}</p>
                  </div>
                ))}
              </section>
            )}
          </div>
          <aside className="card space-y-4 text-sm lg:sticky lg:top-24">
            <div className="flex items-center justify-between">
              <span className="font-condensed text-2xl font-semibold leading-none">{m.mlcNumber.split("/").pop()}</span>
              <Badge value={signed ? "FINALIZED" : "DRAFT"} label={signed ? "Signed" : "Not signed yet"} />
            </div>
            {signed && <p className="text-slate-600">Signed by {m.signedByName} on {formatDateTime(m.signedAt)}</p>}
            {m.amendmentCount > 0 && clinicalReader && <button className="text-brand-600 hover:underline" onClick={showHistory}>{m.amendmentCount} amendment{m.amendmentCount === 1 ? "" : "s"}: show earlier versions</button>}
            {m.amendmentCount > 0 && !clinicalReader && <p className="text-slate-500">Amended {m.amendmentCount} time{m.amendmentCount === 1 ? "" : "s"} after signing.</p>}
            <dl className="space-y-3 border-t border-rule pt-3">
              <Item label="Police station" value={m.policeStation} />
              <Item label="Informed" value={m.intimatedAt ? `${formatDateTime(m.intimatedAt)}${m.intimationMode ? `, ${intimationModeLabel[m.intimationMode].toLowerCase()}` : ""}` : null} alert={!m.intimatedAt ? "Not yet informed" : undefined} />
              <Item label="Officer" value={m.policeOfficerName ? `${m.policeOfficerName}${m.policeBuckleNumber ? `, buckle no. ${m.policeBuckleNumber}` : ""}` : null} />
              <Item label="Outcome" value={m.outcome ? `${mlcOutcomeLabel[m.outcome]}${m.outcomeAt ? `, ${formatShortDateTime(m.outcomeAt)}` : ""}${m.outcomeNote ? `: ${m.outcomeNote}` : ""}` : "Still in casualty"} />
              <Item label="Registered" value={`${formatShortDateTime(m.createdAt)}${m.createdByName ? `, ${m.createdByName}` : ""}`} />
            </dl>
          </aside>
        </div>
      )}
    </div>
  );
}

function Item({ label, value, wide, alert }: { label: string; value: string | null; wide?: boolean; alert?: string }) {
  return (
    <div className={wide ? "sm:col-span-2" : ""}>
      <dt className="text-[13px] text-slate-500">{label}</dt>
      <dd className="whitespace-pre-line">{value || (alert ? <span className="font-medium text-red-700">{alert}</span> : "—")}</dd>
    </div>
  );
}
