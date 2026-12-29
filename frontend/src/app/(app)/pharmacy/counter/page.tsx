"use client";

import { Plus, Trash2 } from "lucide-react";
import Link from "next/link";
import { FormEvent, useEffect, useMemo, useState } from "react";
import { ErrorBanner, Field, Loading, PageHeader, SuccessBanner } from "@/components/ui";
import { api } from "@/lib/api";
import { formatINR } from "@/lib/format";
import { useSession } from "@/lib/session";
import { errorText, newKey, scheduleLabel } from "@/lib/stores";
import type { MedicineSchedule, PharmacySale, StockItem } from "@/lib/types";

interface Line { medicineId: string; quantity: string }

/**
 * Walk-in sale at the pharmacy counter. Schedule H1 medicines need the outside prescription's details (they go into
 * the H1 register); narcotic and Schedule X medicines are not sold here at all.
 */
export default function CounterSalePage() {
  const me = useSession();
  const [stock, setStock] = useState<StockItem[] | null>(null);
  const [schedules, setSchedules] = useState<Record<string, MedicineSchedule>>({});
  const [lines, setLines] = useState<Line[]>([{ medicineId: "", quantity: "1" }]);
  const [f, setF] = useState({ customerName: "", customerAddress: "", prescriberName: "", prescriberAddress: "", prescriberRegNo: "", paymentMode: "CASH", paymentReference: "" });
  const [key, setKey] = useState(newKey());
  const [error, setError] = useState<string | null>(null);
  const [done, setDone] = useState<PharmacySale | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    api<StockItem[]>("/pharmacy/stock").then(setStock).catch(() => setStock([]));
    api<MedicineSchedule[]>("/pharmacy/controlled/schedules")
      .then((l) => setSchedules(Object.fromEntries(l.map((s) => [s.medicineId, s])))).catch(() => undefined);
  }, []);
  const byId = useMemo(() => Object.fromEntries((stock ?? []).map((s) => [s.medicineId, s])), [stock]);
  const chosen = lines.filter((l) => l.medicineId);
  const needsRx = chosen.some((l) => schedules[l.medicineId]?.schedule === "H1");
  const total = chosen.reduce((sum, l) => sum + Number(byId[l.medicineId]?.mrp ?? 0) * Number(l.quantity || 0), 0);
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF({ ...f, [k]: e.target.value });

  async function submit(e: FormEvent) {
    e.preventDefault();
    setError(null); setBusy(true);
    try {
      const sale = await api<PharmacySale>("/pharmacy/sales", { method: "POST", body: JSON.stringify({
        customerName: f.customerName, customerAddress: f.customerAddress || null, paymentMode: f.paymentMode,
        paymentReference: f.paymentReference || null, idempotencyKey: key,
        prescriberName: needsRx ? f.prescriberName : null, prescriberAddress: needsRx ? f.prescriberAddress : null,
        prescriberRegNo: needsRx ? f.prescriberRegNo : null,
        lines: chosen.map((l) => ({ medicineId: l.medicineId, quantity: Number(l.quantity) })) }) });
      setDone(sale);
    } catch (err) {
      setError(errorText(err, "Could not make the bill"));
    } finally { setBusy(false); }
  }

  function again() {
    setDone(null); setKey(newKey()); setLines([{ medicineId: "", quantity: "1" }]);
    setF({ customerName: "", customerAddress: "", prescriberName: "", prescriberAddress: "", prescriberRegNo: "", paymentMode: "CASH", paymentReference: "" });
  }

  if (me.role !== "PHARMACIST") {
    return <div><PageHeader title="Counter sale" /><p className="card text-sm text-slate-600">Counter sales are made by the pharmacist. The registers are on the <Link className="text-brand-600 hover:underline" href="/pharmacy/controlled">Controlled drugs</Link> screen.</p></div>;
  }
  if (done) {
    return (
      <div className="max-w-3xl">
        <PageHeader title="Counter sale" />
        <SuccessBanner message={`Bill ${done.saleNumber} made for ${formatINR(done.total)}.${needsRx ? " The Schedule H1 lines are in the H1 register." : ""}`} />
        <div className="flex gap-2"><Link href={`/print/pharmacy/${done.id}`} className="btn-primary">Print bill</Link><button className="btn-secondary" onClick={again}>Next customer</button></div>
      </div>
    );
  }
  return (
    <div className="max-w-4xl">
      <PageHeader title="Counter sale" subtitle="A walk-in customer. Medicines prescribed in this hospital are dispensed from the prescription queue instead."
                  actions={<Link href="/pharmacy" className="btn-secondary">Back to pharmacy</Link>} />
      {stock === null ? <Loading /> : (
        <form onSubmit={submit} className="space-y-5">
          <ErrorBanner message={error} />
          <section className="card space-y-3">
            <h2 className="font-semibold">Medicines</h2>
            {lines.map((l, i) => {
              const s = schedules[l.medicineId]?.schedule;
              return (
                <div key={i} className="flex flex-wrap items-end gap-3">
                  <Field label={i === 0 ? "Medicine" : ""} className="min-w-72 flex-1">
                    <select className="input" value={l.medicineId} aria-label={`Medicine ${i + 1}`}
                            onChange={(e) => setLines(lines.map((x, j) => (j === i ? { ...x, medicineId: e.target.value } : x)))}>
                      <option value="">Choose…</option>
                      {stock.map((m) => {
                        const sch = schedules[m.medicineId]?.schedule ?? "NONE";
                        const blocked = sch === "X" || sch === "NARCOTIC";
                        return <option key={m.medicineId} value={m.medicineId} disabled={blocked || m.onHand === 0}>
                          {m.name}{sch !== "NONE" ? ` (${scheduleLabel[sch]})` : ""}{blocked ? ": not sold at the counter" : m.onHand === 0 ? ": out of stock" : `, ${m.onHand} in stock`}
                        </option>;
                      })}
                    </select>
                  </Field>
                  <Field label={i === 0 ? "Quantity" : ""}><input className="input w-24" inputMode="numeric" aria-label={`Quantity ${i + 1}`} value={l.quantity}
                    onChange={(e) => setLines(lines.map((x, j) => (j === i ? { ...x, quantity: e.target.value.replace(/\D/g, "") } : x)))} /></Field>
                  <p className="w-28 pb-2 text-right text-sm tabular-nums">{l.medicineId ? formatINR(Number(byId[l.medicineId]?.mrp ?? 0) * Number(l.quantity || 0)) : ""}</p>
                  {s && s !== "NONE" && <span className={`mb-2 rounded px-2 py-0.5 text-xs ${s === "H1" ? "bg-marigold-50 text-marigold-700" : "bg-slate-100 text-slate-700"}`}>{scheduleLabel[s]}</span>}
                  {lines.length > 1 && <button type="button" className="mb-1 p-2 text-slate-500 hover:text-red-700" aria-label="Remove this medicine"
                                               onClick={() => setLines(lines.filter((_, j) => j !== i))}><Trash2 className="h-4 w-4" aria-hidden /></button>}
                </div>
              );
            })}
            <div className="flex items-center justify-between border-t border-rule pt-3">
              <button type="button" className="btn-secondary" disabled={lines.length >= 40} onClick={() => setLines([...lines, { medicineId: "", quantity: "1" }])}><Plus className="h-4 w-4" aria-hidden />Add a medicine</button>
              <p className="text-sm">Total <span className="figure ml-2 text-2xl">{formatINR(total)}</span></p>
            </div>
          </section>

          <section className="card grid gap-3 sm:grid-cols-2">
            <h2 className="font-semibold sm:col-span-2">Customer</h2>
            <Field label="Patient's name"><input className="input" required maxLength={150} value={f.customerName} onChange={set("customerName")} /></Field>
            <Field label={needsRx ? "Patient's address (needed for Schedule H1)" : "Patient's address"}>
              <input className="input" maxLength={300} required={needsRx} value={f.customerAddress} onChange={set("customerAddress")} />
            </Field>
          </section>

          {needsRx && (
            <section className="card grid gap-3 border-l-4 border-l-marigold-400 sm:grid-cols-3">
              <div className="sm:col-span-3">
                <h2 className="font-semibold">Prescription for Schedule H1</h2>
                <p className="text-sm text-slate-600">Copy these from the prescription. They go into the Schedule H1 register with this sale and cannot be changed afterwards.</p>
              </div>
              <Field label="Doctor's name"><input className="input" required maxLength={150} value={f.prescriberName} onChange={set("prescriberName")} /></Field>
              <Field label="Doctor's address"><input className="input" required maxLength={300} placeholder="Clinic, road, town" value={f.prescriberAddress} onChange={set("prescriberAddress")} /></Field>
              <Field label="Registration number" hint="As printed on the prescription, for example MMC 2009/04/1873">
                <input className="input" required maxLength={50} value={f.prescriberRegNo} onChange={set("prescriberRegNo")} />
              </Field>
            </section>
          )}

          <section className="card flex flex-wrap items-end gap-3">
            <Field label="Paid by">
              <select className="input w-36" value={f.paymentMode} onChange={set("paymentMode")}>
                <option value="CASH">Cash</option><option value="UPI">UPI</option><option value="CARD">Card</option>
              </select>
            </Field>
            {f.paymentMode !== "CASH" && <Field label="Reference (UTR / approval)"><input className="input w-56" maxLength={100} value={f.paymentReference} onChange={set("paymentReference")} /></Field>}
            <button className="btn-primary ml-auto" disabled={busy || chosen.length === 0}>Make bill for {formatINR(total)}</button>
          </section>
        </form>
      )}
    </div>
  );
}
