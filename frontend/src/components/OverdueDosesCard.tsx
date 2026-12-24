"use client";

import { Syringe } from "lucide-react";
import Link from "next/link";
import { useEffect, useState } from "react";
import { Empty } from "@/components/ui";
import { api } from "@/lib/api";
import { clock, routeLabel } from "@/lib/clinical";
import type { DueDose } from "@/lib/types";

/**
 * Doses due now and overdue on the wards, for the nurse's home screen. Built by the clinical module to be dropped
 * into the nurse's dashboard; the same list is the Medicine round screen.
 */
export function OverdueDosesCard({ limit = 8 }: { limit?: number }) {
  const [list, setList] = useState<DueDose[] | null>(null);
  useEffect(() => {
    const load = () => api<DueDose[]>("/medication/due").then(setList).catch(() => setList([]));
    load();
    const t = setInterval(load, 60000);
    return () => clearInterval(t);
  }, []);
  const overdue = list?.filter((d) => d.state === "OVERDUE").length ?? 0;
  return (
    <section className="card p-0">
      <div className="flex items-baseline justify-between border-b border-rule px-5 py-3">
        <h2 className="font-semibold">Medicines due {overdue > 0 && <span className="ml-2 rounded-full bg-red-50 px-2 py-0.5 text-xs font-medium text-red-700">{overdue} overdue</span>}</h2>
        <Link href="/ipd/medicine-round" className="inline-flex items-center gap-1.5 text-sm text-brand-600 hover:underline"><Syringe className="h-4 w-4" aria-hidden />Medicine round</Link>
      </div>
      {list && list.length === 0 && <Empty>No doses due or overdue.</Empty>}
      <ul className="divide-y divide-rule">
        {(list ?? []).slice(0, limit).map((d) => (
          <li key={d.orderId + d.scheduledAt}>
            <Link href={`/ipd/${d.admissionId}?tab=medicines`} className="flex items-center gap-4 px-5 py-2.5 text-sm hover:bg-paper">
              <span className="w-16 font-condensed text-lg font-semibold">{d.bedCode}</span>
              <span className="min-w-0 flex-1"><span className="font-medium">{d.medicineName}</span> {d.dose} {routeLabel[d.route]}<span className="block text-xs text-slate-500">{d.patientName}</span></span>
              <span className={`tabular-nums ${d.state === "OVERDUE" ? "font-semibold text-red-700" : "text-brand-700"}`}>{clock(d.scheduledAt)}{d.state === "OVERDUE" ? " overdue" : " due"}</span>
            </Link>
          </li>
        ))}
      </ul>
    </section>
  );
}
