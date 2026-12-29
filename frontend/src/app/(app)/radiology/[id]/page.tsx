"use client";

import Link from "next/link";
import { useParams } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { Badge, ErrorBanner, Field, Loading, PageHeader, SuccessBanner } from "@/components/ui";
import { SexNotice } from "@/components/radiology/SexNotice";
import { api, ApiError } from "@/lib/api";
import { ageGender, formatDateTime, formatINR } from "@/lib/format";
import { imagingStatusBadge, imagingStatusLabel, modalityLabel, sourceLabel } from "@/lib/radiology";
import { useSession } from "@/lib/session";
import type { FormF, ImagingOrderDetail } from "@/lib/types";

/** One study: marking it done, the doctor's report (draft, signed, corrected by amendment) and its Form F. */
export default function ImagingOrderPage() {
  const { id } = useParams<{ id: string }>();
  const me = useSession();
  const [d, setD] = useState<ImagingOrderDetail | null>(null);
  const [formF, setFormF] = useState<FormF | null>(null);
  const [findings, setFindings] = useState("");
  const [impression, setImpression] = useState("");
  const [amending, setAmending] = useState(false);
  const [reason, setReason] = useState("");
  const [confirmSign, setConfirmSign] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const show = useCallback((data: ImagingOrderDetail) => {
    setD(data);
    setFindings(data.findings ?? "");
    setImpression(data.impression ?? "");
    if (data.order.formFId) {
      api<FormF>(`/radiology/form-f/${data.order.formFId}`).then(setFormF).catch(() => setFormF(null));
    }
  }, []);
  useEffect(() => {
    api<ImagingOrderDetail>(`/radiology/orders/${id}`).then(show).catch((err) => setError(err instanceof ApiError ? err.message : "Could not load the study"));
  }, [id, show]);

  async function run(path: string, method: string, body: unknown, done: string) {
    setBusy(true); setError(null); setNotice(null);
    try {
      const data = await api<ImagingOrderDetail>(path, { method, body: body === undefined ? undefined : JSON.stringify(body) });
      show(data);
      setNotice(done);
      return true;
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Something went wrong");
      return false;
    } finally {
      setBusy(false);
    }
  }

  if (!d) return error ? <ErrorBanner message={error} /> : <Loading />;
  const o = d.order;
  const signed = o.status === "REPORTED";
  const editing = (d.canReport && !signed) || amending;

  function useTemplate() {
    if (!d) return;
    if ((findings.trim() || impression.trim()) && !window.confirm("Replace what you have written with the normal template?")) return;
    setFindings(d.templateFindings ?? "");
    setImpression(d.templateImpression ?? "");
  }

  return (
    <div className="max-w-5xl">
      <PageHeader title={o.studyName}
        subtitle={<span className="inline-flex flex-wrap gap-x-4 gap-y-1">
          <span className="font-semibold text-ink">{o.patientName}</span><span>{ageGender(o.age, o.gender)}</span><span>UHID {o.uhid}</span>
          <span>{o.orderNumber}</span>
        </span>}
        actions={<>
          <Badge value={imagingStatusBadge[o.status]} label={imagingStatusLabel[o.status]} />
          {(signed || me.role === "DOCTOR") && <Link href={`/print/radiology/${o.id}`} className="btn-secondary">{signed ? "Print report" : "Preview report"}</Link>}
          <Link href="/radiology" className="btn-secondary">Back to worklist</Link>
        </>} />
      {o.obstetric && <SexNotice className="mb-4" />}
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />

      <div className="grid gap-4 lg:grid-cols-3">
        <div className="space-y-4 lg:col-span-2">
          {o.obstetric && formF && (
            <section className={`card ${formF.status === "FINISHED" ? "" : "border-amber-300"}`}>
              <div className="flex flex-wrap items-baseline justify-between gap-2">
                <h2 className="text-base font-semibold">Form F {formF.serialNumber ?? "(serial given with her declaration)"}</h2>
                <Link href={`/radiology/form-f/${formF.id}`} className="btn-secondary py-1.5">Open Form F</Link>
              </div>
              {formF.status === "FINISHED" ? (
                <p className="mt-2 text-sm text-emerald-800">Finished {formatDateTime(formF.finishedAt)} by {formF.finishedByName}. The report can be signed.</p>
              ) : (
                <ul className="mt-2 list-disc space-y-0.5 pl-5 text-sm text-amber-900">
                  {o.status === "ORDERED" && formF.missingBeforeScan.map((m) => <li key={m}>Before the scan: {m}</li>)}
                  {o.status !== "ORDERED" && formF.missingBeforeFinish.map((m) => <li key={m}>After the scan: {m}</li>)}
                  {o.status !== "ORDERED" && <li>The doctor&apos;s declaration, then finish Form F. The report is signed after that.</li>}
                  {o.status === "ORDERED" && formF.missingBeforeScan.length === 0 && <li>Ready for the scan.</li>}
                </ul>
              )}
            </section>
          )}

          {o.status === "ORDERED" && (
            <section className="card">
              <h2 className="mb-2 text-base font-semibold">{o.modality === "USG" ? "The scan" : "The X-ray"}</h2>
              {d.canPerform ? (
                <button className="btn-primary" disabled={busy}
                        onClick={() => run(`/radiology/orders/${o.id}/perform`, "POST", undefined, o.modality === "USG" ? "Scan marked done. Write the report when ready." : "X-ray marked done. It waits for the doctor's report.")}>
                  {o.modality === "USG" ? "Mark scan done (I am doing it)" : "Mark X-ray done"}
                </button>
              ) : (
                <p className="text-sm text-slate-600">
                  {o.modality === "USG" ? "An ultrasound is done and reported by a doctor." : "The X-ray technician or a nurse marks the X-ray done."}
                  {o.obstetric && !o.formFDeclarationRecorded && " Form F Section A and her signed declaration are needed first."}
                </p>
              )}
            </section>
          )}

          {(o.status !== "ORDERED") && (
            <section className="card space-y-4">
              <div className="flex flex-wrap items-baseline justify-between gap-2">
                <h2 className="text-base font-semibold">Report</h2>
                {editing && (d.templateFindings || d.templateImpression) && <button type="button" className="btn-secondary py-1.5" onClick={useTemplate}>Use normal template</button>}
              </div>
              {!signed && !d.canReport && me.role !== "DOCTOR" && <p className="text-sm text-slate-500">The doctor&apos;s report is not signed yet.</p>}
              {!signed && !d.canReport && me.role === "DOCTOR" && o.modality === "USG" && <p className="text-sm text-slate-500">An ultrasound is reported by the doctor who did it ({d.performingDoctorName}).</p>}
              {(editing || signed) && (
                <>
                  <Field label="Findings">
                    {editing ? <textarea className="input" rows={9} maxLength={8000} value={findings} onChange={(e) => setFindings(e.target.value)} />
                      : <p className="whitespace-pre-line text-[15px] leading-relaxed">{d.findings}</p>}
                  </Field>
                  <Field label="Impression">
                    {editing ? <textarea className="input" rows={2} maxLength={2000} value={impression} onChange={(e) => setImpression(e.target.value)} />
                      : <p className="whitespace-pre-line text-[16.5px] font-semibold">{d.impression}</p>}
                  </Field>
                </>
              )}
              {signed && !amending && (
                <p className="text-sm text-slate-600">Signed by {d.reportingDoctorName ?? o.reportedByName}, {formatDateTime(o.signedAt)}.
                  {o.amendmentCount > 0 && ` Corrected ${o.amendmentCount} time${o.amendmentCount === 1 ? "" : "s"}.`}</p>
              )}
              {amending && (
                <Field label="Reason for the correction *" hint="Saved with your name and the time. The signed version is kept.">
                  <input className="input" maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} />
                </Field>
              )}
              {d.canReport && !signed && !confirmSign && (
                <div className="flex flex-wrap gap-2">
                  <button className="btn-secondary" disabled={busy} onClick={() => run(`/radiology/orders/${o.id}/report`, "PUT", { findings, impression }, "Draft saved.")}>Save draft</button>
                  <button className="btn-primary" disabled={busy} onClick={() => setConfirmSign(true)}>Sign report</button>
                </div>
              )}
              {confirmSign && !signed && (
                <div className="rounded-md border border-amber-300 bg-amber-50 p-3 text-sm">
                  <p className="mb-2">Sign this report? After signing it can only be corrected with a reason, and the signed version is kept.</p>
                  <div className="flex gap-2">
                    <button className="btn-primary" disabled={busy} onClick={async () => { setConfirmSign(false); await run(`/radiology/orders/${o.id}/sign`, "POST", { findings, impression }, "Report signed. It can be printed and given to the patient."); }}>Yes, sign</button>
                    <button className="btn-secondary" onClick={() => setConfirmSign(false)}>Not yet</button>
                  </div>
                </div>
              )}
              {d.canAmend && !amending && <button className="btn-secondary" onClick={() => setAmending(true)}>Correct this report</button>}
              {amending && (
                <div className="flex gap-2">
                  <button className="btn-primary" disabled={busy} onClick={async () => {
                    if (await run(`/radiology/orders/${o.id}/amend`, "POST", { findings, impression, reason }, "Correction saved. The signed version is kept in the history.")) { setAmending(false); setReason(""); }
                  }}>Save correction</button>
                  <button className="btn-secondary" onClick={() => { setAmending(false); setFindings(d.findings ?? ""); setImpression(d.impression ?? ""); }}>Discard</button>
                </div>
              )}
            </section>
          )}
        </div>

        <aside className="space-y-4">
          <div className="card text-sm">
            <h2 className="mb-2 text-base font-semibold">Order</h2>
            <dl className="space-y-1.5">
              <Row label="Type" value={`${modalityLabel[o.modality]}${o.obstetric ? ", obstetric (Form F)" : ""}`} />
              <Row label="From" value={o.source === "IPD" ? `Ward, bed ${o.bedCode}` : sourceLabel[o.source]} />
              <Row label={o.source === "WALK_IN" ? "Referred by" : "Ordered by"} value={d.selfReferred ? "Self-referred" : o.referredBy} />
              {d.referringDoctorAddress && <Row label="Referring doctor's address" value={d.referringDoctorAddress} />}
              <Row label="Clinical details" value={d.clinicalNote} />
              <Row label="Ordered" value={formatDateTime(o.orderedAt)} />
              {o.performedAt && <Row label="Done" value={`${formatDateTime(o.performedAt)}, ${o.performedByName}`} />}
              <Row label="Bill" value={o.source === "IPD" ? "Inpatient bill" : o.invoiceNumber ? `${o.invoiceNumber}, ${formatINR(o.price)}` : "Goes on the OPD bill when it is made"} />
            </dl>
          </div>
          {d.amendments.length > 0 && (
            <div className="card text-sm">
              <h2 className="mb-2 text-base font-semibold">Correction history</h2>
              <ul className="space-y-3">
                {d.amendments.map((a) => (
                  <li key={a.id} className="border-l-2 border-amber-500 pl-3">
                    <p className="font-medium">{a.amendedByName}</p>
                    <p className="text-xs text-slate-500">{formatDateTime(a.createdAt)}</p>
                    <p className="mt-1">Reason: {a.reason}</p>
                    <p className="mt-1 text-slate-600">Previous impression: {String(a.previous.impression ?? "—")}</p>
                  </li>
                ))}
              </ul>
            </div>
          )}
          {me.role === "DOCTOR" && <p className="text-xs text-slate-500">The normal templates are kept under <Link className="link" href="/settings/radiology">Imaging list</Link>.</p>}
        </aside>
      </div>
    </div>
  );
}

function Row({ label, value }: { label: string; value: string | null | undefined }) {
  return <div><dt className="text-[13px] text-slate-500">{label}</dt><dd>{value || "—"}</dd></div>;
}
