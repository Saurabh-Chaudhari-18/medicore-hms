"use client";

import { useSearchParams } from "next/navigation";
import { Suspense, useEffect, useRef, useState } from "react";
import { PrintActions, PrintHeader } from "@/components/PrintHeader";
import { ErrorBanner, Loading } from "@/components/ui";
import { api } from "@/lib/api";
import { formatDate, formatDateTime, formatShortDateTime } from "@/lib/format";
import { errorText, monthLabel, scheduleLabel, thisMonth } from "@/lib/stores";
import type { Hospital, NarcoticLedger } from "@/lib/types";

export default function NarcoticsRegisterPrintPage() {
  return <Suspense fallback={<Loading />}><NarcoticsRegisterPrint /></Suspense>;
}

/** One medicine's page of the narcotics / Schedule X register for one month: opening, every movement, closing. */
function NarcoticsRegisterPrint() {
  const params = useSearchParams();
  const medicineId = params.get("medicineId") ?? "";
  const month = params.get("month") ?? thisMonth();
  const [l, setL] = useState<NarcoticLedger | null>(null);
  const [hospital, setHospital] = useState<Hospital | null>(null);
  const [error, setError] = useState<string | null>(null);
  const logged = useRef(false);
  useEffect(() => {
    if (!/^[0-9a-f-]{36}$/.test(medicineId)) { setError("Choose the medicine on the Controlled drugs screen first."); return; }
    api<NarcoticLedger>(`/pharmacy/controlled/ledger/${medicineId}?month=${encodeURIComponent(month)}`).then((r) => {
      setL(r);
      if (!logged.current) {
        logged.current = true;
        api<void>(`/pharmacy/controlled/printed?register=narcotics&medicineId=${medicineId}&month=${encodeURIComponent(month)}`, { method: "POST" }).catch(() => undefined);
      }
    }).catch((err) => setError(errorText(err, "Could not load the register")));
    api<Hospital>("/hospital").then(setHospital).catch(() => undefined);
  }, [medicineId, month]);
  if (!l) return error ? <ErrorBanner message={error} /> : <Loading />;
  const current = month === thisMonth();
  return (
    <div className="mx-auto max-w-5xl bg-white p-8 text-[13px] text-slate-900 print:max-w-none print:p-0">
      <PrintActions backHref="/pharmacy/controlled" backLabel="Back to controlled drugs" />
      <PrintHeader hospital={hospital} title={l.schedule === "X" ? "Schedule X register" : "Narcotic drugs register"} />
      <div className="mb-4 grid grid-cols-2 gap-x-6 gap-y-1">
        <p><b>Drug:</b> {l.medicineName} ({scheduleLabel[l.schedule]})</p>
        <p className="text-right"><b>Month:</b> {monthLabel(l.month)}</p>
        <p><b>Opening balance:</b> {l.opening}</p>
        <p className="text-right"><b>Printed:</b> {formatDateTime(new Date().toISOString())}</p>
      </div>
      <table className="w-full border-collapse text-left">
        <thead>
          <tr className="border-y border-slate-500 align-bottom">
            <th className="py-1 pr-2">Date</th><th className="py-1 pr-2">Particulars (supplier, patient and prescriber, witnesses)</th><th className="py-1 pr-2">Batch</th>
            <th className="py-1 pr-2 text-right">Received</th><th className="py-1 pr-2 text-right">Issued</th><th className="py-1 pr-2 text-right">Destroyed</th>
            <th className="py-1 pr-2 text-right">Balance</th><th className="py-1">Entered by</th>
          </tr>
        </thead>
        <tbody>
          <tr className="border-b border-slate-200"><td className="py-1 pr-2">{formatDate(`${l.month}-01`)}</td><td className="py-1 pr-2" colSpan={5}>Opening balance</td><td className="py-1 pr-2 text-right">{l.opening}</td><td /></tr>
          {l.entries.map((e, i) => (
            <tr key={i} className={`border-b border-slate-200 align-top ${e.kind === "COUNT" ? "italic" : ""}`}>
              <td className="py-1 pr-2 whitespace-nowrap">{formatShortDateTime(e.at)}</td>
              <td className="py-1 pr-2">{e.particulars}{e.reference ? ` (${e.reference})` : ""}</td>
              <td className="py-1 pr-2">{e.batchNumber ?? ""}</td>
              <td className="py-1 pr-2 text-right">{e.received || ""}</td>
              <td className="py-1 pr-2 text-right">{e.issued || ""}</td>
              <td className="py-1 pr-2 text-right">{e.destroyed || (e.adjusted ? e.adjusted : "")}</td>
              <td className="py-1 pr-2 text-right">{e.balance}</td>
              <td className="py-1">{e.byName ?? ""}</td>
            </tr>
          ))}
        </tbody>
        <tfoot>
          <tr className="border-t border-slate-500 font-semibold">
            <td className="pt-1" colSpan={3}>{current ? "Balance at printing" : "Closing balance"}</td>
            <td className="pt-1 pr-2 text-right">{l.received}</td><td className="pt-1 pr-2 text-right">{l.issuedSales + l.issuedWard}</td>
            <td className="pt-1 pr-2 text-right">{l.destroyed}</td><td className="pt-1 pr-2 text-right">{l.closing}</td><td />
          </tr>
        </tfoot>
      </table>
      <div className="mt-14 grid grid-cols-2 gap-10 break-inside-avoid">
        <p className="border-t border-slate-500 pt-1">Pharmacist in charge of narcotics: name and signature</p>
        <p className="border-t border-slate-500 pt-1 text-right">Medical superintendent: signature and date</p>
      </div>
      <p className="mt-8 text-center text-xs text-slate-500">Printed by MediCore HMS from the stock records. Entries cannot be changed. Demo data is synthetic.</p>
    </div>
  );
}
