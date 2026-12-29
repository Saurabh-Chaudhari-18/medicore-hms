"use client";

import { useSearchParams } from "next/navigation";
import { Suspense, useEffect, useRef, useState } from "react";
import { PrintActions, PrintHeader } from "@/components/PrintHeader";
import { ErrorBanner, Loading } from "@/components/ui";
import { api } from "@/lib/api";
import { formatDate, formatDateTime } from "@/lib/format";
import { errorText, kg, monthLabel } from "@/lib/stores";
import type { BmwKg, BmwYear, Hospital } from "@/lib/types";

export default function BmwAnnualPrintPage() {
  return <Suspense fallback={<Loading />}><BmwAnnualPrint /></Suspense>;
}

function Row({ label, v }: { label: string; v: BmwKg }) {
  return (
    <tr className="border-b border-slate-200"><td className="py-1 pr-2">{label}</td><td className="py-1 pr-2 text-right">{kg(v.yellow)}</td><td className="py-1 pr-2 text-right">{kg(v.red)}</td>
      <td className="py-1 pr-2 text-right">{kg(v.white)}</td><td className="py-1 pr-2 text-right">{kg(v.blue)}</td><td className="py-1 text-right font-medium">{kg(v.total)}</td></tr>
  );
}

/**
 * The figures the annual report (Form IV, Bio-Medical Waste Management Rules, 2016) asks for, from the register.
 * Items the register cannot know (committee, training, accidents, treatment equipment) are left for the hospital to fill.
 */
function BmwAnnualPrint() {
  const year = Number(useSearchParams().get("year") ?? new Date().getFullYear());
  const [y, setY] = useState<BmwYear | null>(null);
  const [hospital, setHospital] = useState<Hospital | null>(null);
  const [error, setError] = useState<string | null>(null);
  const logged = useRef(false);
  useEffect(() => {
    api<BmwYear>(`/bmw/annual?year=${year}`).then((r) => {
      setY(r);
      if (!logged.current) { logged.current = true; api<void>(`/bmw/printed?report=annual&period=${r.year}`, { method: "POST" }).catch(() => undefined); }
    }).catch((err) => setError(errorText(err, "Could not load the annual figures")));
    api<Hospital>("/hospital").then(setHospital).catch(() => undefined);
  }, [year]);
  if (!y) return error ? <ErrorBanner message={error} /> : <Loading />;
  const head = <thead><tr className="border-y border-slate-500"><th className="py-1 pr-2" /><th className="py-1 pr-2 text-right">Yellow</th><th className="py-1 pr-2 text-right">Red</th>
    <th className="py-1 pr-2 text-right">White (sharps)</th><th className="py-1 pr-2 text-right">Blue (glass)</th><th className="py-1 text-right">Total kg</th></tr></thead>;
  return (
    <div className="mx-auto max-w-4xl bg-white p-8 text-[13px] text-slate-900 print:max-w-none print:p-0">
      <PrintActions backHref="/bmw" backLabel="Back to the waste register" />
      <PrintHeader hospital={hospital} title={`Biomedical waste: annual figures ${y.year}`} />
      <p className="mb-4">For the annual report in Form IV (Bio-Medical Waste Management Rules, 2016), period 1 January to 31 December {y.year}. Printed {formatDateTime(new Date().toISOString())}.</p>
      <h2 className="mb-1 font-semibold">1. Particulars of the health care facility</h2>
      <table className="mb-5 w-full border-collapse text-left">
        <tbody>
          <tr className="border-b border-slate-200"><td className="w-1/2 py-1 pr-2">Name of the health care facility</td><td className="py-1">{y.hospitalName}</td></tr>
          <tr className="border-b border-slate-200"><td className="py-1 pr-2">Address</td><td className="py-1">{y.hospitalAddress ?? "—"}</td></tr>
          <tr className="border-b border-slate-200"><td className="py-1 pr-2">Number of beds</td><td className="py-1">{y.beds}</td></tr>
          <tr className="border-b border-slate-200"><td className="py-1 pr-2">Authorisation number and validity</td><td className="py-1">{y.settings.authorisationNumber ?? "—"}{y.settings.authorisationValidUntil ? `, valid until ${formatDate(y.settings.authorisationValidUntil)}` : ""}</td></tr>
          <tr className="border-b border-slate-200"><td className="py-1 pr-2">Common bio-medical waste treatment facility</td><td className="py-1">{y.settings.cbwtfName ?? "—"}{y.settings.cbwtfAddress ? `, ${y.settings.cbwtfAddress}` : ""}</td></tr>
        </tbody>
      </table>
      <h2 className="mb-1 font-semibold">2. Quantity of waste generated or disposed (kg per annum, on a monthly average basis)</h2>
      <table className="mb-5 w-full border-collapse text-left">
        {head}
        <tbody>
          <Row label="Generated in the year" v={y.generated} />
          <Row label={`Monthly average (${y.monthsCounted} months with records)`} v={y.monthlyAverage} />
          <Row label="Handed over to the CBWTF for treatment and disposal" v={y.handedOver} />
        </tbody>
      </table>
      <p className="mb-5">Collections by the CBWTF in the year: {y.handovers}, with {y.bagsHandedOver.total} bags and containers. Days with waste weighed: {y.daysRecorded}.</p>
      <h2 className="mb-1 font-semibold">Month by month (generated)</h2>
      <table className="mb-5 w-full border-collapse text-left">
        {head}
        <tbody>{y.months.map((m) => <Row key={m.month} label={`${monthLabel(m.month)}${m.daysRecorded ? "" : " (no records)"}`} v={m.generated} />)}</tbody>
      </table>
      <p className="text-xs text-slate-600">To be completed by the hospital on Form IV: storage facility, treatment equipment, BMW committee and its meetings, training given, accidents and action taken, and the occupier&apos;s declaration.</p>
      <div className="mt-14 grid grid-cols-2 gap-10 break-inside-avoid">
        <p className="border-t border-slate-500 pt-1">Prepared by: BMW officer</p>
        <p className="border-t border-slate-500 pt-1 text-right">Occupier / head of the institution: signature and date</p>
      </div>
      <p className="mt-8 text-center text-xs text-slate-500">Printed by MediCore HMS from the biomedical waste register. Demo data is synthetic.</p>
    </div>
  );
}
