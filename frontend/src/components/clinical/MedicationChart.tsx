"use client";

import { ChevronLeft, ChevronRight, Plus } from "lucide-react";
import { FormEvent, useCallback, useEffect, useState } from "react";
import { Empty, ErrorBanner, Field, Loading, SuccessBanner } from "@/components/ui";
import { api } from "@/lib/api";
import { addDays, clock, frequencyLabel, istToInstant, longDate, messageOf, nowLocalInput, routeLabel } from "@/lib/clinical";
import { formatShortDateTime, todayIST } from "@/lib/format";
import { useSession } from "@/lib/session";
import type { Mar, MarDose, MarOrder } from "@/lib/types";

const chip: Record<string, string> = {
  GIVEN: "border-emerald-200 bg-emerald-50 text-emerald-800",
  HELD: "border-marigold-100 bg-marigold-50 text-marigold-700",
  REFUSED: "border-marigold-100 bg-marigold-50 text-marigold-700",
  OVERDUE: "border-red-300 bg-red-50 font-semibold text-red-700",
  DUE: "border-brand-500 bg-brand-50 font-medium text-brand-700",
  UPCOMING: "border-rule bg-white text-slate-500",
  NOT_CHARTED: "border-rule bg-paper text-slate-400",
};
const stateText: Record<string, string> = { GIVEN: "Given", HELD: "Held", REFUSED: "Refused", OVERDUE: "Overdue", DUE: "Due", UPCOMING: "", NOT_CHARTED: "Not charted" };

/** The medication chart on the admission's Medicines tab: orders by the doctor, each dose charted by the nurse. */
export function MedicationChart({ admissionId }: { admissionId: string }) {
  const me = useSession();
  const [date, setDate] = useState(todayIST());
  const [mar, setMar] = useState<Mar | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [ordering, setOrdering] = useState(false);
  const [charting, setCharting] = useState<{ order: MarOrder; dose: MarDose | null } | null>(null);

  const load = useCallback(() => {
    api<Mar>(`/medication/admissions/${admissionId}?date=${date}`).then(setMar).catch((err) => setError(messageOf(err, "Could not load the medication chart")));
  }, [admissionId, date]);
  useEffect(load, [load]);

  async function send(path: string, body: object, done: string) {
    setError(null); setNotice(null);
    try {
      await api<Mar>(path, { method: "POST", body: JSON.stringify(body) });
      setNotice(done); load();
      return true;
    } catch (err) { setError(messageOf(err, "Could not save")); return false; }
  }

  if (!mar) return error ? <ErrorBanner message={error} /> : <Loading />;
  const nurse = me.role === "NURSE" && mar.open;
  const doctor = me.role === "DOCTOR" && mar.open;
  const active = mar.orders.filter((o) => o.active);
  const inactive = mar.orders.filter((o) => !o.active);

  return (
    <section className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-1">
          <h3 className="mr-3 font-semibold">Medication chart</h3>
          <button className="btn-secondary px-2.5" aria-label="Previous day" onClick={() => setDate(addDays(date, -1))}><ChevronLeft className="h-4 w-4" aria-hidden /></button>
          <span className="px-2 text-sm">{date === todayIST() ? "Today" : longDate(date)}</span>
          <button className="btn-secondary px-2.5" aria-label="Next day" onClick={() => setDate(addDays(date, 1))}><ChevronRight className="h-4 w-4" aria-hidden /></button>
        </div>
        <div className="flex items-center gap-3 text-sm">
          {mar.overdue > 0 && <span className="rounded-full bg-red-50 px-2.5 py-0.5 font-medium text-red-700 ring-1 ring-inset ring-red-100">{mar.overdue} overdue</span>}
          {mar.dueNow > 0 && <span className="rounded-full bg-brand-50 px-2.5 py-0.5 font-medium text-brand-700 ring-1 ring-inset ring-brand-100">{mar.dueNow} due now</span>}
          {doctor && <button className="btn-primary" onClick={() => setOrdering((x) => !x)}><Plus className="h-4 w-4" aria-hidden />Order medicine</button>}
        </div>
      </div>
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />
      {ordering && <OrderForm onSave={async (b) => { if (await send(`/medication/admissions/${admissionId}/orders`, b, "Medicine ordered. Its doses are on the chart.")) setOrdering(false); }} onCancel={() => setOrdering(false)} />}
      {charting && (
        <DoseForm order={charting.order} dose={charting.dose} onCancel={() => setCharting(null)}
                  onSave={async (b) => { if (await send(`/medication/orders/${charting.order.id}/doses`, b, "Dose charted.")) setCharting(null); }} />
      )}
      <div className="card p-0">
        {mar.orders.length === 0 ? <Empty>No medicines ordered for this day.</Empty> : (
          <ul className="divide-y divide-rule">
            {[...active, ...inactive].map((o) => (
              <OrderRow key={o.id} o={o} nurse={nurse} doctor={doctor}
                        onDose={(d) => setCharting({ order: o, dose: d })}
                        onStop={(reason) => send(`/medication/orders/${o.id}/stop`, { reason }, `${o.medicineName} stopped.`)} />
            ))}
          </ul>
        )}
      </div>
      <p className="text-xs text-slate-500">Dose times follow the ward rounds (for example twice a day at 08:00 and 20:00). A dose can be charted from an hour before its time; it shows as overdue an hour after.</p>
    </section>
  );
}

function OrderRow({ o, nurse, doctor, onDose, onStop }: { o: MarOrder; nurse: boolean; doctor: boolean; onDose: (d: MarDose | null) => void; onStop: (reason: string) => void }) {
  const [stopping, setStopping] = useState(false);
  const [reason, setReason] = useState("");
  const now = Date.now();
  return (
    <li className={`px-5 py-3 ${o.active ? "" : "bg-paper/60"}`}>
      <div className="flex flex-wrap items-start gap-3">
        <div className="min-w-56 flex-1">
          <p className={`font-medium ${o.active ? "" : "text-slate-500"}`}>{o.medicineName} <span className="font-normal">{o.dose} · {routeLabel[o.route]} · {frequencyLabel[o.frequency]}</span></p>
          <p className="text-xs text-slate-500">
            {o.instructions ? `${o.instructions} · ` : ""}By {o.orderedByName} from {formatShortDateTime(o.startAt)}{o.stopAt && !o.stoppedAt ? ` to ${formatShortDateTime(o.stopAt)}` : ""}
          </p>
          {o.stoppedAt && <p className="text-xs text-red-700">Stopped {formatShortDateTime(o.stoppedAt)} by {o.stoppedByName}: {o.stopReason}</p>}
        </div>
        <div className="flex flex-wrap items-center gap-1.5">
          {o.doses.map((d) => {
            const state = d.status ?? d.state ?? "UPCOMING";
            const canChart = nurse && !d.status && d.scheduledAt && new Date(d.scheduledAt).getTime() - now <= 3600000;
            const title = d.status ? `${stateText[d.status]} at ${clock(d.givenAt!)} by ${d.recordedByName}${d.note ? `: ${d.note}` : ""}` : stateText[state];
            return (
              <button key={d.scheduledAt} type="button" disabled={!canChart} title={title} onClick={() => onDose(d)}
                      className={`rounded-md border px-2 py-1 text-xs tabular-nums ${chip[state]} ${canChart ? "hover:ring-2 hover:ring-brand-100" : "cursor-default"}`}>
                {clock(d.scheduledAt!)}{state !== "UPCOMING" ? ` · ${stateText[state]}` : ""}
              </button>
            );
          })}
          {o.frequency === "SOS" && o.asNeeded.map((d) => (
            <span key={d.administrationId} className={`rounded-md border px-2 py-1 text-xs ${chip[d.status!]}`} title={d.note ?? undefined}>{clock(d.givenAt!)} · {stateText[d.status!]}</span>
          ))}
          {o.frequency === "SOS" && nurse && o.active && <button className="btn-secondary px-2.5 py-1 text-xs" onClick={() => onDose(null)}>Give a dose</button>}
          {doctor && o.active && !stopping && <button className="ml-2 text-xs text-slate-500 hover:text-red-700 hover:underline" onClick={() => setStopping(true)}>Stop</button>}
        </div>
      </div>
      {stopping && (
        <div className="mt-2 flex flex-wrap gap-2">
          <input className="input max-w-md flex-1" placeholder="Why is it being stopped?" value={reason} onChange={(e) => setReason(e.target.value)} />
          <button className="btn-secondary" disabled={!reason.trim()} onClick={() => { onStop(reason); setStopping(false); }}>Stop medicine</button>
          <button className="btn-secondary" onClick={() => setStopping(false)}>Keep</button>
        </div>
      )}
    </li>
  );
}

function DoseForm({ order, dose, onSave, onCancel }: { order: MarOrder; dose: MarDose | null; onSave: (b: object) => void; onCancel: () => void }) {
  const [status, setStatus] = useState("GIVEN");
  const [at, setAt] = useState(nowLocalInput());
  const [note, setNote] = useState("");
  return (
    <div className="card space-y-3 border-brand-100">
      <p className="font-medium">{order.medicineName} {order.dose} {routeLabel[order.route]}{dose?.scheduledAt ? `, dose due ${clock(dose.scheduledAt)}` : ", when needed"}</p>
      <div className="flex flex-wrap gap-2">
        {[["GIVEN", "Given"], ["HELD", "Held"], ["REFUSED", "Refused by patient"]].map(([k, label]) => (
          <button key={k} type="button" onClick={() => setStatus(k)}
                  className={`rounded-full border px-3 py-1 text-sm ${status === k ? "border-brand-600 bg-brand-600 text-white" : "border-rule bg-white"}`}>{label}</button>
        ))}
      </div>
      <div className="grid gap-3 sm:grid-cols-3">
        <Field label="Time"><input type="datetime-local" className="input" value={at} onChange={(e) => setAt(e.target.value)} /></Field>
        <Field label={status === "GIVEN" ? "Note" : "Reason"} className="sm:col-span-2">
          <input className="input" maxLength={300} required={status !== "GIVEN"} value={note} onChange={(e) => setNote(e.target.value)}
                 placeholder={status === "HELD" ? "For example: BP low, held as per doctor" : status === "REFUSED" ? "What the patient said" : ""} />
        </Field>
      </div>
      <div className="flex gap-2">
        <button className="btn-primary" disabled={status !== "GIVEN" && !note.trim()}
                onClick={() => onSave({ scheduledAt: dose?.scheduledAt ?? null, status, givenAt: istToInstant(at), note: note || null })}>Chart dose</button>
        <button className="btn-secondary" onClick={onCancel}>Cancel</button>
      </div>
    </div>
  );
}

function OrderForm({ onSave, onCancel }: { onSave: (b: object) => void; onCancel: () => void }) {
  const [q, setQ] = useState("");
  const [matches, setMatches] = useState<{ id: string; displayName: string }[]>([]);
  const [med, setMed] = useState<{ id: string; displayName: string } | null>(null);
  const [f, setF] = useState({ dose: "", route: "PO", frequency: "BD", start: nowLocalInput(), days: "5", instructions: "" });
  useEffect(() => {
    if (q.trim().length < 2) { setMatches([]); return; }
    const t = setTimeout(() => api<{ id: string; displayName: string }[]>(`/medicines?q=${encodeURIComponent(q.trim())}`).then(setMatches).catch(() => setMatches([])), 200);
    return () => clearTimeout(t);
  }, [q]);
  function submit(e: FormEvent) {
    e.preventDefault();
    if (!med) return;
    onSave({ medicineId: med.id, dose: f.dose, route: f.route, frequency: f.frequency, startAt: istToInstant(f.start),
      days: f.frequency === "STAT" || !f.days ? null : Number(f.days), instructions: f.instructions || null });
  }
  return (
    <form onSubmit={submit} className="card space-y-3 border-brand-100">
      <Field label="Medicine (from the hospital's catalogue)">
        {med ? (
          <div className="flex items-center justify-between rounded-md border border-rule bg-paper px-3 py-2 text-sm">
            <span className="font-medium">{med.displayName}</span>
            <button type="button" className="text-brand-600 hover:underline" onClick={() => setMed(null)}>Change</button>
          </div>
        ) : (
          <div>
            <input className="input" placeholder="Type at least two letters" value={q} onChange={(e) => setQ(e.target.value)} />
            {matches.length > 0 && (
              <ul className="mt-1 max-h-48 divide-y divide-rule overflow-auto rounded-md border border-rule bg-white text-sm">
                {matches.map((m) => <li key={m.id}><button type="button" className="w-full px-3 py-1.5 text-left hover:bg-paper" onClick={() => { setMed(m); setQ(""); }}>{m.displayName}</button></li>)}
              </ul>
            )}
          </div>
        )}
      </Field>
      <div className="grid grid-cols-2 gap-3 sm:grid-cols-5">
        <Field label="Dose"><input className="input" required maxLength={60} value={f.dose} onChange={(e) => setF({ ...f, dose: e.target.value })} placeholder="650 mg" /></Field>
        <Field label="Route"><select className="input" value={f.route} onChange={(e) => setF({ ...f, route: e.target.value })}>{Object.entries(routeLabel).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select></Field>
        <Field label="How often"><select className="input" value={f.frequency} onChange={(e) => setF({ ...f, frequency: e.target.value })}>{Object.entries(frequencyLabel).map(([k, v]) => <option key={k} value={k}>{k} · {v}</option>)}</select></Field>
        <Field label="Start"><input type="datetime-local" className="input" value={f.start} onChange={(e) => setF({ ...f, start: e.target.value })} /></Field>
        <Field label="For days"><input className="input" inputMode="numeric" disabled={f.frequency === "STAT"} value={f.days} onChange={(e) => setF({ ...f, days: e.target.value.replace(/\D/g, "") })} placeholder="Until stopped" /></Field>
      </div>
      <Field label="Instructions"><input className="input" maxLength={300} value={f.instructions} onChange={(e) => setF({ ...f, instructions: e.target.value })} placeholder="After food; hold if BP below 100" /></Field>
      <div className="flex gap-2">
        <button className="btn-primary" disabled={!med}>Order</button>
        <button type="button" className="btn-secondary" onClick={onCancel}>Cancel</button>
      </div>
      <p className="text-xs text-slate-500">To change a dose, stop the order and write a new one, so the chart shows what was given when.</p>
    </form>
  );
}
