"use client";

import { TestTubes } from "lucide-react";
import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { Empty, ErrorBanner, Loading, PageHeader, StatStrip } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { ageGender, formatShortDateTime } from "@/lib/format";
import { useSession } from "@/lib/session";
import type { LabOrderSummary, LabStatus } from "@/lib/types";

const TABS: [LabStatus, string][] = [["ORDERED", "Waiting for sample"], ["COLLECTED", "In progress"], ["COMPLETED", "Reports ready today"]];

export default function LabWorklist() {
  const me = useSession();
  const [orders, setOrders] = useState<LabOrderSummary[] | null>(null);
  const [tab, setTab] = useState<LabStatus>("ORDERED");
  const [error, setError] = useState<string | null>(null);
  const isTech = me.role === "LAB_TECH";

  const load = useCallback(() => {
    api<LabOrderSummary[]>("/lab/orders").then(setOrders).catch((err) => setError(err instanceof ApiError ? err.message : "Could not load the worklist"));
  }, []);
  useEffect(() => {
    load();
    const t = setInterval(load, 20000);
    return () => clearInterval(t);
  }, [load]);

  async function collect(id: string) {
    try {
      await api(`/lab/orders/${id}/collect`, { method: "POST" });
      load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not mark the sample collected");
    }
  }

  const count = (s: LabStatus) => orders?.filter((o) => o.status === s).length ?? 0;
  const shown = orders?.filter((o) => o.status === tab) ?? [];
  const urgent = orders?.filter((o) => o.priority === "URGENT" && o.status !== "COMPLETED").length ?? 0;

  return (
    <div>
      <PageHeader title="Laboratory" subtitle="Tests ordered by doctors in OPD and on the wards, in the order they should be done." />
      <ErrorBanner message={error} />
      <div className="mb-6">
        <StatStrip items={[
          { label: "Samples to collect", value: orders ? count("ORDERED") : "…" },
          { label: "Being tested", value: orders ? count("COLLECTED") : "…" },
          { label: "Reports ready today", value: orders ? count("COMPLETED") : "…" },
          { label: "Urgent and pending", value: orders ? urgent : "…", hint: urgent > 0 ? "Shown first in each list" : "None waiting" },
        ]} />
      </div>
      <div role="tablist" className="mb-4 flex gap-1 border-b border-rule">
        {TABS.map(([key, label]) => (
          <button key={key} role="tab" aria-selected={tab === key} onClick={() => setTab(key)}
                  className={`-mb-px border-b-2 px-4 py-2 text-sm ${tab === key ? "border-ink font-medium text-ink" : "border-transparent text-slate-500 hover:text-ink"}`}>
            {label} <span className="ml-1 rounded-full bg-paper px-1.5 text-xs text-slate-600">{count(key)}</span>
          </button>
        ))}
      </div>
      <div className="card overflow-x-auto p-0">
        {orders === null ? <Loading /> : shown.length === 0 ? <Empty>Nothing here right now.</Empty> : (
          <table className="w-full text-left text-sm">
            <thead className="register-head">
              <tr><th className="px-4">Order</th><th className="px-4">Patient</th><th className="px-4">From</th><th className="px-4">Tests</th><th className="px-4">{tab === "COMPLETED" ? "Reported" : "Ordered"}</th><th className="px-4" /></tr>
            </thead>
            <tbody className="divide-y divide-rule">
              {shown.map((o) => (
                <tr key={o.id}>
                  <td className="whitespace-nowrap px-4 py-2.5">
                    {o.priority === "URGENT" && <span className="mr-2 rounded bg-red-50 px-1.5 py-0.5 text-xs font-semibold text-red-700 ring-1 ring-inset ring-red-100">Urgent</span>}
                    <span className="text-xs text-slate-500">{o.orderNumber.replace(/^LAB\/\d{4}-\d{2}\//, "#")}</span>
                  </td>
                  <td className="min-w-44 px-4 py-2.5"><span className="whitespace-nowrap font-medium">{o.patientName}</span><span className="block whitespace-nowrap text-xs text-slate-500">{ageGender(o.age, o.gender)} · {o.uhid}</span></td>
                  <td className="whitespace-nowrap px-4 py-2.5">{o.source === "IPD" ? <span>Ward · <b className="font-condensed text-base">{o.bedCode}</b></span> : "OPD"}<span className="block text-xs text-slate-500">{o.doctorName}</span></td>
                  <td className="min-w-56 px-4 py-2.5">{o.tests.join(", ")}
                    {o.abnormalCount > 0 && <span className="ml-2 rounded bg-red-50 px-1.5 py-0.5 text-xs text-red-700">{o.abnormalCount} out of range</span>}
                  </td>
                  <td className="whitespace-nowrap px-4 py-2.5">{formatShortDateTime(tab === "COMPLETED" ? o.completedAt : o.orderedAt)}</td>
                  <td className="whitespace-nowrap px-4 py-2.5 text-right">
                    {isTech && o.status === "ORDERED" && <button className="btn-secondary py-1.5" onClick={() => collect(o.id)}><TestTubes className="h-4 w-4" aria-hidden />Sample collected</button>}
                    {isTech && o.status === "COLLECTED" && <Link href={`/lab/${o.id}`} className="btn-primary py-1.5">Enter results</Link>}
                    {isTech && o.status === "COMPLETED" && <Link href={`/print/lab/${o.id}`} className="text-brand-600 hover:underline">View report</Link>}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>
      {!isTech && <p className="mt-3 text-xs text-slate-500">Results are clinical records: lab staff and doctors open them, the admin sees the worklist only.</p>}
    </div>
  );
}
