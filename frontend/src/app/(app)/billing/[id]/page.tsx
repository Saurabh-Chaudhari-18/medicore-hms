"use client";

import Link from "next/link";
import { useParams } from "next/navigation";
import { FormEvent, useCallback, useEffect, useState } from "react";
import { Badge, ErrorBanner, Field, Loading, PageHeader, SuccessBanner } from "@/components/ui";
import { WhatsAppButton } from "@/components/WhatsAppButton";
import { api, ApiError } from "@/lib/api";
import { formatDate, formatDateTime, formatINR, invoiceStatusLabel, newIdempotencyKey, paymentModeLabel } from "@/lib/format";
import { useSession } from "@/lib/session";
import type { Invoice, PaymentMode, ServiceItem } from "@/lib/types";

const discountLabel: Record<string, string> = {
  PENDING: "Waiting for admin approval",
  APPROVED: "Applied",
  REJECTED: "Rejected by admin",
};

export default function InvoicePage() {
  const { id } = useParams<{ id: string }>();
  const me = useSession();
  const [invoice, setInvoice] = useState<Invoice | null>(null);
  const [services, setServices] = useState<ServiceItem[]>([]);
  const [serviceId, setServiceId] = useState("");
  const [quantity, setQuantity] = useState(1);
  const [discount, setDiscount] = useState({ amount: "", reason: "" });
  const [pay, setPay] = useState<{ amount: string; mode: PaymentMode; reference: string }>({ amount: "", mode: "CASH", reference: "" });
  // One key per payment attempt: pressing "Record payment" twice, or a retry after a dropped connection,
  // can never record the same payment twice.
  const [paymentKey, setPaymentKey] = useState(newIdempotencyKey());
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const show = useCallback((inv: Invoice) => {
    setInvoice(inv);
    setPay((p) => ({ ...p, amount: Number(inv.balance) > 0 ? String(Number(inv.balance)) : "" }));
  }, []);

  useEffect(() => {
    api<Invoice>(`/invoices/${id}`).then(show)
      .catch((err) => setError(err instanceof ApiError ? err.message : "Could not load the bill"));
    api<ServiceItem[]>("/services").then((s) => setServices(s.filter((x) => x.active))).catch(() => undefined);
  }, [id, show]);

  async function run(path: string, init: RequestInit, success: string) {
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const updated = await api<Invoice>(path, init);
      show(updated);
      setNotice(success);
      return updated;
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Something went wrong. Check your connection and try again.");
      return null;
    } finally {
      setBusy(false);
    }
  }

  if (!invoice) return error ? <ErrorBanner message={error} /> : <Loading />;

  const editable = Number(invoice.paid) === 0;
  const pendingDiscount = invoice.discountStatus === "PENDING";
  const fullyPaid = Number(invoice.balance) <= 0;

  async function addService(e: FormEvent) {
    e.preventDefault();
    if (!serviceId) return;
    await run(`/invoices/${id}/lines`, { method: "POST", body: JSON.stringify({ serviceId, quantity }) }, "Service added.");
    setServiceId("");
    setQuantity(1);
  }

  async function applyDiscount(e: FormEvent) {
    e.preventDefault();
    const updated = await run(`/invoices/${id}/discount`, {
      method: "POST", body: JSON.stringify({ amount: Number(discount.amount), reason: discount.reason }),
    }, "Discount saved.");
    if (updated) {
      setDiscount({ amount: "", reason: "" });
      if (updated.discountStatus === "PENDING") setNotice("Discount sent to the admin for approval. Payment can be taken once it is decided.");
    }
  }

  async function recordPayment(e: FormEvent) {
    e.preventDefault();
    const updated = await run(`/invoices/${id}/payments`, {
      method: "POST",
      body: JSON.stringify({ amount: Number(pay.amount), mode: pay.mode, reference: pay.reference, idempotencyKey: paymentKey }),
    }, "Payment recorded.");
    if (updated) {
      // Only a confirmed payment moves on to a new key; after an error the same key is reused on retry.
      setPaymentKey(newIdempotencyKey());
      setPay((p) => ({ ...p, reference: "" }));
    }
  }

  async function decide(approve: boolean) {
    await run(`/invoices/${id}/discount/decision`, { method: "POST", body: JSON.stringify({ approve }) },
      approve ? "Discount approved." : "Discount rejected.");
  }

  return (
    <div className="max-w-5xl">
      <PageHeader
        title={`Bill ${invoice.invoiceNumber}`}
        subtitle={<>{invoice.patientName} · {invoice.uhid} · {invoice.doctorName} · visit {formatDate(invoice.visitDate)}</>}
        actions={<><Badge value={invoice.status} label={invoiceStatusLabel[invoice.status]} /><Link href="/billing" className="btn-secondary">Back to billing</Link></>}
      />
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />

      <div className="grid gap-4 lg:grid-cols-3">
        <div className="space-y-4 lg:col-span-2">
          <div className="card overflow-x-auto p-0">
            <table className="w-full text-left text-sm">
              <thead className="register-head">
                <tr>
                  <th className="px-4 py-2">Description</th>
                  <th className="px-4 py-2 text-right">Qty</th>
                  <th className="px-4 py-2 text-right">Rate</th>
                  <th className="px-4 py-2 text-right">Amount</th>
                  <th className="px-2 py-2" />
                </tr>
              </thead>
              <tbody className="divide-y divide-rule">
                {invoice.lines.map((l) => (
                  <tr key={l.id}>
                    <td className="px-4 py-2">{l.description}</td>
                    <td className="px-4 py-2 text-right">{l.quantity}</td>
                    <td className="px-4 py-2 text-right">{formatINR(l.unitPrice)}</td>
                    <td className="px-4 py-2 text-right">{formatINR(l.amount)}</td>
                    <td className="px-2 py-2 text-right">
                      {editable && (
                        <button className="text-slate-400 hover:text-red-600" aria-label={`Remove ${l.description}`} disabled={busy}
                                onClick={() => run(`/invoices/${id}/lines/${l.id}`, { method: "DELETE" }, "Line removed.")}>✕</button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
              <tfoot className="border-t border-rule text-right">
                <tr><td colSpan={3} className="px-4 pt-3">Subtotal</td><td className="px-4 pt-3">{formatINR(invoice.subtotal)}</td><td /></tr>
                {invoice.discountStatus !== "NONE" && (
                  <tr className={invoice.discountStatus === "APPROVED" ? "" : "text-slate-400"}>
                    <td colSpan={3} className="px-4">
                      Discount ({discountLabel[invoice.discountStatus]}){invoice.discountReason && `: ${invoice.discountReason}`}
                    </td>
                    <td className="px-4">− {formatINR(invoice.discountAmount)}</td><td />
                  </tr>
                )}
                <tr className="font-semibold"><td colSpan={3} className="px-4">Total</td><td className="px-4">{formatINR(invoice.total)}</td><td /></tr>
                <tr><td colSpan={3} className="px-4">Paid</td><td className="px-4">{formatINR(invoice.paid)}</td><td /></tr>
                <tr className="text-base font-semibold"><td colSpan={3} className="px-4 pb-3">Balance</td><td className="px-4 pb-3">{formatINR(invoice.balance)}</td><td /></tr>
              </tfoot>
            </table>
          </div>

          {editable && (
            <form onSubmit={addService} className="card flex flex-wrap items-end gap-3">
              <Field label="Add a service" className="min-w-64 flex-1">
                <select className="input" value={serviceId} onChange={(e) => setServiceId(e.target.value)}>
                  <option value="">Select</option>
                  {services.map((s) => <option key={s.id} value={s.id}>{s.name} · {formatINR(s.price)}</option>)}
                </select>
              </Field>
              <Field label="Qty" className="w-20">
                <input type="number" className="input" min={1} max={100} value={quantity} onChange={(e) => setQuantity(Number(e.target.value))} />
              </Field>
              <button className="btn-secondary" disabled={busy || !serviceId}>Add</button>
            </form>
          )}

          {invoice.payments.length > 0 && (
            <div className="card">
              <h2 className="mb-2 text-sm font-semibold text-slate-700">Payments and receipts</h2>
              <ul className="divide-y divide-rule text-sm">
                {invoice.payments.map((p) => (
                  <li key={p.id} className="flex flex-wrap items-center justify-between gap-2 py-2">
                    <span>
                      <span className="text-xs text-slate-600">{p.receiptNumber}</span> · {formatINR(p.amount)} by {paymentModeLabel[p.mode]}
                      {p.reference && <> (ref. {p.reference})</>}
                      <span className="text-slate-500"> · {formatDateTime(p.receivedAt)} · {p.receivedByName}</span>
                    </span>
                    <span className="flex items-start gap-2">
                      <WhatsAppButton type="OPD_RECEIPT" refId={p.id} patientId={invoice.patientId} label="Send receipt" />
                      <Link href={`/print/receipt/${invoice.id}/${p.id}`} className="btn-secondary">Print receipt</Link>
                    </span>
                  </li>
                ))}
              </ul>
            </div>
          )}
        </div>

        <aside className="space-y-4">
          {pendingDiscount && me.role === "ADMIN" && (
            <div className="card border-marigold-400 bg-marigold-50 text-sm">
              <p className="mb-2 font-medium">Discount of {formatINR(invoice.discountAmount)} needs your approval</p>
              <div className="flex gap-2">
                <button className="btn-primary" disabled={busy} onClick={() => decide(true)}>Approve</button>
                <button className="btn-secondary" disabled={busy} onClick={() => decide(false)}>Reject</button>
              </div>
            </div>
          )}

          {!fullyPaid && (
            <form onSubmit={recordPayment} className="card space-y-3">
              <h2 className="text-sm font-semibold text-slate-700">Record payment</h2>
              {pendingDiscount && <p className="text-sm text-marigold-700">Waiting for the discount decision before payment.</p>}
              <fieldset disabled={pendingDiscount || busy} className="space-y-3">
                <Field label="Amount (₹)">
                  <input type="number" className="input" min={0.01} step={0.01} max={Number(invoice.balance)} required
                         value={pay.amount} onChange={(e) => setPay({ ...pay, amount: e.target.value })} />
                </Field>
                <Field label="Mode">
                  <div className="flex gap-3 text-sm">
                    {(["CASH", "UPI", "CARD"] as PaymentMode[]).map((m) => (
                      <label key={m} className="flex items-center gap-1">
                        <input type="radio" name="mode" checked={pay.mode === m} onChange={() => setPay({ ...pay, mode: m })} />
                        {paymentModeLabel[m]}
                      </label>
                    ))}
                  </div>
                </Field>
                {pay.mode !== "CASH" && (
                  <Field label={pay.mode === "UPI" ? "UPI reference (UTR)" : "Card slip / approval no."}>
                    <input className="input" maxLength={100} value={pay.reference} onChange={(e) => setPay({ ...pay, reference: e.target.value })} />
                  </Field>
                )}
                <button className="btn-primary w-full">{busy ? "Saving…" : "Record payment and issue receipt"}</button>
              </fieldset>
            </form>
          )}
          {fullyPaid && <p className="card text-sm text-emerald-700">This bill is fully paid.</p>}

          {editable && !pendingDiscount && (
            <form onSubmit={applyDiscount} className="card space-y-3">
              <h2 className="text-sm font-semibold text-slate-700">Discount</h2>
              <p className="text-xs text-slate-500">
                {me.role === "ADMIN" ? "Applies immediately." : `Up to ${formatINR(Number(invoice.subtotal) * 0.1)} (10%) applies immediately; more needs admin approval.`}
              </p>
              <Field label="Amount (₹)">
                <input type="number" className="input" min={0.01} step={0.01} max={Number(invoice.subtotal)} required
                       value={discount.amount} onChange={(e) => setDiscount({ ...discount, amount: e.target.value })} />
              </Field>
              <Field label="Reason">
                <input className="input" required maxLength={300} placeholder="e.g. Senior citizen"
                       value={discount.reason} onChange={(e) => setDiscount({ ...discount, reason: e.target.value })} />
              </Field>
              <button className="btn-secondary w-full" disabled={busy}>Apply discount</button>
            </form>
          )}
          {!editable && <p className="text-xs text-slate-500">This bill has a payment, so its lines and discount can no longer change.</p>}
        </aside>
      </div>
    </div>
  );
}
