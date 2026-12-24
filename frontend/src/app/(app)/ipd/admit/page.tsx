"use client";

import { useRouter, useSearchParams } from "next/navigation";
import { FormEvent, Suspense, useEffect, useMemo, useState } from "react";
import { emptyPayer, payerBody, PayerFields, type PayerForm } from "@/components/PayerFields";
import { ErrorBanner, Field, Loading, PageHeader } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { ageGender, formatRupees, newIdempotencyKey } from "@/lib/format";
import type { AdmissionDetail, BedBoard, Doctor, PatientDetail, PatientSummary } from "@/lib/types";

export default function AdmitPage() {
  return <Suspense fallback={<Loading />}><AdmitForm /></Suspense>;
}

function AdmitForm() {
  const router = useRouter();
  const params = useSearchParams();
  const [board, setBoard] = useState<BedBoard | null>(null);
  const [doctors, setDoctors] = useState<Doctor[]>([]);
  const [patient, setPatient] = useState<PatientSummary | null>(null);
  const [q, setQ] = useState("");
  const [matches, setMatches] = useState<PatientSummary[]>([]);
  const [bedId, setBedId] = useState(params.get("bedId") ?? "");
  const [doctorId, setDoctorId] = useState("");
  const [reason, setReason] = useState("");
  const [diagnosis, setDiagnosis] = useState("");
  const [attendantName, setAttendantName] = useState("");
  const [attendantPhone, setAttendantPhone] = useState("");
  const [deposit, setDeposit] = useState("");
  const [mode, setMode] = useState("UPI");
  const [reference, setReference] = useState("");
  const [payer, setPayer] = useState<PayerForm>(emptyPayer);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [key] = useState(newIdempotencyKey);

  useEffect(() => {
    api<BedBoard>("/ipd/board").then(setBoard).catch(() => setError("Could not load the beds"));
    api<Doctor[]>("/doctors").then((d) => setDoctors(d.filter((x) => x.active))).catch(() => undefined);
    const pid = params.get("patientId");
    if (pid) {
      api<PatientDetail>(`/patients/${pid}`).then((p) => setPatient({
        id: p.id, uhid: p.uhid, fullName: p.fullName, gender: p.gender, age: p.age, phone: p.phone, city: p.city,
      } as PatientSummary)).catch(() => undefined);
    }
  }, [params]);

  useEffect(() => {
    if (q.trim().length < 2) { setMatches([]); return; }
    const t = setTimeout(() => api<PatientSummary[]>(`/patients?q=${encodeURIComponent(q.trim())}`).then((r) => setMatches(r.slice(0, 6))).catch(() => setMatches([])), 200);
    return () => clearTimeout(t);
  }, [q]);

  const freeBeds = useMemo(() => board?.wards.map((w) => ({ ward: w, beds: w.beds.filter((b) => b.status === "FREE") }))
    .filter((g) => g.beds.length > 0) ?? [], [board]);
  const chosenWard = board?.wards.find((w) => w.beds.some((b) => b.bedId === bedId));

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!patient) { setError("Choose the patient first"); return; }
    setBusy(true);
    setError(null);
    setErrors({});
    try {
      const body = {
        patientId: patient.id, doctorId, bedId, reason, provisionalDiagnosis: diagnosis || null,
        attendantName: attendantName || null, attendantPhone: attendantPhone || null,
        deposit: deposit ? { amount: Number(deposit), mode, reference: reference || null, idempotencyKey: key } : null,
        payer: payer.payerType === "SELF" ? null : payerBody(payer),
      };
      const created = await api<AdmissionDetail>("/ipd/admissions", { method: "POST", body: JSON.stringify(body) });
      router.push(`/ipd/${created.admission.id}?admitted=1`);
    } catch (err) {
      if (err instanceof ApiError) { setError(err.message); setErrors(err.fields ?? {}); }
      setBusy(false);
      window.scrollTo({ top: 0, behavior: "smooth" });
    }
  }

  return (
    <div className="max-w-4xl">
      <PageHeader title="Admit a patient" subtitle="Choose the patient, the treating doctor and a free bed." />
      <ErrorBanner message={error} />
      <form onSubmit={submit} className="space-y-5">
        <section className="card space-y-4">
          <h2 className="font-semibold">Patient</h2>
          {patient ? (
            <div className="flex items-center justify-between rounded-md border border-rule bg-paper px-4 py-3">
              <div>
                <p className="font-medium">{patient.fullName}</p>
                <p className="text-sm text-slate-500">{patient.uhid} · {ageGender(patient.age, patient.gender)} · {patient.phone}</p>
              </div>
              <button type="button" className="text-sm text-brand-600 hover:underline" onClick={() => setPatient(null)}>Change</button>
            </div>
          ) : (
            <div>
              <input className="input" placeholder="Search by UHID, mobile or name" value={q} onChange={(e) => setQ(e.target.value)} autoFocus />
              {matches.length > 0 && (
                <ul className="mt-2 divide-y divide-rule rounded-md border border-rule">
                  {matches.map((m) => (
                    <li key={m.id}>
                      <button type="button" onClick={() => { setPatient(m); setQ(""); setMatches([]); }}
                              className="flex w-full items-center justify-between px-3 py-2 text-left text-sm hover:bg-paper">
                        <span className="font-medium">{m.fullName} <span className="font-normal text-slate-500">{ageGender(m.age, m.gender)}</span></span>
                        <span className="text-xs text-slate-500">{m.uhid} · {m.phone}</span>
                      </button>
                    </li>
                  ))}
                </ul>
              )}
              <p className="mt-2 text-xs text-slate-500">New patient? Register them first from Patients, then come back.</p>
            </div>
          )}
        </section>

        <section className="card grid gap-4 sm:grid-cols-2">
          <h2 className="font-semibold sm:col-span-2">Admission</h2>
          <Field label="Treating doctor" error={errors.doctorId}>
            <select className="input" required value={doctorId} onChange={(e) => setDoctorId(e.target.value)}>
              <option value="">Choose…</option>
              {doctors.map((d) => <option key={d.id} value={d.id}>{d.fullName} — {d.departmentName}</option>)}
            </select>
          </Field>
          <Field label="Bed" error={errors.bedId} hint={chosenWard ? `${chosenWard.name}, ${formatRupees(chosenWard.dailyRate)} a day` : undefined}>
            <select className="input" required value={bedId} onChange={(e) => setBedId(e.target.value)}>
              <option value="">Choose a free bed…</option>
              {freeBeds.map((g) => (
                <optgroup key={g.ward.wardId} label={`${g.ward.name} (${formatRupees(g.ward.dailyRate)}/day)`}>
                  {g.beds.map((b) => <option key={b.bedId} value={b.bedId}>{b.code}</option>)}
                </optgroup>
              ))}
            </select>
          </Field>
          <Field label="Reason for admission" error={errors.reason} className="sm:col-span-2">
            <input className="input" required maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)}
                   placeholder="For example: high fever with low platelets" />
          </Field>
          <Field label="Provisional diagnosis" error={errors.provisionalDiagnosis} className="sm:col-span-2">
            <input className="input" maxLength={300} value={diagnosis} onChange={(e) => setDiagnosis(e.target.value)} />
          </Field>
          <Field label="Attendant's name" error={errors.attendantName}>
            <input className="input" maxLength={150} value={attendantName} onChange={(e) => setAttendantName(e.target.value)} placeholder="Name and relation" />
          </Field>
          <Field label="Attendant's mobile" error={errors.attendantPhone}>
            <input className="input" inputMode="numeric" maxLength={10} value={attendantPhone} onChange={(e) => setAttendantPhone(e.target.value.replace(/\D/g, ""))} />
          </Field>
        </section>

        <section className="card space-y-4">
          <h2 className="font-semibold">Payment by</h2>
          <PayerFields value={payer} onChange={setPayer} errors={errors} />
        </section>

        <section className="card grid gap-4 sm:grid-cols-3">
          <div className="sm:col-span-3">
            <h2 className="font-semibold">Advance deposit</h2>
            <p className="text-sm text-slate-500">Optional. It is adjusted against the final bill at discharge.</p>
          </div>
          <Field label="Amount (₹)" error={errors["deposit.amount"]}>
            <input className="input" inputMode="decimal" value={deposit} onChange={(e) => setDeposit(e.target.value.replace(/[^\d.]/g, ""))} placeholder="5000" />
          </Field>
          <Field label="Paid by">
            <select className="input" value={mode} onChange={(e) => setMode(e.target.value)}>
              <option value="UPI">UPI</option><option value="CASH">Cash</option><option value="CARD">Card</option>
            </select>
          </Field>
          <Field label="Reference" hint="UPI or card reference, if any">
            <input className="input" maxLength={100} value={reference} onChange={(e) => setReference(e.target.value)} />
          </Field>
        </section>

        <div className="flex gap-2">
          <button className="btn-primary" disabled={busy}>{busy ? "Admitting…" : "Admit patient"}</button>
          <button type="button" className="btn-secondary" onClick={() => router.back()}>Cancel</button>
        </div>
      </form>
    </div>
  );
}
