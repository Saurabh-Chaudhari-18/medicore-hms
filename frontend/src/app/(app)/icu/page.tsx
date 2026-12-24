"use client";

import { TriangleAlert, Wind } from "lucide-react";
import Link from "next/link";
import { useEffect, useState } from "react";
import { Empty, ErrorBanner, Loading, PageHeader } from "@/components/ui";
import { api } from "@/lib/api";
import { messageOf, ml } from "@/lib/clinical";
import { ageGender, formatShortDateTime } from "@/lib/format";
import type { IcuPatient } from "@/lib/types";

/** Every patient in an ICU or PICU bed, with the latest charted values, for the doctor's round. */
export default function IcuBoardPage() {
  const [list, setList] = useState<IcuPatient[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    const load = () => api<IcuPatient[]>("/icu/patients").then(setList).catch((err) => setError(messageOf(err, "Could not load the ICU patients")));
    load();
    const t = setInterval(load, 60000);
    return () => clearInterval(t);
  }, []);
  return (
    <div>
      <PageHeader title="ICU and PICU" subtitle="Latest charted values. Open a patient for the full hourly chart." />
      <ErrorBanner message={error} />
      {!list ? <Loading /> : list.length === 0 ? <div className="card"><Empty>No patients in ICU beds.</Empty></div> : (
        <div className="grid gap-4 md:grid-cols-2">
          {list.map((p) => {
            const stale = !p.lastObservedAt || Date.now() - new Date(p.lastObservedAt).getTime() > 2 * 3600000;
            return (
              <Link key={p.admissionId} href={`/ipd/${p.admissionId}?tab=icu`} className="card block hover:border-ink-300">
                <div className="flex items-start justify-between gap-3">
                  <div>
                    <p className="font-condensed text-2xl font-semibold leading-none">{p.bedCode}</p>
                    <p className="mt-1 font-medium">{p.patientName}</p>
                    <p className="text-sm text-slate-500">{ageGender(p.age, p.gender)} · {p.uhid} · {p.doctorName}</p>
                    {p.diagnosis && <p className="text-sm">{p.diagnosis}</p>}
                  </div>
                  <div className="flex flex-col items-end gap-1 text-xs">
                    {p.ventMode && <span className="inline-flex items-center gap-1 rounded-full bg-brand-50 px-2 py-0.5 font-medium text-brand-700"><Wind className="h-3 w-3" aria-hidden />{p.ventMode}</span>}
                    {p.flagCount > 0 && <span className="inline-flex items-center gap-1 rounded-full bg-red-50 px-2 py-0.5 font-medium text-red-700"><TriangleAlert className="h-3 w-3" aria-hidden />{p.flagCount} out of range</span>}
                  </div>
                </div>
                <dl className="mt-4 grid grid-cols-3 gap-x-4 gap-y-2 border-t border-rule pt-3 text-sm sm:grid-cols-6">
                  <V label="HR" v={p.heartRate} /><V label="BP" v={p.bpSystolic ? `${p.bpSystolic}/${p.bpDiastolic}` : null} />
                  <V label="SpO₂" v={p.spo2} /><V label="RR" v={p.respRate} /><V label="Temp" v={p.temperatureC} />
                  <V label="Balance" v={ml(p.balance24h, true)} />
                </dl>
                <p className={`mt-2 text-xs ${stale ? "text-red-700" : "text-slate-500"}`}>
                  {p.lastObservedAt ? `Last charted ${formatShortDateTime(p.lastObservedAt)}` : "Nothing charted yet"} · {p.runningInfusions} infusion{p.runningInfusions === 1 ? "" : "s"} running
                </p>
              </Link>
            );
          })}
        </div>
      )}
    </div>
  );
}

function V({ label, v }: { label: string; v: string | number | null }) {
  return <div><dt className="text-[12px] text-slate-500">{label}</dt><dd className="font-medium tabular-nums">{v ?? "—"}</dd></div>;
}
