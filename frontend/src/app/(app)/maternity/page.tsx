"use client";

import { Plus, TriangleAlert } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useMemo, useState } from "react";
import { PregnancyForm } from "@/components/clinical/PregnancyForm";
import { Empty, ErrorBanner, Loading, PageHeader, StatStrip } from "@/components/ui";
import { api } from "@/lib/api";
import { messageOf } from "@/lib/clinical";
import { formatDate, todayIST } from "@/lib/format";
import type { PregnancyDetail, PregnancySummary } from "@/lib/types";

type Filter = "all" | "risk" | "due" | "visit";

/** Antenatal register: every ongoing pregnancy, with the high-risk ones and those due soon picked out. */
export default function MaternityPage() {
  const router = useRouter();
  const [list, setList] = useState<PregnancySummary[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [adding, setAdding] = useState(false);
  const [filter, setFilter] = useState<Filter>("all");
  const [q, setQ] = useState("");

  useEffect(() => {
    api<PregnancySummary[]>("/maternity/pregnancies").then(setList).catch((err) => setError(messageOf(err, "Could not load the antenatal register")));
  }, []);

  const today = todayIST();
  const in14 = new Date(Date.now() + 14 * 86400000).toISOString().slice(0, 10);
  const isDue = (p: PregnancySummary) => p.edd <= in14;
  const visitDue = (p: PregnancySummary) => !p.nextVisitDate || p.nextVisitDate <= today;
  const shown = useMemo(() => (list ?? []).filter((p) =>
    (filter === "all" || (filter === "risk" && p.highRisk) || (filter === "due" && isDue(p)) || (filter === "visit" && visitDue(p)))
    && (!q.trim() || `${p.patientName} ${p.uhid} ${p.phone}`.toLowerCase().includes(q.trim().toLowerCase()))),
  // eslint-disable-next-line react-hooks/exhaustive-deps
  [list, filter, q]);

  return (
    <div>
      <PageHeader title="Maternity" subtitle="Antenatal register: ongoing pregnancies, by expected date of delivery."
                  actions={<button className="btn-primary" onClick={() => setAdding((a) => !a)}><Plus className="h-4 w-4" aria-hidden />Register pregnancy</button>} />
      <ErrorBanner message={error} />
      {adding && (
        <div className="card mb-6">
          <h2 className="mb-4 font-semibold">Register a pregnancy</h2>
          <PregnancyForm onSaved={(d: PregnancyDetail) => router.push(`/maternity/${d.pregnancy.id}?new=1`)} onCancel={() => setAdding(false)} />
        </div>
      )}
      {!list ? <Loading /> : (
        <div className="space-y-5">
          <StatStrip items={[
            { label: "Ongoing pregnancies", value: list.length },
            { label: "High risk", value: list.filter((p) => p.highRisk).length },
            { label: "Due in the next 2 weeks", value: list.filter(isDue).length },
            { label: "Visit due or missed", value: list.filter(visitDue).length },
          ]} />
          <div className="flex flex-wrap items-center gap-2">
            {([["all", "All"], ["risk", "High risk"], ["due", "Due in 2 weeks"], ["visit", "Visit due"]] as [Filter, string][]).map(([k, label]) => (
              <button key={k} onClick={() => setFilter(k)}
                      className={`rounded-full border px-3 py-1 text-sm ${filter === k ? "border-ink bg-ink text-white" : "border-rule bg-white hover:border-ink-300"}`}>{label}</button>
            ))}
            <input className="input ml-auto w-64" placeholder="Search name, UHID or mobile" value={q} onChange={(e) => setQ(e.target.value)} />
          </div>
          <div className="card overflow-x-auto p-0">
            {shown.length === 0 ? <Empty>No pregnancies match.</Empty> : (
              <table className="w-full text-left text-sm">
                <thead className="register-head">
                  <tr><th className="px-4">Mother</th><th className="px-4">G P A L</th><th className="px-4">Weeks today</th><th className="px-4">EDD</th>
                    <th className="px-4">Last visit</th><th className="px-4">Next visit</th><th className="px-4">Risk</th></tr>
                </thead>
                <tbody className="divide-y divide-rule">
                  {shown.map((p) => (
                    <tr key={p.id} className="cursor-pointer" onClick={() => router.push(`/maternity/${p.id}`)}>
                      <td className="px-4 py-2.5">
                        <Link href={`/maternity/${p.id}`} className="font-medium hover:underline">{p.patientName}</Link>
                        <span className="block text-xs text-slate-500">{p.uhid} · {p.age} y · {p.phone}</span>
                      </td>
                      <td className="px-4 py-2.5 tabular-nums">{p.obstetricScore}</td>
                      <td className="px-4 py-2.5">{p.gaLabel}</td>
                      <td className={`px-4 py-2.5 tabular-nums ${isDue(p) ? "font-medium text-marigold-700" : ""}`}>
                        {formatDate(p.edd)}{p.eddByUsg && <span className="block text-xs text-slate-500">by scan</span>}
                      </td>
                      <td className="px-4 py-2.5 tabular-nums">{p.lastVisitDate ? formatDate(p.lastVisitDate) : "—"}</td>
                      <td className={`px-4 py-2.5 tabular-nums ${visitDue(p) ? "text-red-700" : ""}`}>{p.nextVisitDate ? formatDate(p.nextVisitDate) : "Not set"}</td>
                      <td className="px-4 py-2.5">
                        {p.highRisk ? (
                          <span className="inline-flex items-start gap-1 text-red-700"><TriangleAlert className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden />
                            <span className="text-xs">{p.riskReasons.slice(0, 2).join("; ")}{p.riskReasons.length > 2 ? ` +${p.riskReasons.length - 2}` : ""}</span></span>
                        ) : <span className="text-xs text-slate-500">None noted</span>}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </div>
        </div>
      )}
    </div>
  );
}
