"use client";

import { Stamp } from "@/components/Stamp";
import { TriangleAlert } from "lucide-react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { FormEvent, useCallback, useEffect, useState } from "react";
import { Badge, ErrorBanner, Field, Loading, PageHeader, SuccessBanner, Token } from "@/components/ui";
import { WhatsAppButton } from "@/components/WhatsAppButton";
import { ConsultationImaging } from "@/components/radiology/ConsultationImaging";
import { FavouritePicker } from "@/components/favourites/FavouritePicker";
import { api, ApiError } from "@/lib/api";
import { formatDate, formatDateTime, genderLabel } from "@/lib/format";
import type { Amendment, Consultation, ConsultationSummary, LabTest, Medicine, PrescriptionItem } from "@/lib/types";

interface Draft {
  symptoms: string;
  temperatureC: string;
  pulse: string;
  bpSystolic: string;
  bpDiastolic: string;
  respiratoryRate: string;
  spo2: string;
  weightKg: string;
  heightCm: string;
  clinicalNotes: string;
  diagnosis: string;
  treatmentPlan: string;
  followUpDate: string;
  labTests: string;
  prescription: PrescriptionItem[];
}

const str = (v: number | string | null | undefined) => (v === null || v === undefined ? "" : String(v));
const num = (v: string) => (v.trim() === "" ? null : Number(v));

function toDraft(c: Consultation): Draft {
  return {
    symptoms: str(c.symptoms), temperatureC: str(c.temperatureC), pulse: str(c.pulse), bpSystolic: str(c.bpSystolic),
    bpDiastolic: str(c.bpDiastolic), respiratoryRate: str(c.respiratoryRate), spo2: str(c.spo2), weightKg: str(c.weightKg),
    heightCm: str(c.heightCm), clinicalNotes: str(c.clinicalNotes), diagnosis: str(c.diagnosis),
    treatmentPlan: str(c.treatmentPlan), followUpDate: str(c.followUpDate), labTests: c.labTests.join("\n"),
    prescription: c.prescription,
  };
}

const frequencies = ["1-0-1", "1-1-1", "1-0-0", "0-0-1", "0-1-0", "1-1-1-1", "SOS", "Once a week"];

export default function ConsultationPage() {
  const { id } = useParams<{ id: string }>();
  const [c, setC] = useState<Consultation | null>(null);
  const [draft, setDraft] = useState<Draft | null>(null);
  const [history, setHistory] = useState<ConsultationSummary[]>([]);
  const [amendments, setAmendments] = useState<Amendment[]>([]);
  const [amending, setAmending] = useState(false);
  const [reason, setReason] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [notice, setNotice] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [confirmingFinalize, setConfirmingFinalize] = useState(false);
  const [medQuery, setMedQuery] = useState("");
  const [medMatches, setMedMatches] = useState<Medicine[]>([]);
  const [labCatalogue, setLabCatalogue] = useState<LabTest[]>([]);

  useEffect(() => {
    api<LabTest[]>("/lab/tests").then(setLabCatalogue).catch(() => undefined);
  }, []);

  const show = useCallback((data: Consultation) => {
    setC(data);
    setDraft(toDraft(data));
    if (data.amendmentCount > 0) {
      api<Amendment[]>(`/consultations/${data.id}/amendments`).then(setAmendments).catch(() => undefined);
    }
  }, []);

  useEffect(() => {
    api<Consultation>(`/consultations/${id}`)
      .then((data) => {
        show(data);
        api<ConsultationSummary[]>(`/consultations?patientId=${data.patient.id}`)
          .then((h) => setHistory(h.filter((x) => x.id !== data.id)))
          .catch(() => undefined);
      })
      .catch((err) => setError(err instanceof ApiError ? err.message : "Could not load the consultation"));
  }, [id, show]);

  useEffect(() => {
    if (medQuery.trim().length < 2) {
      setMedMatches([]);
      return;
    }
    const timer = setTimeout(() => {
      api<Medicine[]>(`/medicines?q=${encodeURIComponent(medQuery.trim())}`).then(setMedMatches).catch(() => undefined);
    }, 200);
    return () => clearTimeout(timer);
  }, [medQuery]);

  if (!c || !draft) {
    return error ? <ErrorBanner message={error} /> : <Loading />;
  }

  const finalized = c.status === "FINALIZED";
  const editable = c.canEdit && (!finalized || amending);
  const set = (key: keyof Draft) => (e: React.ChangeEvent<HTMLInputElement | HTMLTextAreaElement>) =>
    setDraft({ ...draft, [key]: e.target.value });

  function setItem(index: number, patch: Partial<PrescriptionItem>) {
    if (!draft) return;
    setDraft({ ...draft, prescription: draft.prescription.map((it, i) => (i === index ? { ...it, ...patch } : it)) });
  }

  function addMedicine(name: string, medicineId: string | null) {
    if (!draft) return;
    setDraft({
      ...draft,
      prescription: [...draft.prescription, {
        medicineId, medicineName: name, dose: "1 tablet", frequency: "1-0-1", duration: "5 days", instructions: "After food",
      }],
    });
    setMedQuery("");
    setMedMatches([]);
  }

  async function save(e?: FormEvent) {
    e?.preventDefault();
    if (!draft || !c) return false;
    setBusy(true);
    setError(null);
    setFieldErrors({});
    try {
      const body = {
        symptoms: draft.symptoms, temperatureC: num(draft.temperatureC), pulse: num(draft.pulse),
        bpSystolic: num(draft.bpSystolic), bpDiastolic: num(draft.bpDiastolic), respiratoryRate: num(draft.respiratoryRate),
        spo2: num(draft.spo2), weightKg: num(draft.weightKg), heightCm: num(draft.heightCm),
        clinicalNotes: draft.clinicalNotes, diagnosis: draft.diagnosis, treatmentPlan: draft.treatmentPlan,
        followUpDate: draft.followUpDate || null,
        labTests: draft.labTests.split("\n").map((t) => t.trim()).filter(Boolean),
        prescription: draft.prescription.filter((p) => p.medicineName.trim() !== ""),
        amendmentReason: finalized ? reason : null,
      };
      const updated = await api<Consultation>(`/consultations/${c.id}`, { method: "PUT", body: JSON.stringify(body) });
      show(updated);
      if (finalized) {
        setAmending(false);
        setReason("");
        setNotice("Correction saved. The previous version is kept in the history below.");
      } else {
        setNotice("Saved.");
      }
      return true;
    } catch (err) {
      if (err instanceof ApiError) {
        setError(err.message);
        setFieldErrors(err.fields ?? {});
      } else {
        setError("Something went wrong");
      }
      return false;
    } finally {
      setBusy(false);
    }
  }

  async function finalize() {
    if (!c) return;
    setConfirmingFinalize(false);
    const ok = await save();
    if (!ok) return;
    try {
      const done = await api<Consultation>(`/consultations/${c.id}/finalize`, { method: "POST" });
      show(done);
      setNotice("Consultation finalized. You can print the prescription now.");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not finalize");
    }
  }

  const p = c.patient;
  return (
    <div>
      <PageHeader
        title={p.fullName}
        subtitle={<span className="inline-flex flex-wrap items-center gap-x-4 gap-y-1">
          {c.tokenNumber && <Token value={c.tokenNumber} />}
          <span>{p.age} y, {genderLabel[p.gender]}{p.bloodGroup && <>, blood group <span className="font-semibold text-ink">{p.bloodGroup}</span></>}</span>
          <span>UHID {p.uhid}</span>
          <span>Visit on {formatDate(c.visitDate)}</span>
        </span>}
        actions={<>
          <Stamp name={finalized ? c.doctor.fullName : null} note={finalized ? "Signed" : "Not signed yet"}
                 title={finalized ? `Signed by ${c.doctor.fullName}` : "Not signed yet"}
                 classic={<Badge value={c.status} label={finalized ? "Finalized" : "Draft"} />} />
          {finalized && <Link href={`/print/prescription/${c.id}`} className="btn-primary">Print prescription</Link>}
          {finalized && <WhatsAppButton type="PRESCRIPTION" refId={c.id} patientId={c.patient.id} label="Send prescription" />}
          {c.canEdit && finalized && !amending && <button className="btn-secondary" onClick={() => setAmending(true)}>Correct this record</button>}
          <Link href="/worklist" className="btn-secondary">Back to worklist</Link>
        </>}
      />
      {p.allergies && (
        <div role="alert" className="alert-strip mb-4 text-base">
          <TriangleAlert className="mt-1 h-4 w-4 shrink-0 text-red-700" aria-hidden />
          <span><span className="font-semibold">Allergies:</span> {p.allergies}</span>
        </div>
      )}
      {!c.canEdit && <p className="notice-strip mb-4">Read only: this consultation belongs to {c.doctor.fullName}.</p>}
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />

      <div className="grid gap-4 lg:grid-cols-3">
        <form onSubmit={save} className="space-y-4 lg:col-span-2">
          <fieldset disabled={!editable} className="space-y-4">
            <div className="card">
              <h2 className="mb-3 text-base font-semibold">Vitals</h2>
              <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
                <Field label="Temp (°C)" error={fieldErrors.temperatureC}><input className="input" type="number" step="0.1" value={draft.temperatureC} onChange={set("temperatureC")} /></Field>
                <Field label="Pulse (/min)" error={fieldErrors.pulse}><input className="input" type="number" value={draft.pulse} onChange={set("pulse")} /></Field>
                <Field label="BP (mmHg)" error={fieldErrors.bpSystolic || fieldErrors.bpDiastolic}>
                  <div className="flex items-center gap-1">
                    <input className="input" type="number" placeholder="Sys" value={draft.bpSystolic} onChange={set("bpSystolic")} />
                    <span>/</span>
                    <input className="input" type="number" placeholder="Dia" value={draft.bpDiastolic} onChange={set("bpDiastolic")} />
                  </div>
                </Field>
                <Field label="SpO₂ (%)" error={fieldErrors.spo2}><input className="input" type="number" value={draft.spo2} onChange={set("spo2")} /></Field>
                <Field label="Resp. rate (/min)" error={fieldErrors.respiratoryRate}><input className="input" type="number" value={draft.respiratoryRate} onChange={set("respiratoryRate")} /></Field>
                <Field label="Weight (kg)" error={fieldErrors.weightKg}><input className="input" type="number" step="0.1" value={draft.weightKg} onChange={set("weightKg")} /></Field>
                <Field label="Height (cm)" error={fieldErrors.heightCm}><input className="input" type="number" step="0.1" value={draft.heightCm} onChange={set("heightCm")} /></Field>
              </div>
            </div>

            <div className="card space-y-4">
              <Field label="Symptoms / chief complaint"><textarea className="input" rows={2} maxLength={2000} value={draft.symptoms} onChange={set("symptoms")} /></Field>
              <Field label="Clinical notes"><textarea className="input" rows={4} maxLength={4000} value={draft.clinicalNotes} onChange={set("clinicalNotes")} /></Field>
              <Field label="Diagnosis *" hint="Required to finalize"><input className="input" maxLength={1000} value={draft.diagnosis} onChange={set("diagnosis")} /></Field>
              <Field label="Treatment plan / advice"><textarea className="input" rows={3} maxLength={2000} value={draft.treatmentPlan} onChange={set("treatmentPlan")} /></Field>
              <div className="grid gap-4 sm:grid-cols-2">
                <Field label="Lab tests" hint="Sent to the lab worklist and added to the bill when you finalize.">
                  <div className="flex flex-wrap gap-1.5">
                    {labCatalogue.map((t) => {
                      const chosen = draft.labTests.split("\n").map((x) => x.trim().toLowerCase()).filter(Boolean);
                      const on = chosen.includes(t.name.toLowerCase()) || chosen.includes(t.code.toLowerCase());
                      return (
                        <button key={t.id} type="button" disabled={!editable}
                                onClick={() => {
                                  const rest = draft.labTests.split("\n").map((x) => x.trim()).filter((x) => x && x.toLowerCase() !== t.name.toLowerCase() && x.toLowerCase() !== t.code.toLowerCase());
                                  setDraft({ ...draft, labTests: (on ? rest : [...rest, t.name]).join("\n") });
                                }}
                                className={`rounded-full border px-3 py-1 text-xs font-medium ${on ? "border-brand-600 bg-brand-600 text-white" : "border-line bg-white hover:border-brand-500 hover:bg-brand-50"} disabled:opacity-60`}>
                          {t.code === "CBC" ? "CBC" : t.name}
                        </button>
                      );
                    })}
                  </div>
                </Field>
                <Field label="Follow-up date">
                  <input type="date" className="input" value={draft.followUpDate} onChange={set("followUpDate")} />
                </Field>
              </div>
            </div>

            <div className="card">
              <h2 className="mb-3 text-base font-semibold">Prescription</h2>
              {editable && <FavouritePicker diagnosis={draft.diagnosis} prescription={draft.prescription} treatmentPlan={draft.treatmentPlan}
                                            labTests={draft.labTests} onApply={(patch) => setDraft({ ...draft, ...patch })} />}
              {draft.prescription.length > 0 && (
                <div className="mb-3 space-y-2">
                  {draft.prescription.map((it, i) => (
                    <div key={i} className="space-y-2 rounded-md border border-rule bg-band p-2.5">
                      <div className="flex gap-2">
                        <span className="w-6 shrink-0 pt-2 text-right text-sm font-medium text-slate-500">{i + 1}.</span>
                        <input className="input font-medium" value={it.medicineName} aria-label="Medicine"
                               onChange={(e) => setItem(i, { medicineName: e.target.value })} />
                        {editable && (
                          <button type="button" className="px-2 text-slate-400 hover:text-red-600" aria-label="Remove medicine"
                                  onClick={() => setDraft({ ...draft, prescription: draft.prescription.filter((_, j) => j !== i) })}>✕</button>
                        )}
                      </div>
                      <div className="grid grid-cols-2 gap-2 pl-8 sm:grid-cols-4">
                        <label className="text-xs text-slate-500">Dose
                          <input className="input mt-0.5" value={it.dose ?? ""} placeholder="1 tablet"
                                 onChange={(e) => setItem(i, { dose: e.target.value })} />
                        </label>
                        <label className="text-xs text-slate-500">Frequency
                          <input className="input mt-0.5" list="frequencies" value={it.frequency ?? ""} placeholder="1-0-1"
                                 onChange={(e) => setItem(i, { frequency: e.target.value })} />
                        </label>
                        <label className="text-xs text-slate-500">Duration
                          <input className="input mt-0.5" value={it.duration ?? ""} placeholder="5 days"
                                 onChange={(e) => setItem(i, { duration: e.target.value })} />
                        </label>
                        <label className="text-xs text-slate-500">Instructions
                          <input className="input mt-0.5" value={it.instructions ?? ""} placeholder="After food"
                                 onChange={(e) => setItem(i, { instructions: e.target.value })} />
                        </label>
                      </div>
                    </div>
                  ))}
                </div>
              )}
              <datalist id="frequencies">{frequencies.map((f) => <option key={f} value={f} />)}</datalist>
              {editable && (
                <div className="relative">
                  <input className="input" placeholder="Add medicine: type at least 2 letters" value={medQuery}
                         onChange={(e) => setMedQuery(e.target.value)} />
                  {(medMatches.length > 0 || medQuery.trim().length >= 2) && (
                    <ul className="absolute z-10 mt-1 max-h-64 w-full overflow-y-auto rounded-md border border-line bg-white text-sm shadow-[0_12px_28px_-12px_rgba(11,45,51,0.35)]">
                      {medMatches.map((m) => (
                        <li key={m.id}>
                          <button type="button" className="block w-full px-3 py-2 text-left hover:bg-brand-50"
                                  onClick={() => addMedicine(m.displayName, m.id)}>{m.displayName}</button>
                        </li>
                      ))}
                      {medQuery.trim().length >= 2 && (
                        <li>
                          <button type="button" className="block w-full px-3 py-2 text-left font-medium text-brand-600 hover:bg-brand-50"
                                  onClick={() => addMedicine(medQuery.trim(), null)}>Add “{medQuery.trim()}” as typed</button>
                        </li>
                      )}
                    </ul>
                  )}
                </div>
              )}
              {draft.prescription.length === 0 && !editable && <p className="text-sm text-slate-500">No medicines prescribed.</p>}
            </div>
          </fieldset>

          <ConsultationImaging consultationId={c.id} patientId={p.id} canOrder={c.canEdit} female={p.gender === "FEMALE"} />

          {finalized && amending && (
            <div className="card border-amber-300 bg-amber-50">
              <Field label="Reason for the correction *" hint="Saved with your name and the time. The previous version is kept.">
                <input className="input" required maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} />
              </Field>
            </div>
          )}

          {!finalized && confirmingFinalize && (
            <div className="card border-amber-300 bg-amber-50 text-sm">
              <p className="mb-3">Finalize this consultation? After this, any change needs a reason and is kept as a correction.</p>
              <div className="flex gap-2">
                <button type="button" className="btn-primary" disabled={busy} onClick={finalize}>Yes, finalize</button>
                <button type="button" className="btn-secondary" onClick={() => setConfirmingFinalize(false)}>Not yet</button>
              </div>
            </div>
          )}

          {editable && (
            <div className="sticky bottom-0 z-10 -mx-1 flex flex-wrap gap-2 border-t border-rule bg-paper/95 px-1 py-3 backdrop-blur">
              <button type="submit" className={finalized ? "btn-primary" : "btn-secondary"} disabled={busy}>
                {busy ? "Saving…" : finalized ? "Save correction" : "Save draft"}
              </button>
              {!finalized && !confirmingFinalize && (
                <button type="button" className="btn-primary" disabled={busy} onClick={() => setConfirmingFinalize(true)}>Finalize consultation</button>
              )}
              {finalized && <button type="button" className="btn-secondary" onClick={() => { setAmending(false); setDraft(toDraft(c)); }}>Discard changes</button>}
            </div>
          )}
        </form>

        <aside className="space-y-4 lg:sticky lg:top-24 lg:self-start">
          <div className="card text-sm">
            <h2 className="mb-2 text-base font-semibold">Patient</h2>
            <p>{p.phone}</p>
            <p className="mt-2 text-xs text-slate-600">Medical history</p>
            <p className="whitespace-pre-line">{p.medicalHistory || "—"}</p>
          </div>
          <div className="card text-sm">
            <h2 className="mb-2 text-base font-semibold">Earlier visits</h2>
            {history.length === 0 ? <p className="text-slate-500">None.</p> : (
              <ul className="space-y-2">
                {history.map((h) => (
                  <li key={h.id}>
                    <Link href={`/consultations/${h.id}`} className="link">{formatDate(h.visitDate)}</Link>
                    <span className="text-slate-600">, {h.doctorName}</span>
                    <p>{h.diagnosis ?? "—"}</p>
                  </li>
                ))}
              </ul>
            )}
          </div>
          {amendments.length > 0 && (
            <div className="card text-sm">
              <h2 className="mb-2 text-base font-semibold">Correction history</h2>
              <ul className="space-y-3">
                {amendments.map((a) => (
                  <li key={a.id} className="border-l-2 border-amber-500 pl-3">
                    <p className="font-medium">{a.amendedByName}</p>
                    <p className="text-xs text-slate-500">{formatDateTime(a.createdAt)}</p>
                    <p className="mt-1">Reason: {a.reason}</p>
                    <p className="mt-1 text-slate-600">Previous diagnosis: {a.previous.diagnosis ?? "—"}</p>
                  </li>
                ))}
              </ul>
            </div>
          )}
          <p className="text-xs text-slate-500">
            {c.doctor.fullName}{c.doctor.departmentName && ` · ${c.doctor.departmentName}`}
            {c.finalizedAt && <> · finalized {formatDateTime(c.finalizedAt)}</>}
          </p>
        </aside>
      </div>
    </div>
  );
}
