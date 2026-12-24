"use client";

import { ChevronLeft, ChevronRight, Square } from "lucide-react";
import { FormEvent, useCallback, useEffect, useMemo, useState } from "react";
import { CartesianGrid, ComposedChart, Bar, Line, LineChart, ReferenceLine, ResponsiveContainer, Tooltip, XAxis, YAxis } from "recharts";
import { ErrorBanner, Field, Loading, SuccessBanner } from "@/components/ui";
import { api } from "@/lib/api";
import {
  addDays, CHART, fluidKindLabel, INFUSION_UNITS, INTAKE_KINDS, istToInstant, longDate, messageOf, ml, nowLocalInput, OUTPUT_KINDS, VENT_MODES,
} from "@/lib/clinical";
import { formatShortDateTime } from "@/lib/format";
import type { IcuChart, IcuHour } from "@/lib/types";

type FieldKey = "heartRate" | "bpSystolic" | "bpDiastolic" | "spo2" | "respRate" | "temperatureC" | "gcs" | "painScore" | "ventMode" | "fio2" | "peep" | "tidalVolume" | "setRate";

const ROWS: { key: FieldKey | "bp" | "map"; label: string; group: string }[] = [
  { key: "heartRate", label: "Heart rate", group: "Observations" },
  { key: "bp", label: "BP", group: "Observations" },
  { key: "map", label: "MAP", group: "Observations" },
  { key: "spo2", label: "SpO₂ %", group: "Observations" },
  { key: "respRate", label: "Resp. rate", group: "Observations" },
  { key: "temperatureC", label: "Temp °C", group: "Observations" },
  { key: "gcs", label: "GCS", group: "Observations" },
  { key: "painScore", label: "Pain (0–10)", group: "Observations" },
  { key: "ventMode", label: "Mode", group: "Ventilator" },
  { key: "fio2", label: "FiO₂ %", group: "Ventilator" },
  { key: "peep", label: "PEEP", group: "Ventilator" },
  { key: "tidalVolume", label: "Tidal vol. ml", group: "Ventilator" },
  { key: "setRate", label: "Set rate", group: "Ventilator" },
];

/** The admission page's ICU chart: the hour-by-hour flowsheet, trends, and (for nurses) charting. */
export function IcuChartTab({ admissionId }: { admissionId: string }) {
  const [date, setDate] = useState<string | null>(null);
  const [c, setC] = useState<IcuChart | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const load = useCallback(() => {
    api<IcuChart>(`/icu/admissions/${admissionId}/chart${date ? `?date=${date}` : ""}`).then((x) => { setC(x); setError(null); })
      .catch((err) => setError(messageOf(err, "Could not load the ICU chart")));
  }, [admissionId, date]);
  useEffect(load, [load]);

  async function send(path: string, body: object, done: string) {
    setError(null); setNotice(null);
    try {
      const x = await api<IcuChart>(path, { method: "POST", body: JSON.stringify(body) });
      if (x.chartDate === c?.chartDate) setC(x); else load();
      setNotice(done);
      return true;
    } catch (err) {
      setError(messageOf(err, "Could not save"));
      return false;
    }
  }

  if (!c) return error ? <ErrorBanner message={error} /> : <Loading />;
  const end = new Date(c.dayEnd).getTime();
  const isCurrent = Date.now() < end && Date.now() >= new Date(c.dayStart).getTime();

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-1">
          <button className="btn-secondary px-2.5" aria-label="Previous chart day" onClick={() => setDate(addDays(c.chartDate, -1))}><ChevronLeft className="h-4 w-4" aria-hidden /></button>
          <span className="px-2 text-sm"><b>{longDate(c.chartDate)}</b>, 08:00 to 08:00 next morning</span>
          <button className="btn-secondary px-2.5" aria-label="Next chart day" disabled={isCurrent} onClick={() => setDate(addDays(c.chartDate, 1))}><ChevronRight className="h-4 w-4" aria-hidden /></button>
          {!isCurrent && <button className="btn-secondary" onClick={() => setDate(null)}>Today&apos;s chart</button>}
        </div>
        {!c.inIcu && <span className="text-sm text-slate-500">Not in an ICU bed now: the chart is read-only.</span>}
      </div>
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />

      <div className="grid overflow-hidden rounded-lg border border-rule bg-white sm:grid-cols-4">
        <Fig label="Intake, 24 h" value={ml(c.totalIn)} />
        <Fig label="Output, 24 h" value={ml(c.totalOut)} border />
        <Fig label="Balance" value={ml(c.balance, true)} border tone={c.balance > 1500 || c.balance < -1000 ? "text-red-700" : ""} />
        <Fig label="Infusions running" value={String(c.infusions.filter((i) => !i.stoppedAt).length)} border />
      </div>

      <Trends c={c} />
      <Grid c={c} />

      {c.canRecord && (
        <div className="grid items-start gap-5 xl:grid-cols-2">
          <HourForm c={c} onSave={(body, msg) => send(`/icu/admissions/${admissionId}/hours`, body, msg)} />
          <div className="space-y-5">
            <FluidForm onSave={(body) => send(`/icu/admissions/${admissionId}/fluids`, body, "Entry added to intake and output.")} />
            <InfusionPanel c={c} send={send} admissionId={admissionId} />
          </div>
        </div>
      )}
      <FluidList c={c} canVoid={c.canRecord} onVoid={(id, reason) => send(`/icu/fluids/${id}/void`, { reason }, "Entry struck out. It stays on the chart, crossed through.")} />
    </div>
  );
}

function Fig({ label, value, border = false, tone = "" }: { label: string; value: string; border?: boolean; tone?: string }) {
  return (
    <div className={`px-5 py-3 ${border ? "border-t border-rule sm:border-l sm:border-t-0" : ""}`}>
      <p className="text-[13px] text-slate-500">{label}</p>
      <p className={`mt-1 font-condensed text-2xl font-semibold leading-none ${tone}`}>{value}</p>
    </div>
  );
}

// ---------------------------------------------------------------- trends

function Trends({ c }: { c: IcuChart }) {
  const now = Date.now();
  const data = c.hours.filter((h) => new Date(h.hour).getTime() <= now).map((h) => ({
    t: h.label, hr: h.heartRate, spo2: h.spo2, sys: h.bpSystolic, dia: h.bpDiastolic, map: h.map, temp: h.temperatureC === null ? null : Number(h.temperatureC),
    rr: h.respRate, bal: h.runningBalance, inT: h.inTotal, outT: -h.outTotal,
  }));
  if (!data.some((d) => d.hr !== null || d.sys !== null)) return null;
  return (
    <div className="grid gap-4 lg:grid-cols-2">
      <Trend title="Heart rate and SpO₂" data={data} lines={[["hr", "Heart rate", CHART.line], ["spo2", "SpO₂", CHART.good]]} domain={[40, 180]} refs={[92]} />
      <Trend title="Blood pressure and MAP (mmHg)" data={data} lines={[["sys", "Systolic", CHART.line], ["dia", "Diastolic", CHART.second], ["map", "MAP", CHART.third]]} domain={[30, 220]} refs={[65]} />
      <Trend title="Temperature (°C)" data={data} lines={[["temp", "Temp", CHART.alert]]} domain={[35, 41]} refs={[38.3]} />
      <Trend title="Respiratory rate (per minute)" data={data} lines={[["rr", "Resp. rate", CHART.line]]} domain={[0, 60]} refs={[30]} />
      <div className="card p-4 lg:col-span-2">
        <p className="mb-2 text-sm font-medium">Fluid balance (ml): hourly in and out, running total</p>
        <div className="h-40">
          <ResponsiveContainer width="100%" height="100%">
            <ComposedChart data={data} margin={{ top: 4, right: 8, bottom: 0, left: -10 }}>
              <CartesianGrid vertical={false} stroke={CHART.grid} />
              <XAxis dataKey="t" tick={{ fontSize: 10, fill: CHART.tick }} tickLine={false} axisLine={false} interval={2} />
              <YAxis tick={{ fontSize: 11, fill: CHART.tick }} tickLine={false} axisLine={false} />
              <Tooltip contentStyle={{ fontSize: 12, borderColor: CHART.grid }} />
              <ReferenceLine y={0} stroke={CHART.tick} />
              <Bar dataKey="inT" name="In" fill={CHART.line} isAnimationActive={false} />
              <Bar dataKey="outT" name="Out" fill={CHART.second} isAnimationActive={false} />
              <Line dataKey="bal" name="Running balance" stroke={CHART.third} strokeWidth={2} dot={false} isAnimationActive={false} />
            </ComposedChart>
          </ResponsiveContainer>
        </div>
      </div>
    </div>
  );
}

function Trend({ title, data, lines, domain, refs = [] }: { title: string; data: object[]; lines: [string, string, string][]; domain: [number, number]; refs?: number[] }) {
  return (
    <div className="card p-4">
      <p className="mb-2 text-sm font-medium">{title}</p>
      <div className="h-40">
        <ResponsiveContainer width="100%" height="100%">
          <LineChart data={data} margin={{ top: 4, right: 8, bottom: 0, left: -20 }}>
            <CartesianGrid vertical={false} stroke={CHART.grid} />
            <XAxis dataKey="t" tick={{ fontSize: 10, fill: CHART.tick }} tickLine={false} axisLine={false} interval={2} />
            <YAxis domain={domain} tick={{ fontSize: 11, fill: CHART.tick }} tickLine={false} axisLine={false} />
            <Tooltip contentStyle={{ fontSize: 12, borderColor: CHART.grid }} />
            {refs.map((r) => <ReferenceLine key={r} y={r} stroke={CHART.alert} strokeDasharray="4 4" />)}
            {lines.map(([k, name, colour]) => <Line key={k} dataKey={k} name={name} stroke={colour} strokeWidth={2} dot={false} connectNulls isAnimationActive={false} />)}
          </LineChart>
        </ResponsiveContainer>
      </div>
    </div>
  );
}

// ---------------------------------------------------------------- the flowsheet grid

function cell(h: IcuHour, key: string): string {
  if (key === "bp") return h.bpSystolic !== null ? `${h.bpSystolic}/${h.bpDiastolic ?? "–"}` : "";
  const v = (h as unknown as Record<string, unknown>)[key];
  return v === null || v === undefined ? "" : String(v);
}

function Grid({ c }: { c: IcuChart }) {
  const now = Date.now();
  const inKinds = INTAKE_KINDS.filter((k) => c.inByKind[k]);
  const outKinds = OUTPUT_KINDS.filter((k) => c.outByKind[k]);
  const td = "border-l border-rule px-1.5 py-1 text-center tabular-nums";
  const head = "sticky left-0 z-10 bg-white px-3 py-1 text-left font-normal text-slate-600 whitespace-nowrap";
  const group = (label: string) => (
    <tr><td colSpan={26} className="sticky left-0 bg-paper px-3 py-1 text-[12px] font-medium text-slate-500">{label}</td></tr>
  );
  return (
    <div className="card overflow-x-auto p-0">
      <table className="min-w-full border-collapse text-[12px]">
        <thead>
          <tr className="border-b border-rule">
            <th className={`${head} py-2 font-medium text-ink`}>Hour</th>
            {c.hours.map((h) => {
              const t = new Date(h.hour).getTime();
              const current = t <= now && now < t + 3600000;
              return <th key={h.hour} className={`${td} py-2 font-medium ${current ? "bg-brand-50 text-brand-700" : "text-ink"} ${t > now ? "text-slate-300" : ""}`}>{h.label.slice(0, 2)}</th>;
            })}
            <th className={`${td} py-2 font-medium`}>24 h</th>
          </tr>
        </thead>
        <tbody>
          {["Observations", "Ventilator"].filter((g) => g === "Observations" || c.hours.some((h) => h.ventMode || h.fio2 || h.peep)).map((g) => (
            <GroupRows key={g} label={g} group={group}>
              {ROWS.filter((r) => r.group === g).map((r) => (
                <tr key={r.key} className="border-b border-rule/60">
                  <th className={head}>{r.label}</th>
                  {c.hours.map((h) => {
                    const flag = r.key === "bp" ? h.flags.bpSystolic ?? h.flags.bpDiastolic : h.flags[r.key];
                    return (
                      <td key={h.hour} className={`${td} ${flag ? "bg-red-50 font-semibold text-red-700" : ""}`} title={flag ? (flag === "HIGH" ? "High" : "Low") : undefined}>
                        {cell(h, r.key)}{flag ? (flag === "HIGH" ? "↑" : "↓") : ""}
                      </td>
                    );
                  })}
                  <td className={td} />
                </tr>
              ))}
            </GroupRows>
          ))}
          {c.infusions.length > 0 && group("Infusions")}
          {c.infusions.map((i) => (
            <tr key={i.id} className="border-b border-rule/60">
              <th className={head}>{i.drug}<span className="block text-[11px] text-slate-400">{i.unit}{i.concentration ? ` · ${i.concentration}` : ""}</span></th>
              {i.rateByHour.map((r, k) => <td key={k} className={td}>{r === null ? "" : Number(r)}</td>)}
              <td className={td}>{i.stoppedAt ? "stopped" : "running"}</td>
            </tr>
          ))}
          {group("Intake (ml)")}
          {inKinds.map((k) => (
            <tr key={k} className="border-b border-rule/60">
              <th className={head}>{fluidKindLabel[k]}</th>
              {c.hours.map((h) => <td key={h.hour} className={td}>{h.intake[k] ?? ""}</td>)}
              <td className={`${td} font-medium`}>{c.inByKind[k]}</td>
            </tr>
          ))}
          <tr className="border-b border-rule">
            <th className={`${head} font-medium text-ink`}>Total in</th>
            {c.hours.map((h) => <td key={h.hour} className={`${td} font-medium`}>{h.inTotal || ""}</td>)}
            <td className={`${td} font-semibold`}>{c.totalIn}</td>
          </tr>
          {group("Output (ml)")}
          {outKinds.map((k) => (
            <tr key={k} className="border-b border-rule/60">
              <th className={head}>{fluidKindLabel[k]}</th>
              {c.hours.map((h) => {
                const low = k === "URINE" && h.lowUrine;
                return <td key={h.hour} className={`${td} ${low ? "bg-red-50 font-semibold text-red-700" : ""}`} title={low ? "Low urine output" : undefined}>{h.output[k] ?? ""}{low ? "↓" : ""}</td>;
              })}
              <td className={`${td} font-medium`}>{c.outByKind[k]}</td>
            </tr>
          ))}
          <tr className="border-b border-rule">
            <th className={`${head} font-medium text-ink`}>Total out</th>
            {c.hours.map((h) => <td key={h.hour} className={`${td} font-medium`}>{h.outTotal || ""}</td>)}
            <td className={`${td} font-semibold`}>{c.totalOut}</td>
          </tr>
          <tr>
            <th className={`${head} font-semibold text-ink`}>Running balance</th>
            {c.hours.map((h) => {
              const t = new Date(h.hour).getTime();
              return <td key={h.hour} className={`${td} font-semibold ${t > now ? "text-slate-300" : ""}`}>{t > now ? "" : h.runningBalance}</td>;
            })}
            <td className={`${td} font-semibold`}>{c.balance > 0 ? "+" : ""}{c.balance}</td>
          </tr>
        </tbody>
      </table>
      <p className="border-t border-rule px-3 py-2 text-xs text-slate-500">Red cells are outside the ICU alert limits for the patient&apos;s age (↑ high, ↓ low). Hours are India time; the chart day starts at 08:00.</p>
    </div>
  );
}

function GroupRows({ label, group, children }: { label: string; group: (l: string) => React.ReactNode; children: React.ReactNode }) {
  return <>{group(label)}{children}</>;
}

// ---------------------------------------------------------------- charting forms

const empty: Record<FieldKey | "note", string> = { heartRate: "", bpSystolic: "", bpDiastolic: "", spo2: "", respRate: "", temperatureC: "", gcs: "", painScore: "", ventMode: "", fio2: "", peep: "", tidalVolume: "", setRate: "", note: "" };

function HourForm({ c, onSave }: { c: IcuChart; onSave: (body: object, msg: string) => Promise<boolean> }) {
  const now = Date.now();
  const past = c.hours.filter((h) => new Date(h.hour).getTime() <= now);
  const [hour, setHour] = useState(past[past.length - 1]?.hour ?? c.hours[0].hour);
  const [f, setF] = useState({ ...empty });
  const [reason, setReason] = useState("");
  const current = c.hours.find((h) => h.hour === hour);
  const set = (k: keyof typeof empty, v: string) => setF((x) => ({ ...x, [k]: v }));
  useEffect(() => { setF({ ...empty }); setReason(""); }, [hour]);

  const changes = useMemo(() => (Object.keys(f) as (keyof typeof empty)[]).filter((k) => {
    if (!f[k] || !current) return false;
    const before = (current as unknown as Record<string, unknown>)[k];
    return before !== null && before !== undefined && String(before) !== f[k] && Number(before) !== Number(f[k]);
  }), [f, current]);

  async function submit(e: FormEvent) {
    e.preventDefault();
    const num = (x: string) => (x.trim() === "" ? null : Number(x));
    const body = {
      hour, heartRate: num(f.heartRate), bpSystolic: num(f.bpSystolic), bpDiastolic: num(f.bpDiastolic), spo2: num(f.spo2),
      respRate: num(f.respRate), temperatureC: num(f.temperatureC), gcs: num(f.gcs), painScore: num(f.painScore),
      ventMode: f.ventMode || null, fio2: num(f.fio2), peep: num(f.peep), tidalVolume: num(f.tidalVolume), setRate: num(f.setRate),
      note: f.note || null, correctionReason: changes.length ? reason : null,
    };
    if (await onSave(body, changes.length ? "Correction saved. The earlier values are kept." : `Charted for ${current?.label}.`)) { setF({ ...empty }); setReason(""); }
  }

  const input = (k: keyof typeof empty, label: string, mode: "numeric" | "decimal" = "numeric") => {
    const before = current ? (current as unknown as Record<string, unknown>)[k] : null;
    return (
      <Field label={label} hint={before !== null && before !== undefined ? `Charted: ${String(before)}` : undefined}>
        <input className="input" inputMode={mode} value={f[k]} onChange={(e) => set(k, e.target.value)} />
      </Field>
    );
  };

  return (
    <form onSubmit={submit} className="card space-y-4">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <h3 className="font-semibold">Chart an hour</h3>
        <Field label="Hour" className="w-36">
          <select className="input" value={hour} onChange={(e) => setHour(e.target.value)}>
            {past.map((h) => <option key={h.hour} value={h.hour}>{h.label}{h.heartRate !== null || h.bpSystolic !== null ? " ✓" : ""}</option>)}
          </select>
        </Field>
      </div>
      <div className="grid grid-cols-3 gap-3 sm:grid-cols-4">
        {input("heartRate", "Heart rate")}
        {input("bpSystolic", "BP upper")}
        {input("bpDiastolic", "BP lower")}
        {input("spo2", "SpO₂ %")}
        {input("respRate", "Resp. rate")}
        {input("temperatureC", "Temp °C", "decimal")}
        {input("gcs", "GCS (3–15)")}
        {input("painScore", "Pain (0–10)")}
      </div>
      <p className="text-sm font-medium">Ventilator or oxygen</p>
      <div className="grid grid-cols-3 gap-3 sm:grid-cols-5">
        <Field label="Mode" hint={current?.ventMode ? `Charted: ${current.ventMode}` : undefined}>
          <select className="input" value={f.ventMode} onChange={(e) => set("ventMode", e.target.value)}>
            <option value="">—</option>{VENT_MODES.map((m) => <option key={m}>{m}</option>)}
          </select>
        </Field>
        {input("fio2", "FiO₂ %")}
        {input("peep", "PEEP", "decimal")}
        {input("tidalVolume", "Tidal vol.")}
        {input("setRate", "Set rate")}
      </div>
      <Field label="Note"><input className="input" maxLength={500} value={f.note} onChange={(e) => set("note", e.target.value)} placeholder="Suction, position change, events" /></Field>
      {changes.length > 0 && (
        <Field label="Reason for changing what is already charted" hint={`Changing: ${changes.join(", ")}. The earlier values are kept.`}>
          <input className="input" required maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} />
        </Field>
      )}
      <button className="btn-primary">{changes.length ? "Save correction" : "Save hour"}</button>
    </form>
  );
}

function FluidForm({ onSave }: { onSave: (body: object) => Promise<boolean> }) {
  const [at, setAt] = useState(nowLocalInput());
  const [kind, setKind] = useState("IV");
  const [volume, setVolume] = useState("");
  const [note, setNote] = useState("");
  async function submit(e: FormEvent) {
    e.preventDefault();
    if (await onSave({ at: istToInstant(at), direction: INTAKE_KINDS.includes(kind) ? "IN" : "OUT", kind, volumeMl: Number(volume), note: note || null })) {
      setVolume(""); setNote(""); setAt(nowLocalInput());
    }
  }
  return (
    <form onSubmit={submit} className="card space-y-3">
      <h3 className="font-semibold">Intake and output</h3>
      <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
        <Field label="Time"><input type="datetime-local" className="input" required value={at} onChange={(e) => setAt(e.target.value)} /></Field>
        <Field label="What">
          <select className="input" value={kind} onChange={(e) => setKind(e.target.value)}>
            <optgroup label="Intake">{INTAKE_KINDS.map((k) => <option key={k} value={k}>{fluidKindLabel[k]}</option>)}</optgroup>
            <optgroup label="Output">{OUTPUT_KINDS.map((k) => <option key={k} value={k}>{fluidKindLabel[k]}</option>)}</optgroup>
          </select>
        </Field>
        <Field label="Volume (ml)"><input className="input" required inputMode="numeric" value={volume} onChange={(e) => setVolume(e.target.value.replace(/\D/g, ""))} /></Field>
        <Field label="Note"><input className="input" maxLength={200} value={note} onChange={(e) => setNote(e.target.value)} /></Field>
      </div>
      <p className="text-xs text-slate-500">Put the volume given through infusion pumps under IV fluids each hour.</p>
      <button className="btn-primary">Add {INTAKE_KINDS.includes(kind) ? "intake" : "output"}</button>
    </form>
  );
}

function InfusionPanel({ c, send, admissionId }: { c: IcuChart; send: (p: string, b: object, m: string) => Promise<boolean>; admissionId: string }) {
  const [f, setF] = useState({ drug: "", concentration: "", unit: "ml/hr", rate: "" });
  const [rates, setRates] = useState<Record<string, string>>({});
  const running = c.infusions.filter((i) => !i.stoppedAt);
  async function start(e: FormEvent) {
    e.preventDefault();
    if (await send(`/icu/admissions/${admissionId}/infusions`, { drug: f.drug, concentration: f.concentration || null, unit: f.unit, rate: Number(f.rate) }, `${f.drug} started.`)) {
      setF({ drug: "", concentration: "", unit: "ml/hr", rate: "" });
    }
  }
  return (
    <div className="card space-y-3">
      <h3 className="font-semibold">Infusions</h3>
      {running.length > 0 && (
        <ul className="divide-y divide-rule rounded-md border border-rule">
          {running.map((i) => {
            const last = i.rates[i.rates.length - 1];
            return (
              <li key={i.id} className="flex flex-wrap items-center gap-2 px-3 py-2 text-sm">
                <span className="min-w-40 flex-1"><b>{i.drug}</b> at {Number(last?.rate)} {i.unit}<span className="block text-xs text-slate-500">since {formatShortDateTime(last?.fromAt)}</span></span>
                <input className="input w-24" inputMode="decimal" placeholder="New rate" value={rates[i.id] ?? ""} onChange={(e) => setRates({ ...rates, [i.id]: e.target.value })} aria-label={`New rate for ${i.drug}`} />
                <button className="btn-secondary" disabled={!rates[i.id]} onClick={async () => { if (await send(`/icu/infusions/${i.id}/rate`, { rate: Number(rates[i.id]) }, `${i.drug} rate changed.`)) setRates({ ...rates, [i.id]: "" }); }}>Change rate</button>
                <button className="btn-secondary" onClick={() => send(`/icu/infusions/${i.id}/stop`, {}, `${i.drug} stopped.`)}><Square className="h-3.5 w-3.5" aria-hidden />Stop</button>
              </li>
            );
          })}
        </ul>
      )}
      <form onSubmit={start} className="grid grid-cols-2 gap-3 sm:grid-cols-4">
        <Field label="Drug"><input className="input" required maxLength={150} value={f.drug} onChange={(e) => setF({ ...f, drug: e.target.value })} placeholder="Noradrenaline" /></Field>
        <Field label="Strength"><input className="input" maxLength={100} value={f.concentration} onChange={(e) => setF({ ...f, concentration: e.target.value })} placeholder="4 mg in 50 ml" /></Field>
        <Field label="Unit"><select className="input" value={f.unit} onChange={(e) => setF({ ...f, unit: e.target.value })}>{INFUSION_UNITS.map((u) => <option key={u}>{u}</option>)}</select></Field>
        <Field label="Rate"><input className="input" required inputMode="decimal" value={f.rate} onChange={(e) => setF({ ...f, rate: e.target.value })} /></Field>
        <button className="btn-primary col-span-2 justify-self-start sm:col-span-4">Start infusion</button>
      </form>
    </div>
  );
}

function FluidList({ c, canVoid, onVoid }: { c: IcuChart; canVoid: boolean; onVoid: (id: string, reason: string) => Promise<boolean> }) {
  const [open, setOpen] = useState(false);
  const [voiding, setVoiding] = useState<string | null>(null);
  const [reason, setReason] = useState("");
  if (c.fluids.length === 0) return null;
  return (
    <div className="card p-0">
      <button className="flex w-full items-center justify-between px-5 py-3 text-left font-semibold" onClick={() => setOpen((x) => !x)}>
        Intake and output entries ({c.fluids.length}) <span className="text-sm font-normal text-brand-600">{open ? "Hide" : "Show"}</span>
      </button>
      {open && (
        <ul className="divide-y divide-rule border-t border-rule text-sm">
          {[...c.fluids].reverse().map((f) => (
            <li key={f.id} className={`flex flex-wrap items-center gap-3 px-5 py-2 ${f.voided ? "text-slate-400" : ""}`}>
              <span className="w-28 tabular-nums">{formatShortDateTime(f.at)}</span>
              <span className={`flex-1 ${f.voided ? "line-through" : ""}`}>{f.direction === "IN" ? "In" : "Out"}: {fluidKindLabel[f.kind]} {f.volumeMl} ml{f.note ? ` · ${f.note}` : ""}</span>
              <span className="text-xs text-slate-500">{f.recordedByName}</span>
              {f.voided && <span className="w-full text-xs">Struck out: {f.voidReason}</span>}
              {canVoid && !f.voided && (voiding === f.id ? (
                <span className="flex w-full gap-2">
                  <input className="input flex-1" placeholder="Why is this entry wrong?" value={reason} onChange={(e) => setReason(e.target.value)} />
                  <button className="btn-secondary" disabled={!reason.trim()} onClick={async () => { if (await onVoid(f.id, reason)) { setVoiding(null); setReason(""); } }}>Strike out</button>
                </span>
              ) : <button className="text-xs text-brand-600 hover:underline" onClick={() => setVoiding(f.id)}>Strike out</button>)}
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
