"use client";

import { Plus, Printer } from "lucide-react";
import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { Badge, Empty, ErrorBanner, Field, LinkButton, Loading, PageHeader, StatStrip } from "@/components/ui";
import { api } from "@/lib/api";
import { messageOf } from "@/lib/clinical";
import { ageGender, formatDateTime, todayIST } from "@/lib/format";
import { broughtByLabel, mlcOutcomeLabel, mlcTypeLabel, monthLabel } from "@/lib/legal";
import type { MlcSummary } from "@/lib/types";

/** The medico-legal case register: one month at a time, with the police intimation and the outcome of each case. */
export default function MlcRegisterPage() {
  const [month, setMonth] = useState(todayIST().slice(0, 7));
  const [type, setType] = useState("");
  const [status, setStatus] = useState("");
  const [rows, setRows] = useState<MlcSummary[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  const query = `month=${month}${type ? `&type=${type}` : ""}${status ? `&status=${status}` : ""}`;
  const load = useCallback(() => {
    setRows(null);
    api<MlcSummary[]>(`/mlc?${query}`).then((r) => { setRows(r); setError(null); })
      .catch((err) => { setRows([]); setError(messageOf(err, "Could not load the MLC register")); });
  }, [query]);
  useEffect(load, [load]);

  const policePending = rows?.filter((r) => !r.intimatedAt).length ?? 0;
  const drafts = rows?.filter((r) => r.status === "DRAFT").length ?? 0;
  return (
    <div>
      <PageHeader
        title="MLC register"
        subtitle="Medico-legal cases from casualty: road accidents, assaults, burns, poisoning, bites, unknown and brought-dead patients. Every opening and print is recorded."
        actions={<>
          <Link href={`/print/mlc-register?${query}`} className="btn-secondary"><Printer className="h-4 w-4" aria-hidden />Print {monthLabel(month)}</Link>
          <LinkButton href="/mlc/new" primary><Plus className="h-4 w-4" aria-hidden />Register MLC</LinkButton>
        </>}
      />
      <ErrorBanner message={error} />
      <div className="mb-5 flex flex-wrap items-end gap-3">
        <Field label="Month"><input type="month" className="input" value={month} max={todayIST().slice(0, 7)} onChange={(e) => e.target.value && setMonth(e.target.value)} /></Field>
        <Field label="Type of case">
          <select className="input" value={type} onChange={(e) => setType(e.target.value)}>
            <option value="">All types</option>
            {Object.entries(mlcTypeLabel).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
          </select>
        </Field>
        <Field label="Status">
          <select className="input" value={status} onChange={(e) => setStatus(e.target.value)}>
            <option value="">All</option>
            <option value="DRAFT">Not signed yet</option>
            <option value="SIGNED">Signed</option>
            <option value="POLICE_PENDING">Police not yet informed</option>
            <option value="OUTCOME_PENDING">Outcome not written</option>
          </select>
        </Field>
      </div>
      {!rows ? <Loading /> : (
        <div className="space-y-5">
          <StatStrip items={[
            { label: `Cases in ${monthLabel(month)}`, value: rows.length },
            { label: "Road accidents", value: rows.filter((r) => r.caseType === "ROAD_ACCIDENT").length },
            { label: "Not signed yet", value: drafts, hint: drafts ? "The examining doctor signs each MLC" : undefined },
            { label: "Police not yet informed", value: policePending },
          ]} />
          <div className="card overflow-x-auto p-0">
            {rows.length === 0 ? <Empty>No medico-legal cases for these filters.</Empty> : (
              <table className="w-full text-left text-sm">
                <thead className="register-head">
                  <tr><th className="px-4">MLC no.</th><th className="px-4">Arrived</th><th className="px-4">Patient</th><th className="px-4">Type of case</th>
                    <th className="px-4">Brought by</th><th className="px-4">Police</th><th className="px-4">Doctor</th><th className="px-4">Outcome</th><th className="px-4">Status</th></tr>
                </thead>
                <tbody className="divide-y divide-rule">
                  {rows.map((r) => (
                    <tr key={r.id} className="align-top">
                      <td className="whitespace-nowrap px-4 py-2.5 font-medium tabular-nums"><Link className="text-brand-600 hover:underline" href={`/mlc/${r.id}`}>{r.mlcNumber}</Link></td>
                      <td className="px-4 py-2.5 tabular-nums">{formatDateTime(r.arrivedAt).split(", ").map((x) => <span key={x} className="block whitespace-nowrap">{x}</span>)}</td>
                      <td className="px-4 py-2.5">{r.patientName}<span className="block text-xs text-slate-500">{r.uhid}, {ageGender(r.age, r.gender)}</span></td>
                      <td className="px-4 py-2.5">{r.caseTypeLabel}</td>
                      <td className="px-4 py-2.5">{broughtByLabel[r.broughtBy]}{r.broughtByName && <span className="block text-xs text-slate-500">{r.broughtByName}</span>}</td>
                      <td className="px-4 py-2.5">{r.intimatedAt
                        ? <>{r.policeStation}<span className="block text-xs text-slate-500">Informed {formatDateTime(r.intimatedAt)}</span></>
                        : <span className="font-medium text-red-700">Not yet informed</span>}</td>
                      <td className="px-4 py-2.5">{r.examiningDoctorName ?? "—"}</td>
                      <td className="px-4 py-2.5">{r.outcome ? mlcOutcomeLabel[r.outcome] : <span className="text-slate-500">In casualty</span>}</td>
                      <td className="px-4 py-2.5">
                        <Badge value={r.status === "SIGNED" ? "FINALIZED" : "DRAFT"} label={r.status === "SIGNED" ? "Signed" : "Not signed"} />
                        {r.amendmentCount > 0 && <span className="mt-1 block text-xs text-slate-500">Amended {r.amendmentCount}×</span>}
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
