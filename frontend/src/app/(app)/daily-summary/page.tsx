"use client";

import Link from "next/link";
import { MessageCircle } from "lucide-react";
import { useEffect, useState } from "react";
import { ErrorBanner, Loading, PageHeader, StatStrip, SuccessBanner } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { formatDate, formatRupees, formatShortDateTime } from "@/lib/format";
import { openWhatsApp } from "@/lib/whatsapp";
import type { DailySummary } from "@/lib/types";

export default function DailySummaryPage() {
  const [s, setS] = useState<DailySummary | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const load = () => api<DailySummary>("/daily-summary").then(setS)
    .catch((err) => setError(err instanceof ApiError ? err.message : "Could not load today's summary"));
  useEffect(() => { load(); }, []);

  async function send() {
    setError(null);
    try {
      const r = await openWhatsApp(null, "/daily-summary/send");
      setNotice(`WhatsApp is open with the summary for ${r.phone}. Press send there.`);
      load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not open WhatsApp");
    }
  }

  if (!s) return error ? <ErrorBanner message={error} /> : <Loading />;
  const collected = (desk: string) => s.collections.find((c) => c.desk === desk)?.amount ?? 0;

  return (
    <div className="max-w-6xl">
      <PageHeader title="Daily summary"
                  subtitle={<>{s.hospitalName} · {formatDate(s.date)} · live figures for today so far</>}
                  actions={<>
                    <button type="button" className="btn-primary" disabled={!s.ownerConfigured} onClick={send}>
                      <MessageCircle className="h-4 w-4" aria-hidden />Send to owner on WhatsApp
                    </button>
                  </>} />
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />
      {!s.ownerConfigured && (
        <p className="mb-4 rounded-md border border-marigold-100 bg-marigold-50 px-3 py-2 text-sm text-marigold-700">
          No owner&apos;s number yet. Add it in <Link href="/settings/whatsapp" className="underline">Settings › WhatsApp messages</Link>.
        </p>
      )}

      <div className="mb-5 space-y-4">
        <StatStrip items={[
          { label: "OPD visits", value: s.opdVisits, hint: `${s.opdCompleted} seen · ${s.opdWaiting} waiting` },
          { label: "New patients", value: s.newPatients, hint: "registered today" },
          { label: "Admissions / discharges", value: `${s.admissions} / ${s.discharges}`, hint: `${s.inpatients} inpatients now` },
          { label: "Bed occupancy", value: `${s.occupancyPercent}%`, hint: `${s.bedsOccupied} of ${s.bedsTotal} beds` },
        ]} />
        <StatStrip items={[
          { label: "Collected today", value: formatRupees(s.collectionsTotal), hint: "all desks, net of refunds" },
          { label: "OPD billing desk", value: formatRupees(collected("OPD billing")) },
          { label: "IPD billing desk", value: formatRupees(collected("IPD billing")) },
          { label: "Pharmacy counter", value: formatRupees(collected("Pharmacy counter")) },
        ]} />
      </div>

      <div className="grid items-start gap-5 lg:grid-cols-[1fr_380px]">
        <div className="grid gap-5 sm:grid-cols-2">
          <Panel title="Outstanding bills">
            <Line label={`OPD bills not fully paid (${s.opdUnpaidBills})`} value={formatRupees(s.opdOutstanding)} />
            <Line label="Inpatients now, balance so far" value={formatRupees(s.ipdRunningBalance)} />
            <Line label={`Discharged, bill not settled (${s.ipdUnsettledCount})`} value={formatRupees(s.ipdUnsettledAmount)} />
            <p className="pt-2 text-xs text-slate-500">Discharged patients from the last 60 days.</p>
          </Panel>
          <Panel title="Laboratory and pharmacy">
            <Line label="Lab reports pending" value={String(s.labPending)} />
            <Line label="of them urgent" value={String(s.labUrgentPending)} />
            <Line label="Medicines below reorder level" value={String(s.lowStock)} />
            <Line label="Out of stock" value={String(s.outOfStock)} />
            <Line label="Batches expiring soon" value={String(s.expiringSoon)} />
          </Panel>
        </div>
        <aside className="card">
          <h2 className="mb-1 text-base font-semibold">The WhatsApp message</h2>
          <p className="mb-3 text-xs text-slate-500">
            {s.ownerConfigured ? <>To {s.ownerName ?? "the owner"}, {s.ownerPhoneMasked} · {s.ownerLanguage === "mr" ? "Marathi" : "English"}</> : "No owner's number yet"}
            {s.lastSentAt && <> · last sent {formatShortDateTime(s.lastSentAt)}</>}
          </p>
          <pre lang={s.ownerLanguage} className="whitespace-pre-wrap rounded-lg border border-rule bg-paper p-3 font-sans text-sm text-ink">{s.message}</pre>
          <p className="mt-2 text-xs text-slate-500">Wording and language: <Link href="/settings/whatsapp" className="text-brand-600 hover:underline">Settings › WhatsApp messages</Link>.</p>
        </aside>
      </div>
    </div>
  );
}

function Panel({ title, children }: { title: string; children: React.ReactNode }) {
  return (
    <section className="card">
      <h2 className="mb-2 text-base font-semibold">{title}</h2>
      <dl className="divide-y divide-rule text-sm">{children}</dl>
    </section>
  );
}

function Line({ label, value }: { label: string; value: string }) {
  return (
    <div className="flex items-baseline justify-between gap-3 py-1.5">
      <dt className="text-slate-600">{label}</dt>
      <dd className="font-medium tabular-nums">{value}</dd>
    </div>
  );
}
