"use client";

import { useParams } from "next/navigation";
import { useEffect, useState } from "react";
import { PrintActions, PrintHeader } from "@/components/PrintHeader";
import { PrintLanguageToggle, usePrintLanguage } from "@/components/PrintLanguage";
import { ErrorBanner, Loading } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { formatDate, formatDateTime } from "@/lib/format";
import { doctorDeclaration, gaText, sexNotice, womanDeclaration } from "@/lib/radiology";
import type { FormF, Hospital, PcpndtIndication } from "@/lib/types";

/**
 * Form F laid out like the statutory form (PC&PNDT Rules), in English, with her declaration also in Marathi when
 * chosen. Section C (invasive) is marked not applicable. Every print is recorded in the audit log.
 */
export default function FormFPrint() {
  const { id } = useParams<{ id: string }>();
  const [f, setF] = useState<FormF | null>(null);
  const [hospital, setHospital] = useState<Hospital | null>(null);
  const [indications, setIndications] = useState<PcpndtIndication[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [lang, setLang] = usePrintLanguage(f?.patientId);
  useEffect(() => {
    api<FormF>(`/radiology/form-f/${id}/print`).then(setF).catch((err) => setError(err instanceof ApiError ? err.message : "Could not load Form F"));
    api<Hospital>("/hospital").then(setHospital).catch(() => undefined);
    api<PcpndtIndication[]>("/radiology/form-f/indications").then(setIndications).catch(() => undefined);
  }, [id]);
  if (!f) return error ? <ErrorBanner message={error} /> : <Loading />;
  const sons = f.children.filter((c) => c.sex === "SON");
  const daughters = f.children.filter((c) => c.sex === "DAUGHTER");
  const age = (c: { ageYears: number; ageMonths: number | null }) => c.ageYears === 0 && c.ageMonths !== null ? `${c.ageMonths} months` : `${c.ageYears} years${c.ageMonths ? ` ${c.ageMonths} months` : ""}`;
  const relation = f.relativeRelation === "HUSBAND" ? "Husband" : f.relativeRelation === "FATHER" ? "Father" : "Husband/Father";
  const wd = womanDeclaration(f.patientName);

  return (
    <div className="mx-auto max-w-3xl bg-white p-8 text-[13.5px] leading-snug text-slate-900 print:p-0">
      <PrintActions backHref={`/radiology/form-f/${f.id}`} backLabel="Back to Form F" />
      <PrintLanguageToggle lang={lang} onChange={setLang} />
      <PrintHeader hospital={hospital} title="Form F" />
      {f.status !== "FINISHED" && (
        <p className="mb-3 rounded border border-slate-500 px-3 py-1.5 font-semibold">
          {f.declarationSigned ? "Not finished: Section B and the doctor's declaration are still to be completed." : "For her declaration before the scan. Section B is completed after the scan."}
        </p>
      )}
      <div className="mb-3 text-center">
        <p className="text-base font-bold">FORM F</p>
        <p className="text-xs">[See proviso to Section 4(3), Rule 9(4) and Rule 10(1A) of the PC&amp;PNDT Rules]</p>
        <p className="mt-1 font-semibold">Form for maintenance of record in case of prenatal diagnostic test/procedure by genetic clinic/ultrasound clinic/imaging centre</p>
      </div>
      <p className="mb-3 flex justify-between"><span><b>Serial no.:</b> {f.serialNumber ?? "________"}</span><span><b>Hospital UHID:</b> {f.uhid}</span></p>

      <H>Section A: to be filled in for all diagnostic procedures/tests</H>
      <ol className="mb-3 space-y-1.5 pl-1">
        <Item n="1" label="Name and complete address of the genetic clinic/ultrasound clinic/imaging centre" value={`${f.hospitalName ?? ""}${f.hospitalAddress ? ", " + f.hospitalAddress : ""}`} />
        <Item n="2" label="Registration no. (under the PC&PNDT Act, 1994)" value={f.pcpndtRegistrationNumber} />
        <Item n="3" label="Patient's name and age" value={`${f.patientName ?? ""}${f.patientAge ? `, ${f.patientAge} years` : ""}`} />
        <Item n="4" label="Total number of living children" value={f.livingSons === null ? null : String((f.livingSons ?? 0) + (f.livingDaughters ?? 0))} />
        <Item n="(a)" label="Number of living sons, with the age of each" value={f.livingSons === null ? null : `${sons.length}${sons.length ? ": " + sons.map(age).join(", ") : ""}`} />
        <Item n="(b)" label="Number of living daughters, with the age of each" value={f.livingDaughters === null ? null : `${daughters.length}${daughters.length ? ": " + daughters.map(age).join(", ") : ""}`} />
        <Item n="5" label={`${relation}'s name`} value={f.relativeName} />
        <Item n="6" label="Full postal address of the patient, with contact number" value={`${f.address ?? ""}${f.phone ? `. Phone ${f.phone}` : ""}`} />
        <Item n="7" label="(a) Referred by (full name and address of the doctor) / (b) self-referral"
              value={f.selfReferred ? "Self-referral (by the doctor conducting the procedure)" : `${f.referringDoctorName ?? ""}${f.referringDoctorAddress ? ", " + f.referringDoctorAddress : ""}`} />
        <Item n="8" label="Last menstrual period / weeks of pregnancy" value={`${formatDate(f.lmp)} / ${gaText(f.weeksOfPregnancy, f.daysOfPregnancy)}`} />
      </ol>

      <H>Section B: to be filled in for performing non-invasive diagnostic procedures/tests only</H>
      <ol className="mb-3 space-y-1.5 pl-1">
        <Item n="9" label="Name of the doctor performing the procedure(s)" value={f.performingDoctorName ? `${f.performingDoctorName}, Reg. no. ${f.performingDoctorRegistration ?? "________"}` : null} />
        <li className="grid grid-cols-[2.2rem_1fr] gap-1">
          <span>10.</span>
          <div>
            <p>Indication(s) for the diagnostic procedure (ticked):</p>
            <ul className="mt-1 grid grid-cols-1 gap-x-4 text-[12px]">
              {indications.map((i) => (
                <li key={i.code} className={f.indications.includes(i.code) ? "font-semibold" : "text-slate-500"}>
                  [{f.indications.includes(i.code) ? "✓" : " "}] {i.code}. {i.text}
                </li>
              ))}
            </ul>
          </div>
        </li>
        <Item n="11" label="Procedure carried out (non-invasive)" value={f.procedureDone} />
        <Item n="12" label="Date on which the declaration of the pregnant woman was obtained" value={f.declarationAt ? formatDateTime(f.declarationAt) : null} />
        <Item n="13" label="Date on which the procedure was carried out" value={f.performedOn ? formatDate(f.performedOn) : null} />
        <Item n="14" label="Result of the non-invasive procedure (in brief)" value={f.result} />
        <Item n="15" label="The result of the procedure was conveyed to ______________ on ______________" value="" blankLine={false} />
        <Item n="16" label="Any indication for MTP as per the abnormality detected" value={f.mtpAdvised === null ? null : f.mtpAdvised ? "Yes" : "No"} />
      </ol>
      <p className="mb-4 mt-6 text-right">Date: {formatDate(f.performedOn)} &nbsp; Place: {hospital?.city ?? "Chopda"}<br />
        <span className="mt-8 inline-block border-t border-slate-600 pt-1">Name, signature and registration no., with seal, of the doctor performing the procedure</span></p>

      <H>Section C: to be filled in connection with invasive procedures/tests only</H>
      <p className="mb-4 font-semibold">Not applicable. Invasive prenatal diagnostic procedures are not done at this centre.</p>

      <H>Declaration of the pregnant woman</H>
      <p className="mb-1">{wd.en}</p>
      {lang === "both" && <p className="mb-1" lang="mr">{wd.mr} <span className="text-[11px] text-slate-500">(Marathi wording: hospital to check)</span></p>}
      <div className="mb-2 mt-8 grid grid-cols-2 gap-6">
        <p className="border-t border-slate-600 pt-1">Signature / thumb impression of the pregnant woman{lang === "both" && <span lang="mr"> / गर्भवती स्त्रीची सही / अंगठ्याचा ठसा</span>}</p>
        <p className="border-t border-slate-600 pt-1">Date and time: {f.declarationAt ? formatDateTime(f.declarationAt) : ""}</p>
      </div>
      <p className="mb-4">In case of thumb impression, identified by (name, age, sex, relation, address and contact no.): {f.declarationWitness ?? "__________________________________"}
        <span className="mt-6 block border-t border-slate-600 pt-1">Signature of the person attesting the thumb mark</span></p>

      <H>Declaration of the doctor/person conducting ultrasonography/image scanning</H>
      <p className="mb-1">{doctorDeclaration(f.performingDoctorName, f.patientName)}</p>
      <div className="mb-4 mt-8 grid grid-cols-2 gap-6">
        <p className="border-t border-slate-600 pt-1">Name and signature of the person conducting the ultrasonography/image scanning</p>
        <p className="border-t border-slate-600 pt-1">Date: {f.doctorDeclarationAt ? formatDateTime(f.doctorDeclarationAt) : ""}</p>
      </div>

      <p className="rounded border-2 border-slate-800 px-3 py-2 text-center font-semibold">{sexNotice.en}{lang === "both" && <span className="block font-normal" lang="mr">{sexNotice.mr}</span>}</p>
      {f.amendmentCount > 0 && <p className="mt-3 text-xs">Corrected {f.amendmentCount}× after it was finished; each earlier version is kept in the hospital record.</p>}
      <p className="mt-3 text-xs text-slate-500">To be preserved for at least two years. The hospital checks this layout and wording against the Form F prescribed under the PC&amp;PNDT Rules as amended.</p>
      <p className="mt-4 text-center text-xs text-slate-500">Demo document generated by MediCore HMS from synthetic data.</p>
    </div>
  );
}

function H({ children }: { children: React.ReactNode }) {
  return <h2 className="mb-2 mt-4 border-b-2 border-slate-700 pb-0.5 font-semibold">{children}</h2>;
}

function Item({ n, label, value, blankLine = true }: { n: string; label: string; value: string | null | undefined; blankLine?: boolean }) {
  return (
    <li className="grid grid-cols-[2.2rem_1fr] gap-1">
      <span>{n}{/^\d+$/.test(n) ? "." : ""}</span>
      <p>{label}{blankLine && <>: <b>{value && value.trim() ? value : "________________"}</b></>}</p>
    </li>
  );
}
