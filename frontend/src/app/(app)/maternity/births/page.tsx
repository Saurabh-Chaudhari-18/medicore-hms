"use client";

import { FileText, UserPlus } from "lucide-react";
import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { Empty, ErrorBanner, Field, Loading, PageHeader, StatStrip, SuccessBanner } from "@/components/ui";
import { api } from "@/lib/api";
import { deliveryModeLabel, kg, messageOf, sexLabel } from "@/lib/clinical";
import { formatDateTime, todayIST } from "@/lib/format";
import { useSession } from "@/lib/session";
import type { BirthRow, Delivery } from "@/lib/types";

/** The hospital's birth register: every baby born here, with the number used on the birth report. */
export default function BirthRegisterPage() {
  const me = useSession();
  const today = todayIST();
  const [from, setFrom] = useState(today.slice(0, 8) + "01");
  const [to, setTo] = useState(today);
  const [rows, setRows] = useState<BirthRow[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const load = useCallback(() => {
    api<BirthRow[]>(`/maternity/births?from=${from}&to=${to}`).then((r) => { setRows(r); setError(null); })
      .catch((err) => setError(messageOf(err, "Could not load the birth register")));
  }, [from, to]);
  useEffect(load, [load]);

  async function register(id: string) {
    try {
      const d = await api<Delivery>(`/maternity/newborns/${id}/register`, { method: "POST" });
      setNotice(`Registered with UHID ${d.babies.find((b) => b.id === id)?.babyUhid}.`);
      load();
    } catch (err) { setError(messageOf(err, "Could not register the baby")); }
  }

  const live = rows?.filter((r) => r.birthStatus === "LIVE") ?? [];
  const canOpenPatient = me.role !== "NURSE";
  return (
    <div>
      <PageHeader title="Birth register" subtitle="Births in the hospital. Print the birth report for the civil registrar from each row." />
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />
      <div className="mb-5 flex flex-wrap items-end gap-3">
        <Field label="From"><input type="date" className="input" value={from} max={to} onChange={(e) => setFrom(e.target.value)} /></Field>
        <Field label="To"><input type="date" className="input" value={to} max={today} onChange={(e) => setTo(e.target.value)} /></Field>
      </div>
      {!rows ? <Loading /> : (
        <div className="space-y-5">
          <StatStrip items={[
            { label: "Births", value: rows.length },
            { label: "Boys / girls", value: `${live.filter((r) => r.sex === "MALE").length} / ${live.filter((r) => r.sex === "FEMALE").length}` },
            { label: "Caesarean", value: rows.filter((r) => r.mode === "LSCS").length },
            { label: "Low birth weight (under 2.5 kg)", value: live.filter((r) => r.weightGrams < 2500).length },
          ]} />
          <div className="card overflow-x-auto p-0">
            {rows.length === 0 ? <Empty>No births in these dates.</Empty> : (
              <table className="w-full text-left text-sm">
                <thead className="register-head">
                  <tr><th className="px-4">Register no.</th><th className="px-4">Date and time</th><th className="px-4">Baby</th><th className="px-4">Mother</th>
                    <th className="px-4">Father</th><th className="px-4">Delivery</th><th className="px-4">Baby&apos;s UHID</th><th className="px-4" /></tr>
                </thead>
                <tbody className="divide-y divide-rule">
                  {rows.map((r) => (
                    <tr key={r.newbornId}>
                      <td className="px-4 py-2.5 font-medium tabular-nums">{r.registerNumber}</td>
                      <td className="px-4 py-2.5 tabular-nums">{formatDateTime(r.deliveredAt)}</td>
                      <td className="px-4 py-2.5">{sexLabel[r.sex]}, <span className={r.weightGrams < 2500 ? "font-medium text-marigold-700" : ""}>{kg(r.weightGrams)}</span>
                        {r.birthStatus === "STILLBIRTH" && <span className="block text-xs text-red-700">Stillbirth</span>}</td>
                      <td className="px-4 py-2.5">{r.motherName}<span className="block text-xs text-slate-500">{r.motherUhid}</span></td>
                      <td className="px-4 py-2.5">{r.fatherName ?? "—"}</td>
                      <td className="px-4 py-2.5">{deliveryModeLabel[r.mode]}<span className="block text-xs text-slate-500">{r.attendantName}</span></td>
                      <td className="px-4 py-2.5">
                        {r.babyUhid ? (canOpenPatient ? <Link className="text-brand-600 hover:underline" href={`/patients/${r.babyPatientId}`}>{r.babyUhid}</Link> : r.babyUhid)
                          : r.birthStatus === "LIVE" ? <button className="inline-flex items-center gap-1 text-brand-600 hover:underline" onClick={() => register(r.newbornId)}><UserPlus className="h-3.5 w-3.5" aria-hidden />Give a UHID</button> : "—"}
                      </td>
                      <td className="px-4 py-2.5 text-right"><Link className="inline-flex items-center gap-1 text-brand-600 hover:underline" href={`/print/birth-report/${r.newbornId}`}><FileText className="h-3.5 w-3.5" aria-hidden />Birth report</Link></td>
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
