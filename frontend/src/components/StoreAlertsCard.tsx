"use client";

import { Boxes } from "lucide-react";
import Link from "next/link";
import { useEffect, useState } from "react";
import { Empty } from "@/components/ui";
import { api } from "@/lib/api";
import { formatDate } from "@/lib/format";
import type { StoreAlerts } from "@/lib/types";

/**
 * OT and ward store alerts for a dashboard (pharmacist, admin, nurse): items below their reorder level and batches
 * expiring within 60 days or already expired. Built by the stores module; not mounted anywhere yet.
 */
export function StoreAlertsCard({ limit = 6 }: { limit?: number }) {
  const [a, setA] = useState<StoreAlerts | null>(null);
  useEffect(() => {
    const load = () => api<StoreAlerts>("/store/alerts").then(setA).catch(() => undefined);
    load();
    const t = setInterval(load, 300000);
    return () => clearInterval(t);
  }, []);
  const urgent = (a?.outOfStock ?? 0) + (a?.expired ?? 0);
  return (
    <section className="card p-0">
      <div className="flex items-baseline justify-between border-b border-rule px-5 py-3">
        <h2 className="font-semibold">OT and ward store {urgent > 0 && <span className="ml-2 rounded-full bg-red-50 px-2 py-0.5 text-xs font-medium text-red-700">{urgent} need action</span>}</h2>
        <Link href="/store" className="inline-flex items-center gap-1.5 text-sm text-brand-600 hover:underline"><Boxes className="h-4 w-4" aria-hidden />Open the store</Link>
      </div>
      {a && a.lowItems.length === 0 && a.expiring.length === 0 && <Empty>Nothing low or expiring.</Empty>}
      <ul className="divide-y divide-rule text-sm">
        {(a?.lowItems ?? []).slice(0, limit).map((i) => (
          <li key={i.itemId} className="flex items-center justify-between gap-3 px-5 py-2">
            <span>{i.name}</span>
            <span className={`whitespace-nowrap tabular-nums ${i.out ? "font-semibold text-red-700" : "text-marigold-700"}`}>{i.out ? "Out of stock" : `${i.onHand} left, reorder at ${i.reorderLevel}`}</span>
          </li>
        ))}
        {(a?.expiring ?? []).slice(0, Math.max(0, limit - (a?.lowItems.length ?? 0))).map((e, k) => (
          <li key={`e${k}`} className="flex items-center justify-between gap-3 px-5 py-2">
            <span>{e.name}<span className="block text-xs text-slate-500">{e.placeName}, batch {e.batchNumber}, {e.quantity} left</span></span>
            <span className={`whitespace-nowrap ${e.expired ? "font-semibold text-red-700" : "text-marigold-700"}`}>{e.expired ? "Expired" : "Expires"} {formatDate(e.expiryDate)}</span>
          </li>
        ))}
      </ul>
    </section>
  );
}
