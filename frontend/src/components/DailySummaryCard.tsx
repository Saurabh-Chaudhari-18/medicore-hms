"use client";

import Link from "next/link";
import { MessageCircle } from "lucide-react";
import { useEffect, useState } from "react";
import { api, ApiError } from "@/lib/api";
import { formatRupees, formatShortDateTime } from "@/lib/format";
import { openWhatsApp } from "@/lib/whatsapp";
import type { DailySummary } from "@/lib/types";

/**
 * The owner's figures for today, for the owner dashboard: OPD, beds, collections, dues, lab and stock,
 * with a button that sends the summary to the owner's WhatsApp. Loads its own data from /api/daily-summary.
 */
export function DailySummaryCard() {
  const [s, setS] = useState<DailySummary | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [sentAt, setSentAt] = useState<string | null>(null);

  useEffect(() => {
    api<DailySummary>("/daily-summary").then((d) => { setS(d); setSentAt(d.lastSentAt); })
      .catch((err) => setError(err instanceof ApiError ? err.message : "Could not load today's summary"));
  }, []);

  async function send() {
    setError(null);
    try {
      await openWhatsApp(null, "/daily-summary/send");
      setSentAt(new Date().toISOString());
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not open WhatsApp");
    }
  }

  return (
    <section className="card">
      <div className="mb-3 flex flex-wrap items-start justify-between gap-2">
        <div>
          <h2 className="text-base font-semibold">Today at a glance</h2>
          <p className="text-xs text-slate-500">Live figures, also sent to the owner on WhatsApp</p>
        </div>
        <Link href="/daily-summary" className="text-sm text-brand-600 hover:underline">Full summary</Link>
      </div>
      {error && <p role="alert" className="mb-2 text-sm text-red-700">{error}</p>}
      {!s ? <p className="py-4 text-sm text-slate-500">{error ? "" : "Loading…"}</p> : (
        <>
          <dl className="grid grid-cols-2 gap-x-4 gap-y-3 text-sm sm:grid-cols-4">
            <Figure label="OPD visits" value={s.opdVisits} hint={`${s.newPatients} new patients`} />
            <Figure label="Beds in use" value={`${s.bedsOccupied}/${s.bedsTotal}`} hint={`${s.occupancyPercent}% · ${s.admissions} in, ${s.discharges} out`} />
            <Figure label="Collected today" value={formatRupees(s.collectionsTotal)}
                    hint={s.collections.map((c) => `${c.desk.split(" ")[0]} ${formatRupees(c.amount)}`).join(" · ")} />
            <Figure label="Outstanding" value={formatRupees(Number(s.opdOutstanding) + Number(s.ipdUnsettledAmount))}
                    hint={`${s.opdUnpaidBills} OPD bills, ${s.ipdUnsettledCount} discharged`} />
            <Figure label="Lab pending" value={s.labPending} hint={s.labUrgentPending > 0 ? `${s.labUrgentPending} urgent` : "none urgent"} />
            <Figure label="Low stock" value={s.lowStock} hint={`${s.outOfStock} out of stock, ${s.expiringSoon} expiring`} />
          </dl>
          <div className="mt-4 flex flex-wrap items-center gap-3 border-t border-rule pt-3">
            <button type="button" className="btn-secondary" disabled={!s.ownerConfigured} onClick={send}
                    title={s.ownerConfigured ? `To ${s.ownerName ?? "the owner"}, ${s.ownerPhoneMasked}` : undefined}>
              <MessageCircle className="h-4 w-4 text-emerald-700" aria-hidden />Send to owner on WhatsApp
            </button>
            <span className="text-xs text-slate-500">
              {!s.ownerConfigured ? <>Add the owner&apos;s number in <Link href="/settings/whatsapp" className="text-brand-600 hover:underline">WhatsApp messages</Link>.</>
                : sentAt ? `Sent today at ${formatShortDateTime(sentAt)}` : "Not sent today yet"}
            </span>
          </div>
        </>
      )}
    </section>
  );
}

function Figure({ label, value, hint }: { label: string; value: React.ReactNode; hint?: string }) {
  return (
    <div>
      <dt className="text-[13px] text-slate-500">{label}</dt>
      <dd className="font-condensed text-2xl font-semibold leading-tight">{value}</dd>
      {hint && <dd className="text-xs text-slate-500">{hint}</dd>}
    </div>
  );
}
