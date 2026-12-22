"use client";

import { BedDouble, Sparkles } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { Empty, ErrorBanner, Loading, PageHeader, StatStrip } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { ageGender, formatShortDateTime, formatRupees, wardTypeLabel } from "@/lib/format";
import { useSession } from "@/lib/session";
import type { AdmissionSummary, BedBoard, BedTile } from "@/lib/types";

type Tab = "board" | "list" | "discharged";

export default function IpdPage() {
  const me = useSession();
  const router = useRouter();
  const [tab, setTab] = useState<Tab>("board");
  const [board, setBoard] = useState<BedBoard | null>(null);
  const [list, setList] = useState<AdmissionSummary[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const canAdmit = me.role === "ADMIN" || me.role === "RECEPTIONIST" || me.role === "DOCTOR";
  const canClean = me.role === "ADMIN" || me.role === "RECEPTIONIST" || me.role === "NURSE";

  const load = useCallback(() => {
    api<BedBoard>("/ipd/board").then(setBoard).catch((err) => setError(err instanceof ApiError ? err.message : "Could not load the bed board"));
  }, []);

  useEffect(() => {
    load();
    const t = setInterval(load, 30000);
    return () => clearInterval(t);
  }, [load]);

  useEffect(() => {
    if (tab === "board") return;
    setList(null);
    api<AdmissionSummary[]>(`/ipd/admissions${tab === "discharged" ? "?status=DISCHARGED" : ""}`).then(setList).catch(() => setList([]));
  }, [tab]);

  async function markReady(bed: BedTile) {
    try {
      await api(`/ipd/beds/${bed.bedId}/status`, { method: "PUT", body: JSON.stringify({ status: "FREE" }) });
      load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not update the bed");
    }
  }

  const occupancy = board && board.totalBeds ? Math.round((board.occupied / board.totalBeds) * 100) : 0;

  return (
    <div>
      <PageHeader title="Beds & inpatients"
                  subtitle={board ? `${board.totalBeds} beds across ${board.wards.length} wards` : undefined}
                  actions={canAdmit && <Link href="/ipd/admit" className="btn-primary"><BedDouble className="h-4 w-4" aria-hidden />Admit a patient</Link>} />
      <ErrorBanner message={error} />

      {board && (
        <div className="mb-6">
          <StatStrip items={[
            { label: "Bed occupancy", value: `${occupancy}%`, hint: <OccupancyBar board={board} /> },
            { label: "Inpatients now", value: board.occupied, hint: `${board.free} beds free` },
            { label: "Admitted today", value: board.admittedToday, hint: `${board.dischargedToday} discharged today` },
            { label: "Being cleaned or held", value: board.cleaning + board.blocked, hint: `${board.cleaning} cleaning, ${board.blocked} held` },
          ]} />
        </div>
      )}

      <div role="tablist" className="mb-5 flex gap-1 border-b border-rule">
        {([["board", "Bed board"], ["list", "Inpatient list"], ["discharged", "Discharged, last 30 days"]] as [Tab, string][]).map(([key, label]) => (
          <button key={key} role="tab" aria-selected={tab === key} onClick={() => setTab(key)}
                  className={`-mb-px border-b-2 px-4 py-2 text-sm ${tab === key ? "border-ink font-medium text-ink" : "border-transparent text-slate-500 hover:text-ink"}`}>
            {label}
          </button>
        ))}
      </div>

      {tab === "board" && (!board ? <Loading /> : (
        <div className="space-y-7">
          <Legend />
          {board.wards.map((w) => {
            const used = w.beds.filter((b) => b.status === "OCCUPIED").length;
            return (
              <section key={w.wardId}>
                <div className="mb-3 flex flex-wrap items-baseline gap-x-4 gap-y-1">
                  <h2 className="text-lg font-semibold">{w.name}</h2>
                  <p className="text-sm text-slate-500">{wardTypeLabel[w.wardType]} · {formatRupees(w.dailyRate)} a day{w.floor ? ` · ${w.floor}` : ""}</p>
                  <p className="ml-auto text-sm text-slate-500"><span className="font-medium text-ink">{used}</span> of {w.beds.length} occupied</p>
                </div>
                <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-4 xl:grid-cols-5">
                  {w.beds.map((b) => (
                    <Tile key={b.bedId} bed={b} canAdmit={canAdmit} canClean={canClean}
                          onOpen={() => b.admissionId && router.push(`/ipd/${b.admissionId}`)}
                          onAdmit={() => router.push(`/ipd/admit?bedId=${b.bedId}`)}
                          onReady={() => markReady(b)} />
                  ))}
                </div>
              </section>
            );
          })}
        </div>
      ))}

      {tab !== "board" && (
        <div className="card overflow-x-auto p-0">
          {list === null ? <Loading /> : list.length === 0 ? <Empty>No admissions to show.</Empty> : (
            <table className="w-full text-left text-sm">
              <thead className="register-head">
                <tr>
                  <th className="px-4">Bed</th><th className="px-4">Patient</th><th className="px-4">Doctor</th>
                  <th className="px-4">Reason</th><th className="px-4">{tab === "list" ? "Admitted" : "Discharged"}</th><th className="px-4 text-right">Days</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-rule">
                {list.map((a) => (
                  <tr key={a.id} className="cursor-pointer" onClick={() => router.push(`/ipd/${a.id}`)}>
                    <td className="px-4 py-2.5"><span className="font-condensed text-lg font-semibold">{a.bedCode}</span><span className="ml-2 text-xs text-slate-500">{a.wardName}</span></td>
                    <td className="px-4 py-2.5"><Link href={`/ipd/${a.id}`} className="font-medium hover:underline">{a.patientName}</Link><span className="ml-2 text-xs text-slate-500">{ageGender(a.age, a.gender)} · {a.uhid}</span></td>
                    <td className="px-4 py-2.5">{a.doctorName}<span className="block text-xs text-slate-500">{a.departmentName}</span></td>
                    <td className="max-w-64 truncate px-4 py-2.5" title={a.reason}>{a.reason}</td>
                    <td className="whitespace-nowrap px-4 py-2.5">{formatShortDateTime(tab === "list" ? a.admittedAt : a.dischargedAt)}</td>
                    <td className="px-4 py-2.5 text-right tabular-nums">{a.days}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      )}
    </div>
  );
}

function OccupancyBar({ board }: { board: BedBoard }) {
  const pct = (n: number) => `${(n / Math.max(1, board.totalBeds)) * 100}%`;
  return (
    <span className="mt-1 flex h-1.5 w-full gap-[2px] overflow-hidden rounded" aria-hidden>
      <span className="bg-brand-600" style={{ width: pct(board.occupied) }} />
      <span className="bg-marigold-400" style={{ width: pct(board.cleaning) }} />
      <span className="bg-slate-300" style={{ width: pct(board.blocked) }} />
      <span className="flex-1 bg-paper" />
    </span>
  );
}

function Legend() {
  const items = [
    ["Occupied", "border-l-4 border-l-brand-600 bg-white"],
    ["Free", "border-dashed bg-white"],
    ["Being cleaned", "bg-marigold-50"],
    ["Held / blocked", "bg-slate-100"],
  ];
  return (
    <ul className="flex flex-wrap gap-x-5 gap-y-2 text-xs text-slate-600">
      {items.map(([label, cls]) => (
        <li key={label} className="flex items-center gap-2"><span className={`h-4 w-6 rounded border border-rule ${cls}`} aria-hidden />{label}</li>
      ))}
    </ul>
  );
}

function Tile({ bed, canAdmit, canClean, onOpen, onAdmit, onReady }: {
  bed: BedTile; canAdmit: boolean; canClean: boolean; onOpen: () => void; onAdmit: () => void; onReady: () => void;
}) {
  if (bed.status === "OCCUPIED") {
    return (
      <button onClick={onOpen} className="flex min-h-[112px] flex-col rounded-lg border border-rule border-l-4 border-l-brand-600 bg-white p-3 text-left hover:border-brand-500 hover:border-l-brand-600">
        <span className="flex items-center justify-between">
          <span className="font-condensed text-lg font-semibold leading-none">{bed.code}</span>
          <span className="rounded bg-brand-50 px-1.5 py-0.5 text-[11px] font-medium text-brand-700">Day {bed.daysAdmitted}</span>
        </span>
        <span className="mt-2 truncate font-medium leading-snug">{bed.patientName}</span>
        <span className="text-xs text-slate-500">{bed.age !== null ? ageGender(bed.age, bed.gender) : ""}</span>
        <span className="mt-auto truncate pt-1 text-xs text-slate-500">{bed.doctorName}</span>
      </button>
    );
  }
  if (bed.status === "FREE") {
    return (
      <div className="group flex min-h-[112px] flex-col rounded-lg border border-dashed border-ink-300 bg-white p-3">
        <span className="font-condensed text-lg font-semibold leading-none text-slate-400">{bed.code}</span>
        <span className="mt-2 text-sm text-emerald-700">Free</span>
        {canAdmit && <button onClick={onAdmit} className="mt-auto self-start text-sm font-medium text-brand-600 hover:underline">Admit here</button>}
      </div>
    );
  }
  const cleaning = bed.status === "CLEANING";
  return (
    <div className={`flex min-h-[112px] flex-col rounded-lg border border-rule p-3 ${cleaning ? "bg-marigold-50" : "bg-slate-100"}`}>
      <span className="font-condensed text-lg font-semibold leading-none text-slate-500">{bed.code}</span>
      <span className={`mt-2 inline-flex items-center gap-1 text-sm ${cleaning ? "text-marigold-700" : "text-slate-500"}`}>
        {cleaning && <Sparkles className="h-3.5 w-3.5" aria-hidden />}{cleaning ? "Being cleaned" : "Held"}
      </span>
      {canClean && <button onClick={onReady} className="mt-auto self-start text-sm font-medium text-brand-600 hover:underline">Mark ready</button>}
    </div>
  );
}
