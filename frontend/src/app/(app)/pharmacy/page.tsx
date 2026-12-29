"use client";

import { PackagePlus, Search } from "lucide-react";
import Link from "next/link";
import { FormEvent, Fragment, useCallback, useEffect, useMemo, useState } from "react";
import { PharmacyStoresLinks } from "@/components/PharmacyStoresLinks";
import { Empty, ErrorBanner, Field, Loading, PageHeader, StatStrip, SuccessBanner } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { ageGender, formatDate, formatINR, formatRupees, formatShortDateTime, paymentModeLabel } from "@/lib/format";
import { useSession } from "@/lib/session";
import type { PharmacyAlerts, PharmacySale, PrescriptionQueueEntry, StockItem } from "@/lib/types";

type Tab = "rx" | "stock" | "sales";

export default function PharmacyPage() {
  const me = useSession();
  const isPharmacist = me.role === "PHARMACIST";
  const [tab, setTab] = useState<Tab>(isPharmacist ? "rx" : "stock");
  const [alerts, setAlerts] = useState<PharmacyAlerts | null>(null);
  const [sales, setSales] = useState<PharmacySale[] | null>(null);

  const loadTop = useCallback(() => {
    api<PharmacyAlerts>("/pharmacy/alerts").then(setAlerts).catch(() => undefined);
    api<PharmacySale[]>("/pharmacy/sales").then(setSales).catch(() => setSales([]));
  }, []);
  useEffect(() => { loadTop(); }, [loadTop]);

  const counterTotal = sales?.filter((s) => !s.chargedToAdmission).reduce((sum, s) => sum + Number(s.total), 0) ?? 0;
  const tabs: [Tab, string][] = [...(isPharmacist ? [["rx", "Prescriptions"] as [Tab, string]] : []), ["stock", "Stock"], ["sales", "Today's sales"]];

  return (
    <div>
      <PageHeader title="Pharmacy" subtitle="Dispense against the doctor's prescription, earliest expiry first."
                  actions={<PharmacyStoresLinks pharmacist={isPharmacist} />} />
      <div className="mb-6">
        <StatStrip items={[
          { label: "Prescriptions waiting", value: alerts ? alerts.prescriptionsWaiting : "…", hint: "Finalized today, not yet dispensed" },
          { label: "Sold at the counter today", value: sales ? formatRupees(counterTotal) : "…", hint: sales ? `${sales.length} bills, ward issues included` : undefined },
          { label: "Low or out of stock", value: alerts ? alerts.lowStock + alerts.outOfStock : "…", hint: alerts ? `${alerts.outOfStock} out of stock` : undefined },
          { label: "Expiring within 60 days", value: alerts ? alerts.expiringSoon : "…", hint: "Batches to sell first or return" },
        ]} />
      </div>
      <div role="tablist" className="mb-4 flex gap-1 border-b border-rule">
        {tabs.map(([key, label]) => (
          <button key={key} role="tab" aria-selected={tab === key} onClick={() => setTab(key)}
                  className={`-mb-px border-b-2 px-4 py-2 text-sm ${tab === key ? "border-ink font-medium text-ink" : "border-transparent text-slate-500 hover:text-ink"}`}>{label}</button>
        ))}
      </div>
      {tab === "rx" && <PrescriptionQueue />}
      {tab === "stock" && <StockTab onChanged={loadTop} />}
      {tab === "sales" && <SalesTab sales={sales} />}
    </div>
  );
}

function PrescriptionQueue() {
  const [list, setList] = useState<PrescriptionQueueEntry[] | null>(null);
  useEffect(() => {
    const load = () => api<PrescriptionQueueEntry[]>("/pharmacy/prescriptions").then(setList).catch(() => setList([]));
    load();
    const t = setInterval(load, 20000);
    return () => clearInterval(t);
  }, []);
  return (
    <div className="card p-0">
      {list === null ? <Loading /> : list.length === 0 ? <Empty>No prescriptions yet today. They appear here as soon as a doctor finalizes a consultation.</Empty> : (
        <ul className="divide-y divide-rule">
          {list.map((q) => (
            <li key={q.consultationId} className="flex flex-wrap items-center gap-4 px-5 py-3">
              <div className="min-w-48 flex-1">
                <p className="font-medium">{q.patientName} <span className="font-normal text-slate-500">{ageGender(q.age, q.gender)}</span></p>
                <p className="text-xs text-slate-500">{q.uhid} · {q.doctorName} · {formatShortDateTime(q.finalizedAt)}</p>
              </div>
              <span className="text-sm text-slate-500">{q.itemCount} medicine{q.itemCount === 1 ? "" : "s"}</span>
              {q.saleId
                ? <Link href={`/print/pharmacy/${q.saleId}`} className="text-sm text-emerald-700 hover:underline">Dispensed · {q.saleNumber}</Link>
                : <Link href={`/pharmacy/dispense/${q.consultationId}`} className="btn-primary py-1.5">Dispense</Link>}
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

function StockTab({ onChanged }: { onChanged: () => void }) {
  const [stock, setStock] = useState<StockItem[] | null>(null);
  const [q, setQ] = useState("");
  const [filter, setFilter] = useState<"all" | "low" | "expiring">("all");
  const [open, setOpen] = useState<string | null>(null);
  const [receiving, setReceiving] = useState(false);
  const load = useCallback(() => { api<StockItem[]>("/pharmacy/stock").then(setStock).catch(() => setStock([])); }, []);
  useEffect(() => { load(); }, [load]);

  const shown = useMemo(() => (stock ?? []).filter((s) =>
    s.name.toLowerCase().includes(q.trim().toLowerCase())
    && (filter === "all" || (filter === "low" && (s.low || s.out)) || (filter === "expiring" && s.expiringSoon))), [stock, q, filter]);

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center gap-3">
        <div className="relative min-w-64 flex-1">
          <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" aria-hidden />
          <input className="input pl-9" placeholder="Search medicines" value={q} onChange={(e) => setQ(e.target.value)} />
        </div>
        <div className="inline-flex rounded-md border border-rule bg-white p-0.5 text-sm" role="radiogroup" aria-label="Show">
          {([["all", "All"], ["low", "Low stock"], ["expiring", "Expiring soon"]] as const).map(([k, label]) => (
            <button key={k} role="radio" aria-checked={filter === k} onClick={() => setFilter(k)}
                    className={`rounded px-3 py-1.5 ${filter === k ? "bg-ink font-medium text-white" : "text-slate-600"}`}>{label}</button>
          ))}
        </div>
        <button className="btn-primary" onClick={() => setReceiving((r) => !r)}><PackagePlus className="h-4 w-4" aria-hidden />Receive stock</button>
      </div>
      {receiving && stock && <ReceiveForm stock={stock} onDone={() => { setReceiving(false); load(); onChanged(); }} />}
      <div className="card overflow-x-auto p-0">
        {stock === null ? <Loading /> : shown.length === 0 ? <Empty>No medicines match.</Empty> : (
          <table className="w-full text-left text-sm">
            <thead className="register-head"><tr><th className="px-4">Medicine</th><th className="px-4 text-right">In stock</th><th className="px-4">Status</th><th className="px-4">Nearest expiry</th><th className="px-4 text-right">MRP</th><th className="px-4 text-right">Batches</th></tr></thead>
            <tbody className="divide-y divide-rule">
              {shown.map((s) => (
                <Fragment key={s.medicineId}>
                  <tr className="cursor-pointer" onClick={() => setOpen(open === s.medicineId ? null : s.medicineId)}>
                    <td className="px-4 py-2 font-medium">{s.name}</td>
                    <td className="px-4 py-2 text-right tabular-nums">{s.onHand.toLocaleString("en-IN")}</td>
                    <td className="px-4 py-2">
                      {s.out ? <span className="rounded bg-red-50 px-2 py-0.5 text-xs font-medium text-red-700">Out of stock</span>
                        : s.low ? <span className="rounded bg-marigold-50 px-2 py-0.5 text-xs font-medium text-marigold-700">Low · reorder at {s.reorderLevel}</span>
                        : <span className="text-xs text-slate-500">OK</span>}
                      {s.expiringSoon && <span className="ml-1 rounded bg-marigold-50 px-2 py-0.5 text-xs text-marigold-700">Batch expiring</span>}
                    </td>
                    <td className="px-4 py-2">{s.nearestExpiry ? formatDate(s.nearestExpiry) : "—"}</td>
                    <td className="px-4 py-2 text-right tabular-nums">{formatINR(s.mrp)}</td>
                    <td className="px-4 py-2 text-right tabular-nums">{s.batches.length}</td>
                  </tr>
                  {open === s.medicineId && s.batches.map((b) => (
                    <tr key={b.id} className="bg-paper/60 text-xs">
                      <td className="px-4 py-1.5 pl-8 text-slate-600">Batch {b.batchNumber}{b.supplier ? ` · ${b.supplier}` : ""}</td>
                      <td className="px-4 py-1.5 text-right tabular-nums">{b.quantity}</td>
                      <td className="px-4 py-1.5">{b.expired ? <span className="text-red-700">Expired</span> : b.expiringSoon ? <span className="text-marigold-700">Expiring soon</span> : ""}</td>
                      <td className="px-4 py-1.5">{formatDate(b.expiryDate)}</td>
                      <td className="px-4 py-1.5 text-right tabular-nums">{formatINR(b.mrp)}</td>
                      <td />
                    </tr>
                  ))}
                </Fragment>
              ))}
            </tbody>
          </table>
        )}
      </div>
    </div>
  );
}

function ReceiveForm({ stock, onDone }: { stock: StockItem[]; onDone: () => void }) {
  const [f, setF] = useState({ medicineId: "", batchNumber: "", expiryDate: "", quantity: "", mrp: "", purchasePrice: "", supplier: "" });
  const [error, setError] = useState<string | null>(null);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [ok, setOk] = useState<string | null>(null);
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF({ ...f, [k]: e.target.value });
  async function submit(e: FormEvent) {
    e.preventDefault();
    setError(null); setErrors({});
    try {
      const item = await api<StockItem>("/pharmacy/batches", { method: "POST", body: JSON.stringify({
        ...f, quantity: Number(f.quantity), mrp: Number(f.mrp), purchasePrice: Number(f.purchasePrice), supplier: f.supplier || null }) });
      setOk(`${item.name}: ${item.onHand} now in stock.`);
      setTimeout(onDone, 1200);
    } catch (err) {
      if (err instanceof ApiError) { setError(err.message); setErrors(err.fields ?? {}); }
    }
  }
  return (
    <form onSubmit={submit} className="card grid gap-3 sm:grid-cols-4">
      <div className="sm:col-span-4"><ErrorBanner message={error} /><SuccessBanner message={ok} /></div>
      <Field label="Medicine" className="sm:col-span-2" error={errors.medicineId}>
        <select className="input" required value={f.medicineId} onChange={set("medicineId")}>
          <option value="">Choose…</option>
          {stock.map((s) => <option key={s.medicineId} value={s.medicineId}>{s.name}</option>)}
        </select>
      </Field>
      <Field label="Batch number" error={errors.batchNumber}><input className="input" required value={f.batchNumber} onChange={set("batchNumber")} /></Field>
      <Field label="Expiry date" error={errors.expiryDate}><input type="date" className="input" required value={f.expiryDate} onChange={set("expiryDate")} /></Field>
      <Field label="Quantity (units)" error={errors.quantity}><input className="input" required inputMode="numeric" value={f.quantity} onChange={set("quantity")} /></Field>
      <Field label="MRP per unit (₹)" error={errors.mrp}><input className="input" required inputMode="decimal" value={f.mrp} onChange={set("mrp")} /></Field>
      <Field label="Purchase price per unit (₹)" error={errors.purchasePrice}><input className="input" required inputMode="decimal" value={f.purchasePrice} onChange={set("purchasePrice")} /></Field>
      <Field label="Supplier"><input className="input" value={f.supplier} onChange={set("supplier")} /></Field>
      <div className="sm:col-span-4"><button className="btn-primary">Add to stock</button></div>
    </form>
  );
}

function SalesTab({ sales }: { sales: PharmacySale[] | null }) {
  return (
    <div className="card overflow-x-auto p-0">
      {sales === null ? <Loading /> : sales.length === 0 ? <Empty>No sales yet today.</Empty> : (
        <table className="w-full text-left text-sm">
          <thead className="register-head"><tr><th className="px-4">Bill</th><th className="px-4">Patient</th><th className="px-4">Paid by</th><th className="px-4">Time</th><th className="px-4 text-right">Amount</th></tr></thead>
          <tbody className="divide-y divide-rule">
            {sales.map((s) => (
              <tr key={s.id}>
                <td className="px-4 py-2"><Link href={`/print/pharmacy/${s.id}`} className="text-brand-600 hover:underline">{s.saleNumber}</Link></td>
                <td className="px-4 py-2">{s.patientName ?? "—"}{s.uhid && <span className="ml-2 text-xs text-slate-500">{s.uhid}</span>}</td>
                <td className="px-4 py-2">{s.chargedToAdmission ? "Ward (inpatient bill)" : s.paymentMode ? paymentModeLabel[s.paymentMode] : "—"}</td>
                <td className="px-4 py-2">{formatShortDateTime(s.createdAt)}</td>
                <td className="px-4 py-2 text-right tabular-nums">{formatINR(s.total)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </div>
  );
}
