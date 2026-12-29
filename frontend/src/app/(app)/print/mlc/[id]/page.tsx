"use client";

import { useParams } from "next/navigation";
import { useEffect, useState } from "react";
import { PrintActions, PrintHeader } from "@/components/PrintHeader";
import { ErrorBanner, Loading } from "@/components/ui";
import { api } from "@/lib/api";
import { messageOf } from "@/lib/clinical";
import { ageGender, formatDateTime } from "@/lib/format";
import { addressLine, broughtByLabel, injuryNatureLabel, intimationModeLabel, mlcOutcomeLabel } from "@/lib/legal";
import type { Hospital, MlcDetail } from "@/lib/types";

/** The full MLC record with the examination findings, for the file and for a police requisition. Doctors and the admin. */
export default function MlcRecordPrint() {
  const { id } = useParams<{ id: string }>();
  const [m, setM] = useState<MlcDetail | null>(null);
  const [hospital, setHospital] = useState<Hospital | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    api<MlcDetail>(`/mlc/${id}/print?document=RECORD`).then(setM).catch((err) => setError(messageOf(err, "Could not load the MLC")));
    api<Hospital>("/hospital").then(setHospital).catch(() => undefined);
  }, [id]);
  if (!m) return error ? <ErrorBanner message={error} /> : <Loading />;

  return (
    <div className="mx-auto max-w-3xl bg-white p-8 text-[14px] text-slate-900 print:p-0">
      <PrintActions backHref={`/mlc/${m.id}`} backLabel="Back to the MLC" />
      <PrintHeader hospital={hospital} title="Medico-legal case" />
      <div className="mb-4 flex justify-between text-sm">
        <p><b>MLC no.:</b> {m.mlcNumber}</p>
        <p><b>Arrived:</b> {formatDateTime(m.arrivedAt)}</p>
      </div>
      {m.status !== "SIGNED" && <p className="mb-4 border border-slate-500 px-3 py-2 font-semibold">Draft: not yet signed by the examining doctor.</p>}
      <div className="mb-4 grid grid-cols-2 gap-x-6 gap-y-1 rounded border border-slate-300 p-3 text-sm">
        <p><b>Patient:</b> {m.patientName}</p>
        <p><b>UHID:</b> {m.uhid}</p>
        <p><b>Age / sex:</b> {ageGender(m.age, m.gender)}</p>
        <p><b>Mobile:</b> {m.unknownPatient ? "Not known" : m.patientPhone}</p>
        <p className="col-span-2"><b>Address:</b> {addressLine(m.patientAddress, m.patientCity) || "Not known"}</p>
        <p className="col-span-2"><b>Brought by:</b> {broughtByLabel[m.broughtBy]}{m.broughtByName ? `, ${m.broughtByName}` : ""}{m.broughtByPhone ? `, ${m.broughtByPhone}` : ""}</p>
      </div>
      <Section title="Type of case">{m.caseType === "OTHER" && m.caseTypeOther ? m.caseTypeOther : m.caseTypeLabel}
        {(m.incidentAt || m.incidentPlace) && `, ${[m.incidentAt ? formatDateTime(m.incidentAt) : null, m.incidentPlace].filter(Boolean).join(", ")}`}</Section>
      <Section title="History as told">{m.history ?? "—"}</Section>
      <Section title="Findings on examination">{m.findings ?? "—"}</Section>
      <h3 className="mb-1 font-semibold">Injuries</h3>
      {m.injuries.length === 0 ? <p className="mb-4">No injuries seen.</p> : (
        <table className="mb-4 w-full border-collapse text-left text-sm">
          <thead><tr className="border-b border-slate-400"><th className="py-1 pr-2">#</th><th className="py-1 pr-2">Site</th><th className="py-1 pr-2">Size</th><th className="py-1 pr-2">Nature</th><th className="py-1">Notes</th></tr></thead>
          <tbody>{m.injuries.map((i, n) => (
            <tr key={n} className="border-b border-slate-200 align-top"><td className="py-1 pr-2">{n + 1}</td><td className="py-1 pr-2">{i.site}</td><td className="py-1 pr-2">{i.size ?? "—"}</td>
              <td className="py-1 pr-2">{injuryNatureLabel[i.nature] ?? i.nature}</td><td className="py-1">{i.notes ?? ""}</td></tr>
          ))}</tbody>
        </table>
      )}
      <Section title="Police intimation">
        {m.intimatedAt
          ? `${m.policeStation}, informed ${formatDateTime(m.intimatedAt)}${m.intimationMode ? ` ${intimationModeLabel[m.intimationMode].toLowerCase()}` : ""}${m.policeOfficerName ? `. Officer: ${m.policeOfficerName}${m.policeBuckleNumber ? `, buckle no. ${m.policeBuckleNumber}` : ""}` : ""}.`
          : "Not yet informed."}
      </Section>
      <Section title="Outcome">{m.outcome ? `${mlcOutcomeLabel[m.outcome]}${m.outcomeAt ? ` on ${formatDateTime(m.outcomeAt)}` : ""}${m.outcomeNote ? `: ${m.outcomeNote}` : ""}` : "Still in casualty."}</Section>
      {m.amendmentCount > 0 && <p className="mb-2 text-sm">This record was amended {m.amendmentCount} time{m.amendmentCount === 1 ? "" : "s"} after signing, each with a reason; earlier versions are kept in the hospital record.</p>}
      <div className="mt-14 flex justify-end">
        <div className="text-right">
          <p className="border-t border-slate-500 pt-1 font-semibold">{m.examiningDoctorName ?? "Examining doctor"}</p>
          <p className="text-sm">{[m.examiningDoctorQualification, m.examiningDoctorRegistration ? `Reg. no. ${m.examiningDoctorRegistration}` : null].filter(Boolean).join(", ")}</p>
          {m.signedAt && <p className="text-xs">Signed in MediCore on {formatDateTime(m.signedAt)}</p>}
        </div>
      </div>
      <p className="mt-8 text-center text-xs text-slate-500">Confidential medico-legal record. Demo document generated by MediCore HMS from synthetic data.</p>
    </div>
  );
}

function Section({ title, children }: { title: string; children: React.ReactNode }) {
  return <div className="mb-3"><h3 className="font-semibold">{title}</h3><p className="whitespace-pre-line">{children}</p></div>;
}
