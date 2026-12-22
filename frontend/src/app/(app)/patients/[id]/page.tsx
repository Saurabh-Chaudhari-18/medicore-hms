"use client";

import Link from "next/link";
import { useParams } from "next/navigation";
import { FormEvent, useCallback, useEffect, useState } from "react";
import { formFromPatient, PatientFormFields } from "@/components/PatientFormFields";
import { Badge, Empty, ErrorBanner, LinkButton, Loading, PageHeader, SuccessBanner } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { appointmentStatusLabel, formatDate, formatTime, genderLabel } from "@/lib/format";
import { useSession } from "@/lib/session";
import type { Appointment, ConsultationSummary, PatientDetail, PatientForm } from "@/lib/types";

export default function PatientPage() {
  const { id } = useParams<{ id: string }>();
  const me = useSession();
  const [patient, setPatient] = useState<PatientDetail | null>(null);
  const [visits, setVisits] = useState<Appointment[]>([]);
  const [history, setHistory] = useState<ConsultationSummary[]>([]);
  const [editing, setEditing] = useState<PatientForm | null>(null);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [error, setError] = useState<string | null>(null);
  const [saved, setSaved] = useState<string | null>(null);

  const load = useCallback(() => {
    api<PatientDetail>(`/patients/${id}`).then(setPatient).catch((err) =>
      setError(err instanceof ApiError ? err.message : "Could not load the patient"));
    api<Appointment[]>(`/appointments?patientId=${id}`).then(setVisits).catch(() => undefined);
    if (me.role === "DOCTOR") {
      api<ConsultationSummary[]>(`/consultations?patientId=${id}`).then(setHistory).catch(() => undefined);
    }
  }, [id, me.role]);

  useEffect(() => {
    load();
    if (typeof window !== "undefined" && window.location.search.includes("registered=1")) {
      setSaved("Patient registered.");
    }
  }, [load]);

  async function save(e: FormEvent) {
    e.preventDefault();
    if (!editing) return;
    setError(null);
    setErrors({});
    try {
      const updated = await api<PatientDetail>(`/patients/${id}`, { method: "PUT", body: JSON.stringify(editing) });
      setPatient(updated);
      setEditing(null);
      setSaved("Changes saved.");
    } catch (err) {
      if (err instanceof ApiError) {
        setError(err.message);
        setErrors(err.fields ?? {});
      }
    }
  }

  if (!patient) {
    return error ? <ErrorBanner message={error} /> : <Loading />;
  }
  const canEdit = me.role === "ADMIN" || me.role === "RECEPTIONIST";

  return (
    <div className="max-w-5xl">
      <PageHeader
        title={patient.fullName}
        subtitle={<><span className="font-mono">{patient.uhid}</span> · {patient.age} y, {genderLabel[patient.gender]} · {patient.phone}</>}
        actions={<>
          {canEdit && !editing && <button className="btn-secondary" onClick={() => { setEditing(formFromPatient(patient)); setSaved(null); }}>Edit details</button>}
          {canEdit && <LinkButton href={`/appointments/new?patientId=${patient.id}`} primary>Book appointment or walk-in</LinkButton>}
        </>}
      />
      <SuccessBanner message={saved} />
      <ErrorBanner message={error} />

      {patient.allergies && (
        <div className="mb-4 rounded-md border border-red-200 bg-red-50 px-4 py-2 text-sm text-red-800">
          <span className="font-semibold">Allergies:</span> {patient.allergies}
        </div>
      )}

      {editing ? (
        <form onSubmit={save} className="card space-y-6">
          <PatientFormFields form={editing} onChange={setEditing} errors={errors} />
          <div className="flex gap-2 border-t border-slate-100 pt-4">
            <button type="submit" className="btn-primary">Save changes</button>
            <button type="button" className="btn-secondary" onClick={() => setEditing(null)}>Cancel</button>
          </div>
        </form>
      ) : (
        <div className="grid gap-4 lg:grid-cols-3">
          <div className="card lg:col-span-2">
            <dl className="grid gap-x-6 gap-y-3 text-sm sm:grid-cols-2">
              <Detail label="Date of birth" value={formatDate(patient.dateOfBirth)} />
              <Detail label="Blood group" value={patient.bloodGroup} />
              <Detail label="Email" value={patient.email} />
              <Detail label="City" value={patient.city} />
              <Detail label="Address" value={patient.address} wide />
              <Detail label="Emergency contact"
                      value={patient.emergencyContactName ? `${patient.emergencyContactName}${patient.emergencyContactPhone ? ", " + patient.emergencyContactPhone : ""}` : null} />
              <Detail label="Medical history" value={patient.medicalHistory} wide />
            </dl>
          </div>
          {me.role === "DOCTOR" && (
            <div className="card">
              <h2 className="mb-2 text-sm font-semibold text-slate-700">Past consultations</h2>
              {history.length === 0 ? <p className="text-sm text-slate-500">None yet.</p> : (
                <ul className="space-y-2 text-sm">
                  {history.map((h) => (
                    <li key={h.id}>
                      <Link href={`/consultations/${h.id}`} className="text-brand-600 hover:underline">{formatDate(h.visitDate)}</Link>
                      <span className="text-slate-500"> · {h.doctorName}</span>
                      <p className="text-slate-700">{h.diagnosis ?? "—"}</p>
                    </li>
                  ))}
                </ul>
              )}
            </div>
          )}
        </div>
      )}

      <h2 className="mb-2 mt-8 text-sm font-semibold text-slate-700">Visits</h2>
      <div className="card overflow-x-auto p-0">
        {visits.length === 0 ? <Empty>No visits yet.</Empty> : (
          <table className="w-full text-left text-sm">
            <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase text-slate-500">
              <tr>
                <th className="px-4 py-2">Date</th>
                <th className="px-4 py-2">Doctor</th>
                <th className="px-4 py-2">Type</th>
                <th className="px-4 py-2">Status</th>
                <th className="px-4 py-2">Bill</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {visits.map((v) => (
                <tr key={v.id}>
                  <td className="px-4 py-2">{formatDate(v.date)} {v.time && <span className="text-slate-500">{formatTime(v.time)}</span>}</td>
                  <td className="px-4 py-2">{v.doctorName}<span className="text-slate-500"> · {v.departmentName}</span></td>
                  <td className="px-4 py-2">{v.walkIn ? "Walk-in" : "Appointment"} · {v.visitType === "FOLLOW_UP" ? "Follow-up" : "New"}</td>
                  <td className="px-4 py-2"><Badge value={v.status} label={appointmentStatusLabel[v.status]} /></td>
                  <td className="px-4 py-2">{v.invoiceNumber ?? "—"}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>
    </div>
  );
}

function Detail({ label, value, wide = false }: { label: string; value: string | null | undefined; wide?: boolean }) {
  return (
    <div className={wide ? "sm:col-span-2" : ""}>
      <dt className="text-xs font-medium uppercase tracking-wide text-slate-500">{label}</dt>
      <dd className="mt-0.5 whitespace-pre-line">{value || "—"}</dd>
    </div>
  );
}
