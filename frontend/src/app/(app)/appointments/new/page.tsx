"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { FormEvent, Suspense, useEffect, useState } from "react";
import { ErrorBanner, Field, PageHeader } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { ageGender, formatINR, todayIST } from "@/lib/format";
import type { Appointment, Doctor, PatientDetail, PatientSummary } from "@/lib/types";

export default function NewAppointmentPage() {
  return (
    <Suspense fallback={null}>
      <NewAppointmentForm />
    </Suspense>
  );
}

function NewAppointmentForm() {
  const router = useRouter();
  const params = useSearchParams();
  const [patient, setPatient] = useState<PatientSummary | null>(null);
  const [query, setQuery] = useState("");
  const [matches, setMatches] = useState<PatientSummary[]>([]);
  const [doctors, setDoctors] = useState<Doctor[]>([]);
  const [doctorId, setDoctorId] = useState("");
  const [walkIn, setWalkIn] = useState(true);
  const [date, setDate] = useState(todayIST());
  const [time, setTime] = useState("");
  const [notes, setNotes] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    api<Doctor[]>("/doctors").then((d) => setDoctors(d.filter((x) => x.active))).catch(() => undefined);
    const patientId = params.get("patientId");
    if (patientId) {
      api<PatientDetail>(`/patients/${patientId}`).then((p) => setPatient({
        id: p.id, uhid: p.uhid, fullName: p.fullName, gender: p.gender, dateOfBirth: p.dateOfBirth,
        age: p.age, phone: p.phone, city: p.city,
      })).catch(() => undefined);
    }
  }, [params]);

  useEffect(() => {
    if (patient || query.trim().length < 2) {
      setMatches([]);
      return;
    }
    const timer = setTimeout(() => {
      api<PatientSummary[]>(`/patients?q=${encodeURIComponent(query.trim())}`).then(setMatches).catch(() => undefined);
    }, 250);
    return () => clearTimeout(timer);
  }, [query, patient]);

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!patient) {
      setError("Choose a patient first");
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const created = await api<Appointment>("/appointments", {
        method: "POST",
        body: JSON.stringify({ patientId: patient.id, doctorId, walkIn, date: walkIn ? null : date, time: walkIn || !time ? null : time, notes }),
      });
      router.push(`/appointments?date=${created.date}&created=${created.tokenNumber ?? ""}`);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Something went wrong");
      setBusy(false);
    }
  }

  const doctor = doctors.find((d) => d.id === doctorId);

  return (
    <div className="max-w-2xl">
      <PageHeader title="New appointment or walk-in" />
      <ErrorBanner message={error} />
      <form onSubmit={submit} className="card space-y-5">
        <Field label="Patient *">
          {patient ? (
            <div className="flex items-center justify-between rounded-md border border-slate-200 bg-slate-50 px-3 py-2 text-sm">
              <span><span className="font-medium">{patient.fullName}</span> · {patient.uhid} · {ageGender(patient.age, patient.gender)} · {patient.phone}</span>
              <button type="button" className="text-brand-600 hover:underline" onClick={() => setPatient(null)}>Change</button>
            </div>
          ) : (
            <div>
              <input className="input" placeholder="Search by UHID, mobile or name" value={query}
                     onChange={(e) => setQuery(e.target.value)} />
              {matches.length > 0 && (
                <ul className="mt-1 max-h-60 overflow-y-auto rounded-md border border-slate-200 bg-white text-sm">
                  {matches.map((m) => (
                    <li key={m.id}>
                      <button type="button" className="block w-full px-3 py-2 text-left hover:bg-slate-50"
                              onClick={() => { setPatient(m); setQuery(""); }}>
                        <span className="font-medium">{m.fullName}</span> · {m.uhid} · {ageGender(m.age, m.gender)} · {m.phone}
                      </button>
                    </li>
                  ))}
                </ul>
              )}
              <p className="mt-1 text-xs text-slate-500">
                Not registered yet? <Link href="/patients/new" className="text-brand-600 hover:underline">Register the patient</Link> first.
              </p>
            </div>
          )}
        </Field>

        <Field label="Doctor *" hint={doctor ? `${doctor.opdDays ?? ""} ${doctor.opdTimings ?? ""} · New ${formatINR(doctor.feeNew)}, follow-up ${formatINR(doctor.feeFollowUp)}` : undefined}>
          <select className="input" required value={doctorId} onChange={(e) => setDoctorId(e.target.value)}>
            <option value="">Select a doctor</option>
            {doctors.map((d) => <option key={d.id} value={d.id}>{d.fullName} · {d.departmentName}</option>)}
          </select>
        </Field>

        <fieldset className="space-y-2">
          <legend className="mb-1 text-sm font-medium text-slate-700">Type</legend>
          <label className="flex items-center gap-2 text-sm">
            <input type="radio" checked={walkIn} onChange={() => setWalkIn(true)} />
            Walk-in now: the patient gets a token and joins today's queue
          </label>
          <label className="flex items-center gap-2 text-sm">
            <input type="radio" checked={!walkIn} onChange={() => setWalkIn(false)} />
            Appointment for later: check the patient in when they arrive
          </label>
        </fieldset>

        {!walkIn && (
          <div className="grid gap-4 sm:grid-cols-2">
            <Field label="Date *">
              <input type="date" className="input" required min={todayIST()} value={date} onChange={(e) => setDate(e.target.value)} />
            </Field>
            <Field label="Time">
              <input type="time" className="input" value={time} onChange={(e) => setTime(e.target.value)} />
            </Field>
          </div>
        )}

        <Field label="Note for the doctor">
          <input className="input" maxLength={300} value={notes} onChange={(e) => setNotes(e.target.value)} />
        </Field>

        <div className="flex gap-2 border-t border-slate-100 pt-4">
          <button type="submit" className="btn-primary" disabled={busy || !patient}>
            {busy ? "Saving…" : walkIn ? "Add walk-in and issue token" : "Book appointment"}
          </button>
          <Link href="/appointments" className="btn-secondary">Cancel</Link>
        </div>
      </form>
    </div>
  );
}
