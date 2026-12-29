"use client";

import { useSearchParams } from "next/navigation";
import { Suspense, useEffect, useRef, useState } from "react";
import { PrintActions, PrintHeader } from "@/components/PrintHeader";
import { ErrorBanner, Loading } from "@/components/ui";
import { api } from "@/lib/api";
import { formatDate, formatDateTime } from "@/lib/format";
import { errorText, kg, monthLabel, thisMonth } from "@/lib/stores";
import type { BmwKg, BmwMonth, Hospital } from "@/lib/types";

export default function BmwMonthlyPrintPage() {
  return <Suspense fallback={<Loading />}><BmwMonthlyPrint /></Suspense>;
}

function Cells({ v }: { v: BmwKg }) {
  return <><td className="py-1 pr-2 text-right">{kg(v.yellow)}</td><td className="py-1 pr-2 text-right">{kg(v.red)}</td><td className="py-1 pr-2 text-right">{kg(v.white)}</td>
    <td className="py-1 pr-2 text-right">{kg(v.blue)}</td><td className="py-1 pr-2 text-right font-medium">{kg(v.total)}</td></>;
}

/** Monthly biomedical waste summary: day by day weights and collections by the CBWTF, with the month's totals. */
function BmwMonthlyPrint() {
  const month = useSearchParams().get("month") ?? thisMonth();
  const [s, setS] = useState<BmwMonth | null>(null);
  const [hospital, setHospital] = useState<Hospital | null>(null);
  const [error, setError] = useState<string | null>(null);
  const logged = useRef(false);
  useEffect(() => {
    api<BmwMonth>(`/bmw/monthly?month=${encodeURIComponent(month)}`).then((r) => {
      setS(r);
      if (!logged.current) { logged.current = true; api<void>(`/bmw/printed?report=monthly&period=${encodeURIComponent(r.month)}`, { method: "POST" }).catch(() => undefined); }
    }).catch((err) => setError(errorText(err, "Could not load the summary")));
    api<Hospital>("/hospital").then(setHospital).catch(() => undefined);
  }, [month]);
  if (!s) return error ? <ErrorBanner message={error} /> : <Loading />;
  return (
    <div className="mx-auto max-w-4xl bg-white p-8 text-[13px] text-slate-900 print:max-w-none print:p-0">
      <PrintActions backHref="/bmw" backLabel="Back to the waste register" />
      <PrintHeader hospital={hospital} title="Biomedical waste: monthly summary" />
      <div className="mb-4 grid grid-cols-2 gap-x-6 gap-y-1">
        <p><b>Month:</b> {monthLabel(s.month)}</p>
        <p className="text-right"><b>Printed:</b> {formatDateTime(new Date().toISOString())}</p>
        <p><b>Authorisation no.:</b> {s.settings.authorisationNumber ?? "—"}{s.settings.authorisationValidUntil ? `, valid until ${formatDate(s.settings.authorisationValidUntil)}` : ""}</p>
        <p className="text-right"><b>CBWTF:</b> {s.settings.cbwtfName ?? "—"}</p>
      </div>
      <table className="mb-5 w-full border-collapse text-left">
        <thead><tr className="border-y border-slate-500"><th className="py-1 pr-2">Date</th><th className="py-1 pr-2 text-right">Yellow</th><th className="py-1 pr-2 text-right">Red</th>
          <th className="py-1 pr-2 text-right">White (sharps)</th><th className="py-1 pr-2 text-right">Blue (glass)</th><th className="py-1 pr-2 text-right">Total kg</th><th className="py-1">Collected (manifest, kg)</th></tr></thead>
        <tbody>
          {s.days.map((d) => (
            <tr key={d.date} className="border-b border-slate-200">
              <td className="py-1 pr-2">{formatDate(d.date)}</td>
              {d.recorded ? <Cells v={d.generated} /> : <td colSpan={5} className="py-1 pr-2 text-right italic">not recorded</td>}
              <td className="py-1">{d.manifests.length ? `${d.manifests.join(", ")}: ${kg(d.handedOver.total)}` : ""}</td>
            </tr>
          ))}
        </tbody>
        <tfoot>
          <tr className="border-t border-slate-500 font-semibold"><td className="pt-1 pr-2">Generated</td><Cells v={s.generated} /><td /></tr>
          <tr className="font-semibold"><td className="pr-2">Handed over</td><Cells v={s.handedOver} /><td className="text-xs font-normal">{s.handovers} collections, {s.bagsHandedOver.total} bags and containers</td></tr>
        </tfoot>
      </table>
      <p>{s.daysRecorded} days recorded{ s.daysMissing ? `, ${s.daysMissing} days not recorded` : ""}. Average {kg(s.averagePerDay.total)} kg a day.</p>
      <div className="mt-14 grid grid-cols-2 gap-10 break-inside-avoid">
        <p className="border-t border-slate-500 pt-1">Nursing in-charge / BMW officer</p>
        <p className="border-t border-slate-500 pt-1 text-right">Medical superintendent, with date</p>
      </div>
      <p className="mt-8 text-center text-xs text-slate-500">Printed by MediCore HMS from the biomedical waste register. Demo data is synthetic.</p>
    </div>
  );
}
