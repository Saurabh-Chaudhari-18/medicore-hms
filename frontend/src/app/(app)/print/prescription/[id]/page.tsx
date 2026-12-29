"use client";

import { useParams } from "next/navigation";
import { Fragment, useEffect, useState } from "react";
import { PrintActions, PrintHeader } from "@/components/PrintHeader";
import { MarathiDirectionRow, PrintLanguageToggle, PrintSentence, usePrescriptionDirections, usePrintLanguage } from "@/components/PrintLanguage";
import { bi } from "@/lib/patientText";
import { ErrorBanner, Loading } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { formatDate, genderLabel } from "@/lib/format";
import type { Consultation, Hospital } from "@/lib/types";

export default function PrescriptionPrintPage() {
  const { id } = useParams<{ id: string }>();
  const [c, setC] = useState<Consultation | null>(null);
  const [hospital, setHospital] = useState<Hospital | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [lang, setLang] = usePrintLanguage(c?.patient.id);
  const directions = usePrescriptionDirections(c?.status === "FINALIZED" ? id : null);

  useEffect(() => {
    api<Consultation>(`/consultations/${id}`).then(setC)
      .catch((err) => setError(err instanceof ApiError ? err.message : "Could not load the prescription"));
    api<Hospital>("/hospital").then(setHospital).catch(() => undefined);
  }, [id]);

  if (!c) return error ? <ErrorBanner message={error} /> : <Loading />;
  if (c.status !== "FINALIZED") {
    return <ErrorBanner message="Finalize the consultation before printing the prescription." />;
  }

  const vitals = [
    c.temperatureC !== null && `Temp ${c.temperatureC} °C`,
    c.pulse !== null && `Pulse ${c.pulse}/min`,
    c.bpSystolic !== null && c.bpDiastolic !== null && `BP ${c.bpSystolic}/${c.bpDiastolic} mmHg`,
    c.spo2 !== null && `SpO₂ ${c.spo2}%`,
    c.respiratoryRate !== null && `RR ${c.respiratoryRate}/min`,
    c.weightKg !== null && `Wt ${c.weightKg} kg`,
  ].filter(Boolean).join(" · ");

  return (
    <div className="mx-auto max-w-3xl bg-white p-8 text-slate-900 print:p-0">
      <PrintActions backHref={`/consultations/${c.id}`} backLabel="Back to consultation" />
      <PrintLanguageToggle lang={lang} onChange={setLang} />
      <PrintHeader hospital={hospital} title={bi("Prescription", lang)} />

      <div className="mb-4 flex justify-between text-sm">
        <div>
          <p className="text-base font-semibold">{c.doctor.fullName}</p>
          {c.doctor.qualification && <p>{c.doctor.qualification}</p>}
          {c.doctor.registrationNumber && <p>Reg. no. {c.doctor.registrationNumber}</p>}
          <p>{c.doctor.departmentName}</p>
        </div>
        <div className="text-right">
          <p>Date: {formatDate(c.visitDate)}</p>
          {c.tokenNumber && <p>Token: {c.tokenNumber}</p>}
        </div>
      </div>

      <div className="mb-4 grid grid-cols-2 gap-x-6 rounded border border-slate-300 p-3 text-sm">
        <p><span className="font-semibold">Patient:</span> {c.patient.fullName}</p>
        <p><span className="font-semibold">UHID:</span> {c.patient.uhid}</p>
        <p><span className="font-semibold">Age / sex:</span> {c.patient.age} y / {genderLabel[c.patient.gender]}</p>
        <p><span className="font-semibold">Mobile:</span> {c.patient.phone}</p>
        {(c.patient as { abhaNumber?: string | null }).abhaNumber && <p><span className="font-semibold">ABHA:</span> {(c.patient as { abhaNumber?: string | null }).abhaNumber}</p>}
        {c.patient.allergies && <p className="col-span-2"><span className="font-semibold">Allergies:</span> {c.patient.allergies}</p>}
      </div>

      {vitals && <p className="mb-3 text-sm"><span className="font-semibold">Vitals:</span> {vitals}</p>}
      {c.symptoms && <p className="mb-3 text-sm"><span className="font-semibold">Complaints:</span> {c.symptoms}</p>}
      <p className="mb-4 text-sm"><span className="font-semibold">Diagnosis:</span> {c.diagnosis}</p>

      <p className="mb-2 text-2xl font-serif">℞</p>
      {c.prescription.length === 0 ? <p className="mb-4 text-sm">No medicines prescribed.</p> : (
        <table className="mb-4 w-full border-collapse text-left text-sm">
          <thead>
            <tr className="border-b border-slate-400">
              <th className="py-1 pr-2">#</th>
              <th className="py-1 pr-2">Medicine</th>
              <th className="py-1 pr-2">Dose</th>
              <th className="py-1 pr-2">Frequency</th>
              <th className="py-1 pr-2">Duration</th>
              <th className="py-1">Instructions</th>
            </tr>
          </thead>
          <tbody>
            {c.prescription.map((it, i) => (
              <Fragment key={i}>
              <tr className={`align-top ${lang === "both" ? "" : "border-b border-slate-200"}`}>
                <td className="py-1 pr-2">{i + 1}</td>
                <td className="py-1 pr-2 font-medium">{it.medicineName}</td>
                <td className="py-1 pr-2">{it.dose ?? ""}</td>
                <td className="py-1 pr-2">{it.frequency ?? ""}</td>
                <td className="py-1 pr-2">{it.duration ?? ""}</td>
                <td className="py-1">{it.instructions ?? ""}</td>
              </tr>
              <MarathiDirectionRow direction={directions?.items[i]} lang={lang} colSpan={5} />
              </Fragment>
            ))}
          </tbody>
        </table>
      )}

      {c.labTests.length > 0 && <p className="mb-3 text-sm"><span className="font-semibold">Investigations:</span> {c.labTests.join(", ")}</p>}
      {c.treatmentPlan && <p className="mb-3 whitespace-pre-line text-sm"><span className="font-semibold">Advice:</span> {c.treatmentPlan}</p>}
      {c.followUpDate && <p className="mb-3 text-sm"><span className="font-semibold">{bi("Follow-up on", lang)}:</span> {formatDate(c.followUpDate)}{lang === "both" && directions?.followUpMarathi && <span lang="mr"> · {directions.followUpMarathi}</span>}</p>}
      {c.prescription.length > 0 && <PrintSentence which="medicines" lang={lang} className="mb-3 text-sm" />}

      <div className="mt-16 flex justify-end">
        <div className="text-center text-sm">
          <div className="mb-1 w-56 border-t border-slate-500" />
          <p>{c.doctor.fullName}</p>
        </div>
      </div>
      <p className="mt-8 text-center text-xs text-slate-500">Demo document generated by MediCore HMS from synthetic data.</p>
    </div>
  );
}
