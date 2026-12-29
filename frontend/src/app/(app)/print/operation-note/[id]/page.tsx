"use client";

import { useParams } from "next/navigation";
import { useEffect, useState } from "react";
import { PrintActions, PrintHeader } from "@/components/PrintHeader";
import { ErrorBanner, Loading } from "@/components/ui";
import { api } from "@/lib/api";
import { anaesthesiaLabel, messageOf, phaseShort } from "@/lib/clinical";
import { ageGender, formatDate, formatDateTime, formatTime } from "@/lib/format";
import type { Hospital, SurgeryDetail } from "@/lib/types";

export default function OperationNotePrint() {
  const { id } = useParams<{ id: string }>();
  const [d, setD] = useState<SurgeryDetail | null>(null);
  const [hospital, setHospital] = useState<Hospital | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    api<SurgeryDetail>(`/ot/surgeries/${id}`).then(setD).catch((err) => setError(messageOf(err, "Could not load the operation note")));
    api<Hospital>("/hospital").then(setHospital).catch(() => undefined);
  }, [id]);
  if (!d) return error ? <ErrorBanner message={error} /> : <Loading />;
  const s = d.surgery;
  const n = d.note;
  if (!n) return <ErrorBanner message="No operation note has been written for this surgery yet." />;

  return (
    <div className="mx-auto max-w-3xl bg-white p-8 text-[14px] text-slate-900 print:p-0">
      <PrintActions backHref={`/ot/${s.id}`} backLabel="Back to surgery" />
      <PrintHeader hospital={hospital} title="Operation note" />
      {n.status !== "SIGNED" && <p className="mb-4 rounded border border-slate-400 px-3 py-2 font-semibold">DRAFT: not yet signed by the surgeon</p>}
      <div className="mb-5 grid grid-cols-2 gap-x-6 gap-y-1">
        <p><b>Patient:</b> {s.patientName}</p>
        <p className="text-right"><b>UHID:</b> {s.uhid}</p>
        <p><b>Age / sex:</b> {ageGender(s.age, s.gender)}</p>
        <p className="text-right"><b>Surgery no.:</b> {s.surgeryNumber}</p>
        <p><b>Date:</b> {formatDate(s.scheduledDate)}</p>
        <p className="text-right"><b>Theatre:</b> {s.otRoomName}{s.bedCode ? ` · bed ${s.bedCode}` : ""}</p>
        <p><b>Into theatre:</b> {s.startedAt ? formatDateTime(s.startedAt) : formatTime(s.startTime)}</p>
        <p className="text-right"><b>Completed:</b> {s.completedAt ? formatDateTime(s.completedAt) : "—"}</p>
        <p><b>Surgeon:</b> {s.surgeonName}</p>
        <p className="text-right"><b>Assistant:</b> {s.assistantName ?? "—"}</p>
        <p><b>Anaesthesia:</b> {anaesthesiaLabel[s.anaesthesiaType]}</p>
        <p className="text-right"><b>Anaesthetist:</b> {s.anaesthetistName ?? "—"}</p>
        <p className="col-span-2"><b>Priority:</b> {s.priority === "EMERGENCY" ? "Emergency" : "Elective"}</p>
      </div>
      {d.allergies && <p className="mb-4 rounded border border-slate-400 px-3 py-2"><b>Allergies:</b> {d.allergies}</p>}
      {d.preOpDiagnosis && <Section title="Pre-operative diagnosis">{d.preOpDiagnosis}</Section>}
      <Section title="Procedure done"><b>{n.procedureDone}</b></Section>
      {n.incision && <Section title="Incision">{n.incision}</Section>}
      {n.findings && <Section title="Findings">{n.findings}</Section>}
      {n.steps && <Section title="Steps">{n.steps}</Section>}
      <div className="mb-4 grid grid-cols-2 gap-x-6 gap-y-1">
        <p><b>Implants:</b> {n.implants ?? "None"}</p>
        <p><b>Blood loss:</b> {n.bloodLossMl === null ? "—" : `${n.bloodLossMl} ml`}</p>
        <p><b>Drains:</b> {n.drains ?? "None"}</p>
        <p><b>Specimens:</b> {n.specimens ?? "None"}</p>
        <p className="col-span-2"><b>Complications:</b> {n.complications ?? "None"}</p>
      </div>
      {n.postOpInstructions && <Section title="Post-operative instructions">{n.postOpInstructions}</Section>}
      <Section title="WHO surgical safety checklist">
        {d.checklist.map((c) => `${phaseShort[c.phase]}: ${c.completedAt ? `done ${formatDateTime(c.completedAt)} by ${c.completedByName}` : "not recorded"}`).join("\n")}
        {d.checklist.some((c) => c.answers.allergy === "YES" || c.answers.equipment === "REPORTED") && "\n" + d.checklist.filter((c) => c.remarks).map((c) => `${phaseShort[c.phase]} remarks: ${c.remarks}`).join("\n")}
      </Section>
      <Section title="Consent">
        {[d.consentForms.surgeryConsent, d.consentForms.anaesthesiaConsent].map((c, i) => `${i === 0 ? "Operation" : "Anaesthesia"}: ${c && c.status === "SIGNED" ? `${c.consentNumber}, signed by ${c.signerName} on ${formatDateTime(c.signedAt)}` : "no signed consent form"}`).join("\n")}
        {d.consentOverride && `\nTaken into theatre without signed consent by ${d.consentOverride.byName} on ${formatDateTime(d.consentOverride.at)}: ${d.consentOverride.reason}`}
      </Section>
      {n.amendmentCount > 0 && <p className="mb-2 text-sm">This note was corrected {n.amendmentCount} time{n.amendmentCount === 1 ? "" : "s"} after signing; earlier versions are kept in the record.</p>}
      <div className="mt-14 flex justify-end">
        <div className="text-right">
          <p className="border-t border-slate-500 pt-1 font-semibold">{s.surgeonName}</p>
          <p className="text-sm">{[d.surgeonQualification, d.surgeonRegistration ? `Reg. no. ${d.surgeonRegistration}` : null].filter(Boolean).join(" · ")}</p>
          {n.signedAt && <p className="text-xs">Signed in MediCore on {formatDateTime(n.signedAt)}</p>}
        </div>
      </div>
      <p className="mt-10 text-center text-xs text-slate-500">Demo document generated by MediCore HMS from synthetic data.</p>
    </div>
  );
}

function Section({ title, children }: { title: string; children: React.ReactNode }) {
  return (
    <section className="mb-4">
      <h2 className="mb-1 border-b border-slate-300 pb-0.5 text-[13px] font-semibold uppercase tracking-wide text-slate-600">{title}</h2>
      <div className="whitespace-pre-line">{children}</div>
    </section>
  );
}
