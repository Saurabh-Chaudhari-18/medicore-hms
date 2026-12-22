"use client";

import { useParams, useRouter } from "next/navigation";
import { FormEvent, useEffect, useState } from "react";
import { ErrorBanner, Field, Loading, PageHeader } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { ageGender, formatShortDateTime } from "@/lib/format";
import type { LabOrderDetail, LabParameter } from "@/lib/types";

/** Live flag while typing, using the same rule the server applies when it saves. */
function flagOf(p: LabParameter, value: string): "LOW" | "HIGH" | "ABNORMAL" | "NORMAL" | null {
  if (!value.trim()) return null;
  if (p.refLow !== null || p.refHigh !== null) {
    const v = Number(value.replace(/,/g, ""));
    if (Number.isNaN(v)) return null;
    if (p.refLow !== null && v < Number(p.refLow)) return "LOW";
    if (p.refHigh !== null && v > Number(p.refHigh)) return "HIGH";
    return "NORMAL";
  }
  if (p.refText && p.refText.toLowerCase() !== value.trim().toLowerCase()) return "ABNORMAL";
  return "NORMAL";
}

const flagStyle: Record<string, string> = {
  LOW: "bg-sky-50 text-sky-800 ring-sky-100", HIGH: "bg-red-50 text-red-700 ring-red-100",
  ABNORMAL: "bg-red-50 text-red-700 ring-red-100", NORMAL: "bg-emerald-50 text-emerald-800 ring-emerald-100",
};
const flagText: Record<string, string> = { LOW: "Low", HIGH: "High", ABNORMAL: "Abnormal", NORMAL: "Normal" };

export default function LabEntry() {
  const { id } = useParams<{ id: string }>();
  const router = useRouter();
  const [order, setOrder] = useState<LabOrderDetail | null>(null);
  const [values, setValues] = useState<Record<string, string>>({});
  const [remarks, setRemarks] = useState<Record<string, string>>({});
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    api<LabOrderDetail>(`/lab/orders/${id}`).then((o) => {
      setOrder(o);
      const v: Record<string, string> = {};
      const r: Record<string, string> = {};
      for (const it of o.items) {
        r[it.id] = it.remarks ?? "";
        for (const res of it.results) v[`${it.id}:${res.parameterId ?? "free"}`] = res.value;
      }
      setValues(v);
      setRemarks(r);
    }).catch((err) => setError(err instanceof ApiError ? err.message : "Could not load the order"));
  }, [id]);

  async function save(complete: boolean, e?: FormEvent) {
    e?.preventDefault();
    if (!order) return;
    setBusy(true);
    setError(null);
    const items = order.items.map((it) => ({
      itemId: it.id,
      remarks: remarks[it.id] || null,
      results: it.parameters.length > 0
        ? it.parameters.map((p) => ({ parameterId: p.id, value: values[`${it.id}:${p.id}`] ?? "" }))
        : [{ parameterId: null, name: "Result", value: values[`${it.id}:free`] ?? "" }],
    }));
    try {
      const saved = await api<LabOrderDetail>(`/lab/orders/${id}/results`, { method: "POST", body: JSON.stringify({ items, complete }) });
      if (complete) router.push(`/print/lab/${saved.order.id}`);
      else { setOrder(saved); setBusy(false); }
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not save the results");
      setBusy(false);
    }
  }

  if (!order) return error ? <ErrorBanner message={error} /> : <Loading />;
  const o = order.order;

  return (
    <div className="max-w-4xl">
      <PageHeader title={`Results for ${o.patientName}`}
                  subtitle={<>{ageGender(o.age, o.gender)} · {o.uhid} · {o.orderNumber} · {o.source === "IPD" ? `ward bed ${o.bedCode}` : "OPD"} · sample {formatShortDateTime(o.collectedAt)}</>} />
      <ErrorBanner message={error} />
      <form onSubmit={(e) => save(true, e)} className="space-y-5">
        {order.items.map((it) => (
          <section key={it.id} className="card p-0">
            <h2 className="border-b border-rule px-5 py-3 font-semibold">{it.testName}</h2>
            {it.parameters.length === 0 ? (
              <div className="px-5 py-4">
                <Field label="Result"><input className="input" value={values[`${it.id}:free`] ?? ""} onChange={(e) => setValues({ ...values, [`${it.id}:free`]: e.target.value })} /></Field>
              </div>
            ) : (
              <table className="w-full text-left text-sm">
                <thead className="register-head"><tr><th className="px-5">Parameter</th><th className="px-5">Value</th><th className="px-5">Unit</th><th className="px-5">Reference</th><th className="px-5">Flag</th></tr></thead>
                <tbody className="divide-y divide-rule">
                  {it.parameters.map((p) => {
                    const k = `${it.id}:${p.id}`;
                    const f = flagOf(p, values[k] ?? "");
                    return (
                      <tr key={p.id}>
                        <td className="px-5 py-2 font-medium">{p.name}</td>
                        <td className="w-40 px-5 py-2"><input className="input py-1.5" aria-label={p.name} value={values[k] ?? ""} onChange={(e) => setValues({ ...values, [k]: e.target.value })} /></td>
                        <td className="px-5 py-2 text-slate-500">{p.unit ?? ""}</td>
                        <td className="px-5 py-2 text-slate-500">{p.refRange ?? "—"}</td>
                        <td className="px-5 py-2">{f && <span className={`rounded px-2 py-0.5 text-xs font-medium ring-1 ring-inset ${flagStyle[f]}`}>{flagText[f]}</span>}</td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            )}
            <div className="border-t border-rule px-5 py-3">
              <input className="input" placeholder="Remarks (optional)" value={remarks[it.id] ?? ""} onChange={(e) => setRemarks({ ...remarks, [it.id]: e.target.value })} />
            </div>
          </section>
        ))}
        <div className="flex gap-2">
          <button className="btn-primary" disabled={busy}>Complete and release report</button>
          <button type="button" className="btn-secondary" disabled={busy} onClick={() => save(false)}>Save draft</button>
        </div>
        <p className="text-xs text-slate-500">A released report cannot be changed. The doctor sees it at once in the patient&apos;s record.</p>
      </form>
    </div>
  );
}
