"use client";

import { Download, Printer, Search, ShoppingBag } from "lucide-react";
import Link from "next/link";
import { FormEvent, useCallback, useEffect, useMemo, useState } from "react";
import { Empty, ErrorBanner, Field, Loading, PageHeader, StatStrip, SuccessBanner } from "@/components/ui";
import { api } from "@/lib/api";
import { formatDate, formatDateTime, formatShortDateTime } from "@/lib/format";
import { errorText, monthLabel, scheduleLabel, scheduleRule, thisMonth } from "@/lib/stores";
import type { DrugSchedule, H1Register, MedicineSchedule, NarcoticCount, NarcoticLedger } from "@/lib/types";

type Tab = "h1" | "narcotics" | "schedules";
const SCHEDULES: DrugSchedule[] = ["NONE", "H", "H1", "X", "NARCOTIC"];

export default function ControlledDrugsPage() {
  const [tab, setTab] = useState<Tab>("h1");
  const [schedules, setSchedules] = useState<MedicineSchedule[] | null>(null);
  const loadSchedules = useCallback(() => {
    api<MedicineSchedule[]>("/pharmacy/controlled/schedules").then(setSchedules).catch(() => setSchedules([]));
  }, []);
  useEffect(loadSchedules, [loadSchedules]);
  const toConfirm = (schedules ?? []).filter((s) => s.schedule !== "NONE" && !s.confirmed).length;

  const tabs: [Tab, string][] = [["h1", "Schedule H1 register"], ["narcotics", "Narcotics and Schedule X"], ["schedules", "Medicine schedules"]];
  return (
    <div>
      <PageHeader title="Controlled drugs"
                  subtitle="Registers kept under the Drugs and Cosmetics Rules and the NDPS Act. They are built from the sales and stock records and are never edited."
                  actions={<Link href="/pharmacy/counter" className="btn-secondary"><ShoppingBag className="h-4 w-4" aria-hidden />Counter sale</Link>} />
      {toConfirm > 0 && (
        <p className="mb-4 rounded-md border border-marigold-200 bg-marigold-50 px-4 py-2.5 text-sm text-marigold-700">
          {toConfirm} medicine classifications are <b>suggestions</b> made when the demo was set up. The pharmacist must confirm each one against the
          current schedules before the registers can be relied on. <button className="font-semibold underline" onClick={() => setTab("schedules")}>Review them</button>
        </p>
      )}
      <div role="tablist" className="mb-4 flex gap-1 border-b border-rule">
        {tabs.map(([key, label]) => (
          <button key={key} role="tab" aria-selected={tab === key} onClick={() => setTab(key)}
                  className={`-mb-px border-b-2 px-4 py-2 text-sm ${tab === key ? "border-ink font-medium text-ink" : "border-transparent text-slate-500 hover:text-ink"}`}>
            {label}{key === "schedules" && toConfirm > 0 && <span className="ml-1.5 rounded-full bg-marigold-100 px-1.5 text-xs text-marigold-700">{toConfirm}</span>}
          </button>
        ))}
      </div>
      {tab === "h1" && <H1Tab />}
      {tab === "narcotics" && <NarcoticsTab schedules={schedules} />}
      {tab === "schedules" && <SchedulesTab list={schedules} onSaved={loadSchedules} />}
    </div>
  );
}

// ------------------------------------------------------------------ H1 register

function H1Tab() {
  const [month, setMonth] = useState(thisMonth());
  const [reg, setReg] = useState<H1Register | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    setReg(null); setError(null);
    api<H1Register>(`/pharmacy/controlled/h1-register?month=${month}`).then(setReg).catch((e) => setError(errorText(e, "Could not load the register")));
  }, [month]);
  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-end gap-3">
        <Field label="Month"><input type="month" className="input w-44" value={month} max={thisMonth()} onChange={(e) => e.target.value && setMonth(e.target.value)} /></Field>
        <Link href={`/print/h1-register?month=${month}`} className="btn-secondary"><Printer className="h-4 w-4" aria-hidden />Print register</Link>
        <a href={`/api/pharmacy/controlled/h1-register.csv?month=${month}`} className="btn-secondary" download><Download className="h-4 w-4" aria-hidden />Download CSV</a>
        <p className="ml-auto max-w-md text-xs text-slate-500">Every sale of a Schedule H1 medicine, in the order it was sold. Keep for three years. A wrong sale is not erased: it stays in the register.</p>
      </div>
      <ErrorBanner message={error} />
      <div className="card overflow-x-auto p-0">
        {reg === null ? (error ? null : <Loading />) : reg.rows.length === 0 ? <Empty>No Schedule H1 medicine was sold in {monthLabel(month)}.</Empty> : (
          <table className="w-full text-left text-sm">
            <thead className="register-head">
              <tr><th className="px-3">Sr.</th><th className="px-3">Date</th><th className="px-3">Patient</th><th className="px-3">Prescriber</th>
                <th className="px-3">Medicine</th><th className="px-3">Batch</th><th className="px-3 text-right">Qty</th><th className="px-3">Sold by</th></tr>
            </thead>
            <tbody className="divide-y divide-rule align-top">
              {reg.rows.map((r) => (
                <tr key={`${r.saleId}-${r.serial}`}>
                  <td className="px-3 py-2 tabular-nums text-slate-500">{r.serial}</td>
                  <td className="px-3 py-2 whitespace-nowrap">{formatShortDateTime(r.soldAt)}<span className="block text-xs text-slate-500">{r.saleNumber}</span></td>
                  <td className="px-3 py-2">{r.patientName ?? "—"}{r.uhid && <span className="ml-1 text-xs text-slate-500">{r.uhid}</span>}
                    <span className="block text-xs text-slate-600">{r.patientAddress ?? <span className="text-red-700">Address not recorded</span>}</span></td>
                  <td className="px-3 py-2">{r.prescriberName ?? "—"}
                    <span className="block text-xs text-slate-600">{r.prescriberAddress}</span>
                    <span className="block text-xs">{r.prescriberRegNo ? <span className="text-slate-600">Reg. no. {r.prescriberRegNo}</span>
                      : <span className="text-red-700">Reg. no. not on file: add it on the Doctors screen</span>}</span>
                    {r.prescriptionSource !== "OUTSIDE" && <span className="block text-xs text-brand-700">{r.prescriptionSource === "CONSULTATION" ? "This hospital, OPD" : "This hospital, inpatient"}</span>}
                  </td>
                  <td className="px-3 py-2">{r.medicineName}</td>
                  <td className="px-3 py-2 whitespace-nowrap">{r.batchNumber}<span className="block text-xs text-slate-500">exp {formatDate(r.expiryDate).slice(3)}</span></td>
                  <td className="px-3 py-2 text-right tabular-nums">{r.quantity}</td>
                  <td className="px-3 py-2">{r.soldByName ?? "—"}</td>
                </tr>
              ))}
            </tbody>
            <tfoot><tr className="border-t border-rule font-medium"><td className="px-3 py-2" colSpan={6}>{reg.rows.length} entries in {monthLabel(month)}</td>
              <td className="px-3 py-2 text-right tabular-nums">{reg.totalQuantity}</td><td /></tr></tfoot>
          </table>
        )}
      </div>
    </div>
  );
}

// ------------------------------------------------------------------ narcotics and Schedule X register

function NarcoticsTab({ schedules }: { schedules: MedicineSchedule[] | null }) {
  const medicines = useMemo(() => (schedules ?? []).filter((s) => s.schedule === "NARCOTIC" || s.schedule === "X"), [schedules]);
  const [medicineId, setMedicineId] = useState("");
  const [month, setMonth] = useState(thisMonth());
  const [ledger, setLedger] = useState<NarcoticLedger | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [form, setForm] = useState<"destroy" | "count" | null>(null);
  useEffect(() => { if (!medicineId && medicines.length) setMedicineId(medicines[0].medicineId); }, [medicines, medicineId]);
  const load = useCallback(() => {
    if (!medicineId) return;
    setError(null);
    api<NarcoticLedger>(`/pharmacy/controlled/ledger/${medicineId}?month=${month}`).then(setLedger).catch((e) => setError(errorText(e, "Could not load the register")));
  }, [medicineId, month]);
  useEffect(() => { setLedger(null); load(); }, [load]);

  if (schedules === null) return <Loading />;
  if (medicines.length === 0) return <Empty>No medicine is marked as narcotic or Schedule X. Set the schedules first.</Empty>;
  const current = month === thisMonth();
  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-end gap-3">
        <Field label="Medicine">
          <select className="input w-80" value={medicineId} onChange={(e) => setMedicineId(e.target.value)}>
            {medicines.map((m) => <option key={m.medicineId} value={m.medicineId}>{m.name} ({scheduleLabel[m.schedule]})</option>)}
          </select>
        </Field>
        <Field label="Month"><input type="month" className="input w-44" value={month} max={thisMonth()} onChange={(e) => e.target.value && setMonth(e.target.value)} /></Field>
        <Link href={`/print/narcotics-register?medicineId=${medicineId}&month=${month}`} className="btn-secondary"><Printer className="h-4 w-4" aria-hidden />Print this month</Link>
        <div className="ml-auto flex gap-2">
          <button className={form === "count" ? "btn-primary" : "btn-secondary"} onClick={() => setForm(form === "count" ? null : "count")}>Record physical count</button>
          <button className={form === "destroy" ? "btn-primary" : "btn-secondary"} onClick={() => setForm(form === "destroy" ? null : "destroy")}>Record destruction</button>
        </div>
      </div>
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />
      {ledger && form === "destroy" && <DestroyForm ledger={ledger} onDone={(l, msg) => { setForm(null); setNotice(msg); if (current) setLedger(l); else setMonth(thisMonth()); }} />}
      {ledger && form === "count" && <CountForm ledger={ledger} onDone={(msg) => { setForm(null); setNotice(msg); if (current) load(); else setMonth(thisMonth()); }} />}
      {ledger === null ? (error ? null : <Loading />) : (
        <>
          <StatStrip items={[
            { label: `Opening, 1 ${monthLabel(month)}`, value: ledger.opening },
            { label: "Received", value: ledger.received, hint: "Stock added" },
            { label: "Issued", value: ledger.issuedSales + ledger.issuedWard, hint: `${ledger.issuedWard} to the wards, ${ledger.issuedSales} on OPD prescriptions` },
            { label: current ? "Balance now" : "Closing", value: ledger.closing, hint: ledger.destroyed > 0 ? `${ledger.destroyed} destroyed this month` : "Nothing destroyed this month" },
          ]} />
          <div className="card overflow-x-auto p-0">
            {ledger.entries.length === 0 ? <Empty>No movement of {ledger.medicineName} in {monthLabel(month)}. The balance stayed at {ledger.opening}.</Empty> : (
              <table className="w-full text-left text-sm">
                <thead className="register-head">
                  <tr><th className="px-3">Date</th><th className="px-3">Particulars</th><th className="px-3">Batch</th><th className="px-3 text-right">Received</th>
                    <th className="px-3 text-right">Issued</th><th className="px-3 text-right">Destroyed</th><th className="px-3 text-right">Balance</th><th className="px-3">By</th></tr>
                </thead>
                <tbody className="divide-y divide-rule align-top">
                  <tr className="bg-paper/60 text-slate-600"><td className="px-3 py-1.5" colSpan={6}>Opening balance</td><td className="px-3 py-1.5 text-right font-medium tabular-nums">{ledger.opening}</td><td /></tr>
                  {ledger.entries.map((e, i) => (
                    <tr key={i} className={e.kind === "COUNT" ? (e.difference ? "bg-red-50" : "bg-paper/60") : ""}>
                      <td className="px-3 py-2 whitespace-nowrap">{formatShortDateTime(e.at)}</td>
                      <td className="px-3 py-2">
                        {e.kind === "COUNT" ? <span className={e.difference ? "font-medium text-red-800" : "text-slate-600"}>{e.particulars}</span> : e.particulars}
                        {e.reference && <span className="ml-1 text-xs text-slate-500">{e.reference}</span>}
                      </td>
                      <td className="px-3 py-2">{e.batchNumber ?? ""}</td>
                      <td className="px-3 py-2 text-right tabular-nums">{e.received || ""}</td>
                      <td className="px-3 py-2 text-right tabular-nums">{e.issued || ""}</td>
                      <td className="px-3 py-2 text-right tabular-nums">{e.destroyed || (e.adjusted ? `${e.adjusted > 0 ? "+" : ""}${e.adjusted}` : "")}</td>
                      <td className="px-3 py-2 text-right font-medium tabular-nums">{e.balance}</td>
                      <td className="px-3 py-2 text-xs text-slate-600">{e.byName ?? ""}</td>
                    </tr>
                  ))}
                  <tr className="font-medium"><td className="px-3 py-2" colSpan={6}>{current ? "Balance now" : "Closing balance"}</td><td className="px-3 py-2 text-right tabular-nums">{ledger.closing}</td><td /></tr>
                </tbody>
              </table>
            )}
          </div>
          {ledger.batches.length > 0 && (
            <p className="text-xs text-slate-600">In stock now by batch: {ledger.batches.map((b) => `${b.batchNumber} ×${b.quantity} (exp ${formatDate(b.expiryDate)}${b.expired ? ", expired: destroy before witnesses" : ""})`).join("; ")}.</p>
          )}
        </>
      )}
    </div>
  );
}

function DestroyForm({ ledger, onDone }: { ledger: NarcoticLedger; onDone: (l: NarcoticLedger, msg: string) => void }) {
  const firstExpired = ledger.batches.find((b) => b.expired) ?? ledger.batches[0];
  const [f, setF] = useState({ batchId: firstExpired?.batchId ?? "", quantity: firstExpired ? String(firstExpired.quantity) : "", reason: firstExpired?.expired ? "EXPIRED" : "DAMAGED",
    details: "", witness1Name: "", witness1Designation: "", witness2Name: "", witness2Designation: "" });
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF({ ...f, [k]: e.target.value });
  async function submit(e: FormEvent) {
    e.preventDefault();
    setError(null); setBusy(true);
    try {
      const l = await api<NarcoticLedger>("/pharmacy/controlled/destructions", { method: "POST", body: JSON.stringify({ ...f, medicineId: ledger.medicineId, quantity: Number(f.quantity) }) });
      onDone(l, `${f.quantity} of ${ledger.medicineName} recorded as destroyed. The balance is now ${l.bookBalanceNow}.`);
    } catch (err) { setError(errorText(err, "Could not record the destruction")); } finally { setBusy(false); }
  }
  if (ledger.batches.length === 0) return <p className="card text-sm text-slate-600">No stock of {ledger.medicineName} to destroy.</p>;
  return (
    <form onSubmit={submit} className="card grid gap-3 sm:grid-cols-4">
      <p className="text-sm text-slate-600 sm:col-span-4">Destroy in front of both witnesses, then record it here. The entry takes the ampoules out of stock and cannot be changed later.</p>
      <div className="sm:col-span-4"><ErrorBanner message={error} /></div>
      <Field label="Batch" className="sm:col-span-2">
        <select className="input" value={f.batchId} onChange={set("batchId")} required>
          {ledger.batches.map((b) => <option key={b.batchId} value={b.batchId}>{b.batchNumber}: {b.quantity} in stock, exp {formatDate(b.expiryDate)}{b.expired ? " (expired)" : ""}</option>)}
        </select>
      </Field>
      <Field label="Quantity destroyed"><input className="input" inputMode="numeric" required value={f.quantity} onChange={set("quantity")} /></Field>
      <Field label="Reason">
        <select className="input" value={f.reason} onChange={set("reason")}>
          <option value="EXPIRED">Expired</option><option value="DAMAGED">Broken or damaged</option><option value="SPOILT">Spoilt or contaminated</option><option value="OTHER">Other</option>
        </select>
      </Field>
      <Field label="What was done" className="sm:col-span-4" hint="For example: ampoules broken and emptied into the sink, glass into the blue box">
        <input className="input" required maxLength={300} value={f.details} onChange={set("details")} />
      </Field>
      <Field label="First witness"><input className="input" required maxLength={150} value={f.witness1Name} onChange={set("witness1Name")} /></Field>
      <Field label="Designation"><input className="input" required maxLength={100} placeholder="Nursing in-charge" value={f.witness1Designation} onChange={set("witness1Designation")} /></Field>
      <Field label="Second witness"><input className="input" required maxLength={150} value={f.witness2Name} onChange={set("witness2Name")} /></Field>
      <Field label="Designation"><input className="input" required maxLength={100} placeholder="Medical officer" value={f.witness2Designation} onChange={set("witness2Designation")} /></Field>
      <div className="sm:col-span-4"><button className="btn-primary" disabled={busy}>Record destruction</button></div>
    </form>
  );
}

function CountForm({ ledger, onDone }: { ledger: NarcoticLedger; onDone: (msg: string) => void }) {
  const [counted, setCounted] = useState("");
  const [note, setNote] = useState("");
  const [witness, setWitness] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const diff = counted === "" || Number.isNaN(Number(counted)) ? null : Number(counted) - ledger.bookBalanceNow;
  async function submit(e: FormEvent) {
    e.preventDefault();
    setError(null); setBusy(true);
    try {
      const c = await api<NarcoticCount>("/pharmacy/controlled/counts", { method: "POST", body: JSON.stringify({ medicineId: ledger.medicineId, countedQuantity: Number(counted), note: note || null, witnessName: witness || null }) });
      onDone(c.difference === 0 ? `Count saved: ${c.countedQuantity}, matches the book.` : `Count saved with a difference of ${c.difference > 0 ? "+" : ""}${c.difference}. Report it to the medical superintendent.`);
    } catch (err) { setError(errorText(err, "Could not save the count")); } finally { setBusy(false); }
  }
  return (
    <form onSubmit={submit} className="card grid gap-3 sm:grid-cols-4">
      <div className="sm:col-span-4"><ErrorBanner message={error} /></div>
      <div className="sm:col-span-1"><p className="text-sm text-slate-600">Book balance now</p><p className="figure text-[40px]">{ledger.bookBalanceNow}</p></div>
      <Field label="Counted on the shelf"><input className="input" inputMode="numeric" required value={counted} onChange={(e) => setCounted(e.target.value.replace(/\D/g, ""))} /></Field>
      <Field label="Witness"><input className="input" maxLength={150} value={witness} onChange={(e) => setWitness(e.target.value)} /></Field>
      <div className="self-end pb-2 text-sm">{diff === null ? null : diff === 0 ? <span className="text-emerald-700">Matches the book</span>
        : <span className="font-semibold text-red-700">Difference {diff > 0 ? "+" : ""}{diff}</span>}</div>
      <Field label={diff ? "What was found and who was told (needed when the count differs)" : "Note"} className="sm:col-span-4">
        <input className="input" maxLength={300} required={Boolean(diff)} value={note} onChange={(e) => setNote(e.target.value)} />
      </Field>
      <div className="sm:col-span-4 flex items-center gap-3"><button className="btn-primary" disabled={busy || counted === ""}>Save count</button>
        <span className="text-xs text-slate-500">A count records the difference; it does not change the stock.</span></div>
    </form>
  );
}

// ------------------------------------------------------------------ schedules

function SchedulesTab({ list, onSaved }: { list: MedicineSchedule[] | null; onSaved: () => void }) {
  const [q, setQ] = useState("");
  const [show, setShow] = useState<"scheduled" | "confirm" | "all">("scheduled");
  const [edits, setEdits] = useState<Record<string, DrugSchedule>>({});
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const shown = useMemo(() => (list ?? []).filter((m) => m.name.toLowerCase().includes(q.trim().toLowerCase())
    && (show === "all" || (show === "scheduled" && m.schedule !== "NONE") || (show === "confirm" && m.schedule !== "NONE" && !m.confirmed))), [list, q, show]);
  async function save(m: MedicineSchedule, schedule: DrugSchedule) {
    setError(null); setNotice(null);
    try {
      const saved = await api<MedicineSchedule>(`/pharmacy/controlled/schedules/${m.medicineId}`, { method: "PUT", body: JSON.stringify({ schedule }) });
      setEdits((x) => { const n = { ...x }; delete n[m.medicineId]; return n; });
      setNotice(`${saved.name}: ${scheduleLabel[saved.schedule]}, confirmed. Sales from now on follow this schedule.`);
      onSaved();
    } catch (err) { setError(errorText(err, "Could not save")); }
  }
  return (
    <div className="grid gap-6 lg:grid-cols-[1fr_20rem]">
      <div className="space-y-4">
        <SuccessBanner message={notice} />
        <ErrorBanner message={error} />
        <div className="flex flex-wrap items-center gap-3">
          <label className="relative min-w-60 flex-1">
            <Search className="pointer-events-none absolute left-3 top-2.5 h-4 w-4 text-slate-400" aria-hidden />
            <input className="input pl-9" placeholder="Find a medicine" value={q} onChange={(e) => setQ(e.target.value)} />
          </label>
          <div className="inline-flex rounded-md border border-rule bg-white p-0.5 text-sm" role="radiogroup" aria-label="Show">
            {([["scheduled", "Scheduled"], ["confirm", "To confirm"], ["all", "All medicines"]] as const).map(([k, label]) => (
              <button key={k} role="radio" aria-checked={show === k} onClick={() => setShow(k)}
                      className={`rounded px-3 py-1.5 ${show === k ? "bg-ink font-medium text-white" : "text-slate-600"}`}>{label}</button>
            ))}
          </div>
        </div>
        <div className="card overflow-x-auto p-0">
          {list === null ? <Loading /> : shown.length === 0 ? <Empty>No medicine matches.</Empty> : (
            <table className="w-full text-left text-sm">
              <thead className="register-head"><tr><th className="px-4">Medicine</th><th className="px-4 text-right">In stock</th><th className="px-4">Schedule</th><th className="px-4">Classification</th><th className="px-4" /></tr></thead>
              <tbody className="divide-y divide-rule">
                {shown.map((m) => {
                  const value = edits[m.medicineId] ?? m.schedule;
                  const changed = value !== m.schedule;
                  return (
                    <tr key={m.medicineId}>
                      <td className="px-4 py-2 font-medium">{m.name}</td>
                      <td className="px-4 py-2 text-right tabular-nums">{m.onHand.toLocaleString("en-IN")}</td>
                      <td className="px-4 py-2">
                        <select className="input w-44" aria-label={`Schedule of ${m.name}`} value={value}
                                onChange={(e) => setEdits({ ...edits, [m.medicineId]: e.target.value as DrugSchedule })}>
                          {SCHEDULES.map((s) => <option key={s} value={s}>{scheduleLabel[s]}</option>)}
                        </select>
                      </td>
                      <td className="px-4 py-2 text-xs">
                        {m.confirmed ? <span className="text-slate-600">Confirmed by {m.setByName ?? "—"}{m.setAt ? `, ${formatDateTime(m.setAt)}` : ""}</span>
                          : m.schedule === "NONE" ? <span className="text-slate-500">—</span>
                          : <span className="whitespace-nowrap rounded bg-marigold-50 px-1.5 py-0.5 text-marigold-700">To confirm</span>}
                      </td>
                      <td className="px-4 py-2 text-right">
                        <button className={changed ? "btn-primary" : "btn-secondary"} disabled={!changed && (m.confirmed || m.schedule === "NONE")}
                                onClick={() => save(m, value)}>{changed ? "Save" : !m.confirmed && m.schedule !== "NONE" ? "Confirm" : "Saved"}</button>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          )}
        </div>
      </div>
      <aside className="card h-fit space-y-3 text-sm">
        <h2 className="font-semibold">What each schedule means here</h2>
        {SCHEDULES.map((s) => <p key={s}><b>{scheduleLabel[s]}.</b> <span className="text-slate-600">{scheduleRule[s]}</span></p>)}
        <p className="border-t border-rule pt-3 text-xs text-slate-500">The pharmacist checks every classification against the schedules in force. A change applies to sales from then on; past register entries keep the schedule they were sold under.</p>
      </aside>
    </div>
  );
}
