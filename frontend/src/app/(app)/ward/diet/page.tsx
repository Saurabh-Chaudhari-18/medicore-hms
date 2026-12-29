"use client";

import { Printer } from "lucide-react";
import Link from "next/link";
import { useEffect, useState } from "react";
import { Empty, ErrorBanner, Loading, PageHeader } from "@/components/ui";
import { dietText } from "@/components/ward/AdmissionDietCard";
import { api } from "@/lib/api";
import { messageOf } from "@/lib/clinical";
import { ageGender, formatShortDateTime } from "@/lib/format";
import type { KitchenList, WardInfo } from "@/lib/types";

/** The diet list for the kitchen, per ward or for the whole hospital, with each diet in English and Marathi. */
export default function DietListPage() {
  const [wards, setWards] = useState<WardInfo[]>([]);
  const [wardId, setWardId] = useState("all");
  const [list, setList] = useState<KitchenList | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => { api<WardInfo[]>("/ward/wards").then(setWards).catch(() => undefined); }, []);
  useEffect(() => {
    setList(null);
    api<KitchenList>(wardId === "all" ? "/diet/kitchen" : `/diet/kitchen/${wardId}`).then(setList)
      .catch((err) => setError(messageOf(err, "Could not load the diet list")));
  }, [wardId]);

  return (
    <div>
      <PageHeader title="Diet list" subtitle="आहार यादी · the latest diet order for every inpatient, for the kitchen"
                  actions={<>
                    <select className="input w-auto" aria-label="Ward" value={wardId} onChange={(e) => setWardId(e.target.value)}>
                      <option value="all">All wards</option>
                      {wards.filter((w) => w.patients > 0).map((w) => <option key={w.id} value={w.id}>{w.name} ({w.patients})</option>)}
                    </select>
                    <Link href={`/print/diet-list/${wardId}`} className="btn-primary"><Printer className="h-4 w-4" aria-hidden />Print for the kitchen</Link>
                  </>} />
      <ErrorBanner message={error} />
      {!list ? <Loading /> : (
        <div className="space-y-5">
          <div className="card flex flex-wrap gap-x-5 gap-y-2 text-sm">
            {Object.entries(list.totals).map(([k, n]) => (
              <span key={k}><b className="tabular-nums">{n}</b> {list.names[k].en} <span className="text-slate-500">/ {list.names[k].mr}</span></span>
            ))}
            {list.withoutOrder > 0 && <span className="font-medium text-amber-900">{list.withoutOrder} without a diet order</span>}
          </div>
          {list.wards.length === 0 && <div className="card"><Empty>No inpatients.</Empty></div>}
          {list.wards.map((w) => (
            <section key={w.wardId} className="card p-0">
              <h2 className="sheet-head sheet-title">{w.wardName}</h2>
              <table className="min-w-full text-sm">
                <thead className="register-head">
                  <tr><th className="px-4 py-2 text-left">Bed</th><th className="px-4 py-2 text-left">Patient</th><th className="px-4 py-2 text-left">Diet</th><th className="px-4 py-2 text-left">Notes</th><th className="px-4 py-2 text-left">Ordered</th></tr>
                </thead>
                <tbody>
                  {w.patients.map((p) => (
                    <tr key={p.admissionId} className="border-t border-rule">
                      <td className="px-4 py-2 font-condensed text-lg font-semibold">{p.bedCode}</td>
                      <td className="px-4 py-2">{p.patientName}<span className="block text-xs text-slate-500">{ageGender(p.age, p.gender)}</span></td>
                      <td className={`px-4 py-2 ${p.diet?.diet === "NIL_BY_MOUTH" ? "font-semibold text-red-700" : ""}`}>
                        {p.diet ? <>{dietText(p.diet)}<span className="block text-slate-600">{p.diet.nameMr}</span>{p.diet.nbmFrom && <span className="block text-xs">from {formatShortDateTime(p.diet.nbmFrom)}</span>}</>
                          : <span className="text-amber-900">No order: ask the doctor</span>}
                      </td>
                      <td className="px-4 py-2 text-slate-700">{p.diet?.notes}</td>
                      <td className="px-4 py-2 text-xs text-slate-500">{p.diet && <>{p.diet.orderedByName}<br />{formatShortDateTime(p.diet.orderedAt)}</>}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </section>
          ))}
        </div>
      )}
    </div>
  );
}
