"use client";

import { History, TriangleAlert } from "lucide-react";
import { useCallback, useEffect, useState } from "react";
import { CartesianGrid, Legend, Line, LineChart, ReferenceLine, ResponsiveContainer, Tooltip, XAxis, YAxis } from "recharts";
import { Empty, ErrorBanner, Field, Loading, SuccessBanner } from "@/components/ui";
import { api } from "@/lib/api";
import { CHART, messageOf } from "@/lib/clinical";
import { formatDate, formatShortDateTime } from "@/lib/format";
import type { ClinicalAmendment, VitalsChart, VitalsEntry } from "@/lib/types";
import { consciousnessLabel, consciousnessShort, dayClock, istClock, riskAction, riskLabel } from "@/lib/ward";
import { FluidShifts } from "./FluidShifts";
import { HandoverHistory } from "./HandoverHistory";
import { News2Badge } from "./News2Badge";
import { fromEntry, VitalsForm } from "./VitalsForm";

type Sub = "vitals" | "fluids" | "handover";

/** The admission page's ward chart: vitals with NEWS2, intake and output per shift, and the nurses' handover notes. */
export function WardChartTab({ admissionId }: { admissionId: string }) {
  const [sub, setSub] = useState<Sub>("vitals");
  const [c, setC] = useState<VitalsChart | null>(null);
  const [days, setDays] = useState(3);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const load = useCallback(() => {
    api<VitalsChart>(`/ward/admissions/${admissionId}/vitals?days=${days}`).then(setC)
      .catch((err) => setError(messageOf(err, "Could not load the vitals chart")));
  }, [admissionId, days]);
  useEffect(load, [load]);

  async function post(path: string, body: object, done: string) {
    setError(null); setNotice(null);
    await api<VitalsChart>(path, { method: "POST", body: JSON.stringify(body) });
    setNotice(done);
    load();
  }

  if (!c) return error ? <ErrorBanner message={error} /> : <Loading />;
  const subs: [Sub, string][] = [["vitals", "Vitals and NEWS2"], ["fluids", "Intake and output"], ["handover", "Handover notes"]];
  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center gap-2">
        {subs.map(([k, label]) => (
          <button key={k} onClick={() => setSub(k)} aria-pressed={sub === k}
                  className={`rounded-full border px-3.5 py-1 text-sm ${sub === k ? "border-brand-600 bg-brand-600 text-white" : "border-rule bg-white text-ink hover:bg-brand-50"}`}>
            {label}
          </button>
        ))}
        {sub !== "handover" && (
          <label className="ml-auto text-sm text-slate-600">Show{" "}
            <select className="input inline-block w-auto" value={days} onChange={(e) => setDays(Number(e.target.value))}>
              <option value={1}>today</option><option value={3}>3 days</option><option value={7}>7 days</option><option value={14}>14 days</option>
            </select>
          </label>
        )}
      </div>
      {c.inIcu && (
        <p className="notice-strip">In {c.wardName}: observations are charted hourly on the ICU chart. Earlier ward entries stay here to read.</p>
      )}
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />
      {sub === "vitals" && <VitalsPanel c={c} admissionId={admissionId} post={post} />}
      {sub === "fluids" && <FluidShifts c={c} admissionId={admissionId} post={post} />}
      {sub === "handover" && <HandoverHistory admissionId={admissionId} />}
    </div>
  );
}

function VitalsPanel({ c, admissionId, post }: { c: VitalsChart; admissionId: string; post: (p: string, b: object, d: string) => Promise<void> }) {
  const [correcting, setCorrecting] = useState<VitalsEntry | null>(null);
  const latest = c.latestFullSet;
  return (
    <div className="space-y-5">
      <Summary c={c} admissionId={admissionId} post={post} />
      {c.canRecord && !correcting && (
        <VitalsForm title="Record observations" submitLabel="Save observations"
                    onSubmit={(b) => post(`/ward/admissions/${admissionId}/vitals`, b, "Observations saved. NEWS2 is on the chart below.")} />
      )}
      {correcting && <Correction entry={correcting} onDone={() => setCorrecting(null)} post={post} />}
      <Trends entries={c.entries} />
      <EntryTable c={c} onCorrect={c.canRecord ? setCorrecting : undefined} />
      {latest === null && c.entries.length === 0 && !c.canRecord && <div className="card"><Empty>No ward observations recorded.</Empty></div>}
    </div>
  );
}

function Summary({ c, admissionId, post }: { c: VitalsChart; admissionId: string; post: (p: string, b: object, d: string) => Promise<void> }) {
  const latest = c.latestFullSet;
  const risk = latest?.news2.risk;
  const [scaleOpen, setScaleOpen] = useState(false);
  const [reason, setReason] = useState("");
  const [err, setErr] = useState<string | null>(null);
  const alert = c.news2Applies && (risk === "MEDIUM" || risk === "HIGH");
  return (
    <div className={`overflow-hidden rounded-sheet border bg-white ${alert ? "border-red-300 border-t-4 border-t-red-700" : "border-rule"}`}>
      <div className="grid sm:grid-cols-[1.3fr_1fr_1fr]">
        <div className="px-5 py-4">
          <p className="text-sm text-slate-600">Latest NEWS2 {latest && <span className="text-slate-500">· {formatShortDateTime(latest.takenAt)}</span>}</p>
          {latest ? (
            <div className="mt-1.5 flex flex-wrap items-center gap-3">
              <span className={`figure text-[44px] ${alert ? "text-red-700" : ""}`}>{latest.news2.score}</span>
              <News2Badge news2={latest.news2} muted={!c.news2Applies} large />
            </div>
          ) : <p className="mt-2 text-sm text-slate-500">No full set of observations yet.</p>}
          {latest && risk && c.news2Applies && <p className={`mt-2 text-sm ${alert ? "font-medium text-red-800" : "text-slate-600"}`}>{riskAction[risk]}</p>}
          {!c.news2Applies && c.news2Note && <p className="mt-2 text-sm text-slate-600">{c.news2Note}</p>}
        </div>
        <div className="border-t border-rule px-5 py-4 sm:border-l sm:border-t-0">
          <p className="text-sm text-slate-600">Next full set due</p>
          {c.nextDueAt && !c.inIcu && c.open ? (
            <p className={`mt-1.5 text-lg font-semibold ${c.overdue ? "text-red-700" : ""}`}>
              {c.overdue && <TriangleAlert className="mr-1 inline h-4 w-4" aria-hidden />}
              {formatShortDateTime(c.nextDueAt)}{c.overdue && " (overdue)"}
            </p>
          ) : <p className="mt-1.5 text-slate-500">—</p>}
          <p className="mt-1 text-xs text-slate-500">Hourly for medium, 30 minutes for high, 4-hourly for 1–4, 12-hourly for 0.</p>
        </div>
        <div className="border-t border-rule px-5 py-4 sm:border-l sm:border-t-0">
          <p className="text-sm text-slate-600">SpO₂ scale</p>
          <p className="mt-1.5 text-lg font-semibold">Scale {c.spo2Scale}{c.spo2Scale === 2 && <span className="ml-1 text-sm font-normal text-slate-600">(target 88–92%)</span>}</p>
          {c.scaleHistory[0] && <p className="text-xs text-slate-500">{c.scaleHistory[0].reason}, {c.scaleHistory[0].setByName}</p>}
          {c.canSetScale && !scaleOpen && (
            <button className="mt-1 text-sm text-brand-600 hover:underline" onClick={() => setScaleOpen(true)}>
              {c.spo2Scale === 1 ? "Use scale 2 (hypercapnic respiratory failure)" : "Go back to scale 1"}
            </button>
          )}
        </div>
      </div>
      {scaleOpen && (
        <form className="flex flex-wrap items-end gap-3 border-t border-rule bg-paper px-5 py-3" onSubmit={async (e) => {
          e.preventDefault(); setErr(null);
          try {
            await post(`/ward/admissions/${admissionId}/spo2-scale`, { scale: c.spo2Scale === 1 ? 2 : 1, reason }, "SpO₂ scale changed. It applies to observations from now on.");
            setScaleOpen(false); setReason("");
          } catch (x) { setErr(messageOf(x, "Could not change the scale")); }
        }}>
          <Field label="Reason" className="min-w-72 flex-1" error={err ?? undefined}>
            <input className="input" maxLength={300} value={reason} onChange={(e) => setReason(e.target.value)}
                   placeholder={c.spo2Scale === 1 ? "COPD with CO₂ retention on ABG" : "CO₂ retention ruled out"} />
          </Field>
          <button className="btn-primary">Change to scale {c.spo2Scale === 1 ? 2 : 1}</button>
          <button type="button" className="btn-secondary" onClick={() => setScaleOpen(false)}>Cancel</button>
        </form>
      )}
    </div>
  );
}

// ---------------------------------------------------------------- trends: one measure per chart, one axis each

function Trends({ entries }: { entries: VitalsEntry[] }) {
  const data = [...entries].filter((e) => !e.enteredInError).reverse().map((e) => ({
    t: dayClock(e.takenAt), news2: e.news2.complete ? e.news2.score : null, temp: e.temperatureC === null ? null : Number(e.temperatureC),
    pulse: e.pulse, sys: e.bpSystolic, dia: e.bpDiastolic, rr: e.respRate, spo2: e.spo2, sugar: e.bloodSugar,
  }));
  if (data.filter((d) => d.pulse !== null || d.temp !== null || d.news2 !== null).length < 2) return null;
  const hasSugar = data.some((d) => d.sugar !== null);
  return (
    <div className="grid gap-4 md:grid-cols-2 xl:grid-cols-3">
      <Trend title="NEWS2" data={data} lines={[["news2", "NEWS2", CHART.line]]} domain={[0, 15]} refs={[5, 7]} step />
      <Trend title="Temperature (°C)" data={data} lines={[["temp", "Temperature", CHART.line]]} domain={[35, 41]} refs={[38.1]} />
      <Trend title="Pulse (per minute)" data={data} lines={[["pulse", "Pulse", CHART.line]]} domain={[40, 160]} refs={[111]} />
      <Trend title="Blood pressure (mmHg)" data={data} lines={[["sys", "Upper", CHART.line], ["dia", "Lower", CHART.third]]} domain={[40, 200]} refs={[100]} />
      <Trend title="Respiratory rate (per minute)" data={data} lines={[["rr", "Resp. rate", CHART.line]]} domain={[5, 40]} refs={[21]} />
      <Trend title="SpO₂ (%)" data={data} lines={[["spo2", "SpO₂", CHART.line]]} domain={[80, 100]} refs={[94]} />
      {hasSugar && <Trend title="Blood sugar (mg/dL)" data={data} lines={[["sugar", "Sugar", CHART.line]]} domain={[40, 400]} refs={[180]} />}
    </div>
  );
}

function Trend({ title, data, lines, domain, refs = [], step = false }: {
  title: string; data: object[]; lines: [string, string, string][]; domain: [number, number]; refs?: number[]; step?: boolean;
}) {
  return (
    <div className="card p-4">
      <p className="mb-2 text-sm font-medium">{title}</p>
      <div className="h-40">
        <ResponsiveContainer width="100%" height="100%">
          <LineChart data={data} margin={{ top: 4, right: 8, bottom: 0, left: -20 }}>
            <CartesianGrid vertical={false} stroke={CHART.grid} />
            <XAxis dataKey="t" tick={{ fontSize: 10, fill: CHART.tick }} tickLine={false} axisLine={false} minTickGap={40} />
            <YAxis domain={domain} allowDataOverflow tick={{ fontSize: 11, fill: CHART.tick }} tickLine={false} axisLine={false} />
            <Tooltip contentStyle={{ fontSize: 12, borderColor: CHART.grid }} />
            {lines.length > 1 && <Legend iconType="plainline" wrapperStyle={{ fontSize: 12 }} />}
            {refs.map((r) => <ReferenceLine key={r} y={r} stroke={CHART.alert} strokeDasharray="4 4" />)}
            {lines.map(([k, name, colour]) => (
              <Line key={k} dataKey={k} name={name} stroke={colour} strokeWidth={2} type={step ? "stepAfter" : "monotone"}
                    dot={{ r: 2.5 }} activeDot={{ r: 5 }} connectNulls isAnimationActive={false} />
            ))}
          </LineChart>
        </ResponsiveContainer>
      </div>
    </div>
  );
}

// ---------------------------------------------------------------- the table

function EntryTable({ c, onCorrect }: { c: VitalsChart; onCorrect?: (e: VitalsEntry) => void }) {
  const [history, setHistory] = useState<{ id: string; list: ClinicalAmendment[] } | null>(null);
  if (c.entries.length === 0) return <div className="card"><Empty>No observations recorded in this period.</Empty></div>;
  async function showHistory(id: string) {
    if (history?.id === id) { setHistory(null); return; }
    setHistory({ id, list: await api<ClinicalAmendment[]>(`/ward/vitals/${id}/amendments`) });
  }
  const th = "px-2 py-2 text-left font-medium whitespace-nowrap";
  const td = "px-2 py-1.5 tabular-nums whitespace-nowrap";
  let lastDay = "";
  return (
    <div className="card overflow-x-auto p-0">
      <table className="min-w-full text-sm">
        <thead className="register-head">
          <tr>
            <th className={th}>Time</th><th className={th}>RR</th><th className={th}>SpO₂</th><th className={th}>BP</th><th className={th}>Pulse</th>
            <th className={th} title="Alert, new Confusion, Voice, Pain, Unresponsive">ACVPU</th><th className={th}>Temp °C</th>
            <th className={th}>NEWS2</th><th className={th}>Pain</th><th className={th}>Sugar</th><th className={th}>Wt kg</th>
            <th className={th}>Recorded by</th><th className={th}><span className="sr-only">Actions</span></th>
          </tr>
        </thead>
        <tbody>
          {c.entries.map((e) => {
            const day = formatDate(new Date(new Date(e.takenAt).getTime() + 5.5 * 3600000).toISOString().slice(0, 10));
            const showDay = day !== lastDay;
            lastDay = day;
            const p = e.news2.parts;
            const hi = (k: string) => (p[k] === 3 ? "font-semibold text-red-700" : p[k] === 2 ? "font-medium text-amber-900" : "");
            const strike = e.enteredInError ? "text-slate-400 line-through" : "";
            return [
              showDay && <tr key={`d${e.id}`}><td colSpan={13} className="bg-paper px-2 py-1 text-[12px] font-medium text-slate-500">{day}</td></tr>,
              <tr key={e.id} className={`border-t border-rule ${strike}`}>
                <td className={td}>{istClock(e.takenAt)}</td>
                <td className={`${td} ${hi("respRate")}`}>{e.respRate ?? ""}</td>
                <td className={`${td} ${hi("spo2")}`}>{e.spo2 ?? ""}{e.spo2 !== null && <span className="ml-1 text-xs text-slate-500">{e.onOxygen ? `O₂${e.oxygenLpm ? ` ${e.oxygenLpm} L` : ""}` : "air"}</span>}</td>
                <td className={`${td} ${hi("bpSystolic")}`}>{e.bpSystolic !== null ? `${e.bpSystolic}/${e.bpDiastolic ?? "–"}` : ""}</td>
                <td className={`${td} ${hi("pulse")}`}>{e.pulse ?? ""}</td>
                <td className={`${td} ${hi("consciousness")}`} title={e.consciousness ? consciousnessLabel[e.consciousness] : undefined}>{e.consciousness ? consciousnessShort[e.consciousness] : ""}</td>
                <td className={`${td} ${hi("temperatureC")}`}>{e.temperatureC !== null ? Number(e.temperatureC).toFixed(1) : ""}</td>
                <td className={td}>{e.enteredInError ? <span className="text-xs">Entered in error</span> : <News2Badge news2={e.news2} muted={!c.news2Applies} />}{e.spo2Scale === 2 && <span className="ml-1 text-xs text-slate-500">scale 2</span>}</td>
                <td className={td}>{e.painScore ?? ""}</td>
                <td className={td}>{e.bloodSugar ?? ""}</td>
                <td className={td}>{e.weightKg ?? ""}</td>
                <td className="px-2 py-1.5 text-xs text-slate-600">{e.recordedByName}{e.recordedByRole === "DOCTOR" && " (doctor)"}{e.note && <span className="block max-w-64 whitespace-normal text-ink">{e.note}</span>}</td>
                <td className="px-2 py-1.5 text-right text-xs whitespace-nowrap">
                  {e.amendmentCount > 0 && (
                    <button className="mr-2 inline-flex items-center gap-1 text-amber-900 hover:underline" onClick={() => showHistory(e.id)}>
                      <History className="h-3.5 w-3.5" aria-hidden />Corrected {e.amendmentCount}×
                    </button>
                  )}
                  {onCorrect && !e.enteredInError && <button className="text-brand-600 hover:underline" onClick={() => onCorrect(e)}>Correct</button>}
                </td>
              </tr>,
              history?.id === e.id && (
                <tr key={`h${e.id}`}><td colSpan={13} className="bg-amber-50 px-4 py-2 text-xs">
                  {history.list.map((a) => (
                    <p key={a.id} className="py-0.5"><b>{a.amendedByName}</b>, {formatShortDateTime(a.createdAt)}: {a.reason}.{" "}
                      <span className="text-slate-600">Before: {Object.entries(a.previous).filter(([k, v]) => v !== null && k !== "news2_risk").map(([k, v]) => `${k.replace(/_/g, " ")} ${v}`).join(", ")}</span></p>
                  ))}
                </td></tr>
              ),
            ];
          })}
        </tbody>
      </table>
      <p className="border-t border-rule px-3 py-2 text-xs text-slate-500">
        Readings that score 3 are in bold red, 2 in amber. Risk: {Object.values(riskLabel).join(", ")}. Entries are never edited or deleted: use Correct, with a reason.
      </p>
    </div>
  );
}

function Correction({ entry, onDone, post }: { entry: VitalsEntry; onDone: () => void; post: (p: string, b: object, d: string) => Promise<void> }) {
  const [reason, setReason] = useState("");
  const [wrongPatient, setWrongPatient] = useState(false);
  const [error, setError] = useState<string | null>(null);
  if (wrongPatient) {
    return (
      <div className="card space-y-3 border-amber-300 bg-amber-50">
        <h3 className="font-semibold">Strike out the entry of {formatShortDateTime(entry.takenAt)}</h3>
        <p className="text-sm">It stays on the chart, crossed through, and no longer counts for NEWS2.</p>
        <ErrorBanner message={error} />
        <Field label="Reason *"><input className="input" maxLength={300} value={reason} onChange={(e) => setReason(e.target.value)} placeholder="Entered on the wrong patient" /></Field>
        <div className="flex gap-2">
          <button className="btn-primary" onClick={async () => {
            try { await post(`/ward/vitals/${entry.id}/amend`, { enteredInError: true, reason }, "Entry struck out. The original is kept."); onDone(); }
            catch (x) { setError(messageOf(x, "Could not strike out")); }
          }}>Strike out entry</button>
          <button className="btn-secondary" onClick={() => setWrongPatient(false)}>Back</button>
        </div>
      </div>
    );
  }
  return (
    <VitalsForm initial={fromEntry(entry)} title={`Correct the entry of ${formatShortDateTime(entry.takenAt)}`} submitLabel="Save correction"
                onCancel={onDone}
                extra={(
                  <div className="grid gap-3 rounded-md border border-amber-300 bg-amber-50 p-3 sm:grid-cols-[1fr_auto] sm:items-end">
                    <Field label="Reason for the correction *" hint="Saved with your name and the time. The previous values are kept.">
                      <input className="input" maxLength={300} value={reason} onChange={(e) => setReason(e.target.value)} />
                    </Field>
                    <button type="button" className="btn-secondary" onClick={() => setWrongPatient(true)}>Entered on the wrong patient?</button>
                  </div>
                )}
                onSubmit={async (values) => {
                  await post(`/ward/vitals/${entry.id}/amend`, { values, reason }, "Correction saved. The previous values are kept.");
                  onDone();
                }} />
  );
}
