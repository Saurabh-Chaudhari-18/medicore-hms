"use client";

import Link from "next/link";
import { useParams } from "next/navigation";
import { FormEvent, useCallback, useEffect, useState } from "react";
import { formFromPatient, PatientFormFields } from "@/components/PatientFormFields";
import { PatientMessagesPanel } from "@/components/PatientMessagesPanel";
import { PatientImaging } from "@/components/radiology/PatientImaging";
import { MlcBadge } from "@/components/legal/MlcBadge";
import { PatientConsents } from "@/components/legal/PatientConsents";
import { FileText, FlaskConical, Pill, Receipt, TriangleAlert } from "lucide-react";
import { Badge, Empty, ErrorBanner, LinkButton, Loading, PageHeader, SuccessBanner, Token } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { appointmentStatusLabel, formatDate, formatDateTime, formatINR, formatShortDateTime, formatTime, genderLabel, invoiceStatusLabel } from "@/lib/format";
import { useSession } from "@/lib/session";
import type { AdmissionSummary, LabOrderSummary, PatientDetail, PatientForm, TimelineEntry } from "@/lib/types";

export default function PatientPage() {
  const { id } = useParams<{ id: string }>();
  const me = useSession();
  const [patient, setPatient] = useState<PatientDetail | null>(null);
  const [timeline, setTimeline] = useState<TimelineEntry[] | null>(null);
  const [stays, setStays] = useState<AdmissionSummary[]>([]);
  const [labs, setLabs] = useState<LabOrderSummary[]>([]);
  const [editing, setEditing] = useState<PatientForm | null>(null);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [error, setError] = useState<string | null>(null);
  const [saved, setSaved] = useState<string | null>(null);

  const load = useCallback(() => {
    api<PatientDetail>(`/patients/${id}`).then(setPatient).catch((err) =>
      setError(err instanceof ApiError ? err.message : "Could not load the patient"));
    api<TimelineEntry[]>(`/patients/${id}/timeline`).then(setTimeline).catch(() => setTimeline([]));
    api<AdmissionSummary[]>(`/ipd/admissions?patientId=${id}`).then(setStays).catch(() => setStays([]));
    if (me.role === "DOCTOR") {
      api<LabOrderSummary[]>(`/lab/orders?patientId=${id}`).then(setLabs).catch(() => setLabs([]));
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
    window.scrollTo({ top: 0, behavior: "smooth" });
  }

  if (!patient) {
    return error ? <ErrorBanner message={error} /> : <Loading />;
  }
  const canEdit = me.role === "ADMIN" || me.role === "RECEPTIONIST";
  const lastVisit = timeline?.find((t) => t.status === "COMPLETED")?.date;
  const currentStay = stays.find((st) => st.status === "ADMITTED");

  return (
    <div>
      <PageHeader
        title={patient.fullName}
        subtitle={<span className="inline-flex flex-wrap gap-x-4 gap-y-1"><span>UHID <span className="font-semibold text-ink">{patient.uhid}</span></span><span>{patient.age} y, {genderLabel[patient.gender]}</span><span>Mobile {patient.phone}</span><MlcBadge patientId={patient.id} /></span>}
        actions={<>
          {canEdit && !editing && <button className="btn-secondary" onClick={() => { setEditing(formFromPatient(patient)); setSaved(null); }}>Edit details</button>}
          {!currentStay && (canEdit || me.role === "DOCTOR") && <LinkButton href={`/ipd/admit?patientId=${patient.id}`}>Admit</LinkButton>}
          {canEdit && <LinkButton href={`/appointments/new?patientId=${patient.id}`} primary>Book appointment or walk-in</LinkButton>}
        </>}
      />
      <SuccessBanner message={saved} />
      <ErrorBanner message={error} />

      {currentStay && (
        <Link href={`/ipd/${currentStay.id}`} className="mb-5 flex items-center justify-between gap-4 rounded-md border border-brand-200 border-l-4 border-l-brand-600 bg-brand-50 px-4 py-2.5 text-sm text-brand-800 hover:bg-brand-100">
          <span>Admitted now in bed <b className="figure text-lg text-brand-800">{currentStay.bedCode}</b>, {currentStay.wardName}, under {currentStay.doctorName} (day {currentStay.days})</span>
          <span className="shrink-0 font-semibold">Open admission</span>
        </Link>
      )}
      {patient.allergies && (
        <div role="alert" className="alert-strip mb-5 text-base">
          <TriangleAlert className="mt-1 h-4 w-4 shrink-0 text-red-700" aria-hidden />
          <span><span className="font-semibold">Allergies:</span> {patient.allergies}</span>
        </div>
      )}

      {editing ? (
        <form onSubmit={save} className="card space-y-6">
          <PatientFormFields form={editing} onChange={setEditing} errors={errors} originalPhone={patient.phone} />
          <div className="flex gap-2 border-t border-rule pt-4">
            <button type="submit" className="btn-primary">Save changes</button>
            <button type="button" className="btn-secondary" onClick={() => setEditing(null)}>Cancel</button>
          </div>
        </form>
      ) : (
        <div className="grid items-start gap-6 lg:grid-cols-[320px_1fr]">
          <aside className="card space-y-5 lg:sticky lg:top-24">
            <div className="grid grid-cols-3 divide-x divide-rule rounded-md border border-rule bg-[#F7FAF9] text-center">
              <div className="py-3"><p className="font-condensed text-2xl font-semibold">{timeline?.filter((t) => t.status !== "CANCELLED").length ?? "…"}</p><p className="text-xs text-slate-500">Visits</p></div>
              <div className="py-3"><p className="font-condensed text-2xl font-semibold">{lastVisit ? formatShort(lastVisit) : "—"}</p><p className="text-xs text-slate-500">Last visit</p></div>
              <div className="py-3"><p className="font-condensed text-2xl font-semibold">{patient.bloodGroup ?? "—"}</p><p className="text-xs text-slate-500">Blood group</p></div>
            </div>
            <dl className="space-y-3 text-sm">
              <Detail label="Date of birth" value={formatDate(patient.dateOfBirth)} />
              <Detail label="ABHA" value={[patient.abhaNumber, patient.abhaAddress].filter(Boolean).join("\n") || null} />
              <Detail label="City" value={patient.city} />
              <Detail label="Address" value={patient.address} />
              <Detail label="Email" value={patient.email} />
              <Detail label="Emergency contact"
                      value={patient.emergencyContactName ? `${patient.emergencyContactName}${patient.emergencyContactPhone ? ", " + patient.emergencyContactPhone : ""}` : null} />
              <Detail label="Medical history" value={patient.medicalHistory} />
              <Detail label="Registered" value={formatDateTime(patient.createdAt)} />
            </dl>
            <PatientMessagesPanel patient={patient} />
            <PatientConsents patientId={patient.id} compact />
            {stays.length > 0 && (
              <div className="border-t border-rule pt-4">
                <p className="mb-2 text-sm font-semibold">Inpatient stays</p>
                <ul className="space-y-2 text-sm">
                  {stays.map((st) => (
                    <li key={st.id}>
                      <Link href={`/ipd/${st.id}`} className="font-medium text-brand-600 hover:underline">{formatShortDateTime(st.admittedAt)}</Link>
                      <span className="text-slate-500"> · {st.days} day{st.days === 1 ? "" : "s"} · {st.status === "ADMITTED" ? "in hospital" : "discharged"}</span>
                      <p className="text-slate-600">{st.reason}</p>
                    </li>
                  ))}
                </ul>
              </div>
            )}
            {labs.length > 0 && (
              <div className="border-t border-rule pt-4">
                <p className="mb-2 text-sm font-semibold">Lab reports</p>
                <ul className="space-y-2 text-sm">
                  {labs.slice(0, 8).map((o) => (
                    <li key={o.id} className="flex items-start justify-between gap-2">
                      <span>
                        {o.status === "COMPLETED"
                          ? <Link href={`/print/lab/${o.id}`} className="text-brand-600 hover:underline">{o.tests.join(", ")}</Link>
                          : <span>{o.tests.join(", ")}</span>}
                        <span className="block text-xs text-slate-500">{formatShortDateTime(o.orderedAt)} · {o.status === "COMPLETED" ? "report ready" : "pending"}</span>
                      </span>
                      {o.abnormalCount > 0 && <span className="inline-flex shrink-0 items-center gap-1 rounded-full bg-red-50 px-2 py-0.5 text-xs font-semibold text-red-800 ring-1 ring-inset ring-red-200"><TriangleAlert className="h-3 w-3" aria-hidden />{o.abnormalCount} abnormal</span>}
                    </li>
                  ))}
                </ul>
              </div>
            )}
            <PatientImaging patientId={patient.id} />
          </aside>

          <section>
            <div className="mb-3 flex items-baseline justify-between">
              <h2 className="font-display text-xl font-semibold">Visit timeline</h2>
              <p className="text-xs text-slate-500">
                {me.role === "DOCTOR" ? "Clinical notes from every visit" : me.role === "CASHIER" ? "" : "Clinical notes are visible to doctors only"}
              </p>
            </div>
            {timeline === null ? <Loading /> : timeline.length === 0 ? (
              <div className="card"><Empty>No visits yet. Book an appointment or add a walk-in to start this patient&apos;s record.</Empty></div>
            ) : (
              <ol className="relative space-y-4 before:absolute before:bottom-3 before:left-[15px] before:top-3 before:w-px before:bg-rule">
                {timeline.map((v) => <TimelineItem key={v.appointmentId} v={v} canOpenBill={me.role === "ADMIN"} />)}
              </ol>
            )}
          </section>
        </div>
      )}
    </div>
  );
}

function formatShort(iso: string): string {
  const d = new Date(iso + "T00:00:00");
  return d.toLocaleDateString("en-IN", { day: "numeric", month: "short" });
}

function TimelineItem({ v, canOpenBill }: { v: TimelineEntry; canOpenBill: boolean }) {
  const c = v.clinical;
  const b = v.billing;
  const cancelled = v.status === "CANCELLED";
  const vitals = c ? [
    c.temperatureC !== null ? `${Number(c.temperatureC).toFixed(1)} °C` : null,
    c.pulse !== null ? `Pulse ${c.pulse}` : null,
    c.bpSystolic !== null && c.bpDiastolic !== null ? `BP ${c.bpSystolic}/${c.bpDiastolic}` : null,
    c.spo2 !== null ? `SpO₂ ${c.spo2}%` : null,
    c.weightKg !== null ? `${Number(c.weightKg)} kg` : null,
  ].filter(Boolean) as string[] : [];
  return (
    <li className="relative pl-11">
      <span className={`absolute left-[9px] top-5 h-[13px] w-[13px] rounded-full border-2 border-white ring-1 ${
        cancelled ? "bg-slate-300 ring-slate-300" : v.status === "COMPLETED" ? "bg-brand-600 ring-brand-600" : "bg-marigold-400 ring-marigold-400"}`} aria-hidden />
      <article className={`card ${cancelled ? "opacity-70" : ""}`}>
        <header className="flex flex-wrap items-center gap-x-4 gap-y-2">
          <div className="min-w-0 flex-1">
            <p className="font-semibold">{formatDate(v.date)}<span className="ml-2 font-normal text-slate-500">{v.time ? formatTime(v.time) : v.walkIn ? "Walk-in" : ""}</span></p>
            <p className="text-sm text-slate-600">{v.doctorName}, {v.departmentName}. {v.visitType === "FOLLOW_UP" ? "Follow-up" : "New visit"}</p>
          </div>
          {v.tokenNumber !== null && <Token value={v.tokenNumber} />}
          <Badge value={v.status} label={appointmentStatusLabel[v.status]} />
        </header>

        {cancelled && v.cancelReason && <p className="mt-3 text-sm text-slate-500">Cancelled: {v.cancelReason}</p>}

        {c && (
          <div className="mt-4 space-y-3 border-t border-rule pt-4 text-sm">
            <div className="flex flex-wrap items-start justify-between gap-3">
              <div>
                <p className="text-base font-medium">{c.diagnosis || "No diagnosis recorded yet"}</p>
                {c.symptoms && <p className="text-slate-600">{c.symptoms}</p>}
              </div>
              <Link href={`/consultations/${c.consultationId}`} className="inline-flex items-center gap-1 text-brand-600 hover:underline">
                <FileText className="h-4 w-4" aria-hidden />{c.status === "DRAFT" ? "Continue notes" : "Open record"}
              </Link>
            </div>
            {vitals.length > 0 && (
              <ul className="flex flex-wrap gap-2">
                {vitals.map((x) => <li key={x} className="rounded border border-rule bg-[#F7FAF9] px-2 py-0.5 text-xs font-medium text-ink-700">{x}</li>)}
              </ul>
            )}
            {c.prescription.length > 0 && (
              <ul className="space-y-1">
                {c.prescription.map((m, i) => (
                  <li key={i} className="flex gap-2">
                    <Pill className="mt-0.5 h-4 w-4 shrink-0 text-slate-400" aria-hidden />
                    <span><span className="font-medium">{m.medicineName}</span>
                      <span className="text-slate-500"> {[m.dose, m.frequency, m.duration, m.instructions].filter(Boolean).join(", ")}</span></span>
                  </li>
                ))}
              </ul>
            )}
            {(c.labTests.length > 0 || c.followUpDate || c.amendmentCount > 0) && (
              <p className="flex flex-wrap gap-x-5 gap-y-1 text-slate-500">
                {c.labTests.length > 0 && <span className="inline-flex items-center gap-1"><FlaskConical className="h-4 w-4" aria-hidden />{c.labTests.join(", ")}</span>}
                {c.followUpDate && <span>Follow-up on {formatDate(c.followUpDate)}</span>}
                {c.amendmentCount > 0 && <span>Corrected {c.amendmentCount} time{c.amendmentCount > 1 ? "s" : ""}</span>}
              </p>
            )}
          </div>
        )}

        {b && (
          <div className="mt-4 flex flex-wrap items-center gap-x-5 gap-y-2 border-t border-rule pt-3 text-sm">
            <span className="inline-flex items-center gap-1.5 text-slate-500"><Receipt className="h-4 w-4" aria-hidden />{b.invoiceNumber}</span>
            <span>{formatINR(b.total)}</span>
            {Number(b.balance) > 0 && <span className="text-red-700">{formatINR(b.balance)} due</span>}
            <Badge value={b.status} label={invoiceStatusLabel[b.status]} />
            {canOpenBill && <Link href={`/billing/${b.invoiceId}`} className="ml-auto text-brand-600 hover:underline">Open bill</Link>}
          </div>
        )}
      </article>
    </li>
  );
}

function Detail({ label, value }: { label: string; value: string | null | undefined }) {
  return (
    <div>
      <dt className="text-xs text-slate-600">{label}</dt>
      <dd className="mt-0.5 whitespace-pre-line">{value || "—"}</dd>
    </div>
  );
}
