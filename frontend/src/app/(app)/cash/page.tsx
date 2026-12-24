"use client";

import { Lock, Printer, Unlock } from "lucide-react";
import Link from "next/link";
import { FormEvent, useCallback, useEffect, useState } from "react";
import { Badge, Empty, ErrorBanner, Field, Loading, PageHeader, SuccessBanner } from "@/components/ui";
import { api, ApiError, roleLabel, type Role } from "@/lib/api";
import { formatDate, formatShortDateTime, formatTime, todayIST } from "@/lib/format";
import { cashKindLabel, money, streamLabel } from "@/lib/money";
import { useSession } from "@/lib/session";
import type { CashDayReport, CashStaffDay } from "@/lib/types";

export default function DayEndCashPage() {
  const me = useSession();
  const admin = me.role === "ADMIN";
  const [date, setDate] = useState(todayIST());
  const [userId, setUserId] = useState<string | null>(null);
  const [overview, setOverview] = useState<CashStaffDay[] | null>(null);
  const [report, setReport] = useState<CashDayReport | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  useEffect(() => {
    // A link can open a given day: /cash?date=2026-12-24
    const d = new URLSearchParams(window.location.search).get("date");
    if (d && /^\d{4}-\d{2}-\d{2}$/.test(d)) setDate(d);
  }, []);

  const load = useCallback(() => {
    const params = new URLSearchParams({ date });
    if (userId) params.set("userId", userId);
    api<CashDayReport>(`/cash/day?${params}`).then(setReport).catch((err) => setError(err instanceof ApiError ? err.message : "Could not load the day"));
    if (admin) api<CashStaffDay[]>(`/cash/overview?date=${date}`).then(setOverview).catch(() => setOverview([]));
  }, [date, userId, admin]);
  useEffect(load, [load]);

  const mine = !userId || userId === me.userId;
  return (
    <div>
      <PageHeader title="Day-end cash"
                  subtitle={admin ? "Each person who takes money closes their own day. You see everyone and can reopen a day." : "Count the cash in your drawer and close your day."}
                  actions={<>
                    <input type="date" className="input w-44" max={todayIST()} value={date} onChange={(e) => { setDate(e.target.value); setNotice(null); }} aria-label="Date" />
                    {report && <Link href={`/print/day-end?date=${date}${userId ? `&userId=${userId}` : ""}`} className="btn-secondary"><Printer className="h-4 w-4" aria-hidden />Print report</Link>}
                  </>} />
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />

      {admin && (
        <section className="mb-6">
          <h2 className="mb-2 text-sm font-semibold text-slate-700">Everyone who took money on {formatDate(date)}</h2>
          <div className="card overflow-x-auto p-0">
            {overview === null ? <Loading /> : overview.length === 0 ? <Empty>No money was taken on this day.</Empty> : (
              <table className="w-full text-left text-sm">
                <thead className="register-head"><tr><th className="px-4">Staff</th><th className="px-4 text-right">Entries</th><th className="px-4 text-right">Cash (net)</th><th className="px-4 text-right">UPI</th><th className="px-4 text-right">Card</th><th className="px-4 text-right">Total</th><th className="px-4">Day</th><th className="px-4" /></tr></thead>
                <tbody className="divide-y divide-rule">
                  {overview.map((s) => (
                    <tr key={s.userId} className={(userId ?? me.userId) === s.userId ? "bg-paper" : ""}>
                      <td className="px-4 py-2.5">{s.name}<p className="text-xs text-slate-500">{roleLabel[s.role as Role] ?? s.role}</p></td>
                      <td className="px-4 py-2.5 text-right tabular-nums">{s.entries}</td>
                      <td className="px-4 py-2.5 text-right tabular-nums">{money(s.cash)}</td>
                      <td className="px-4 py-2.5 text-right tabular-nums">{money(s.upi)}</td>
                      <td className="px-4 py-2.5 text-right tabular-nums">{money(s.card)}</td>
                      <td className="px-4 py-2.5 text-right font-medium tabular-nums">{money(s.total)}</td>
                      <td className="px-4 py-2.5">
                        <Badge value={s.status === "CLOSED" ? "COMPLETED" : s.status === "REOPENED" ? "WAITING" : "BOOKED"}
                               label={s.status === "CLOSED" ? (s.difference && Number(s.difference) !== 0 ? `Closed, ${Number(s.difference) > 0 ? "+" : "−"}${money(Math.abs(Number(s.difference)))}` : "Closed") : s.status === "REOPENED" ? "Reopened" : "Open"} />
                      </td>
                      <td className="px-4 py-2.5 text-right"><button className="text-sm text-brand-600 hover:underline" onClick={() => setUserId(s.userId === me.userId ? null : s.userId)}>View</button></td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </div>
        </section>
      )}

      {!report ? <Loading /> : (
        <div className="grid items-start gap-6 xl:grid-cols-[1fr_360px]">
          <div className="min-w-0 space-y-5">
            <h2 className="font-semibold">{mine ? "Your collections" : `${report.userName}'s collections`} · {formatDate(report.date)}</h2>
            <div className="card overflow-x-auto p-0">
              <table className="w-full text-left text-sm">
                <thead className="register-head"><tr><th className="px-4">Counter</th><th className="px-4 text-right">Cash</th><th className="px-4 text-right">UPI</th><th className="px-4 text-right">Card</th><th className="px-4 text-right">Total</th></tr></thead>
                <tbody className="divide-y divide-rule">
                  {report.streams.map((s) => (
                    <tr key={s.stream}>
                      <td className="px-4 py-2.5">{streamLabel[s.stream]}</td>
                      <td className="px-4 py-2.5 text-right tabular-nums">{money(s.cash)}</td>
                      <td className="px-4 py-2.5 text-right tabular-nums">{money(s.upi)}</td>
                      <td className="px-4 py-2.5 text-right tabular-nums">{money(s.card)}</td>
                      <td className="px-4 py-2.5 text-right tabular-nums">{money(s.total)}</td>
                    </tr>
                  ))}
                </tbody>
                <tfoot>
                  <tr className="border-t border-rule font-semibold">
                    <td className="px-4 py-2.5">Total</td>
                    <td className="px-4 py-2.5 text-right tabular-nums">{money(report.netCash)}</td>
                    <td className="px-4 py-2.5 text-right tabular-nums">{money(report.upiTotal)}</td>
                    <td className="px-4 py-2.5 text-right tabular-nums">{money(report.cardTotal)}</td>
                    <td className="px-4 py-2.5 text-right tabular-nums">{money(report.netTotal)}</td>
                  </tr>
                  {Number(report.cashOut) > 0 && (
                    <tr className="text-slate-500"><td className="px-4 pb-2.5" colSpan={5}>Cash includes {money(report.cashIn)} received and {money(report.cashOut)} paid out as refunds.</td></tr>
                  )}
                </tfoot>
              </table>
            </div>

            <div className="card p-0">
              <h3 className="border-b border-rule px-5 py-3 font-semibold">Entries ({report.entries.length})</h3>
              {report.entries.length === 0 ? <Empty>No money taken on this day.</Empty> : (
                <div className="max-h-[480px] overflow-y-auto">
                  <table className="w-full text-left text-sm">
                    <thead className="register-head sticky top-0"><tr><th className="px-4">Time</th><th className="px-4">Receipt / bill</th><th className="px-4">For</th><th className="px-4">Patient</th><th className="px-4">Mode</th><th className="px-4 text-right">Amount</th></tr></thead>
                    <tbody className="divide-y divide-rule">
                      {report.entries.map((e) => (
                        <tr key={e.number + e.at}>
                          <td className="px-4 py-2 tabular-nums text-slate-500">{formatTime(new Date(e.at).toLocaleTimeString("en-GB", { timeZone: "Asia/Kolkata" }))}</td>
                          <td className="whitespace-nowrap px-4 py-2">{e.number}</td>
                          <td className="whitespace-nowrap px-4 py-2">{cashKindLabel[e.kind] ?? e.kind}</td>
                          <td className="px-4 py-2">{e.patientName ?? "—"}</td>
                          <td className="px-4 py-2">{e.mode === "CASH" ? "Cash" : e.mode === "UPI" ? "UPI" : "Card"}{e.reference ? <span className="block text-xs text-slate-500">{e.reference}</span> : null}</td>
                          <td className={`px-4 py-2 text-right tabular-nums ${Number(e.amount) < 0 ? "text-marigold-700" : ""}`}>{Number(e.amount) < 0 ? "− " : ""}{money(Math.abs(Number(e.amount)))}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </div>
          </div>

          <aside className="space-y-5 xl:sticky xl:top-24">
            {report.closed ? <ClosedPanel report={report} onReopened={(r) => { setReport(r); setNotice("Day reopened. The cashier can take payments again and close once more."); load(); }} />
              : report.canClose ? <ClosePanel report={report} onClosed={(r) => { setReport(r); setNotice("Day closed. Payments from you for this date are now refused."); load(); }} />
              : (
                <div className="card text-sm text-slate-600">
                  <p className="font-medium text-ink">Not closed yet</p>
                  <p className="mt-1">{mine ? "This day is still open." : `${report.userName} has not closed this day yet.`}</p>
                </div>
              )}
            {report.history.filter((h) => h.status === "REOPENED").map((h) => (
              <div key={h.id} className="card space-y-1 text-sm">
                <p className="font-medium">Closed at {formatShortDateTime(h.closedAt)}, reopened</p>
                <p className="text-slate-600">Counted {money(h.countedCash)} against {money(h.expectedCash)} expected.</p>
                <p className="text-slate-600">Reopened by {h.reopenedByName} at {formatShortDateTime(h.reopenedAt)}: {h.reopenReason}</p>
              </div>
            ))}
          </aside>
        </div>
      )}
    </div>
  );
}

function ClosePanel({ report, onClosed }: { report: CashDayReport; onClosed: (r: CashDayReport) => void }) {
  const [opening, setOpening] = useState(String(report.history[0]?.openingFloat ?? 2000));
  const [counted, setCounted] = useState("");
  const [reason, setReason] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const expected = Number(opening || 0) + Number(report.cashIn) - Number(report.cashOut);
  const difference = counted === "" ? null : Math.round((Number(counted) - expected) * 100) / 100;

  async function close(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      onClosed(await api<CashDayReport>("/cash/close", { method: "POST", body: JSON.stringify({
        date: report.date, openingFloat: Number(opening || 0), countedCash: Number(counted), differenceReason: reason || null,
      }) }));
    } catch (err) {
      setError(err instanceof ApiError ? (Object.values(err.fields ?? {})[0] ?? err.message) : "Could not close the day");
    }
    setBusy(false);
  }

  return (
    <form onSubmit={close} className="card space-y-4">
      <h3 className="flex items-center gap-2 font-semibold"><Lock className="h-4 w-4" aria-hidden />Close my day</h3>
      <ErrorBanner message={error} />
      <Field label="Opening float (₹)" hint="Change kept in the drawer at the start of the day">
        <input className="input" inputMode="decimal" value={opening} onChange={(e) => setOpening(e.target.value.replace(/[^\d.]/g, ""))} />
      </Field>
      <dl className="space-y-1 rounded-md bg-paper px-3 py-2.5 text-sm">
        <div className="flex justify-between"><dt>Opening float</dt><dd className="tabular-nums">{money(Number(opening || 0))}</dd></div>
        <div className="flex justify-between"><dt>Cash received</dt><dd className="tabular-nums">+ {money(report.cashIn)}</dd></div>
        {Number(report.cashOut) > 0 && <div className="flex justify-between"><dt>Cash refunds paid</dt><dd className="tabular-nums">− {money(report.cashOut)}</dd></div>}
        <div className="flex justify-between border-t border-rule pt-1 font-semibold"><dt>Cash expected in the drawer</dt><dd className="tabular-nums">{money(expected)}</dd></div>
      </dl>
      <Field label="Cash counted (₹)">
        <input className="input" required inputMode="decimal" value={counted} onChange={(e) => setCounted(e.target.value.replace(/[^\d.]/g, ""))} />
      </Field>
      {difference !== null && (
        <p className={`text-sm font-medium ${difference === 0 ? "text-emerald-700" : "text-red-700"}`}>
          {difference === 0 ? "Matches the expected cash." : `${difference > 0 ? "More" : "Less"} than expected by ${money(Math.abs(difference))}.`}
        </p>
      )}
      {difference !== null && difference !== 0 && (
        <Field label="Reason for the difference">
          <input className="input" required maxLength={300} value={reason} onChange={(e) => setReason(e.target.value)} />
        </Field>
      )}
      <p className="text-xs text-slate-500">UPI {money(report.upiTotal)} and card {money(report.cardTotal)} are checked against the bank and machine slips; they are not counted here.
        After closing, any more payments or refunds from you for {formatDate(report.date)} are refused until the admin reopens the day.</p>
      <button className="btn-primary w-full" disabled={busy || counted === ""}>{busy ? "Closing…" : "Close my day"}</button>
    </form>
  );
}

function ClosedPanel({ report, onReopened }: { report: CashDayReport; onReopened: (r: CashDayReport) => void }) {
  const c = report.closed!;
  const [reason, setReason] = useState("");
  const [open, setOpen] = useState(false);
  const [error, setError] = useState<string | null>(null);
  async function reopen(e: FormEvent) {
    e.preventDefault();
    setError(null);
    try {
      onReopened(await api<CashDayReport>(`/cash/closes/${c.id}/reopen`, { method: "POST", body: JSON.stringify({ reason }) }));
    } catch (err) {
      setError(err instanceof ApiError ? (Object.values(err.fields ?? {})[0] ?? err.message) : "Could not reopen the day");
    }
  }
  const diff = Number(c.difference);
  return (
    <div className="card space-y-3 text-sm">
      <h3 className="flex items-center gap-2 font-semibold"><Lock className="h-4 w-4 text-emerald-700" aria-hidden />Day closed</h3>
      <p className="text-slate-600">By {c.closedByName} at {formatShortDateTime(c.closedAt)}</p>
      <dl className="space-y-1 rounded-md bg-paper px-3 py-2.5">
        <div className="flex justify-between"><dt>Opening float</dt><dd className="tabular-nums">{money(c.openingFloat)}</dd></div>
        <div className="flex justify-between"><dt>Cash received</dt><dd className="tabular-nums">+ {money(c.cashIn)}</dd></div>
        {Number(c.cashOut) > 0 && <div className="flex justify-between"><dt>Refunds paid</dt><dd className="tabular-nums">− {money(c.cashOut)}</dd></div>}
        <div className="flex justify-between font-medium"><dt>Expected</dt><dd className="tabular-nums">{money(c.expectedCash)}</dd></div>
        <div className="flex justify-between font-medium"><dt>Counted</dt><dd className="tabular-nums">{money(c.countedCash)}</dd></div>
        <div className={`flex justify-between border-t border-rule pt-1 font-semibold ${diff === 0 ? "text-emerald-700" : "text-red-700"}`}>
          <dt>Difference</dt><dd className="tabular-nums">{diff === 0 ? "None" : `${diff > 0 ? "+" : "−"} ${money(Math.abs(diff))}`}</dd>
        </div>
      </dl>
      {c.differenceReason && <p><span className="text-slate-500">Reason:</span> {c.differenceReason}</p>}
      <p className="text-slate-600">UPI {money(c.upiTotal)} · Card {money(c.cardTotal)} · {c.entries} entries</p>
      {report.canReopen && (!open ? (
        <button className="btn-secondary w-full" onClick={() => setOpen(true)}><Unlock className="h-4 w-4" aria-hidden />Reopen this day</button>
      ) : (
        <form onSubmit={reopen} className="space-y-2 border-t border-rule pt-3">
          <ErrorBanner message={error} />
          <Field label="Why reopen?"><input className="input" required maxLength={300} value={reason} onChange={(e) => setReason(e.target.value)} placeholder="For example: a late deposit to record" /></Field>
          <button className="btn-primary w-full">Reopen the day</button>
        </form>
      ))}
    </div>
  );
}
