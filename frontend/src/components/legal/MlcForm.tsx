"use client";

import { Plus, Trash2 } from "lucide-react";
import { FormEvent, useEffect, useState } from "react";
import { PatientPicker } from "@/components/clinical/PatientPicker";
import { ErrorBanner, Field } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { istToInstant, nowLocalInput } from "@/lib/clinical";
import { formatDate, formatShortDateTime } from "@/lib/format";
import {
  broughtByLabel, injuryNatureLabel, instantToLocalInput, intimationModeLabel, mlcOutcomeLabel, mlcTypeLabel,
} from "@/lib/legal";
import type { AdmissionSummary, Appointment, Doctor, MlcDetail, MlcInjury, PatientSummary } from "@/lib/types";

interface FormState {
  arrivedAt: string; broughtBy: string; broughtByName: string; broughtByPhone: string; caseType: string; caseTypeOther: string;
  incidentAt: string; incidentPlace: string; history: string; findings: string; injuries: MlcInjury[]; examiningDoctorId: string;
  policeStation: string; intimationMode: string; intimatedAt: string; policeOfficerName: string; policeBuckleNumber: string;
  outcome: string; outcomeAt: string; outcomeNote: string; appointmentId: string; admissionId: string;
}

function fromDetail(m: MlcDetail | null): FormState {
  return {
    arrivedAt: m ? instantToLocalInput(m.arrivedAt) : nowLocalInput(), broughtBy: m?.broughtBy ?? "RELATIVE",
    broughtByName: m?.broughtByName ?? "", broughtByPhone: m?.broughtByPhone ?? "", caseType: m?.caseType ?? "ROAD_ACCIDENT",
    caseTypeOther: m?.caseTypeOther ?? "", incidentAt: instantToLocalInput(m?.incidentAt), incidentPlace: m?.incidentPlace ?? "",
    history: m?.history ?? "", findings: m?.findings ?? "", injuries: m?.injuries ?? [], examiningDoctorId: m?.examiningDoctorId ?? "",
    policeStation: m?.policeStation ?? "", intimationMode: m?.intimationMode ?? "", intimatedAt: instantToLocalInput(m?.intimatedAt),
    policeOfficerName: m?.policeOfficerName ?? "", policeBuckleNumber: m?.policeBuckleNumber ?? "", outcome: m?.outcome ?? "",
    outcomeAt: instantToLocalInput(m?.outcomeAt), outcomeNote: m?.outcomeNote ?? "", appointmentId: m?.appointmentId ?? "",
    admissionId: m?.admissionId ?? "",
  };
}

const blank = (s: string) => (s.trim() === "" ? null : s.trim());
const at = (s: string) => (s ? istToInstant(s) : null);

/**
 * The MLC form, for a new case and for changes. Only a doctor writes the examination findings and the injuries; for
 * anyone else that part is not shown and stays as the doctor wrote it. A signed record needs a reason for any change.
 */
export function MlcForm({ existing, canWriteFindings, startPatient, startAdmissionId, onSaved, onCancel }: {
  existing: MlcDetail | null;
  canWriteFindings: boolean;
  startPatient?: PatientSummary | null;
  startAdmissionId?: string | null;
  onSaved: (m: MlcDetail) => void;
  onCancel?: () => void;
}) {
  const [f, setF] = useState<FormState>(() => ({ ...fromDetail(existing), admissionId: existing?.admissionId ?? startAdmissionId ?? "" }));
  const [patient, setPatient] = useState<PatientSummary | null>(startPatient ?? null);
  const [unknown, setUnknown] = useState(false);
  const [u, setU] = useState({ gender: "MALE", approximateAge: "", description: "" });
  const [doctors, setDoctors] = useState<Doctor[]>([]);
  const [stays, setStays] = useState<AdmissionSummary[]>([]);
  const [visits, setVisits] = useState<Appointment[]>([]);
  const [reason, setReason] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [fields, setFields] = useState<Record<string, string>>({});
  const [busy, setBusy] = useState(false);
  const signed = existing?.status === "SIGNED";
  const patientId = existing?.patientId ?? patient?.id ?? null;
  const set = <K extends keyof FormState>(k: K, v: FormState[K]) => setF((x) => ({ ...x, [k]: v }));

  useEffect(() => { api<Doctor[]>("/doctors").then((d) => setDoctors(d.filter((x) => x.active))).catch(() => setDoctors([])); }, []);
  useEffect(() => { if (startPatient) setPatient(startPatient); }, [startPatient]);
  useEffect(() => {
    if (!patientId) { setStays([]); setVisits([]); return; }
    api<AdmissionSummary[]>(`/ipd/admissions?patientId=${patientId}`).then(setStays).catch(() => setStays([]));
    api<Appointment[]>(`/appointments?patientId=${patientId}`).then((v) => setVisits(v.filter((x) => x.status !== "CANCELLED").slice(0, 8))).catch(() => setVisits([]));
  }, [patientId]);

  function setInjury(i: number, patch: Partial<MlcInjury>) {
    set("injuries", f.injuries.map((x, j) => (j === i ? { ...x, ...patch } : x)));
  }

  async function submit(e: FormEvent) {
    e.preventDefault();
    setError(null);
    setFields({});
    if (!existing && !unknown && !patient) { setError("Choose the patient, or register an unknown patient."); return; }
    setBusy(true);
    const body = {
      patientId: existing ? existing.patientId : unknown ? null : patient?.id,
      unknownPatient: !existing && unknown ? { gender: u.gender, approximateAge: Number(u.approximateAge), description: blank(u.description) } : null,
      appointmentId: blank(f.appointmentId), admissionId: blank(f.admissionId), arrivedAt: at(f.arrivedAt), broughtBy: f.broughtBy,
      broughtByName: blank(f.broughtByName), broughtByPhone: f.broughtByPhone.replace(/\D/g, ""), caseType: f.caseType,
      caseTypeOther: blank(f.caseTypeOther), incidentAt: at(f.incidentAt), incidentPlace: blank(f.incidentPlace), history: blank(f.history),
      findings: canWriteFindings ? blank(f.findings) : null,
      injuries: canWriteFindings ? f.injuries.filter((i) => i.site.trim()).map((i) => ({ ...i, size: i.size || null, notes: i.notes || null })) : null,
      examiningDoctorId: blank(f.examiningDoctorId), policeStation: blank(f.policeStation), intimationMode: f.intimationMode,
      intimatedAt: at(f.intimatedAt), policeOfficerName: blank(f.policeOfficerName), policeBuckleNumber: blank(f.policeBuckleNumber),
      outcome: f.outcome, outcomeAt: at(f.outcomeAt), outcomeNote: blank(f.outcomeNote), amendmentReason: signed ? reason : null,
    };
    try {
      const saved = await api<MlcDetail>(existing ? `/mlc/${existing.id}` : "/mlc", { method: existing ? "PUT" : "POST", body: JSON.stringify(body) });
      onSaved(saved);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not save the MLC");
      if (err instanceof ApiError) setFields(err.fields ?? {});
      window.scrollTo({ top: 0, behavior: "smooth" });
    }
    setBusy(false);
  }

  return (
    <form onSubmit={submit} className="space-y-5">
      <ErrorBanner message={error} />
      {!existing && (
        <section className="card space-y-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2 className="font-semibold">Patient</h2>
            <label className="flex items-center gap-2 text-sm">
              <input type="checkbox" checked={unknown} onChange={(e) => { setUnknown(e.target.checked); if (e.target.checked) setPatient(null); }} />
              Patient not known: register with a placeholder name
            </label>
          </div>
          {unknown ? (
            <div className="grid gap-3 sm:grid-cols-3">
              <Field label="Sex">
                <select className="input" value={u.gender} onChange={(e) => setU({ ...u, gender: e.target.value })}>
                  <option value="MALE">Male</option><option value="FEMALE">Female</option><option value="OTHER">Other</option>
                </select>
              </Field>
              <Field label="Age, about (years)">
                <input className="input" required inputMode="numeric" value={u.approximateAge} onChange={(e) => setU({ ...u, approximateAge: e.target.value.replace(/\D/g, "").slice(0, 3) })} />
              </Field>
              <Field label="Identification marks" className="sm:col-span-3" hint="Moles, scars, tattoos, clothes, anything found with the patient">
                <input className="input" maxLength={500} value={u.description} onChange={(e) => setU({ ...u, description: e.target.value })} />
              </Field>
              <p className="text-xs text-slate-500 sm:col-span-3">The patient is registered as &ldquo;Unknown male (MLC number)&rdquo;. Correct the name and mobile number on the patient&apos;s record once someone identifies the patient.</p>
            </div>
          ) : (
            <PatientPicker value={patient} onChange={setPatient} hint="Register the patient first if new, or tick the box for an unknown patient." />
          )}
        </section>
      )}

      <section className="card space-y-3">
        <h2 className="font-semibold">Arrival</h2>
        <div className="grid gap-3 sm:grid-cols-3">
          <Field label="Date and time of arrival" error={fields.arrivedAt}>
            <input type="datetime-local" className="input" required value={f.arrivedAt} onChange={(e) => set("arrivedAt", e.target.value)} />
          </Field>
          <Field label="Brought by">
            <select className="input" value={f.broughtBy} onChange={(e) => set("broughtBy", e.target.value)}>
              {Object.entries(broughtByLabel).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
            </select>
          </Field>
          <Field label="Type of case">
            <select className="input" value={f.caseType} onChange={(e) => set("caseType", e.target.value)}>
              {Object.entries(mlcTypeLabel).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
            </select>
          </Field>
          {f.broughtBy !== "SELF" && (
            <>
              <Field label="Name of the person who brought the patient" className="sm:col-span-2" hint="With relationship, or the police officer's or ambulance's name">
                <input className="input" maxLength={150} value={f.broughtByName} onChange={(e) => set("broughtByName", e.target.value)} />
              </Field>
              <Field label="Their mobile number" error={fields.broughtByPhone}>
                <input className="input" inputMode="tel" maxLength={14} value={f.broughtByPhone} onChange={(e) => set("broughtByPhone", e.target.value)} />
              </Field>
            </>
          )}
          {f.caseType === "OTHER" && (
            <Field label="What kind of case" className="sm:col-span-3">
              <input className="input" required maxLength={150} value={f.caseTypeOther} onChange={(e) => set("caseTypeOther", e.target.value)} />
            </Field>
          )}
          <Field label="When it happened (if known)">
            <input type="datetime-local" className="input" value={f.incidentAt} onChange={(e) => set("incidentAt", e.target.value)} />
          </Field>
          <Field label="Where it happened" className="sm:col-span-2">
            <input className="input" maxLength={200} value={f.incidentPlace} onChange={(e) => set("incidentPlace", e.target.value)} placeholder="For example: Chopda–Yawal road near Lasur" />
          </Field>
          <Field label="History as told" className="sm:col-span-3" hint="In the words of the patient or the person who brought them. Write who said it.">
            <textarea className="input min-h-20" maxLength={3000} value={f.history} onChange={(e) => set("history", e.target.value)} />
          </Field>
          {(stays.length > 0 || visits.length > 0) && (
            <>
              <Field label="Admission">
                <select className="input" value={f.admissionId} onChange={(e) => set("admissionId", e.target.value)}>
                  <option value="">Not linked</option>
                  {stays.map((s) => <option key={s.id} value={s.id}>{s.admissionNumber}, {s.status === "ADMITTED" ? `bed ${s.bedCode}, now` : formatShortDateTime(s.admittedAt)}</option>)}
                </select>
              </Field>
              <Field label="OPD visit" className="sm:col-span-2">
                <select className="input" value={f.appointmentId} onChange={(e) => set("appointmentId", e.target.value)}>
                  <option value="">Not linked</option>
                  {visits.map((v) => <option key={v.id} value={v.id}>{formatDate(v.date)}, {v.doctorName}{v.tokenNumber ? `, token ${v.tokenNumber}` : ""}</option>)}
                </select>
              </Field>
            </>
          )}
        </div>
      </section>

      <section className="card space-y-3">
        <h2 className="font-semibold">Examination</h2>
        <Field label="Examining doctor" hint={signed ? "The doctor who signed cannot be changed." : "The doctor who examines the patient signs the MLC."}>
          <select className="input sm:max-w-md" value={f.examiningDoctorId} disabled={signed} onChange={(e) => set("examiningDoctorId", e.target.value)}>
            <option value="">{canWriteFindings ? "Me" : "Choose later"}</option>
            {doctors.map((d) => <option key={d.id} value={d.id}>{d.fullName}, {d.departmentName}</option>)}
          </select>
        </Field>
        {canWriteFindings ? (
          <>
            <Field label="Findings on examination" hint="Consciousness, pulse, BP, smell of alcohol, clothes, anything handed to the police">
              <textarea className="input min-h-24" maxLength={6000} value={f.findings} onChange={(e) => set("findings", e.target.value)} />
            </Field>
            <div>
              <p className="mb-2 text-sm font-medium">Injuries</p>
              {f.injuries.length === 0 && <p className="mb-2 text-sm text-slate-500">No injuries written. Add each injury with its site, size and nature.</p>}
              <ul className="space-y-2">
                {f.injuries.map((inj, i) => (
                  <li key={i} className="grid gap-2 rounded-md border border-rule p-3 sm:grid-cols-[1.4fr_0.8fr_1fr_1.6fr_auto]">
                    <input className="input" aria-label="Site" placeholder="Site, e.g. right forehead" maxLength={120} value={inj.site} onChange={(e) => setInjury(i, { site: e.target.value })} />
                    <input className="input" aria-label="Size" placeholder="Size, e.g. 3 x 1 cm" maxLength={60} value={inj.size ?? ""} onChange={(e) => setInjury(i, { size: e.target.value })} />
                    <select className="input" aria-label="Nature" value={inj.nature} onChange={(e) => setInjury(i, { nature: e.target.value })}>
                      {Object.entries(injuryNatureLabel).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
                    </select>
                    <input className="input" aria-label="Notes" placeholder="Notes: depth, colour, bone deep, sutured" maxLength={300} value={inj.notes ?? ""} onChange={(e) => setInjury(i, { notes: e.target.value })} />
                    <button type="button" className="btn-secondary px-3" aria-label={`Remove injury ${i + 1}`} onClick={() => set("injuries", f.injuries.filter((_, j) => j !== i))}><Trash2 className="h-4 w-4" aria-hidden /></button>
                  </li>
                ))}
              </ul>
              {f.injuries.length < 40 && (
                <button type="button" className="btn-secondary mt-2" onClick={() => set("injuries", [...f.injuries, { site: "", size: "", nature: "ABRASION", notes: "" }])}>
                  <Plus className="h-4 w-4" aria-hidden />Add injury
                </button>
              )}
            </div>
          </>
        ) : (
          <p className="text-sm text-slate-500">The examining doctor writes the findings and the injuries.</p>
        )}
      </section>

      <section className="card space-y-3">
        <h2 className="font-semibold">Police intimation</h2>
        <div className="grid gap-3 sm:grid-cols-3">
          <Field label="Police station informed" className="sm:col-span-2">
            <input className="input" maxLength={150} list="police-stations" value={f.policeStation} onChange={(e) => set("policeStation", e.target.value)} />
            <datalist id="police-stations">
              {["Chopda City Police Station", "Chopda Rural Police Station", "Adavad Police Station", "Yawal Police Station"].map((p) => <option key={p} value={p} />)}
            </datalist>
          </Field>
          <Field label="How">
            <select className="input" value={f.intimationMode} onChange={(e) => set("intimationMode", e.target.value)}>
              <option value="">Not yet informed</option>
              {Object.entries(intimationModeLabel).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
            </select>
          </Field>
          <Field label="Date and time informed">
            <input type="datetime-local" className="input" value={f.intimatedAt} onChange={(e) => set("intimatedAt", e.target.value)} />
          </Field>
          <Field label="Police officer's name">
            <input className="input" maxLength={150} value={f.policeOfficerName} onChange={(e) => set("policeOfficerName", e.target.value)} placeholder="With rank, e.g. HC" />
          </Field>
          <Field label="Buckle number">
            <input className="input" maxLength={30} value={f.policeBuckleNumber} onChange={(e) => set("policeBuckleNumber", e.target.value)} />
          </Field>
        </div>
      </section>

      <section className="card space-y-3">
        <h2 className="font-semibold">Outcome</h2>
        <div className="grid gap-3 sm:grid-cols-3">
          <Field label="Outcome">
            <select className="input" value={f.outcome} onChange={(e) => set("outcome", e.target.value)}>
              <option value="">Still in casualty</option>
              {Object.entries(mlcOutcomeLabel).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
            </select>
          </Field>
          <Field label="Date and time">
            <input type="datetime-local" className="input" value={f.outcomeAt} disabled={!f.outcome} onChange={(e) => set("outcomeAt", e.target.value)} />
          </Field>
          <Field label={f.outcome === "REFERRED" ? "Referred to" : "Note"}>
            <input className="input" maxLength={300} value={f.outcomeNote} disabled={!f.outcome} required={f.outcome === "REFERRED"} onChange={(e) => set("outcomeNote", e.target.value)} />
          </Field>
        </div>
      </section>

      {signed && (
        <section className="card space-y-2 border-marigold-200 bg-marigold-50">
          <Field label="Reason for the amendment" hint="This MLC is signed. The version before this change is kept with your name and the reason.">
            <input className="input" required maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} />
          </Field>
        </section>
      )}

      <div className="flex flex-wrap gap-2">
        <button className="btn-primary" disabled={busy || (signed && !reason.trim())}>{existing ? (signed ? "Save amendment" : "Save changes") : "Register MLC"}</button>
        {onCancel && <button type="button" className="btn-secondary" onClick={onCancel}>Cancel</button>}
      </div>
    </form>
  );
}
