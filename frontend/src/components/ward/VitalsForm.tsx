"use client";

import { FormEvent, useState } from "react";
import { ErrorBanner, Field } from "@/components/ui";
import { ApiError } from "@/lib/api";
import { istToInstant, nowLocalInput } from "@/lib/clinical";
import type { Consciousness, VitalsEntry } from "@/lib/types";
import { cToF, consciousnessLabel, fToC, num } from "@/lib/ward";

export interface Draft {
  takenAt: string; temp: string; unit: "C" | "F"; pulse: string; sys: string; dia: string; rr: string; spo2: string;
  air: "" | "AIR" | "O2"; lpm: string; avpu: "" | Consciousness; pain: string; sugar: string; weight: string; note: string;
}

const empty = (): Draft => ({
  takenAt: nowLocalInput(), temp: "", unit: "C", pulse: "", sys: "", dia: "", rr: "", spo2: "", air: "", lpm: "", avpu: "",
  pain: "", sugar: "", weight: "", note: "",
});

function toLocal(instant: string): string {
  const d = new Date(new Date(instant).getTime() + 5.5 * 3600000);
  return d.toISOString().slice(0, 16);
}

export function fromEntry(e: VitalsEntry): Draft {
  const s = (v: number | null) => (v === null ? "" : String(v));
  return {
    takenAt: toLocal(e.takenAt), temp: s(e.temperatureC), unit: "C", pulse: s(e.pulse), sys: s(e.bpSystolic), dia: s(e.bpDiastolic),
    rr: s(e.respRate), spo2: s(e.spo2), air: e.onOxygen === null ? "" : e.onOxygen ? "O2" : "AIR", lpm: s(e.oxygenLpm),
    avpu: e.consciousness ?? "", pain: s(e.painScore), sugar: s(e.bloodSugar), weight: s(e.weightKg), note: e.note ?? "",
  };
}

/** The body the server expects; the temperature always goes in °C, one decimal. */
export function bodyOf(d: Draft) {
  const t = num(d.temp);
  return {
    takenAt: istToInstant(d.takenAt),
    temperatureC: t === null ? null : d.unit === "F" ? fToC(t) : t,
    pulse: num(d.pulse), bpSystolic: num(d.sys), bpDiastolic: num(d.dia), respRate: num(d.rr), spo2: num(d.spo2),
    onOxygen: d.air === "" ? null : d.air === "O2", oxygenLpm: d.air === "O2" ? num(d.lpm) : null,
    consciousness: d.avpu || null, painScore: num(d.pain), bloodSugar: num(d.sugar), weightKg: num(d.weight), note: d.note || null,
  };
}

/**
 * One set of observations. NEWS2 needs respiration rate, SpO₂ with air or oxygen, upper BP, pulse, consciousness and
 * temperature; sugar, weight and pain can be charted on their own. The server works out the score.
 */
export function VitalsForm({ initial, title, submitLabel, extra, onSubmit, onCancel }: {
  initial?: Draft; title: string; submitLabel: string; extra?: React.ReactNode;
  onSubmit: (body: ReturnType<typeof bodyOf>) => Promise<void>; onCancel?: () => void;
}) {
  const [d, setD] = useState<Draft>(initial ?? empty());
  const [error, setError] = useState<string | null>(null);
  const [fields, setFields] = useState<Record<string, string>>({});
  const [busy, setBusy] = useState(false);
  const set = (k: keyof Draft) => (e: React.ChangeEvent<HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement>) => setD({ ...d, [k]: e.target.value });

  async function save(e: FormEvent) {
    e.preventDefault();
    setBusy(true); setError(null); setFields({});
    try {
      await onSubmit(bodyOf(d));
      if (!initial) setD(empty());
    } catch (err) {
      if (err instanceof ApiError) { setError(err.message); setFields(err.fields ?? {}); } else setError("Could not save");
    }
    setBusy(false);
  }

  const tempHint = d.temp && num(d.temp) !== null ? (d.unit === "F" ? `= ${fToC(Number(d.temp))} °C` : `= ${cToF(Number(d.temp))} °F`) : undefined;
  return (
    <form onSubmit={save} className="card space-y-4">
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <h3 className="font-semibold">{title}</h3>
        <label className="text-sm text-slate-600">Time taken{" "}
          <input type="datetime-local" className="input ml-1 inline-block w-auto" value={d.takenAt} onChange={set("takenAt")} required />
        </label>
      </div>
      <ErrorBanner message={error} />
      <div className="grid grid-cols-2 gap-3 sm:grid-cols-4 lg:grid-cols-6">
        <Field label="Resp. rate /min" error={fields["respRate"] ?? fields["values.respRate"]}>
          <input className="input" inputMode="numeric" value={d.rr} onChange={set("rr")} />
        </Field>
        <Field label="SpO₂ %" error={fields["spo2"] ?? fields["values.spo2"]}>
          <input className="input" inputMode="numeric" value={d.spo2} onChange={set("spo2")} />
        </Field>
        <Field label="Breathing" error={fields["oxygenLpm"] ?? fields["values.oxygenLpm"]}>
          <select className="input" value={d.air} onChange={set("air")}>
            <option value="">Choose…</option>
            <option value="AIR">Room air</option>
            <option value="O2">On oxygen</option>
          </select>
        </Field>
        {d.air === "O2" ? (
          <Field label="Oxygen L/min"><input className="input" inputMode="decimal" value={d.lpm} onChange={set("lpm")} /></Field>
        ) : <div className="hidden lg:block" />}
        <Field label="Upper BP" error={fields["bpSystolic"] ?? fields["values.bpSystolic"]}>
          <input className="input" inputMode="numeric" value={d.sys} onChange={set("sys")} placeholder="120" />
        </Field>
        <Field label="Lower BP" error={fields["bpDiastolic"] ?? fields["values.bpDiastolic"]}>
          <input className="input" inputMode="numeric" value={d.dia} onChange={set("dia")} placeholder="80" />
        </Field>
        <Field label="Pulse /min" error={fields["pulse"] ?? fields["values.pulse"]}>
          <input className="input" inputMode="numeric" value={d.pulse} onChange={set("pulse")} />
        </Field>
        <Field label="Consciousness" error={fields["consciousness"] ?? fields["values.consciousness"]}>
          <select className="input" value={d.avpu} onChange={set("avpu")}>
            <option value="">Choose…</option>
            {(Object.keys(consciousnessLabel) as Consciousness[]).map((k) => <option key={k} value={k}>{consciousnessLabel[k]}</option>)}
          </select>
        </Field>
        <Field label="Temperature" className="col-span-2" hint={tempHint} error={fields["temperatureC"] ?? fields["values.temperatureC"]}>
          <div className="flex gap-1">
            <input className="input min-w-0" inputMode="decimal" value={d.temp} onChange={set("temp")} />
            <select className="input w-16 shrink-0 px-1.5" value={d.unit} onChange={set("unit")} aria-label="Temperature unit">
              <option value="C">°C</option>
              <option value="F">°F</option>
            </select>
          </div>
        </Field>
        <Field label="Pain 0–10" error={fields["painScore"] ?? fields["values.painScore"]}>
          <input className="input" inputMode="numeric" value={d.pain} onChange={set("pain")} />
        </Field>
        <Field label="Sugar mg/dL" error={fields["bloodSugar"] ?? fields["values.bloodSugar"]}>
          <input className="input" inputMode="numeric" value={d.sugar} onChange={set("sugar")} />
        </Field>
        <Field label="Weight kg" error={fields["weightKg"] ?? fields["values.weightKg"]}>
          <input className="input" inputMode="decimal" value={d.weight} onChange={set("weight")} />
        </Field>
      </div>
      <Field label="Note">
        <input className="input" maxLength={500} value={d.note} onChange={set("note")} placeholder="Doctor informed, sugar before dinner, patient asleep" />
      </Field>
      {extra}
      <div className="flex flex-wrap items-center gap-2">
        <button className="btn-primary" disabled={busy}>{busy ? "Saving…" : submitLabel}</button>
        {onCancel && <button type="button" className="btn-secondary" onClick={onCancel}>Cancel</button>}
        <span className="text-xs text-slate-500">NEWS2 is worked out when you save. A full set: resp. rate, SpO₂ with air or oxygen, upper BP, pulse, consciousness and temperature.</span>
      </div>
    </form>
  );
}
