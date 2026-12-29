"use client";

import { useSearchParams } from "next/navigation";
import { Suspense, useEffect, useRef, useState } from "react";
import { PrintActions, PrintHeader } from "@/components/PrintHeader";
import { ErrorBanner, Loading } from "@/components/ui";
import { api } from "@/lib/api";
import { formatDate, formatDateTime, formatShortDateTime } from "@/lib/format";
import { errorText, monthLabel, thisMonth } from "@/lib/stores";
import type { H1Register, Hospital } from "@/lib/types";

export default function H1RegisterPrintPage() {
  return <Suspense fallback={<Loading />}><H1RegisterPrint /></Suspense>;
}

/** The Schedule H1 register for one month, as kept under the Drugs and Cosmetics Rules (preserved for three years). */
function H1RegisterPrint() {
  const month = useSearchParams().get("month") ?? thisMonth();
  const [reg, setReg] = useState<H1Register | null>(null);
  const [hospital, setHospital] = useState<Hospital | null>(null);
  const [error, setError] = useState<string | null>(null);
  const logged = useRef(false);
  useEffect(() => {
    api<H1Register>(`/pharmacy/controlled/h1-register?month=${encodeURIComponent(month)}`).then((r) => {
      setReg(r);
      if (!logged.current) {
        logged.current = true;
        api<void>(`/pharmacy/controlled/printed?register=h1&month=${encodeURIComponent(month)}`, { method: "POST" }).catch(() => undefined);
      }
    }).catch((err) => setError(errorText(err, "Could not load the register")));
    api<Hospital>("/hospital").then(setHospital).catch(() => undefined);
  }, [month]);
  if (!reg) return error ? <ErrorBanner message={error} /> : <Loading />;
  return (
    <div className="mx-auto max-w-6xl bg-white p-8 text-[13px] text-slate-900 print:max-w-none print:p-0">
      <PrintActions backHref="/pharmacy/controlled" backLabel="Back to controlled drugs" />
      <PrintHeader hospital={hospital} title="Schedule H1 register" />
      <div className="mb-4 flex flex-wrap justify-between gap-2">
        <p><b>Month:</b> {monthLabel(reg.month)}. Sale of drugs specified in Schedule H1 (Drugs and Cosmetics Rules, 1945). To be preserved for three years.</p>
        <p><b>Printed:</b> {formatDateTime(new Date().toISOString())}</p>
      </div>
      <table className="w-full border-collapse text-left">
        <thead>
          <tr className="border-y border-slate-500 align-bottom">
            <th className="py-1 pr-2">Sr.</th><th className="py-1 pr-2">Date and bill no.</th><th className="py-1 pr-2">Name and address of the patient</th>
            <th className="py-1 pr-2">Name, address and registration no. of the prescriber</th><th className="py-1 pr-2">Name of the drug</th>
            <th className="py-1 pr-2">Batch</th><th className="py-1 pr-2 text-right">Quantity supplied</th><th className="py-1">Sold by</th>
          </tr>
        </thead>
        <tbody>
          {reg.rows.length === 0 && <tr><td colSpan={8} className="py-6 text-center text-slate-500">No sale of a Schedule H1 drug in this month.</td></tr>}
          {reg.rows.map((r) => (
            <tr key={`${r.saleId}-${r.serial}`} className="border-b border-slate-200 align-top">
              <td className="py-1 pr-2">{r.serial}</td>
              <td className="py-1 pr-2 whitespace-nowrap">{formatShortDateTime(r.soldAt)}<br />{r.saleNumber}</td>
              <td className="py-1 pr-2">{r.patientName ?? "—"}{r.uhid ? ` (${r.uhid})` : ""}<br />{r.patientAddress ?? "—"}</td>
              <td className="py-1 pr-2">{r.prescriberName ?? "—"}<br />{r.prescriberAddress ?? ""}<br />Reg. no. {r.prescriberRegNo ?? "not on file"}</td>
              <td className="py-1 pr-2">{r.medicineName}</td>
              <td className="py-1 pr-2 whitespace-nowrap">{r.batchNumber}<br />exp {formatDate(r.expiryDate).slice(3)}</td>
              <td className="py-1 pr-2 text-right">{r.quantity}</td>
              <td className="py-1">{r.soldByName ?? ""}</td>
            </tr>
          ))}
        </tbody>
        <tfoot><tr className="border-t border-slate-500 font-semibold"><td className="pt-1" colSpan={6}>{reg.rows.length} entries</td><td className="pt-1 text-right">{reg.totalQuantity}</td><td /></tr></tfoot>
      </table>
      <div className="mt-14 grid grid-cols-2 gap-10 break-inside-avoid">
        <p className="border-t border-slate-500 pt-1">Registered pharmacist: name and signature</p>
        <p className="border-t border-slate-500 pt-1 text-right">Checked by: medical superintendent, with date</p>
      </div>
      <p className="mt-8 text-center text-xs text-slate-500">Printed by MediCore HMS from the pharmacy&apos;s sales. Entries cannot be changed. Demo data is synthetic.</p>
    </div>
  );
}
