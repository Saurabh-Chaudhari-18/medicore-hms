"use client";

import { useRouter, useSearchParams } from "next/navigation";
import { FormEvent, Suspense, useEffect, useMemo, useState } from "react";
import { PatientPicker } from "@/components/clinical/PatientPicker";
import { ErrorBanner, Field, Loading, PageHeader } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { anaesthesiaLabel } from "@/lib/clinical";
import { formatRupees, todayIST } from "@/lib/format";
import type { AdmissionDetail, Doctor, OtProcedure, OtRoom, PatientDetail, PatientSummary, SurgeryDetail } from "@/lib/types";

export default function BookSurgeryPage() {
  return <Suspense fallback={<Loading />}><BookForm /></Suspense>;
}

function BookForm() {
  const router = useRouter();
  const params = useSearchParams();
  const editId = params.get("edit");
  const [rooms, setRooms] = useState<OtRoom[]>([]);
  const [procedures, setProcedures] = useState<OtProcedure[]>([]);
  const [doctors, setDoctors] = useState<Doctor[]>([]);
  const [patient, setPatient] = useState<PatientSummary | null>(null);
  const [f, setF] = useState({
    otRoomId: "", procedureId: "", plannedProcedure: "", scheduledDate: params.get("date") ?? todayIST(), startTime: "10:00",
    expectedMinutes: "", surgeonId: "", assistantName: "", anaesthetistName: "", anaesthesiaType: "SPINAL",
    priority: "ELECTIVE", preOpDiagnosis: "",
  });
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const set = (k: keyof typeof f, v: string) => setF((x) => ({ ...x, [k]: v }));

  useEffect(() => {
    api<OtRoom[]>("/ot/rooms").then((r) => { setRooms(r); setF((x) => (x.otRoomId ? x : { ...x, otRoomId: r[0]?.id ?? "" })); }).catch(() => undefined);
    api<OtProcedure[]>("/ot/procedures").then(setProcedures).catch(() => undefined);
    api<Doctor[]>("/doctors").then((d) => setDoctors(d.filter((x) => x.active))).catch(() => undefined);
    const pid = params.get("patientId");
    const aid = params.get("admissionId");
    if (aid && !editId) {
      api<AdmissionDetail>(`/ipd/admissions/${aid}`).then((a) => setPatient({
        id: a.admission.patientId, uhid: a.admission.uhid, fullName: a.admission.patientName, gender: a.admission.gender,
        age: a.admission.age, phone: a.patientPhone,
      } as PatientSummary)).catch(() => undefined);
    } else if (pid && !editId) {
      api<PatientDetail>(`/patients/${pid}`).then((p) => setPatient({
        id: p.id, uhid: p.uhid, fullName: p.fullName, gender: p.gender, age: p.age, phone: p.phone, city: p.city,
      } as PatientSummary)).catch(() => undefined);
    }
    if (editId) {
      api<SurgeryDetail>(`/ot/surgeries/${editId}`).then((d) => {
        const s = d.surgery;
        setPatient({ id: s.patientId, uhid: s.uhid, fullName: s.patientName, gender: s.gender, age: s.age } as PatientSummary);
        setF({
          otRoomId: s.otRoomId, procedureId: s.procedureId, plannedProcedure: s.plannedProcedure, scheduledDate: s.scheduledDate,
          startTime: s.startTime.slice(0, 5), expectedMinutes: String(s.expectedMinutes), surgeonId: s.surgeonId,
          assistantName: s.assistantName ?? "", anaesthetistName: s.anaesthetistName ?? "", anaesthesiaType: s.anaesthesiaType,
          priority: s.priority, preOpDiagnosis: d.preOpDiagnosis ?? "",
        });
      }).catch(() => setError("Could not load the booking"));
    }
  }, [params, editId]);

  const bySpeciality = useMemo(() => {
    const groups = new Map<string, OtProcedure[]>();
    procedures.forEach((p) => groups.set(p.speciality, [...(groups.get(p.speciality) ?? []), p]));
    return [...groups.entries()];
  }, [procedures]);
  const chosen = procedures.find((p) => p.id === f.procedureId);

  function pickProcedure(id: string) {
    const p = procedures.find((x) => x.id === id);
    setF((x) => ({
      ...x, procedureId: id,
      plannedProcedure: !x.plannedProcedure || procedures.some((q) => q.name === x.plannedProcedure) ? p?.name ?? "" : x.plannedProcedure,
      expectedMinutes: p ? String(p.typicalMinutes) : x.expectedMinutes,
    }));
  }

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!patient) { setError("Choose the patient first"); return; }
    setBusy(true); setError(null); setErrors({});
    try {
      const body = {
        patientId: patient.id, admissionId: params.get("admissionId") || null, ...f,
        expectedMinutes: f.expectedMinutes ? Number(f.expectedMinutes) : null,
        assistantName: f.assistantName || null, anaesthetistName: f.anaesthetistName || null, preOpDiagnosis: f.preOpDiagnosis || null,
      };
      const saved = await api<SurgeryDetail>(editId ? `/ot/surgeries/${editId}` : "/ot/surgeries",
        { method: editId ? "PUT" : "POST", body: JSON.stringify(body) });
      router.push(`/ot/${saved.surgery.id}${editId ? "" : "?booked=1"}`);
    } catch (err) {
      if (err instanceof ApiError) { setError(err.message); setErrors(err.fields ?? {}); }
      setBusy(false);
      window.scrollTo({ top: 0, behavior: "smooth" });
    }
  }

  return (
    <div className="max-w-4xl">
      <PageHeader title={editId ? "Change surgery booking" : "Book a surgery"}
                  subtitle="An inpatient's surgery is linked to the current admission, so the theatre charge goes on the bill." />
      <ErrorBanner message={error} />
      <form onSubmit={submit} className="space-y-5">
        <section className="card space-y-4">
          <h2 className="font-semibold">Patient</h2>
          {editId ? (
            <p className="text-sm">{patient?.fullName} <span className="text-slate-500">· {patient?.uhid}</span></p>
          ) : <PatientPicker value={patient} onChange={setPatient} hint="Admit the patient first if they will stay after the surgery." />}
        </section>

        <section className="card grid gap-4 sm:grid-cols-2">
          <h2 className="font-semibold sm:col-span-2">Operation</h2>
          <Field label="Procedure" error={errors.procedureId}
                 hint={chosen ? `Usually ${chosen.typicalMinutes} minutes · charge ${formatRupees(chosen.defaultCharge)}` : undefined}>
            <select className="input" required value={f.procedureId} onChange={(e) => pickProcedure(e.target.value)}>
              <option value="">Choose…</option>
              {bySpeciality.map(([sp, list]) => (
                <optgroup key={sp} label={sp}>{list.map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}</optgroup>
              ))}
            </select>
          </Field>
          <Field label="Planned procedure, as it goes on the list" error={errors.plannedProcedure} hint="Add the side or detail, for example: right side, with mesh">
            <input className="input" maxLength={200} value={f.plannedProcedure} onChange={(e) => set("plannedProcedure", e.target.value)} />
          </Field>
          <Field label="Pre-operative diagnosis" error={errors.preOpDiagnosis} className="sm:col-span-2">
            <input className="input" maxLength={300} value={f.preOpDiagnosis} onChange={(e) => set("preOpDiagnosis", e.target.value)} />
          </Field>
          <fieldset className="sm:col-span-2">
            <legend className="mb-1 text-sm font-medium">Priority</legend>
            <div className="flex gap-4 text-sm">
              <label className="flex items-center gap-2"><input type="radio" checked={f.priority === "ELECTIVE"} onChange={() => set("priority", "ELECTIVE")} />Elective (planned)</label>
              <label className="flex items-center gap-2"><input type="radio" checked={f.priority === "EMERGENCY"} onChange={() => set("priority", "EMERGENCY")} />Emergency</label>
            </div>
          </fieldset>
        </section>

        <section className="card grid gap-4 sm:grid-cols-4">
          <h2 className="font-semibold sm:col-span-4">When and where</h2>
          <Field label="Theatre" error={errors.otRoomId}>
            <select className="input" required value={f.otRoomId} onChange={(e) => set("otRoomId", e.target.value)}>
              {rooms.map((r) => <option key={r.id} value={r.id}>{r.name}</option>)}
            </select>
          </Field>
          <Field label="Date" error={errors.scheduledDate}>
            <input type="date" className="input" required min={todayIST()} value={f.scheduledDate} onChange={(e) => set("scheduledDate", e.target.value)} />
          </Field>
          <Field label="Start time" error={errors.startTime}>
            <input type="time" className="input" required value={f.startTime} onChange={(e) => set("startTime", e.target.value)} />
          </Field>
          <Field label="Expected minutes" error={errors.expectedMinutes}>
            <input className="input" inputMode="numeric" value={f.expectedMinutes} onChange={(e) => set("expectedMinutes", e.target.value.replace(/\D/g, ""))} />
          </Field>
        </section>

        <section className="card grid gap-4 sm:grid-cols-2">
          <h2 className="font-semibold sm:col-span-2">Team and anaesthesia</h2>
          <Field label="Surgeon" error={errors.surgeonId}>
            <select className="input" required value={f.surgeonId} onChange={(e) => set("surgeonId", e.target.value)}>
              <option value="">Choose…</option>
              {doctors.map((d) => <option key={d.id} value={d.id}>{d.fullName} — {d.departmentName}</option>)}
            </select>
          </Field>
          <Field label="Assistant" error={errors.assistantName}>
            <input className="input" maxLength={150} value={f.assistantName} onChange={(e) => set("assistantName", e.target.value)} placeholder="Name" />
          </Field>
          <Field label="Anaesthetist" error={errors.anaesthetistName}>
            <input className="input" maxLength={150} value={f.anaesthetistName} onChange={(e) => set("anaesthetistName", e.target.value)} placeholder="Dr. …" />
          </Field>
          <Field label="Anaesthesia" error={errors.anaesthesiaType}>
            <select className="input" value={f.anaesthesiaType} onChange={(e) => set("anaesthesiaType", e.target.value)}>
              {Object.entries(anaesthesiaLabel).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
            </select>
          </Field>
        </section>

        <div className="flex gap-2">
          <button className="btn-primary" disabled={busy}>{busy ? "Saving…" : editId ? "Save changes" : "Book surgery"}</button>
          <button type="button" className="btn-secondary" onClick={() => router.back()}>Cancel</button>
        </div>
      </form>
    </div>
  );
}
