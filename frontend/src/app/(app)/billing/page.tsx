"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { Badge, Empty, ErrorBanner, Loading, PageHeader } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { appointmentStatusLabel, formatDate, formatDateTime, formatINR, invoiceStatusLabel, todayIST } from "@/lib/format";
import { useSession } from "@/lib/session";
import type { Appointment, Invoice, InvoiceSummary } from "@/lib/types";

export default function BillingPage() {
  const me = useSession();
  const router = useRouter();
  const [date, setDate] = useState(todayIST());
  const [visits, setVisits] = useState<Appointment[] | null>(null);
  const [invoices, setInvoices] = useState<InvoiceSummary[] | null>(null);
  const [pending, setPending] = useState<InvoiceSummary[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [creating, setCreating] = useState<string | null>(null);

  const load = useCallback(() => {
    api<Appointment[]>(`/appointments?date=${date}`).then(setVisits).catch(() => setError("Could not load visits"));
    api<InvoiceSummary[]>(`/invoices?date=${date}`).then(setInvoices).catch(() => setError("Could not load bills"));
    if (me.role === "ADMIN") {
      api<InvoiceSummary[]>("/invoices/pending-discounts").then(setPending).catch(() => undefined);
    }
  }, [date, me.role]);

  useEffect(() => {
    load();
    const timer = setInterval(load, 20000);
    return () => clearInterval(timer);
  }, [load]);

  async function createInvoice(a: Appointment) {
    setCreating(a.id);
    setError(null);
    try {
      const inv = await api<Invoice>("/invoices", { method: "POST", body: JSON.stringify({ appointmentId: a.id }) });
      router.push(`/billing/${inv.id}`);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not create the bill");
      setCreating(null);
    }
  }

  async function decide(id: string, approve: boolean) {
    setError(null);
    try {
      await api(`/invoices/${id}/discount/decision`, { method: "POST", body: JSON.stringify({ approve }) });
      load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Something went wrong");
    }
  }

  const toBill = (visits ?? []).filter((v) => !v.invoiceId && ["WAITING", "IN_CONSULTATION", "COMPLETED"].includes(v.status));

  return (
    <div className="max-w-6xl space-y-8">
      <div>
        <PageHeader title="Billing" subtitle={date === todayIST() ? `Today, ${formatDate(date)}` : formatDate(date)} />
        <div className="flex gap-3">
          <input type="date" className="input w-44" value={date} onChange={(e) => setDate(e.target.value)} />
          {date !== todayIST() && <button className="btn-secondary" onClick={() => setDate(todayIST())}>Today</button>}
        </div>
      </div>
      <ErrorBanner message={error} />

      {me.role === "ADMIN" && pending.length > 0 && (
        <section>
          <h2 className="mb-2 text-sm font-semibold text-amber-800">Discounts waiting for your approval</h2>
          <div className="card divide-y divide-slate-100 p-0">
            {pending.map((p) => (
              <div key={p.id} className="flex flex-wrap items-center justify-between gap-3 px-4 py-3 text-sm">
                <div>
                  <Link href={`/billing/${p.id}`} className="font-medium text-brand-600 hover:underline">{p.invoiceNumber}</Link>
                  <span> · {p.patientName} ({p.uhid})</span>
                  <p className="text-slate-600">
                    Discount {formatINR(p.discountAmount)} on a bill of {formatINR(p.total)}
                    {p.discountReason && <> · “{p.discountReason}”</>}
                  </p>
                </div>
                <div className="flex gap-2">
                  <button className="btn-primary" onClick={() => decide(p.id, true)}>Approve</button>
                  <button className="btn-secondary" onClick={() => decide(p.id, false)}>Reject</button>
                </div>
              </div>
            ))}
          </div>
        </section>
      )}

      <section>
        <h2 className="mb-2 text-sm font-semibold text-slate-700">Visits ready to bill</h2>
        <div className="card overflow-x-auto p-0">
          {visits === null ? <Loading /> : toBill.length === 0 ? <Empty>No unbilled visits for this day.</Empty> : (
            <table className="w-full text-left text-sm">
              <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase text-slate-500">
                <tr>
                  <th className="px-4 py-2">Token</th>
                  <th className="px-4 py-2">Patient</th>
                  <th className="px-4 py-2">Doctor</th>
                  <th className="px-4 py-2">Visit</th>
                  <th className="px-4 py-2">Status</th>
                  <th className="px-4 py-2" />
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {toBill.map((v) => (
                  <tr key={v.id}>
                    <td className="px-4 py-2 font-semibold">{v.tokenNumber ?? "—"}</td>
                    <td className="px-4 py-2">{v.patientName}<p className="text-xs text-slate-500">{v.uhid}</p></td>
                    <td className="px-4 py-2">{v.doctorName}</td>
                    <td className="px-4 py-2">{v.visitType === "FOLLOW_UP" ? "Follow-up" : "New"}</td>
                    <td className="px-4 py-2"><Badge value={v.status} label={appointmentStatusLabel[v.status]} /></td>
                    <td className="px-4 py-2 text-right">
                      <button className="btn-primary" disabled={creating === v.id} onClick={() => createInvoice(v)}>
                        {creating === v.id ? "Creating…" : "Create bill"}
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      </section>

      <section>
        <h2 className="mb-2 text-sm font-semibold text-slate-700">Bills raised</h2>
        <div className="card overflow-x-auto p-0">
          {invoices === null ? <Loading /> : invoices.length === 0 ? <Empty>No bills raised on this day.</Empty> : (
            <table className="w-full text-left text-sm">
              <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase text-slate-500">
                <tr>
                  <th className="px-4 py-2">Bill no.</th>
                  <th className="px-4 py-2">Patient</th>
                  <th className="px-4 py-2 text-right">Total</th>
                  <th className="px-4 py-2 text-right">Paid</th>
                  <th className="px-4 py-2 text-right">Balance</th>
                  <th className="px-4 py-2">Status</th>
                  <th className="px-4 py-2">Raised</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {invoices.map((i) => (
                  <tr key={i.id}>
                    <td className="px-4 py-2"><Link href={`/billing/${i.id}`} className="font-medium text-brand-600 hover:underline">{i.invoiceNumber}</Link></td>
                    <td className="px-4 py-2">{i.patientName}<p className="text-xs text-slate-500">{i.uhid}</p></td>
                    <td className="px-4 py-2 text-right">{formatINR(i.total)}</td>
                    <td className="px-4 py-2 text-right">{formatINR(i.paid)}</td>
                    <td className="px-4 py-2 text-right">{formatINR(i.balance)}</td>
                    <td className="px-4 py-2">
                      <Badge value={i.status} label={invoiceStatusLabel[i.status]} />
                      {i.discountStatus === "PENDING" && <span className="ml-1"><Badge value="PENDING" label="Discount pending" /></span>}
                    </td>
                    <td className="px-4 py-2 text-slate-500">{formatDateTime(i.createdAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      </section>
    </div>
  );
}
