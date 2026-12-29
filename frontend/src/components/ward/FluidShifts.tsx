"use client";

import { History } from "lucide-react";
import { FormEvent, useState } from "react";
import { Empty, ErrorBanner, Field } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { longDate } from "@/lib/clinical";
import { formatShortDateTime } from "@/lib/format";
import type { ClinicalAmendment, FluidEntry, ShiftName, VitalsChart } from "@/lib/types";
import { istClock, mlText, num, shiftLabel } from "@/lib/ward";

const IN = [["oralMl", "Oral"], ["ivMl", "IV"], ["otherInMl", "Other in"]] as const;
const OUT = [["urineMl", "Urine"], ["drainMl", "Drain"], ["vomitMl", "Vomit"], ["otherOutMl", "Other out"]] as const;
type Key = typeof IN[number][0] | typeof OUT[number][0];

/** Intake and output added up per shift (ml), with each hospital day's 24-hour balance. */
export function FluidShifts({ c, admissionId, post }: { c: VitalsChart; admissionId: string; post: (p: string, b: object, d: string) => Promise<void> }) {
  const [editing, setEditing] = useState<{ date: string; shift: ShiftName; entry: FluidEntry | null } | null>(null);
  const [history, setHistory] = useState<{ id: string; list: ClinicalAmendment[] } | null>(null);
  const th = "px-2 py-2 text-right font-medium whitespace-nowrap";
  const td = "px-2 py-1.5 text-right tabular-nums";
  const canRecord = c.canRecord;
  const open = (date: string, shift: ShiftName, entry: FluidEntry | null) => setEditing({ date, shift, entry });

  return (
    <div className="space-y-5">
      {editing && <FluidForm key={editing.date + editing.shift} {...editing} admissionId={admissionId} post={post} onDone={() => setEditing(null)} />}
      {c.fluidDays.length === 0 ? <div className="card"><Empty>No shifts in this period.</Empty></div> : (
        <div className="card overflow-x-auto p-0">
          <table className="min-w-full text-sm">
            <thead className="register-head">
              <tr>
                <th className="px-3 py-2 text-left font-medium">Shift</th>
                {IN.map(([k, l]) => <th key={k} className={th}>{l}</th>)}
                <th className={`${th} border-r border-rule`}>In</th>
                {OUT.map(([k, l]) => <th key={k} className={th}>{l}</th>)}
                <th className={th}>Out</th><th className={th}>Balance</th>
                <th className="px-2 py-2"><span className="sr-only">Actions</span></th>
              </tr>
            </thead>
            <tbody>
              {c.fluidDays.map((d) => [
                <tr key={d.date} className="border-t border-rule bg-paper">
                  <td colSpan={12} className="px-3 py-1 text-[12px] font-medium text-slate-500">{longDate(d.date)}, from the morning shift</td>
                </tr>,
                ...d.shifts.map((s) => {
                  const e = s.entry;
                  const isCurrent = c.currentShift.date === d.date && c.currentShift.shift === s.shift;
                  return [
                    <tr key={d.date + s.shift} className="border-t border-rule">
                      <td className="px-3 py-1.5 whitespace-nowrap">{shiftLabel[s.shift]} <span className="text-xs text-slate-500">{istClock(s.start)}–{istClock(s.end)}</span>
                        {isCurrent && <span className="ml-1 rounded-full bg-marigold-100 px-2 text-xs text-marigold-700">now</span>}</td>
                      {e ? <>
                        {IN.map(([k]) => <td key={k} className={td}>{mlText(e[k])}</td>)}
                        <td className={`${td} border-r border-rule font-semibold`}>{mlText(e.totalIn)}</td>
                        {OUT.map(([k]) => <td key={k} className={td}>{mlText(e[k])}</td>)}
                        <td className={`${td} font-semibold`}>{mlText(e.totalOut)}</td>
                        <td className={`${td} font-semibold`}>{signed(e.totalIn - e.totalOut)}</td>
                      </> : <td colSpan={10} className="px-2 py-1.5 text-center text-slate-400">Not recorded</td>}
                      <td className="px-2 py-1.5 text-right text-xs whitespace-nowrap">
                        {e && e.amendmentCount > 0 && (
                          <button className="mr-2 inline-flex items-center gap-1 text-amber-900 hover:underline" onClick={async () => {
                            if (history?.id === e.id) { setHistory(null); return; }
                            setHistory({ id: e.id, list: await api<ClinicalAmendment[]>(`/ward/fluids/${e.id}/amendments`) });
                          }}><History className="h-3.5 w-3.5" aria-hidden />Corrected</button>
                        )}
                        {canRecord && <button className="text-brand-600 hover:underline" onClick={() => open(d.date, s.shift, e)}>{e ? "Correct" : "Record"}</button>}
                      </td>
                    </tr>,
                    e && history?.id === e.id && (
                      <tr key={`h${e.id}`}><td colSpan={12} className="bg-amber-50 px-4 py-2 text-xs">
                        {history.list.map((a) => (
                          <p key={a.id}><b>{a.amendedByName}</b>, {formatShortDateTime(a.createdAt)}: {a.reason}. <span className="text-slate-600">Before: {
                            Object.entries(a.previous).filter(([k, v]) => v !== null && k.endsWith("_ml")).map(([k, v]) => `${k.replace("_ml", "").replace("_", " ")} ${v}`).join(", ")}</span></p>
                        ))}
                      </td></tr>
                    ),
                    e?.note && <tr key={`n${e.id}`}><td colSpan={12} className="px-3 pb-1.5 text-xs text-slate-600">{e.note} · {e.recordedByName}</td></tr>,
                  ];
                }),
                <tr key={`t${d.date}`} className="border-t border-rule font-semibold">
                  <td className="px-3 py-1.5">24-hour total{!d.allShifts && <span className="ml-1 text-xs font-normal text-slate-500">(not every shift recorded)</span>}</td>
                  <td colSpan={3} />
                  <td className={`${td} border-r border-rule`}>{mlText(d.totalIn)}</td>
                  <td colSpan={4} />
                  <td className={td}>{mlText(d.totalOut)}</td>
                  <td className={`${td} ${d.balance > 1500 || d.balance < -1000 ? "text-red-700" : ""}`}>{signed(d.balance)}</td>
                  <td />
                </tr>,
              ])}
            </tbody>
          </table>
          <p className="border-t border-rule px-3 py-2 text-xs text-slate-500">All amounts in ml. Each shift is recorded once at its end; a change is a correction with a reason.</p>
        </div>
      )}
    </div>
  );
}

function signed(n: number): string {
  return `${n > 0 ? "+" : n < 0 ? "−" : ""}${Math.abs(n).toLocaleString("en-IN")}`;
}

function FluidForm({ date, shift, entry, admissionId, post, onDone }: {
  date: string; shift: ShiftName; entry: FluidEntry | null; admissionId: string; post: (p: string, b: object, d: string) => Promise<void>; onDone: () => void;
}) {
  const init = (k: Key) => (entry && entry[k] !== null ? String(entry[k]) : "");
  const [v, setV] = useState<Record<Key, string>>({
    oralMl: init("oralMl"), ivMl: init("ivMl"), otherInMl: init("otherInMl"), urineMl: init("urineMl"), drainMl: init("drainMl"),
    vomitMl: init("vomitMl"), otherOutMl: init("otherOutMl"),
  });
  const [note, setNote] = useState(entry?.note ?? "");
  const [reason, setReason] = useState("");
  const [error, setError] = useState<string | null>(null);
  const totalIn = IN.reduce((s, [k]) => s + (num(v[k]) ?? 0), 0);
  const totalOut = OUT.reduce((s, [k]) => s + (num(v[k]) ?? 0), 0);

  async function save(e: FormEvent) {
    e.preventDefault(); setError(null);
    const values = { shiftDate: date, shift, note: note || null, ...Object.fromEntries(Object.entries(v).map(([k, x]) => [k, num(x)])) };
    try {
      if (entry) await post(`/ward/fluids/${entry.id}/amend`, { values, reason }, "Correction saved. The earlier amounts are kept.");
      else await post(`/ward/admissions/${admissionId}/fluids`, values, `${shiftLabel[shift]} shift intake and output saved.`);
      onDone();
    } catch (err) {
      setError(err instanceof ApiError ? (Object.values(err.fields ?? {})[0] ?? err.message) : "Could not save");
    }
  }

  return (
    <form onSubmit={save} className={`card space-y-4 ${entry ? "border-amber-300" : ""}`}>
      <h3 className="font-semibold">{entry ? "Correct" : "Record"} intake and output: {shiftLabel[shift]} shift, {longDate(date)}</h3>
      <ErrorBanner message={error} />
      <div className="grid gap-4 lg:grid-cols-2">
        <fieldset className="grid grid-cols-3 gap-3">
          <legend className="mb-1 text-sm font-medium">Intake (ml)</legend>
          {IN.map(([k, l]) => <Field key={k} label={l}><input className="input" inputMode="numeric" value={v[k]} onChange={(e) => setV({ ...v, [k]: e.target.value })} /></Field>)}
        </fieldset>
        <fieldset className="grid grid-cols-4 gap-3">
          <legend className="mb-1 text-sm font-medium">Output (ml)</legend>
          {OUT.map(([k, l]) => <Field key={k} label={l}><input className="input" inputMode="numeric" value={v[k]} onChange={(e) => setV({ ...v, [k]: e.target.value })} /></Field>)}
        </fieldset>
      </div>
      <p className="text-sm">In <b>{totalIn.toLocaleString("en-IN")}</b> ml, out <b>{totalOut.toLocaleString("en-IN")}</b> ml, balance <b>{signed(totalIn - totalOut)}</b> ml for this shift.</p>
      <Field label="Note"><input className="input" maxLength={300} value={note} onChange={(e) => setNote(e.target.value)} placeholder="Urine bag changed at 6 pm" /></Field>
      {entry && <Field label="Reason for the correction *"><input className="input" maxLength={300} value={reason} onChange={(e) => setReason(e.target.value)} /></Field>}
      <div className="flex gap-2">
        <button className="btn-primary">{entry ? "Save correction" : "Save shift totals"}</button>
        <button type="button" className="btn-secondary" onClick={onDone}>Cancel</button>
      </div>
    </form>
  );
}
