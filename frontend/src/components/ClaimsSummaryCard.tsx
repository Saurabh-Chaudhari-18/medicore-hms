"use client";

import { ShieldCheck } from "lucide-react";
import Link from "next/link";
import { useEffect, useState } from "react";
import { api } from "@/lib/api";
import { formatRupees } from "@/lib/format";
import { payerShort } from "@/lib/money";
import type { ClaimsSummary } from "@/lib/types";

/**
 * For the owner's dashboard: money waiting with schemes and insurers. Reads GET /api/claims/summary
 * (admin, cashier, reception). Renders nothing if the user cannot see claims.
 */
export function ClaimsSummaryCard() {
  const [s, setS] = useState<ClaimsSummary | null>(null);
  const [hidden, setHidden] = useState(false);
  useEffect(() => {
    api<ClaimsSummary>("/claims/summary").then(setS).catch(() => setHidden(true));
  }, []);
  if (hidden) return null;
  const outstanding = s ? Number(s.pendingAmount) + Number(s.approvedAmount) : 0;
  const max = s ? Math.max(1, ...s.byPayer.map((p) => Number(p.outstanding))) : 1;

  return (
    <section className="card" aria-labelledby="claims-card-title">
      <div className="flex items-start justify-between gap-3">
        <div>
          <h2 id="claims-card-title" className="flex items-center gap-2 font-semibold"><ShieldCheck className="h-4 w-4 text-brand-600" aria-hidden />Schemes and insurance</h2>
          <p className="text-sm text-slate-500">Money still to come from payers</p>
        </div>
        <Link href="/claims" className="text-sm text-brand-600 hover:underline">Claims board</Link>
      </div>
      {!s ? <p className="py-6 text-sm text-slate-500">Loading…</p> : (
        <>
          <p className="mt-3 font-condensed text-[34px] font-semibold leading-none">{formatRupees(outstanding)}</p>
          <dl className="mt-3 grid grid-cols-3 gap-3 border-t border-rule pt-3 text-sm">
            <div><dt className="text-[13px] text-slate-500">With payer</dt><dd className="font-medium">{formatRupees(s.pendingAmount)}</dd><dd className="text-xs text-slate-500">{s.pendingCount} claims</dd></div>
            <div><dt className="text-[13px] text-slate-500">Approved, unpaid</dt><dd className="font-medium">{formatRupees(s.approvedAmount)}</dd><dd className="text-xs text-slate-500">{s.approvedCount} claims</dd></div>
            <div><dt className="text-[13px] text-slate-500">Paid this month</dt><dd className="font-medium text-emerald-700">{formatRupees(s.paidThisMonth)}</dd><dd className="text-xs text-slate-500">{s.paidThisMonthCount} claims</dd></div>
          </dl>
          {s.byPayer.length > 0 && (
            <ul className="mt-4 space-y-2 text-sm">
              {s.byPayer.map((p) => (
                <li key={p.payerType} className="grid grid-cols-[90px_1fr_auto] items-center gap-3">
                  <span>{payerShort[p.payerType]}</span>
                  <span className="h-2 rounded-sm bg-paper"><span className="block h-2 rounded-sm bg-brand-500" style={{ width: `${(Number(p.outstanding) / max) * 100}%` }} /></span>
                  <span className="tabular-nums text-slate-600">{formatRupees(p.outstanding)} · {p.open}</span>
                </li>
              ))}
            </ul>
          )}
          <p className={`mt-4 text-sm ${s.over30 > 0 ? "text-red-700" : "text-slate-500"}`}>
            {s.over30 > 0 ? `${s.over30} claim${s.over30 === 1 ? "" : "s"} waiting more than 30 days` : "No claim waiting more than 30 days"}
            {s.oldestDays !== null && ` · oldest ${s.oldestDays} days`}
            {s.draft > 0 && ` · ${s.draft} draft${s.draft === 1 ? "" : "s"} not sent`}
          </p>
        </>
      )}
    </section>
  );
}
