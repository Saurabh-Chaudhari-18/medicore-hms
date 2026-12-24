"use client";

import { useSearchParams } from "next/navigation";
import { Suspense, useEffect, useState } from "react";
import { PrintActions, PrintHeader } from "@/components/PrintHeader";
import { ErrorBanner, Loading } from "@/components/ui";
import { api, ApiError, roleLabel, type Role } from "@/lib/api";
import { formatDate, formatDateTime, formatTime } from "@/lib/format";
import { cashKindLabel, money, streamLabel } from "@/lib/money";
import type { CashDayReport, Hospital } from "@/lib/types";

export default function DayEndPrintPage() {
  return <Suspense fallback={<Loading />}><DayEndPrint /></Suspense>;
}

function DayEndPrint() {
  const params = useSearchParams();
  const [r, setR] = useState<CashDayReport | null>(null);
  const [hospital, setHospital] = useState<Hospital | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    const q = new URLSearchParams();
    if (params.get("date")) q.set("date", params.get("date")!);
    if (params.get("userId")) q.set("userId", params.get("userId")!);
    api<CashDayReport>(`/cash/day?${q}`).then(setR).catch((err) => setError(err instanceof ApiError ? err.message : "Could not load the report"));
    api<Hospital>("/hospital").then(setHospital).catch(() => undefined);
  }, [params]);
  if (!r) return error ? <ErrorBanner message={error} /> : <Loading />;
  const c = r.closed;
  return (
    <div className="mx-auto max-w-3xl bg-white p-8 text-sm text-slate-900 print:p-0">
      <PrintActions backHref="/cash" backLabel="Back to day-end cash" />
      <PrintHeader hospital={hospital} title="Day-end cash report" />
      <div className="mb-5 grid grid-cols-2 gap-x-6 gap-y-1">
        <p><b>Date:</b> {formatDate(r.date)}</p>
        <p className="text-right"><b>Staff:</b> {r.userName} ({roleLabel[r.role as Role] ?? r.role})</p>
        <p><b>Status:</b> {c ? `Closed at ${formatDateTime(c.closedAt)}` : "Not closed"}</p>
        <p className="text-right"><b>Printed:</b> {formatDateTime(new Date().toISOString())}</p>
      </div>
      <table className="mb-5 w-full border-collapse text-left">
        <thead><tr className="border-b border-slate-400"><th className="py-1">Counter</th><th className="py-1 text-right">Cash</th><th className="py-1 text-right">UPI</th><th className="py-1 text-right">Card</th><th className="py-1 text-right">Total</th></tr></thead>
        <tbody>
          {r.streams.map((s) => (
            <tr key={s.stream} className="border-b border-slate-200">
              <td className="py-1">{streamLabel[s.stream]}</td><td className="py-1 text-right">{money(s.cash)}</td><td className="py-1 text-right">{money(s.upi)}</td>
              <td className="py-1 text-right">{money(s.card)}</td><td className="py-1 text-right">{money(s.total)}</td>
            </tr>
          ))}
        </tbody>
        <tfoot><tr className="font-semibold"><td className="pt-1">Total</td><td className="pt-1 text-right">{money(r.netCash)}</td><td className="pt-1 text-right">{money(r.upiTotal)}</td><td className="pt-1 text-right">{money(r.cardTotal)}</td><td className="pt-1 text-right">{money(r.netTotal)}</td></tr></tfoot>
      </table>
      <div className="mb-6 ml-auto w-80 space-y-1">
        <p className="flex justify-between"><span>Opening float</span><span>{c ? money(c.openingFloat) : "—"}</span></p>
        <p className="flex justify-between"><span>Cash received</span><span>+ {money(r.cashIn)}</span></p>
        <p className="flex justify-between"><span>Cash refunds paid</span><span>− {money(r.cashOut)}</span></p>
        <p className="flex justify-between border-t border-slate-400 pt-1 font-semibold"><span>Cash expected</span><span>{c ? money(c.expectedCash) : "—"}</span></p>
        <p className="flex justify-between font-semibold"><span>Cash counted</span><span>{c ? money(c.countedCash) : "—"}</span></p>
        <p className="flex justify-between border-t border-slate-400 pt-1 text-base font-bold"><span>Difference</span><span>{c ? money(c.difference) : "—"}</span></p>
        {c?.differenceReason && <p className="text-slate-600">Reason: {c.differenceReason}</p>}
      </div>
      <p className="mb-1 font-semibold">Entries ({r.entries.length})</p>
      <table className="w-full border-collapse text-left text-[13px]">
        <thead><tr className="border-b border-slate-400"><th className="py-0.5">Time</th><th className="py-0.5">Receipt / bill</th><th className="py-0.5">For</th><th className="py-0.5">Patient</th><th className="py-0.5">Mode</th><th className="py-0.5 text-right">Amount</th></tr></thead>
        <tbody>
          {r.entries.map((e) => (
            <tr key={e.number + e.at} className="border-b border-slate-200">
              <td className="py-0.5">{formatTime(new Date(e.at).toLocaleTimeString("en-GB", { timeZone: "Asia/Kolkata" }))}</td><td className="py-0.5">{e.number}</td>
              <td className="py-0.5">{cashKindLabel[e.kind] ?? e.kind}</td><td className="py-0.5">{e.patientName ?? "—"}</td><td className="py-0.5">{e.mode}</td>
              <td className="py-0.5 text-right">{money(e.amount)}</td>
            </tr>
          ))}
        </tbody>
      </table>
      <div className="mt-12 grid grid-cols-2 gap-10 text-center text-xs">
        <p className="border-t border-slate-400 pt-1">Handed over by ({r.userName})</p>
        <p className="border-t border-slate-400 pt-1">Received by (accounts / admin)</p>
      </div>
      <p className="mt-10 text-center text-xs text-slate-500">Demo document generated by MediCore HMS from synthetic data.</p>
    </div>
  );
}
