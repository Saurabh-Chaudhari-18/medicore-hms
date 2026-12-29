"use client";

import { Download, Printer } from "lucide-react";
import Link from "next/link";
import { FormEvent, useCallback, useEffect, useState } from "react";
import { SexNotice } from "@/components/radiology/SexNotice";
import { Empty, ErrorBanner, Field, Loading, PageHeader, StatStrip, SuccessBanner } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { formatDate, formatDateTime, todayIST } from "@/lib/format";
import { lastMonthIST, monthName } from "@/lib/radiology";
import { useSession } from "@/lib/session";
import type { FormFMonthlyReport } from "@/lib/types";

/**
 * The monthly report of every Form F, due with the Appropriate Authority by the 5th of the next month: the list,
 * a printout, a CSV file, and the admin's record of when it was sent.
 */
export default function FormFMonthlyPage() {
  const me = useSession();
  const [month, setMonth] = useState(lastMonthIST());
  const [r, setR] = useState<FormFMonthlyReport | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [sentOn, setSentOn] = useState(todayIST());
  const [reference, setReference] = useState("");

  useEffect(() => {
    const m = new URLSearchParams(window.location.search).get("month");
    if (m && /^\d{4}-\d{2}$/.test(m)) setMonth(m);
  }, []);
  const load = useCallback(() => {
    setR(null);
    api<FormFMonthlyReport>(`/radiology/form-f/monthly?month=${month}`).then(setR).catch((err) => setError(err instanceof ApiError ? err.message : "Could not load the report"));
  }, [month]);
  useEffect(load, [load]);

  async function markSent(e: FormEvent) {
    e.preventDefault();
    setError(null); setNotice(null);
    try {
      const updated = await api<FormFMonthlyReport>(`/radiology/form-f/monthly/${month}/sent`, { method: "POST", body: JSON.stringify({ sentOn, reference: reference || null }) });
      setR(updated);
      setNotice(`Recorded: the ${monthName(month)} report was sent on ${formatDate(sentOn)}.`);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not record it");
    }
  }

  const monthOver = month < todayIST().slice(0, 7);
  const finished = r ? r.rows.length - r.unfinished : 0;
  return (
    <div>
      <PageHeader title="Form F monthly report" subtitle="Every Form F of the month, for the PC&PNDT Appropriate Authority."
        actions={<>
          <input type="month" className="input w-44" value={month} max={todayIST().slice(0, 7)} onChange={(e) => e.target.value && setMonth(e.target.value)} aria-label="Month" />
          <Link href={`/print/form-f-monthly/${month}`} className="btn-secondary"><Printer className="h-4 w-4" aria-hidden />Print</Link>
          <a href={`/api/radiology/form-f/monthly.csv?month=${month}`} download className="btn-secondary"><Download className="h-4 w-4" aria-hidden />Download CSV</a>
        </>} />
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />
      {r && !r.sent && monthOver && (
        <p className={`${todayIST() > r.dueBy ? "alert-strip" : "notice-strip"} mb-4`}>
          <span>{todayIST() > r.dueBy ? <>Overdue: the {monthName(month)} report was due with the Appropriate Authority{r.appropriateAuthority ? ` (${r.appropriateAuthority})` : ""} by <b>{formatDate(r.dueBy)}</b> and is not recorded as sent.</>
            : <>Send the {monthName(month)} report to the Appropriate Authority{r.appropriateAuthority ? ` (${r.appropriateAuthority})` : ""} by <b>{formatDate(r.dueBy)}</b>, the 5th of the next month.</>}
            {r.unfinished > 0 && ` Finish the ${r.unfinished} open Form F first.`}</span>
        </p>
      )}
      {r?.sent && <SuccessBanner message={`Sent on ${formatDate(r.sent.sentOn)}${r.sent.reference ? `, reference ${r.sent.reference}` : ""} (${r.sent.formCount} forms). Recorded by ${r.sent.recordedByName} on ${formatDateTime(r.sent.recordedAt)}.`} />}
      {!monthOver && <p className="notice-strip mb-4">This month is not over yet. Its report is due by {r ? formatDate(r.dueBy) : "the 5th of next month"}.</p>}
      {r && !r.pcpndtRegistrationNumber && <p className="alert-strip mb-4">The hospital&apos;s PC&amp;PNDT registration number is not entered. The admin adds it under Imaging list &amp; PC&amp;PNDT.</p>}

      <div className="mb-6">
        <StatStrip items={[
          { label: `Form F in ${r ? monthName(r.month) : "…"}`, value: r ? r.rows.length : "…" },
          { label: "Finished", value: r ? finished : "…" },
          { label: "Not finished", value: r ? r.unfinished : "…", hint: r && r.unfinished > 0 ? "Listed in red below" : "None" },
          { label: "Due with the authority by", value: r ? formatDate(r.dueBy).slice(0, 5) : "…", hint: r ? formatDate(r.dueBy) : undefined },
        ]} />
      </div>
      <SexNotice className="mb-4" />
      <div className="card overflow-x-auto p-0">
        {r === null ? <Loading /> : r.rows.length === 0 ? <Empty>No Form F in {monthName(month)}.</Empty> : (
          <table className="w-full text-left text-[13px]">
            <thead className="register-head">
              <tr>
                <th className="px-3">Serial no.</th><th className="px-3">Declaration / scan</th><th className="px-3">Woman</th>
                <th className="px-3">Address, phone</th><th className="px-3">Living children</th><th className="px-3">Referred by</th>
                <th className="px-3">LMP, weeks</th><th className="px-3">Indications</th><th className="px-3">Result</th><th className="px-3">MTP</th><th className="px-3">Doctor</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-rule align-top">
              {r.rows.map((x) => (
                <tr key={x.formId} className={x.status === "FINISHED" ? "" : "bg-red-50"}>
                  <td className="whitespace-nowrap px-3 py-2">
                    {me.role === "ADMIN" || me.role === "DOCTOR" ? <Link href={`/radiology/form-f/${x.formId}`} className="link">{x.serialNumber}</Link> : x.serialNumber}
                    {x.status !== "FINISHED" && <span className="block text-xs font-semibold text-red-700">Not finished</span>}
                  </td>
                  <td className="whitespace-nowrap px-3 py-2">{formatDate(x.declarationDate)}<span className="block text-slate-500">{formatDate(x.performedOn)}</span></td>
                  <td className="min-w-40 px-3 py-2"><span className="font-medium">{x.patientName}</span>, {x.patientAge}<span className="block text-slate-500">{x.relative}</span></td>
                  <td className="min-w-48 px-3 py-2">{x.address}<span className="block text-slate-500">{x.phone}</span></td>
                  <td className="min-w-28 px-3 py-2">{x.livingSons ?? "—"} S, {x.livingDaughters ?? "—"} D<span className="block text-slate-500">{x.children}</span></td>
                  <td className="min-w-40 px-3 py-2">{x.referredBy}</td>
                  <td className="whitespace-nowrap px-3 py-2">{formatDate(x.lmp)}<span className="block text-slate-500">{x.weeksOfPregnancy} wk</span></td>
                  <td className="px-3 py-2 tabular-nums">{x.indications.join(", ")}</td>
                  <td className="min-w-56 px-3 py-2">{x.result}</td>
                  <td className="px-3 py-2">{x.mtpAdvised === null ? "—" : x.mtpAdvised ? "Yes" : "No"}</td>
                  <td className="min-w-32 px-3 py-2">{x.doctorName}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>
      {me.role === "ADMIN" && r && !r.sent && monthOver && (
        <form onSubmit={markSent} className="card mt-6 flex flex-wrap items-end gap-3">
          <Field label="Date sent to the Appropriate Authority"><input type="date" className="input w-44" value={sentOn} max={todayIST()} onChange={(e) => setSentOn(e.target.value)} /></Field>
          <Field label="Reference (inward no., email or online acknowledgement)" className="min-w-72 flex-1"><input className="input" maxLength={200} value={reference} onChange={(e) => setReference(e.target.value)} /></Field>
          <button className="btn-primary" disabled={r.unfinished > 0}>Record the report as sent</button>
        </form>
      )}
      <p className="mt-3 text-xs text-slate-500">Each print and CSV download is recorded in the audit log. Check the columns against the format your Appropriate Authority asks for.</p>
    </div>
  );
}
