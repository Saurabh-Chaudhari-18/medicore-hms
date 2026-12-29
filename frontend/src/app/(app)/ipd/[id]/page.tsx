"use client";

import { ArrowRightLeft, FileText, FlaskConical, Pill, Printer, TriangleAlert } from "lucide-react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { FormEvent, useCallback, useEffect, useState } from "react";
import { CartesianGrid, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from "recharts";
import { AdmissionPayerCard } from "@/components/AdmissionPayerCard";
import { PayerBillSplit } from "@/components/PayerBillSplit";
import { Badge, Empty, ErrorBanner, Field, Loading, PageHeader, SuccessBanner } from "@/components/ui";
import { IpdWhatsAppActions } from "@/components/IpdWhatsAppActions";
import { api, ApiError } from "@/lib/api";
import {
  ageGender, chargeCategoryLabel, formatDate, formatINR, formatRupees, formatShortDateTime, labStatusLabel,
  newIdempotencyKey, paymentModeLabel,
} from "@/lib/format";
import { ipdPaymentKindLabel } from "@/lib/money";
import { useSession } from "@/lib/session";
import { AdmissionSurgeries } from "@/components/clinical/AdmissionSurgeries";
import { AdmissionDelivery } from "@/components/clinical/AdmissionDelivery";
import { IcuChartTab } from "@/components/clinical/IcuChartTab";
import { MedicationChart } from "@/components/clinical/MedicationChart";
import { AdmissionImaging } from "@/components/radiology/AdmissionImaging";
import { MlcBadge } from "@/components/legal/MlcBadge";
import { PatientConsents } from "@/components/legal/PatientConsents";
import { WardChartTab } from "@/components/ward/WardChartTab";
import { AdmissionDietCard } from "@/components/ward/AdmissionDietCard";
import type {
  AdmissionDetail, BedBoard, IpdNote, LabOrderSummary, LabTest, PharmacySale, ServiceItem,
} from "@/lib/types";

type Tab = "rounds" | "lab" | "imaging" | "medicines" | "bill" | "discharge" | "surgery" | "delivery" | "icu" | "consents" | "ward";

export default function AdmissionPage() {
  const { id } = useParams<{ id: string }>();
  const me = useSession();
  const [a, setA] = useState<AdmissionDetail | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const clinical = me.role === "DOCTOR" || me.role === "NURSE";
  const [tab, setTab] = useState<Tab>(clinical ? "rounds" : "bill");
  const [transferring, setTransferring] = useState(false);

  const load = useCallback(() => {
    api<AdmissionDetail>(`/ipd/admissions/${id}`).then(setA)
      .catch((err) => setError(err instanceof ApiError ? err.message : "Could not load the admission"));
  }, [id]);

  useEffect(() => {
    load();
    if (typeof window !== "undefined" && window.location.search.includes("admitted=1")) setNotice("Patient admitted. The bed board is updated.");
    if (typeof window !== "undefined") { const t = new URLSearchParams(window.location.search).get("tab"); if (t) setTab(t as Tab); }
  }, [load]);

  if (!a) return error ? <ErrorBanner message={error} /> : <Loading />;
  const s = a.admission;
  const open = s.status === "ADMITTED";
  const canTransfer = open && ["ADMIN", "RECEPTIONIST", "NURSE"].includes(me.role);

  const tabs: [Tab, string][] = [];
  if (a.canSeeNotes) tabs.push(["rounds", "Rounds & vitals"]);
  if (clinical) tabs.push(["ward", "Vitals chart & NEWS2"]);
  if (clinical && a.stays.some((st) => /ICU/i.test(st.wardName))) tabs.push(["icu", "ICU chart"]);
  if (clinical) tabs.push(["lab", "Lab"]);
  if (clinical) tabs.push(["imaging", "X-ray & USG"]);
  if (clinical) tabs.push(["surgery", "Surgery"]);
  if (clinical && s.gender === "FEMALE" && s.age >= 12) tabs.push(["delivery", "Delivery"]);
  if (clinical || me.role === "CASHIER" || me.role === "ADMIN") tabs.push(["medicines", "Medicines"]);
  if (a.canSeeBill) tabs.push(["bill", "Bill"]);
  if (me.role !== "CASHIER") tabs.push(["consents", "Consents"]);
  if (me.role !== "CASHIER") tabs.push(["discharge", open ? "Discharge" : "Discharge summary"]);
  const activeTab = tabs.some(([k]) => k === tab) ? tab : tabs[0]?.[0];

  return (
    <div>
      <PageHeader
        title={s.patientName}
        subtitle={<>{s.uhid} · {ageGender(s.age, s.gender)} · {s.admissionNumber} <MlcBadge admissionId={s.id} /></>}
        actions={<>
          {canTransfer && <button className="btn-secondary" onClick={() => setTransferring((t) => !t)}><ArrowRightLeft className="h-4 w-4" aria-hidden />Transfer bed</button>}
          {a.canSeeBill && <Link href={`/print/ipd-bill/${s.id}`} className="btn-secondary"><Printer className="h-4 w-4" aria-hidden />Print bill</Link>}
          {a.discharge && <Link href={`/print/discharge/${s.id}`} className="btn-primary"><FileText className="h-4 w-4" aria-hidden />Discharge summary</Link>}
          <IpdWhatsAppActions admission={a} />
        </>}
      />
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />
      {a.allergies && (
        <div className="mb-5 flex items-center gap-2 rounded-md border border-red-200 bg-red-50 px-4 py-2.5 text-sm text-red-800">
          <TriangleAlert className="h-4 w-4 shrink-0" aria-hidden /><span><span className="font-semibold">Allergies:</span> {a.allergies}</span>
        </div>
      )}
      {transferring && <TransferPanel a={a} onDone={(msg) => { setTransferring(false); setNotice(msg); load(); }} onError={setError} />}

      <div className="grid items-start gap-6 xl:grid-cols-[1fr_300px]">
        <div className="min-w-0">
          <div role="tablist" className="mb-5 flex gap-1 overflow-x-auto border-b border-rule">
            {tabs.map(([key, label]) => (
              <button key={key} role="tab" aria-selected={activeTab === key} onClick={() => setTab(key)}
                      className={`-mb-px whitespace-nowrap border-b-2 px-4 py-2 text-sm ${activeTab === key ? "border-ink font-medium text-ink" : "border-transparent text-slate-500 hover:text-ink"}`}>
                {label}
              </button>
            ))}
          </div>
          {activeTab === "rounds" && <Rounds a={a} canWrite={open && clinical} onSaved={load} />}
          {activeTab === "lab" && <LabTab a={a} canOrder={open && me.role === "DOCTOR"} />}
          {activeTab === "imaging" && <AdmissionImaging admissionId={s.id} patientId={s.patientId} canOrder={open && me.role === "DOCTOR"} female={s.gender === "FEMALE"} />}
          {activeTab === "surgery" && <AdmissionSurgeries admissionId={s.id} canBook={open} />}
          {activeTab === "icu" && <IcuChartTab admissionId={s.id} />}
          {activeTab === "consents" && <PatientConsents patientId={s.patientId} admissionId={s.id} canPrepare={open} />}
          {activeTab === "ward" && <WardChartTab admissionId={s.id} />}
          {activeTab === "delivery" && <AdmissionDelivery admissionId={s.id} patientId={s.patientId} open={open} />}
          {activeTab === "medicines" && <div className="space-y-5">{clinical && <MedicationChart admissionId={s.id} />}
            {clinical && <h3 className="font-semibold">Issued from the pharmacy</h3>}<MedicinesTab admissionId={s.id} /></div>}
          {activeTab === "bill" && a.bill && <BillTab a={a} role={me.role} onSaved={load} />}
          {activeTab === "discharge" && <DischargeTab a={a} canDischarge={open && me.role === "DOCTOR"} onSaved={(d) => { setA(d); setNotice("Patient discharged. The bed is marked for cleaning."); }} />}
        </div>

        <aside className="card space-y-4 text-sm xl:sticky xl:top-24">
          <div className="flex items-center justify-between">
            <span className="font-condensed text-3xl font-semibold leading-none">{s.bedCode}</span>
            <Badge value={open ? "IN_CONSULTATION" : "COMPLETED"} label={open ? `Day ${s.days}` : "Discharged"} />
          </div>
          <p className="text-slate-500">{s.wardName}</p>
          <dl className="space-y-3 border-t border-rule pt-3">
            <Item label="Doctor" value={`${s.doctorName}, ${s.departmentName}`} />
            <Item label="Admitted" value={formatShortDateTime(s.admittedAt)} />
            {s.dischargedAt && <Item label="Discharged" value={formatShortDateTime(s.dischargedAt)} />}
            <Item label="Reason" value={s.reason} />
            {a.provisionalDiagnosis && <Item label="Provisional diagnosis" value={a.provisionalDiagnosis} />}
            <Item label="Attendant" value={[a.attendantName, a.attendantPhone].filter(Boolean).join(", ") || null} />
            <Item label="Patient's mobile" value={a.patientPhone} />
            {a.bloodGroup && <Item label="Blood group" value={a.bloodGroup} />}
          </dl>
          {a.stays.length > 1 && (
            <div className="border-t border-rule pt-3">
              <p className="mb-1 text-[13px] text-slate-500">Bed history</p>
              <ul className="space-y-1">
                {a.stays.map((st, i) => <li key={i}>{st.bedCode} <span className="text-slate-500">· {formatShortDateTime(st.fromAt)}</span></li>)}
              </ul>
            </div>
          )}
          {clinical && <AdmissionDietCard admissionId={s.id} />}
          <AdmissionPayerCard admissionId={s.id} onChanged={load} />
          {a.bill && (
            <div className="border-t border-rule pt-3">
              <p className="text-[13px] text-slate-500">Bill so far</p>
              <p className="font-condensed text-2xl font-semibold">{formatRupees(a.bill.total)}</p>
              <p className={Number(a.bill.balance) > 0 ? "text-red-700" : Number(a.bill.balance) < 0 && !open ? "text-marigold-700" : "text-emerald-700"}>
                {Number(a.bill.balance) > 0 ? `${formatRupees(a.bill.balance)} due`
                  : Number(a.bill.balance) < 0 ? `${formatRupees(-a.bill.balance)} ${open ? "advance left" : "to refund"}` : "Fully settled"}
              </p>
            </div>
          )}
          <Link href={`/patients/${s.patientId}`} className="block border-t border-rule pt-3 text-brand-600 hover:underline">Open patient record</Link>
        </aside>
      </div>
    </div>
  );
}

function Item({ label, value }: { label: string; value: string | null }) {
  return <div><dt className="text-[13px] text-slate-500">{label}</dt><dd>{value || "—"}</dd></div>;
}

// ---------------------------------------------------------------- transfer

function TransferPanel({ a, onDone, onError }: { a: AdmissionDetail; onDone: (msg: string) => void; onError: (m: string) => void }) {
  const [board, setBoard] = useState<BedBoard | null>(null);
  const [bedId, setBedId] = useState("");
  useEffect(() => { api<BedBoard>("/ipd/board").then(setBoard).catch(() => undefined); }, []);
  async function go() {
    try {
      const r = await api<AdmissionDetail>(`/ipd/admissions/${a.admission.id}/transfer`, { method: "POST", body: JSON.stringify({ bedId }) });
      onDone(`Moved to bed ${r.admission.bedCode}. Bed ${a.admission.bedCode} is marked for cleaning.`);
    } catch (err) {
      onError(err instanceof ApiError ? err.message : "Could not transfer the patient");
    }
  }
  return (
    <div className="card mb-5 flex flex-wrap items-end gap-3 border-brand-100 bg-brand-50">
      <Field label={`Move from ${a.admission.bedCode} to`} className="min-w-64 flex-1">
        <select className="input" value={bedId} onChange={(e) => setBedId(e.target.value)}>
          <option value="">Choose a free bed…</option>
          {board?.wards.map((w) => {
            const free = w.beds.filter((b) => b.status === "FREE");
            return free.length === 0 ? null : (
              <optgroup key={w.wardId} label={`${w.name} (₹${Number(w.dailyRate)}/day)`}>
                {free.map((b) => <option key={b.bedId} value={b.bedId}>{b.code}</option>)}
              </optgroup>
            );
          })}
        </select>
      </Field>
      <button className="btn-primary" disabled={!bedId} onClick={go}>Transfer</button>
    </div>
  );
}

// ---------------------------------------------------------------- rounds and vitals

function Rounds({ a, canWrite, onSaved }: { a: AdmissionDetail; canWrite: boolean; onSaved: () => void }) {
  const me = useSession();
  const [note, setNote] = useState("");
  const [v, setV] = useState({ temperatureC: "", pulse: "", bpSystolic: "", bpDiastolic: "", spo2: "" });
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function save(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    const num = (x: string) => (x.trim() === "" ? null : Number(x));
    try {
      await api(`/ipd/admissions/${a.admission.id}/notes`, {
        method: "POST",
        body: JSON.stringify({ note: note || null, temperatureC: num(v.temperatureC), pulse: num(v.pulse),
          bpSystolic: num(v.bpSystolic), bpDiastolic: num(v.bpDiastolic), spo2: num(v.spo2) }),
      });
      setNote("");
      setV({ temperatureC: "", pulse: "", bpSystolic: "", bpDiastolic: "", spo2: "" });
      onSaved();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not save");
    }
    setBusy(false);
  }

  const chart = [...a.notes].filter((n) => n.temperatureC !== null || n.pulse !== null).reverse()
    .map((n) => ({ t: formatShortDateTime(n.createdAt), temp: n.temperatureC === null ? null : Number(n.temperatureC), pulse: n.pulse }));

  return (
    <div className="space-y-5">
      {chart.length > 1 && (
        <div className="grid gap-4 md:grid-cols-2">
          <MiniChart title="Temperature (°C)" data={chart} dataKey="temp" domain={[35, 41]} />
          <MiniChart title="Pulse (per minute)" data={chart} dataKey="pulse" domain={[50, 140]} />
        </div>
      )}
      {canWrite && (
        <form onSubmit={save} className="card space-y-4">
          <h3 className="font-semibold">{me.role === "DOCTOR" ? "Add round note" : "Record vitals and nursing note"}</h3>
          <ErrorBanner message={error} />
          <div className="grid grid-cols-2 gap-3 sm:grid-cols-5">
            <Field label="Temp °C"><input className="input" inputMode="decimal" value={v.temperatureC} onChange={(e) => setV({ ...v, temperatureC: e.target.value })} /></Field>
            <Field label="Pulse"><input className="input" inputMode="numeric" value={v.pulse} onChange={(e) => setV({ ...v, pulse: e.target.value })} /></Field>
            <Field label="BP systolic"><input className="input" inputMode="numeric" value={v.bpSystolic} onChange={(e) => setV({ ...v, bpSystolic: e.target.value })} /></Field>
            <Field label="BP diastolic"><input className="input" inputMode="numeric" value={v.bpDiastolic} onChange={(e) => setV({ ...v, bpDiastolic: e.target.value })} /></Field>
            <Field label="SpO₂ %"><input className="input" inputMode="numeric" value={v.spo2} onChange={(e) => setV({ ...v, spo2: e.target.value })} /></Field>
          </div>
          <Field label="Note">
            <textarea className="input min-h-20" value={note} onChange={(e) => setNote(e.target.value)}
                      placeholder={me.role === "DOCTOR" ? "Findings, plan, changes to treatment" : "Medicines given, intake and output, patient's condition"} />
          </Field>
          <button className="btn-primary" disabled={busy}>{busy ? "Saving…" : "Save"}</button>
          {me.role === "DOCTOR" && <p className="text-xs text-slate-500">Your first round each day adds your visit fee to the bill.</p>}
        </form>
      )}
      {a.notes.length === 0 ? <div className="card"><Empty>No rounds or vitals recorded yet.</Empty></div> : (
        <ol className="space-y-3">
          {a.notes.map((n) => <NoteCard key={n.id} n={n} />)}
        </ol>
      )}
    </div>
  );
}

function MiniChart({ title, data, dataKey, domain }: { title: string; data: object[]; dataKey: string; domain: [number, number] }) {
  return (
    <div className="card p-4">
      <p className="mb-2 text-sm font-medium">{title}</p>
      <div className="h-36">
        <ResponsiveContainer width="100%" height="100%">
          <LineChart data={data} margin={{ top: 4, right: 8, bottom: 0, left: -24 }}>
            <CartesianGrid vertical={false} stroke="#E3EAEA" />
            <XAxis dataKey="t" hide />
            <YAxis domain={domain} tick={{ fontSize: 11, fill: "#64748b" }} tickLine={false} axisLine={false} />
            <Tooltip contentStyle={{ fontSize: 12, borderColor: "#E2E6EE" }} />
            <Line type="monotone" dataKey={dataKey} stroke="#007C99" strokeWidth={2} dot={{ r: 3 }} connectNulls isAnimationActive={false} />
          </LineChart>
        </ResponsiveContainer>
      </div>
    </div>
  );
}

function NoteCard({ n }: { n: IpdNote }) {
  const vitals = [
    n.temperatureC !== null ? `${Number(n.temperatureC).toFixed(1)} °C` : null,
    n.pulse !== null ? `Pulse ${n.pulse}` : null,
    n.bpSystolic !== null && n.bpDiastolic !== null ? `BP ${n.bpSystolic}/${n.bpDiastolic}` : null,
    n.spo2 !== null ? `SpO₂ ${n.spo2}%` : null,
  ].filter(Boolean) as string[];
  const doctor = n.kind === "DOCTOR_ROUND";
  return (
    <li className={`card border-l-4 ${doctor ? "border-l-brand-600" : "border-l-marigold-400"} p-4`}>
      <div className="flex flex-wrap items-baseline justify-between gap-2 text-sm">
        <p className="font-medium">{doctor ? "Doctor's round" : "Nursing"} <span className="font-normal text-slate-500">· {n.authorName}</span></p>
        <p className="text-slate-500">{formatShortDateTime(n.createdAt)}</p>
      </div>
      {n.note && <p className="mt-1.5 whitespace-pre-line text-sm">{n.note}</p>}
      {vitals.length > 0 && (
        <ul className="mt-2 flex flex-wrap gap-2">{vitals.map((x) => <li key={x} className="rounded bg-paper px-2 py-0.5 text-[13px]">{x}</li>)}</ul>
      )}
    </li>
  );
}

// ---------------------------------------------------------------- lab

function LabTab({ a, canOrder }: { a: AdmissionDetail; canOrder: boolean }) {
  const [orders, setOrders] = useState<LabOrderSummary[] | null>(null);
  const [tests, setTests] = useState<LabTest[]>([]);
  const [picked, setPicked] = useState<string[]>([]);
  const [urgent, setUrgent] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const load = useCallback(() => {
    api<LabOrderSummary[]>(`/lab/orders?admissionId=${a.admission.id}`).then(setOrders).catch(() => setOrders([]));
  }, [a.admission.id]);
  useEffect(() => {
    load();
    if (canOrder) api<LabTest[]>("/lab/tests").then(setTests).catch(() => undefined);
  }, [load, canOrder]);

  async function order() {
    setError(null);
    try {
      await api("/lab/orders", { method: "POST", body: JSON.stringify({ patientId: a.admission.patientId, admissionId: a.admission.id, testIds: picked, priority: urgent ? "URGENT" : "ROUTINE" }) });
      setPicked([]);
      setUrgent(false);
      load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not order the tests");
    }
  }

  return (
    <div className="space-y-5">
      {canOrder && (
        <div className="card space-y-3">
          <h3 className="font-semibold">Order tests</h3>
          <ErrorBanner message={error} />
          <div className="flex flex-wrap gap-2">
            {tests.map((t) => {
              const on = picked.includes(t.id);
              return (
                <button key={t.id} type="button" onClick={() => setPicked(on ? picked.filter((x) => x !== t.id) : [...picked, t.id])}
                        className={`rounded-full border px-3 py-1 text-sm ${on ? "border-brand-600 bg-brand-600 text-white" : "border-rule bg-white hover:border-brand-500"}`}>
                  {t.name}
                </button>
              );
            })}
          </div>
          <div className="flex items-center gap-4">
            <label className="flex items-center gap-2 text-sm"><input type="checkbox" checked={urgent} onChange={(e) => setUrgent(e.target.checked)} />Urgent</label>
            <button className="btn-primary" disabled={picked.length === 0} onClick={order}>
              <FlaskConical className="h-4 w-4" aria-hidden />Order {picked.length || ""} test{picked.length === 1 ? "" : "s"}
            </button>
          </div>
          <p className="text-xs text-slate-500">Tests go to the lab worklist at once and are added to the inpatient bill.</p>
        </div>
      )}
      <div className="card p-0">
        {orders === null ? <Loading /> : orders.length === 0 ? <Empty>No tests ordered during this stay.</Empty> : (
          <ul className="divide-y divide-rule">
            {orders.map((o) => (
              <li key={o.id} className="flex flex-wrap items-center gap-3 px-5 py-3">
                <div className="min-w-0 flex-1">
                  <p className="font-medium">{o.tests.join(", ")}</p>
                  <p className="text-xs text-slate-500">{o.orderNumber} · ordered {formatShortDateTime(o.orderedAt)}{o.priority === "URGENT" ? " · urgent" : ""}</p>
                </div>
                {o.abnormalCount > 0 && <span className="rounded bg-red-50 px-2 py-0.5 text-xs font-medium text-red-700">{o.abnormalCount} out of range</span>}
                <Badge value={o.status === "COMPLETED" ? "COMPLETED" : o.status === "COLLECTED" ? "IN_CONSULTATION" : "WAITING"} label={labStatusLabel[o.status]} />
                {o.status === "COMPLETED" && <Link href={`/print/lab/${o.id}`} className="text-sm text-brand-600 hover:underline">View report</Link>}
              </li>
            ))}
          </ul>
        )}
      </div>
    </div>
  );
}

// ---------------------------------------------------------------- medicines

function MedicinesTab({ admissionId }: { admissionId: string }) {
  const [sales, setSales] = useState<PharmacySale[] | null>(null);
  useEffect(() => { api<PharmacySale[]>(`/pharmacy/sales?admissionId=${admissionId}`).then(setSales).catch(() => setSales([])); }, [admissionId]);
  return (
    <div className="card p-0">
      {sales === null ? <Loading /> : sales.length === 0 ? <Empty>No medicines issued from the pharmacy yet.</Empty> : (
        <ul className="divide-y divide-rule">
          {sales.map((s) => (
            <li key={s.id} className="flex items-center gap-3 px-5 py-3 text-sm">
              <Pill className="h-4 w-4 text-slate-400" aria-hidden />
              <span className="flex-1"><span className="font-medium">{s.saleNumber}</span><span className="ml-2 text-slate-500">{formatShortDateTime(s.createdAt)} · issued by {s.createdByName}</span></span>
              <span className="tabular-nums">{formatINR(s.total)}</span>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

// ---------------------------------------------------------------- bill

function BillTab({ a, role, onSaved }: { a: AdmissionDetail; role: string; onSaved: () => void }) {
  const bill = a.bill!;
  const [services, setServices] = useState<ServiceItem[]>([]);
  const [serviceId, setServiceId] = useState("");
  const [qty, setQty] = useState("1");
  const [amount, setAmount] = useState("");
  const [kind, setKind] = useState(a.admission.status === "ADMITTED" ? "DEPOSIT" : Number(bill.balance) < 0 && role !== "RECEPTIONIST" ? "REFUND" : "PAYMENT");
  const [mode, setMode] = useState("UPI");
  const [reference, setReference] = useState("");
  const [key, setKey] = useState(newIdempotencyKey);
  const [error, setError] = useState<string | null>(null);
  const canCharge = ["ADMIN", "CASHIER"].includes(role);
  const canCollect = ["ADMIN", "CASHIER", "RECEPTIONIST"].includes(role);
  useEffect(() => { if (canCharge) api<ServiceItem[]>("/services").then((s) => setServices(s.filter((x) => x.active))).catch(() => undefined); }, [canCharge]);

  async function addCharge() {
    setError(null);
    try {
      await api(`/ipd/admissions/${a.admission.id}/charges`, { method: "POST", body: JSON.stringify({ serviceId, quantity: Number(qty) || 1 }) });
      setServiceId(""); setQty("1"); onSaved();
    } catch (err) { setError(err instanceof ApiError ? err.message : "Could not add the charge"); }
  }
  async function collect(e: FormEvent) {
    e.preventDefault();
    setError(null);
    try {
      await api(`/ipd/admissions/${a.admission.id}/payments`, { method: "POST", body: JSON.stringify({ kind, amount: Number(amount), mode, reference: reference || null, idempotencyKey: key }) });
      setAmount(""); setReference(""); setKey(newIdempotencyKey()); onSaved();
    } catch (err) { setError(err instanceof ApiError ? err.message : "Could not record the payment"); }
  }

  const due = Number(bill.balance);
  const admitted = a.admission.status === "ADMITTED";
  const balanceLabel = due > 0 ? "Balance due" : due < 0 ? (admitted ? "Advance left" : "To refund") : "Settled";
  return (
    <div className="space-y-5">
      <ErrorBanner message={error} />
      <div className="grid overflow-hidden rounded-lg border border-rule bg-white sm:grid-cols-3">
        <Fig label="Total so far" value={formatRupees(bill.total)} />
        <Fig label="Deposits and payments" value={formatRupees(bill.paid)} border />
        <Fig label={balanceLabel} value={formatRupees(Math.abs(due))} border tone={due > 0 ? "text-red-700" : due < 0 && !admitted ? "text-marigold-700" : "text-emerald-700"} />
      </div>
      <PayerBillSplit bill={bill} linkClaim={role !== "NURSE"} />

      <div className="card p-0">
        <table className="w-full text-left text-sm">
          <thead className="register-head"><tr><th className="px-4">Item</th><th className="px-4 text-right">Qty</th><th className="px-4 text-right">Rate</th><th className="px-4 text-right">Amount</th></tr></thead>
          <tbody className="divide-y divide-rule">
            {bill.stays.map((st, i) => (
              <tr key={`s${i}`}>
                <td className="px-4 py-2">Bed {st.bedCode}, {st.wardName}<span className="block text-xs text-slate-500">{formatShortDateTime(st.fromAt)} to {st.toAt ? formatShortDateTime(st.toAt) : "now"}</span></td>
                <td className="px-4 py-2 text-right tabular-nums">{st.days} day{st.days === 1 ? "" : "s"}</td>
                <td className="px-4 py-2 text-right tabular-nums">{formatINR(st.dailyRate)}</td>
                <td className="px-4 py-2 text-right tabular-nums">{formatINR(st.amount)}</td>
              </tr>
            ))}
            {bill.charges.map((c) => (
              <tr key={c.id}>
                <td className="px-4 py-2">{c.description}<span className="block text-xs text-slate-500">{chargeCategoryLabel[c.category] ?? c.category} · {formatShortDateTime(c.createdAt)}</span></td>
                <td className="px-4 py-2 text-right tabular-nums">{c.quantity}</td>
                <td className="px-4 py-2 text-right tabular-nums">{formatINR(c.unitPrice)}</td>
                <td className="px-4 py-2 text-right tabular-nums">{formatINR(c.amount)}</td>
              </tr>
            ))}
          </tbody>
          <tfoot>
            {Object.entries(bill.byCategory).filter(([, v]) => Number(v) > 0).map(([k, v]) => (
              <tr key={k} className="text-slate-500"><td className="px-4 py-1" colSpan={3}>{chargeCategoryLabel[k] ?? k}</td><td className="px-4 py-1 text-right tabular-nums">{formatINR(v)}</td></tr>
            ))}
            <tr className="border-t border-rule font-semibold"><td className="px-4 py-2" colSpan={3}>Total</td><td className="px-4 py-2 text-right tabular-nums">{formatINR(bill.total)}</td></tr>
          </tfoot>
        </table>
      </div>

      {canCharge && a.admission.status === "ADMITTED" && (
        <div className="card flex flex-wrap items-end gap-3">
          <Field label="Add a service or procedure" className="min-w-64 flex-1">
            <select className="input" value={serviceId} onChange={(e) => setServiceId(e.target.value)}>
              <option value="">Choose…</option>
              {services.map((s) => <option key={s.id} value={s.id}>{s.name} — ₹{Number(s.price)}</option>)}
            </select>
          </Field>
          <Field label="Qty" className="w-20"><input className="input" inputMode="numeric" value={qty} onChange={(e) => setQty(e.target.value.replace(/\D/g, ""))} /></Field>
          <button className="btn-secondary" disabled={!serviceId} onClick={addCharge}>Add to bill</button>
        </div>
      )}

      <div className="card p-0">
        <h3 className="border-b border-rule px-5 py-3 font-semibold">Deposits and payments</h3>
        {bill.payments.length === 0 ? <Empty>No money received yet.</Empty> : (
          <ul className="divide-y divide-rule text-sm">
            {bill.payments.map((p) => (
              <li key={p.id} className="flex flex-wrap items-center gap-3 px-5 py-2.5">
                <span className="w-24 text-slate-500">{ipdPaymentKindLabel[p.kind] ?? p.kind}</span>
                <span className="flex-1">{p.receiptNumber}<span className="ml-2 text-slate-500">{formatShortDateTime(p.receivedAt)} · {paymentModeLabel[p.mode]}{p.reference ? ` ${p.reference}` : ""}</span></span>
                <span className={`tabular-nums font-medium ${p.kind === "REFUND" ? "text-marigold-700" : ""}`}>{p.kind === "REFUND" ? "− " : ""}{formatINR(p.amount)}</span>
              </li>
            ))}
          </ul>
        )}
        {canCollect && (
          <form onSubmit={collect} className="flex flex-wrap items-end gap-3 border-t border-rule px-5 py-4">
            <Field label="Type" className="w-32">
              <select className="input" value={kind} onChange={(e) => setKind(e.target.value)}>
                {a.admission.status === "ADMITTED" && <option value="DEPOSIT">Deposit</option>}
                <option value="PAYMENT">Payment</option>
                {a.admission.status === "DISCHARGED" && due < 0 && role !== "RECEPTIONIST" && <option value="REFUND">Refund</option>}
              </select>
            </Field>
            <Field label="Amount (₹)" className="w-32">
              <input className="input" required inputMode="decimal" value={amount} onChange={(e) => setAmount(e.target.value.replace(/[^\d.]/g, ""))}
                     placeholder={kind === "PAYMENT" && due > 0 ? String(due) : kind === "REFUND" && due < 0 ? String(-due) : ""} />
            </Field>
            <Field label="Mode" className="w-28">
              <select className="input" value={mode} onChange={(e) => setMode(e.target.value)}><option value="UPI">UPI</option><option value="CASH">Cash</option><option value="CARD">Card</option></select>
            </Field>
            <Field label="Reference" className="min-w-40 flex-1"><input className="input" value={reference} onChange={(e) => setReference(e.target.value)} /></Field>
            <button className="btn-primary">Record</button>
          </form>
        )}
      </div>
    </div>
  );
}

function Fig({ label, value, border = false, tone = "" }: { label: string; value: string; border?: boolean; tone?: string }) {
  return (
    <div className={`px-5 py-4 ${border ? "border-t border-rule sm:border-l sm:border-t-0" : ""}`}>
      <p className="text-[13px] text-slate-500">{label}</p>
      <p className={`mt-1 font-condensed text-3xl font-semibold leading-none ${tone}`}>{value}</p>
    </div>
  );
}

// ---------------------------------------------------------------- discharge

function DischargeTab({ a, canDischarge, onSaved }: { a: AdmissionDetail; canDischarge: boolean; onSaved: (d: AdmissionDetail) => void }) {
  const [form, setForm] = useState({
    finalDiagnosis: a.provisionalDiagnosis ?? "", courseInHospital: "", dischargeAdvice: "", conditionAtDischarge: "Stable", followUpDate: "",
  });
  const [confirming, setConfirming] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [errors, setErrors] = useState<Record<string, string>>({});

  if (a.discharge) {
    const d = a.discharge;
    return (
      <div className="card space-y-4 text-sm">
        <Item label="Final diagnosis" value={d.finalDiagnosis} />
        <div><p className="text-[13px] text-slate-500">Course in hospital</p><p className="whitespace-pre-line">{d.courseInHospital}</p></div>
        <div><p className="text-[13px] text-slate-500">Advice on discharge</p><p className="whitespace-pre-line">{d.dischargeAdvice}</p></div>
        <div className="grid gap-4 sm:grid-cols-3">
          <Item label="Condition at discharge" value={d.conditionAtDischarge} />
          <Item label="Follow-up" value={d.followUpDate ? formatDate(d.followUpDate) : null} />
          <Item label="Discharged by" value={d.dischargedByName} />
        </div>
        <Link href={`/print/discharge/${a.admission.id}`} className="btn-primary"><Printer className="h-4 w-4" aria-hidden />Print discharge summary</Link>
      </div>
    );
  }
  if (!canDischarge) {
    return <div className="card"><Empty>The treating doctor writes the discharge summary when the patient is ready to go home.</Empty></div>;
  }

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!confirming) { setConfirming(true); return; }
    setError(null); setErrors({});
    try {
      const d = await api<AdmissionDetail>(`/ipd/admissions/${a.admission.id}/discharge`, {
        method: "POST", body: JSON.stringify({ ...form, followUpDate: form.followUpDate || null }),
      });
      onSaved(d);
    } catch (err) {
      if (err instanceof ApiError) { setError(err.message); setErrors(err.fields ?? {}); }
      setConfirming(false);
    }
  }
  const set = (k: keyof typeof form) => (e: { target: { value: string } }) => setForm({ ...form, [k]: e.target.value });

  return (
    <form onSubmit={submit} className="card space-y-4">
      <ErrorBanner message={error} />
      <Field label="Final diagnosis" error={errors.finalDiagnosis}><input className="input" required value={form.finalDiagnosis} onChange={set("finalDiagnosis")} /></Field>
      <Field label="Course in hospital" error={errors.courseInHospital}><textarea className="input min-h-24" required value={form.courseInHospital} onChange={set("courseInHospital")} placeholder="Treatment given, procedures, how the patient responded" /></Field>
      <Field label="Advice on discharge" error={errors.dischargeAdvice}><textarea className="input min-h-24" required value={form.dischargeAdvice} onChange={set("dischargeAdvice")} placeholder="Medicines, diet, activity, warning signs" /></Field>
      <div className="grid gap-4 sm:grid-cols-2">
        <Field label="Condition at discharge" error={errors.conditionAtDischarge}>
          <select className="input" value={form.conditionAtDischarge} onChange={set("conditionAtDischarge")}>
            <option>Stable</option><option>Improved</option><option>Referred to higher centre</option><option>Discharged against medical advice</option>
          </select>
        </Field>
        <Field label="Follow-up date" error={errors.followUpDate}><input type="date" className="input" value={form.followUpDate} onChange={set("followUpDate")} /></Field>
      </div>
      {a.bill === null && <p className="text-sm text-slate-500">The billing desk settles the final bill after discharge.</p>}
      <div className="flex items-center gap-3">
        <button className="btn-primary">{confirming ? "Yes, discharge now" : "Discharge patient"}</button>
        {confirming && <><span className="text-sm text-slate-600">The bed will be freed for cleaning.</span><button type="button" className="btn-secondary" onClick={() => setConfirming(false)}>Not yet</button></>}
      </div>
    </form>
  );
}
