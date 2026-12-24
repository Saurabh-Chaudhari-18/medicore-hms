"use client";

import { useEffect, useState } from "react";
import { api } from "@/lib/api";
import { printSentence, type PrintLang } from "@/lib/patientText";
import type { PatientCommunication, PrescriptionDirection, PrescriptionDirections } from "@/lib/types";

/**
 * The language of a patient printout: Marathi with English when the patient reads Marathi, otherwise English.
 * Staff can switch it on the print screen before printing.
 */
export function usePrintLanguage(patientId: string | null | undefined): [PrintLang, (l: PrintLang) => void] {
  const [lang, setLang] = useState<PrintLang>("en");
  const [chosen, setChosen] = useState(false);
  useEffect(() => {
    if (!patientId || chosen) return;
    api<PatientCommunication>(`/patients/${patientId}/communication`)
      .then((c) => setLang(c.preferredLanguage === "mr" ? "both" : "en"))
      .catch(() => undefined);
  }, [patientId, chosen]);
  return [lang, (l: PrintLang) => { setChosen(true); setLang(l); }];
}

export function PrintLanguageToggle({ lang, onChange }: { lang: PrintLang; onChange: (l: PrintLang) => void }) {
  return (
    <div className="mb-6 flex flex-wrap items-center gap-2 print:hidden">
      <span className="text-sm text-slate-600">Print in</span>
      <div role="radiogroup" aria-label="Print language" className="flex gap-1 rounded-md border border-rule p-0.5">
        {([["en", "English"], ["both", "मराठी + English"]] as [PrintLang, string][]).map(([value, label]) => (
          <button key={value} type="button" role="radio" aria-checked={lang === value} onClick={() => onChange(value)}
                  className={`rounded px-3 py-1 text-sm ${lang === value ? "bg-ink text-white" : "text-slate-600 hover:bg-paper"}`}>
            {label}
          </button>
        ))}
      </div>
      <span className="text-xs text-slate-500">Set from the patient&apos;s language; change it here for this printout only.</span>
    </div>
  );
}

/** Each medicine's directions in plain Marathi, from the backend's translation of the doctor's shorthand. */
export function usePrescriptionDirections(consultationId: string | null | undefined): PrescriptionDirections | null {
  const [d, setD] = useState<PrescriptionDirections | null>(null);
  useEffect(() => {
    if (!consultationId) return;
    api<PrescriptionDirections>(`/prescriptions/${consultationId}/directions`).then(setD).catch(() => setD(null));
  }, [consultationId]);
  return d;
}

/** A row under a medicine with its directions in Marathi. Parts the app could not translate stay in English. */
export function MarathiDirectionRow({ direction, lang, colSpan }: {
  direction: PrescriptionDirection | undefined; lang: PrintLang; colSpan: number;
}) {
  if (lang !== "both" || !direction || !direction.marathi) return null;
  return (
    <tr className="border-b border-slate-200 align-top">
      <td />
      <td colSpan={colSpan} className="pb-1.5 pr-2 text-[15px] leading-snug" lang="mr">
        {direction.marathi}
      </td>
    </tr>
  );
}

/** The general instruction under the medicines, in Marathi as well when the printout is bilingual. */
export function PrintSentence({ which, lang, className = "" }: { which: keyof typeof printSentence; lang: PrintLang; className?: string }) {
  const s = printSentence[which];
  return (
    <p className={className}>
      {s.en}
      {lang === "both" && <span lang="mr" className="block">{s.mr}</span>}
    </p>
  );
}
