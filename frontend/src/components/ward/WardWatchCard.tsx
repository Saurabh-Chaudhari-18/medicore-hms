"use client";

import { Activity, TriangleAlert } from "lucide-react";
import Link from "next/link";
import { useEffect, useState } from "react";
import { Empty } from "@/components/ui";
import { api } from "@/lib/api";
import type { WatchItem } from "@/lib/types";
import { istClock, riskLabel, riskPill } from "@/lib/ward";

/**
 * Ward patients to look at now, for the nurse's home screen: NEWS2 low-medium, medium or high on the last full set,
 * and observations overdue. Built by the ward module to be mounted by the integrator; not on any screen yet.
 */
export function WardWatchCard({ limit = 8 }: { limit?: number }) {
  const [list, setList] = useState<WatchItem[] | null>(null);
  useEffect(() => {
    const load = () => api<WatchItem[]>("/ward/watch").then(setList).catch(() => setList([]));
    load();
    const t = setInterval(load, 60000);
    return () => clearInterval(t);
  }, []);
  const raised = list?.filter((w) => w.risk === "MEDIUM" || w.risk === "HIGH").length ?? 0;
  const overdue = list?.filter((w) => w.overdue).length ?? 0;
  return (
    <section className="card p-0">
      <div className="flex flex-wrap items-baseline justify-between gap-2 border-b border-rule px-5 py-3">
        <h2 className="font-semibold">Patients to watch
          {raised > 0 && <span className="ml-2 rounded-full bg-red-50 px-2 py-0.5 text-xs font-medium text-red-700">{raised} NEWS2 medium or high</span>}
          {overdue > 0 && <span className="ml-2 rounded-full bg-amber-50 px-2 py-0.5 text-xs font-medium text-amber-900">{overdue} vitals overdue</span>}
        </h2>
        <Link href="/ward/handover" className="inline-flex items-center gap-1.5 text-sm text-brand-600 hover:underline"><Activity className="h-4 w-4" aria-hidden />Ward handover</Link>
      </div>
      {list && list.length === 0 && <Empty>No raised NEWS2 and no overdue observations.</Empty>}
      <ul className="divide-y divide-rule">
        {(list ?? []).slice(0, limit).map((w) => (
          <li key={w.admissionId}>
            <Link href={`/ipd/${w.admissionId}?tab=ward`} className="flex items-center gap-4 px-5 py-2.5 text-sm hover:bg-paper">
              <span className="w-16 font-condensed text-lg font-semibold">{w.bedCode}</span>
              <span className="min-w-0 flex-1"><span className="font-medium">{w.patientName}</span><span className="block text-xs text-slate-500">{w.wardName}</span></span>
              {w.risk && w.risk !== "LOW" && (
                <span className={`inline-flex items-center gap-1 rounded-full px-2 py-0.5 text-xs font-semibold ${riskPill[w.risk]}`}>
                  <TriangleAlert className="h-3.5 w-3.5" aria-hidden />NEWS2 {w.news2Score} {riskLabel[w.risk]}
                </span>
              )}
              <span className={`w-32 text-right tabular-nums ${w.overdue ? "font-semibold text-red-700" : "text-slate-600"}`}>
                {w.overdue ? `Due ${istClock(w.nextDueAt)}` : `Next ${istClock(w.nextDueAt)}`}
              </span>
            </Link>
          </li>
        ))}
      </ul>
    </section>
  );
}
