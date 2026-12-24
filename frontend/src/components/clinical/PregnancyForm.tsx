"use client";

import { FormEvent, useEffect, useState } from "react";
import { PatientPicker } from "@/components/clinical/PatientPicker";
import { ErrorBanner, Field } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { eddNaegele, gaDays, gaText } from "@/lib/clinical";
import { formatDate, todayIST } from "@/lib/format";
import type { Doctor, PatientSummary, PregnancyDetail } from "@/lib/types";

const COMMON_RISKS = ["Previous LSCS", "Hypertension", "Diabetes / GDM", "Anaemia", "Twins", "Rh negative", "Thyroid disorder",
  "Previous stillbirth or abortions", "Short stature"];
const BLOOD_GROUPS = ["A+", "A-", "B+", "B-", "O+", "O-", "AB+", "AB-"];

/** Registers a pregnancy, or corrects the booking details of one (with a reason). */
export function PregnancyForm({ existing, onSaved, onCancel }: {
  existing?: PregnancyDetail;
  onSaved: (d: PregnancyDetail) => void;
  onCancel: () => void;
}) {
  const [patient, setPatient] = useState<PatientSummary | null>(null);
  const [doctors, setDoctors] = useState<Doctor[]>([]);
  const e = existing;
  const [f, setF] = useState({
    lmp: e?.pregnancy.lmp ?? "", eddByUsg: e?.pregnancy.eddByUsg ?? "", usgDate: e?.usgDate ?? "",
    gravida: String(e?.gravida ?? 1), para: String(e?.para ?? 0), abortions: String(e?.abortions ?? 0), living: String(e?.living ?? 0),
    bloodGroup: e?.bloodGroup ?? "", riskFactors: e?.riskFactors ?? "", doctorId: e?.doctorId ?? "", correctionReason: "",
  });
  const [error, setError] = useState<string | null>(null);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [busy, setBusy] = useState(false);
  const set = (k: keyof typeof f, v: string) => setF((x) => ({ ...x, [k]: v }));
  useEffect(() => {
    api<Doctor[]>("/doctors").then((d) => {
      const obg = d.filter((x) => x.active && x.departmentName.startsWith("Obstetrics"));
      setDoctors(obg);
      if (!e && obg.length === 1) setF((x) => ({ ...x, doctorId: obg[0].id }));
    }).catch(() => undefined);
  }, [e]);

  const today = todayIST();
  const edd = f.lmp ? eddNaegele(f.lmp) : null;
  const ga = f.lmp ? gaDays(f.lmp, f.eddByUsg || null, today) : null;
  const risks = f.riskFactors.split(/;\s*/).filter(Boolean);
  function toggleRisk(r: string) {
    const next = risks.includes(r) ? risks.filter((x) => x !== r) : [...risks, r];
    set("riskFactors", next.join("; "));
  }

  async function submit(ev: FormEvent) {
    ev.preventDefault();
    if (!e && !patient) { setError("Choose the mother first"); return; }
    setBusy(true); setError(null); setErrors({});
    const n = (s: string) => Number(s || 0);
    const body = {
      patientId: e ? e.pregnancy.patientId : patient!.id, doctorId: f.doctorId || null, lmp: f.lmp,
      eddByUsg: f.eddByUsg || null, usgDate: f.eddByUsg ? f.usgDate || null : null, gravida: n(f.gravida), para: n(f.para),
      abortions: n(f.abortions), living: n(f.living), bloodGroup: f.bloodGroup || null, riskFactors: f.riskFactors || null,
      correctionReason: e ? f.correctionReason || null : null,
    };
    try {
      const saved = await api<PregnancyDetail>(e ? `/maternity/pregnancies/${e.pregnancy.id}` : "/maternity/pregnancies",
        { method: e ? "PUT" : "POST", body: JSON.stringify(body) });
      onSaved(saved);
    } catch (err) {
      if (err instanceof ApiError) { setError(err.message); setErrors(err.fields ?? {}); } else setError("Could not save");
    }
    setBusy(false);
  }

  return (
    <form onSubmit={submit} className="space-y-4">
      <ErrorBanner message={error} />
      {!e && <PatientPicker value={patient} onChange={setPatient} filter={(p) => p.gender === "FEMALE"} hint="Only female patients are listed. Register her at reception first if she is new." />}
      <div className="grid gap-4 sm:grid-cols-4">
        <Field label="LMP (first day of last period)" error={errors.lmp}>
          <input type="date" className="input" required max={today} value={f.lmp} onChange={(x) => set("lmp", x.target.value)} />
        </Field>
        <div className="sm:col-span-3 flex items-end">
          {edd && (
            <p className="rounded-md bg-paper px-3 py-2 text-sm">
              EDD by LMP (Naegele): <b>{formatDate(edd)}</b> · today <b>{ga !== null ? gaText(ga) : ""}</b>{f.eddByUsg ? " by scan" : ""}
            </p>
          )}
        </div>
        <Field label="EDD corrected by scan" error={errors.eddByUsg} hint="Leave empty if there is no dating scan">
          <input type="date" className="input" value={f.eddByUsg} onChange={(x) => set("eddByUsg", x.target.value)} />
        </Field>
        <Field label="Date of that scan" error={errors.usgDate}>
          <input type="date" className="input" max={today} disabled={!f.eddByUsg} value={f.usgDate} onChange={(x) => set("usgDate", x.target.value)} />
        </Field>
        <Field label="Blood group" error={errors.bloodGroup}>
          <select className="input" value={f.bloodGroup} onChange={(x) => set("bloodGroup", x.target.value)}>
            <option value="">Not known</option>{BLOOD_GROUPS.map((b) => <option key={b}>{b}</option>)}
          </select>
        </Field>
        <Field label="Doctor" error={errors.doctorId}>
          <select className="input" value={f.doctorId} onChange={(x) => set("doctorId", x.target.value)}>
            <option value="">Choose…</option>{doctors.map((d) => <option key={d.id} value={d.id}>{d.fullName}</option>)}
          </select>
        </Field>
      </div>
      <div className="grid grid-cols-4 gap-4 sm:w-2/3">
        {([["gravida", "Gravida", "Pregnancies, including this one"], ["para", "Para", "Births after 28 weeks"], ["abortions", "Abortions", "Lost before 28 weeks"], ["living", "Living", "Children alive now"]] as const).map(([k, label, hint]) => (
          <Field key={k} label={label} hint={hint} error={errors[k]}>
            <input className="input" inputMode="numeric" required value={f[k]} onChange={(x) => set(k, x.target.value.replace(/\D/g, ""))} />
          </Field>
        ))}
      </div>
      <Field label="Risk factors" error={errors.riskFactors}>
        <div className="mb-2 flex flex-wrap gap-1.5">
          {COMMON_RISKS.map((r) => (
            <button key={r} type="button" onClick={() => toggleRisk(r)}
                    className={`rounded-full border px-3 py-1 text-xs ${risks.includes(r) ? "border-red-600 bg-red-50 text-red-700" : "border-rule bg-white hover:border-red-300"}`}>{r}</button>
          ))}
        </div>
        <input className="input" maxLength={1000} value={f.riskFactors} onChange={(x) => set("riskFactors", x.target.value)} placeholder="Anything else, separated by semicolons" />
      </Field>
      {e && (
        <Field label="Reason for the change" error={errors.correctionReason} hint="Needed once visits are recorded or the dating changes. The earlier details are kept.">
          <input className="input" maxLength={500} value={f.correctionReason} onChange={(x) => set("correctionReason", x.target.value)} placeholder="For example: dating scan at 12 weeks" />
        </Field>
      )}
      <div className="flex gap-2">
        <button className="btn-primary" disabled={busy}>{busy ? "Saving…" : e ? "Save changes" : "Register pregnancy"}</button>
        <button type="button" className="btn-secondary" onClick={onCancel}>Cancel</button>
      </div>
    </form>
  );
}
