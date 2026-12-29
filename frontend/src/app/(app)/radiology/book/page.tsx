"use client";

import Link from "next/link";
import { FormEvent, useEffect, useState } from "react";
import { PatientPicker } from "@/components/clinical/PatientPicker";
import { SexNotice } from "@/components/radiology/SexNotice";
import { StudyPicker } from "@/components/radiology/StudyPicker";
import { ErrorBanner, Field, PageHeader, SuccessBanner } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { formatINR } from "@/lib/format";
import type { ImagingOrderResult, ImagingStudy, PatientSummary } from "@/lib/types";

/** Reception books an X-ray or ultrasound for a registered patient who walked in or was sent by an outside doctor. */
export default function BookStudyPage() {
  const [patient, setPatient] = useState<PatientSummary | null>(null);
  const [studies, setStudies] = useState<ImagingStudy[]>([]);
  const [picked, setPicked] = useState<string[]>([]);
  const [selfReferred, setSelfReferred] = useState(false);
  const [doctorName, setDoctorName] = useState("");
  const [doctorAddress, setDoctorAddress] = useState("");
  const [note, setNote] = useState("");
  const [urgent, setUrgent] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [fields, setFields] = useState<Record<string, string>>({});
  const [done, setDone] = useState<ImagingOrderResult | null>(null);

  useEffect(() => {
    api<ImagingStudy[]>("/radiology/studies").then(setStudies).catch(() => setError("Could not load the list of studies"));
  }, []);

  const female = patient?.gender === "FEMALE";
  const chosen = studies.filter((s) => picked.includes(s.id));
  const obstetric = chosen.some((s) => s.obstetric);
  const total = chosen.reduce((sum, s) => sum + Number(s.price), 0);

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!patient) return;
    setBusy(true); setError(null); setFields({});
    try {
      const r = await api<ImagingOrderResult>("/radiology/orders", {
        method: "POST",
        body: JSON.stringify({ patientId: patient.id, studyIds: picked, selfReferred, referringDoctorName: selfReferred ? null : doctorName,
          referringDoctorAddress: selfReferred ? null : doctorAddress, clinicalNote: note || null, urgent }),
      });
      setDone(r);
    } catch (err) {
      if (err instanceof ApiError) { setError(err.message); setFields(err.fields ?? {}); } else setError("Could not book the study");
    } finally {
      setBusy(false);
    }
  }

  function again() {
    setDone(null); setPatient(null); setPicked([]); setSelfReferred(false); setDoctorName(""); setDoctorAddress(""); setNote(""); setUrgent(false);
  }

  if (done) {
    const formF = done.orders.find((o) => o.obstetric && o.formFId);
    return (
      <div className="max-w-3xl">
        <PageHeader title="Study booked" />
        <SuccessBanner message={`${done.orders.map((o) => o.studyName).join(", ")} for ${done.orders[0].patientName}. ${done.message}`} />
        <div className="card space-y-3 text-sm">
          <p>Bill <b>{done.invoiceNumber}</b>, total <b>{formatINR(done.billTotal)}</b>. The cashier finds it under OPD billing, bills raised today.</p>
          {formF && (
            <>
              <SexNotice />
              <p className="font-medium">Before the scan: fill in Form F with her, print it, and have her sign the declaration.</p>
              <Link href={`/radiology/form-f/${formF.formFId}`} className="btn-primary">Fill in Form F now</Link>
            </>
          )}
          <div className="flex gap-2 pt-2">
            <button className="btn-secondary" onClick={again}>Book another study</button>
            <Link href="/radiology" className="btn-secondary">Go to the worklist</Link>
          </div>
        </div>
      </div>
    );
  }

  return (
    <form onSubmit={submit} className="max-w-3xl space-y-4">
      <PageHeader title="Book an X-ray or ultrasound" subtitle="For a walk-in or a patient referred by an outside doctor. An inpatient's study is ordered by the ward doctor, on the admission." />
      <ErrorBanner message={error} />
      <div className="card space-y-4">
        <Field label="Patient *">
          <PatientPicker value={patient} onChange={(p) => { setPatient(p); if (p?.gender !== "FEMALE") setPicked((ids) => ids.filter((x) => !studies.find((s) => s.id === x)?.obstetric)); }}
                         hint="Register the patient first if they are new." />
        </Field>
        <Field label="Studies *" hint={patient && !female ? "Obstetric ultrasounds are shown for women only." : undefined}>
          <StudyPicker studies={studies} picked={picked} onChange={setPicked} allowObstetric={!patient || female} disabled={!patient} />
        </Field>
        {obstetric && <SexNotice />}
      </div>
      <div className="card space-y-4">
        <h2 className="text-base font-semibold">Referral</h2>
        <div className="flex flex-wrap gap-4 text-sm" role="radiogroup" aria-label="Referral">
          <label className="flex items-center gap-2"><input type="radio" checked={!selfReferred} onChange={() => setSelfReferred(false)} />Referred by a doctor</label>
          <label className="flex items-center gap-2"><input type="radio" checked={selfReferred} onChange={() => setSelfReferred(true)} />Self-referred (came on their own)</label>
        </div>
        {!selfReferred && (
          <div className="grid gap-4 sm:grid-cols-2">
            <Field label="Referring doctor's name *" error={fields.referringDoctorName}><input className="input" maxLength={200} value={doctorName} onChange={(e) => setDoctorName(e.target.value)} placeholder="Dr. … (qualification)" /></Field>
            <Field label="Referring doctor's address" hint={obstetric ? "Needed in full on Form F." : "Clinic name and place."} error={fields.referringDoctorAddress}>
              <input className="input" maxLength={300} value={doctorAddress} onChange={(e) => setDoctorAddress(e.target.value)} placeholder="Clinic, road, town" />
            </Field>
          </div>
        )}
        <Field label="Clinical details from the referral slip"><input className="input" maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} /></Field>
        <label className="flex items-center gap-2 text-sm"><input type="checkbox" checked={urgent} onChange={(e) => setUrgent(e.target.checked)} />Urgent</label>
      </div>
      <div className="flex flex-wrap items-center gap-3">
        <button className="btn-primary" disabled={busy || !patient || picked.length === 0}>{busy ? "Booking…" : `Book and make the bill${picked.length ? ` (${formatINR(total)})` : ""}`}</button>
        <Link href="/radiology" className="btn-secondary">Cancel</Link>
      </div>
    </form>
  );
}
