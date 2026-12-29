"use client";

import { FormEvent, useEffect, useState } from "react";
import { ErrorBanner, Field, Loading, PageHeader, SuccessBanner } from "@/components/ui";
import { api } from "@/lib/api";
import { messageOf } from "@/lib/clinical";
import type { ShiftSettings } from "@/lib/types";
import { clockTime } from "@/lib/ward";

/** The hospital's nursing shift times, used by the handover and the intake and output chart. Admin only. */
export default function WardShiftsPage() {
  const [s, setS] = useState<ShiftSettings | null>(null);
  const [f, setF] = useState({ morningStart: "08:00", eveningStart: "14:00", nightStart: "20:00" });
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  useEffect(() => {
    api<ShiftSettings>("/ward/shifts").then((x) => {
      setS(x); setF({ morningStart: x.morningStart.slice(0, 5), eveningStart: x.eveningStart.slice(0, 5), nightStart: x.nightStart.slice(0, 5) });
    }).catch((err) => setError(messageOf(err, "Could not load the shift times")));
  }, []);

  async function save(e: FormEvent) {
    e.preventDefault(); setError(null); setNotice(null);
    try {
      const x = await api<ShiftSettings>("/ward/shifts", { method: "PUT", body: JSON.stringify(f) });
      setS(x); setNotice("Saved. The handover and the intake and output chart use these times from now on.");
    } catch (err) { setError(messageOf(err, "Could not save")); }
  }

  if (!s) return error ? <ErrorBanner message={error} /> : <Loading />;
  return (
    <div className="max-w-2xl">
      <PageHeader title="Nursing shift times" subtitle="When each nursing shift starts. The night shift runs until the next morning shift." />
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />
      <form onSubmit={save} className="card space-y-4">
        <div className="grid gap-4 sm:grid-cols-3">
          <Field label="Morning shift starts"><input type="time" className="input" value={f.morningStart} onChange={(e) => setF({ ...f, morningStart: e.target.value })} required /></Field>
          <Field label="Evening shift starts"><input type="time" className="input" value={f.eveningStart} onChange={(e) => setF({ ...f, eveningStart: e.target.value })} required /></Field>
          <Field label="Night shift starts"><input type="time" className="input" value={f.nightStart} onChange={(e) => setF({ ...f, nightStart: e.target.value })} required /></Field>
        </div>
        <p className="text-sm text-slate-600">
          Morning {clockTime(f.morningStart)} to {clockTime(f.eveningStart)}, evening {clockTime(f.eveningStart)} to {clockTime(f.nightStart)},
          night {clockTime(f.nightStart)} to {clockTime(f.morningStart)} next morning. The 24-hour intake and output balance starts with the morning shift.
        </p>
        <button className="btn-primary">Save shift times</button>
      </form>
    </div>
  );
}
