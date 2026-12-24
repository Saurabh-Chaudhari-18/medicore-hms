"use client";

import Link from "next/link";
import { useEffect, useMemo, useState } from "react";
import { Empty, ErrorBanner, Loading, PageHeader, StatStrip } from "@/components/ui";
import { api } from "@/lib/api";
import { clock, messageOf, routeLabel } from "@/lib/clinical";
import type { DueDose } from "@/lib/types";

/** The nurse's medicine round: every dose due now or overdue, ward by ward and bed by bed. */
export default function MedicineRoundPage() {
  const [list, setList] = useState<DueDose[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    const load = () => api<DueDose[]>("/medication/due").then(setList).catch((err) => setError(messageOf(err, "Could not load the doses due")));
    load();
    const t = setInterval(load, 60000);
    return () => clearInterval(t);
  }, []);
  const byWard = useMemo(() => {
    const m = new Map<string, Map<string, DueDose[]>>();
    for (const d of list ?? []) {
      const ward = m.get(d.wardName) ?? new Map<string, DueDose[]>();
      ward.set(d.admissionId, [...(ward.get(d.admissionId) ?? []), d]);
      m.set(d.wardName, ward);
    }
    return [...m.entries()];
  }, [list]);

  return (
    <div>
      <PageHeader title="Medicine round" subtitle="Doses due within the hour and doses overdue from the last 12 hours. Open a patient to chart them." />
      <ErrorBanner message={error} />
      {!list ? <Loading /> : (
        <div className="space-y-6">
          <StatStrip items={[
            { label: "Overdue", value: <span className={list.some((d) => d.state === "OVERDUE") ? "text-red-700" : ""}>{list.filter((d) => d.state === "OVERDUE").length}</span> },
            { label: "Due now", value: list.filter((d) => d.state === "DUE").length },
            { label: "Patients", value: new Set(list.map((d) => d.admissionId)).size },
            { label: "Wards", value: byWard.length },
          ]} />
          {list.length === 0 && <div className="card"><Empty>Nothing due. All doses are charted.</Empty></div>}
          {byWard.map(([ward, patients]) => (
            <section key={ward}>
              <h2 className="mb-2 font-semibold">{ward}</h2>
              <div className="card p-0">
                <ul className="divide-y divide-rule">
                  {[...patients.values()].map((doses) => (
                    <li key={doses[0].admissionId}>
                      <Link href={`/ipd/${doses[0].admissionId}?tab=medicines`} className="flex flex-wrap items-start gap-4 px-5 py-3 hover:bg-paper">
                        <span className="w-16 font-condensed text-xl font-semibold">{doses[0].bedCode}</span>
                        <span className="w-48"><span className="font-medium">{doses[0].patientName}</span><span className="block text-xs text-slate-500">{doses[0].uhid}</span></span>
                        <ul className="flex-1 space-y-1 text-sm">
                          {doses.map((d) => (
                            <li key={d.orderId + d.scheduledAt} className="flex flex-wrap gap-x-3">
                              <span className={`w-28 tabular-nums ${d.state === "OVERDUE" ? "font-semibold text-red-700" : "font-medium text-brand-700"}`}>{clock(d.scheduledAt)} {d.state === "OVERDUE" ? "overdue" : "due"}</span>
                              <span>{d.medicineName} {d.dose} · {routeLabel[d.route]}</span>
                            </li>
                          ))}
                        </ul>
                      </Link>
                    </li>
                  ))}
                </ul>
              </div>
            </section>
          ))}
        </div>
      )}
    </div>
  );
}
