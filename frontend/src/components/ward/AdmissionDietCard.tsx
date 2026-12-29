"use client";

import { Utensils } from "lucide-react";
import { FormEvent, useCallback, useEffect, useState } from "react";
import { ErrorBanner, Field } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { istToInstant, nowLocalInput } from "@/lib/clinical";
import { formatShortDateTime } from "@/lib/format";
import type { AdmissionDiet, DietView } from "@/lib/types";
import { dietNames as names, dietOrder } from "@/lib/ward";


export function dietText(d: DietView): string {
  return d.diet === "OTHER" && d.otherDiet ? d.otherDiet : d.nameEn;
}

/** The current diet order on the admission page, its history, and (for the doctor) a new order. */
export function AdmissionDietCard({ admissionId }: { admissionId: string }) {
  const [d, setD] = useState<AdmissionDiet | null>(null);
  const [open, setOpen] = useState(false);
  const [showHistory, setShowHistory] = useState(false);
  const [form, setForm] = useState({ diet: "NORMAL", nbmFrom: nowLocalInput(), otherDiet: "", notes: "" });
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(() => { api<AdmissionDiet>(`/diet/admissions/${admissionId}`).then(setD).catch(() => setD(null)); }, [admissionId]);
  useEffect(load, [load]);
  if (!d) return null;

  async function save(e: FormEvent) {
    e.preventDefault(); setError(null);
    try {
      const x = await api<AdmissionDiet>(`/diet/admissions/${admissionId}`, { method: "POST", body: JSON.stringify({
        diet: form.diet, nbmFrom: form.diet === "NIL_BY_MOUTH" ? istToInstant(form.nbmFrom) : null,
        otherDiet: form.diet === "OTHER" ? form.otherDiet : null, notes: form.notes || null,
      }) });
      setD(x); setOpen(false); setForm({ ...form, otherDiet: "", notes: "" });
    } catch (err) { setError(err instanceof ApiError ? err.message : "Could not save the diet order"); }
  }

  const c = d.current;
  return (
    <div className="border-t border-rule pt-3">
      <p className="mb-1 flex items-center gap-1.5 text-[13px] text-slate-500"><Utensils className="h-3.5 w-3.5" aria-hidden />Diet</p>
      {c ? (
        <div className={c.diet === "NIL_BY_MOUTH" ? "rounded-md border border-red-200 bg-red-50 px-2.5 py-1.5 text-red-800" : ""}>
          <p className="font-medium">{dietText(c)} <span className="font-normal text-slate-600">/ {c.nameMr}</span></p>
          {c.nbmFrom && <p className="text-xs">From {formatShortDateTime(c.nbmFrom)}</p>}
          {c.notes && <p className="text-xs text-slate-600">{c.notes}</p>}
          <p className="text-xs text-slate-500">{c.orderedByName}, {formatShortDateTime(c.orderedAt)}</p>
        </div>
      ) : <p className="text-slate-500">No diet ordered yet.</p>}
      <div className="mt-1 flex gap-3 text-sm">
        {d.canOrder && !open && <button className="text-brand-600 hover:underline" onClick={() => setOpen(true)}>Order diet</button>}
        {d.history.length > 1 && <button className="text-brand-600 hover:underline" onClick={() => setShowHistory(!showHistory)}>{showHistory ? "Hide" : "Earlier"} orders ({d.history.length - 1})</button>}
      </div>
      {showHistory && (
        <ul className="mt-2 space-y-1 text-xs text-slate-600">
          {d.history.slice(1).map((h) => <li key={h.id}>{formatShortDateTime(h.orderedAt)}: {dietText(h)}{h.notes ? `, ${h.notes}` : ""}</li>)}
        </ul>
      )}
      {open && (
        <form onSubmit={save} className="mt-2 space-y-2">
          <ErrorBanner message={error} />
          <Field label="Diet">
            <select className="input" value={form.diet} onChange={(e) => setForm({ ...form, diet: e.target.value })}>
              {dietOrder.map((k) => <option key={k} value={k}>{names[k][0]} / {names[k][1]}</option>)}
            </select>
          </Field>
          {form.diet === "NIL_BY_MOUTH" && <Field label="Nil by mouth from"><input type="datetime-local" className="input" value={form.nbmFrom} onChange={(e) => setForm({ ...form, nbmFrom: e.target.value })} /></Field>}
          {form.diet === "OTHER" && <Field label="Which diet *"><input className="input" maxLength={100} value={form.otherDiet} onChange={(e) => setForm({ ...form, otherDiet: e.target.value })} placeholder="Semi-solid, no milk" /></Field>}
          <Field label="Notes for the kitchen"><input className="input" maxLength={300} value={form.notes} onChange={(e) => setForm({ ...form, notes: e.target.value })} /></Field>
          <div className="flex gap-2"><button className="btn-primary">Save diet order</button><button type="button" className="btn-secondary" onClick={() => setOpen(false)}>Cancel</button></div>
        </form>
      )}
    </div>
  );
}
