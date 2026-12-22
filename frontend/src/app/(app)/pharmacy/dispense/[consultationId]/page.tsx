"use client";

import { TriangleAlert } from "lucide-react";
import Link from "next/link";
import { useParams, useRouter } from "next/navigation";
import { FormEvent, useEffect, useState } from "react";
import { ErrorBanner, Field, Loading, PageHeader } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { formatINR, newIdempotencyKey } from "@/lib/format";
import type { DispenseProposal, PharmacySale } from "@/lib/types";

export default function DispensePage() {
  const { consultationId } = useParams<{ consultationId: string }>();
  const router = useRouter();
  const [p, setP] = useState<DispenseProposal | null>(null);
  const [qty, setQty] = useState<Record<number, string>>({});
  const [mode, setMode] = useState("UPI");
  const [reference, setReference] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [key] = useState(newIdempotencyKey);

  useEffect(() => {
    api<DispenseProposal>(`/pharmacy/prescriptions/${consultationId}`).then((d) => {
      setP(d);
      const q: Record<number, string> = {};
      d.lines.forEach((l, i) => { if (l.medicineId) q[i] = String(Math.min(l.suggestedQuantity ?? 1, l.available)); });
      setQty(q);
    }).catch((err) => setError(err instanceof ApiError ? err.message : "Could not load the prescription"));
  }, [consultationId]);

  if (!p) return error ? <ErrorBanner message={error} /> : <Loading />;

  const lines = p.lines.map((l, i) => ({ ...l, i, q: Number(qty[i] ?? 0) }));
  const total = lines.reduce((s, l) => s + (l.unitPrice ? Number(l.unitPrice) * l.q : 0), 0);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      const sale = await api<PharmacySale>("/pharmacy/sales", { method: "POST", body: JSON.stringify({
        consultationId, paymentMode: mode, paymentReference: reference || null, idempotencyKey: key,
        lines: lines.filter((l) => l.medicineId && l.q > 0).map((l) => ({ medicineId: l.medicineId, quantity: l.q })),
      }) });
      router.push(`/print/pharmacy/${sale.id}`);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not complete the sale");
      setBusy(false);
    }
  }

  return (
    <div className="max-w-4xl">
      <PageHeader title={`Dispense for ${p.patientName}`} subtitle={<>{p.uhid} · prescribed by {p.doctorName}</>} />
      {p.existingSaleId && (
        <p className="mb-4 rounded-md border border-marigold-400 bg-marigold-50 px-4 py-2.5 text-sm text-marigold-700">
          This prescription was already dispensed once. <Link href={`/print/pharmacy/${p.existingSaleId}`} className="underline">See that bill</Link> before giving more.
        </p>
      )}
      {p.allergies && (
        <p className="mb-4 flex items-center gap-2 rounded-md border border-red-200 bg-red-50 px-4 py-2.5 text-sm text-red-800">
          <TriangleAlert className="h-4 w-4" aria-hidden /><span><b>Allergies:</b> {p.allergies}</span>
        </p>
      )}
      <ErrorBanner message={error} />
      <form onSubmit={submit} className="space-y-5">
        <div className="card overflow-x-auto p-0">
          <table className="w-full text-left text-sm">
            <thead className="register-head"><tr><th className="px-4">Prescribed</th><th className="px-4">How to take</th><th className="px-4 text-right">In stock</th><th className="px-4">Give</th><th className="px-4 text-right">Amount</th></tr></thead>
            <tbody className="divide-y divide-rule">
              {lines.map((l) => (
                <tr key={l.i}>
                  <td className="px-4 py-2.5 font-medium">{l.prescribed}</td>
                  <td className="px-4 py-2.5 text-slate-600">{[l.dose, l.frequency, l.duration, l.instructions].filter(Boolean).join(", ")}</td>
                  {l.medicineId ? (
                    <>
                      <td className={`px-4 py-2.5 text-right tabular-nums ${l.available < (l.suggestedQuantity ?? 1) ? "text-red-700" : ""}`}>{l.available}</td>
                      <td className="w-28 px-4 py-2.5">
                        <input className="input py-1.5" inputMode="numeric" aria-label={`Quantity of ${l.prescribed}`} value={qty[l.i] ?? ""}
                               onChange={(e) => setQty({ ...qty, [l.i]: e.target.value.replace(/\D/g, "") })} />
                        {l.suggestedQuantity !== null && <span className="mt-0.5 block text-[11px] text-slate-500">Course: {l.suggestedQuantity}</span>}
                      </td>
                      <td className="px-4 py-2.5 text-right tabular-nums">{l.unitPrice ? formatINR(Number(l.unitPrice) * l.q) : "—"}</td>
                    </>
                  ) : (
                    <td colSpan={3} className="px-4 py-2.5 text-slate-500">Not stocked here. The patient buys it outside.</td>
                  )}
                </tr>
              ))}
            </tbody>
            <tfoot><tr className="border-t border-rule font-semibold"><td colSpan={4} className="px-4 py-2.5">Total</td><td className="px-4 py-2.5 text-right tabular-nums">{formatINR(total)}</td></tr></tfoot>
          </table>
        </div>
        <div className="card flex flex-wrap items-end gap-3">
          <Field label="Paid by" className="w-36">
            <select className="input" value={mode} onChange={(e) => setMode(e.target.value)}><option value="UPI">UPI</option><option value="CASH">Cash</option><option value="CARD">Card</option></select>
          </Field>
          <Field label="Reference" className="min-w-48 flex-1"><input className="input" value={reference} onChange={(e) => setReference(e.target.value)} /></Field>
          <button className="btn-primary" disabled={busy || total <= 0}>{busy ? "Saving…" : `Collect ${formatINR(total)} and print bill`}</button>
        </div>
        <p className="text-xs text-slate-500">Stock is taken from the batch that expires first.</p>
      </form>
    </div>
  );
}
