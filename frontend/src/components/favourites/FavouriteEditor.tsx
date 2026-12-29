"use client";

import { useEffect, useState } from "react";
import { ErrorBanner, Field } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import type { LabTest, Medicine, RxFavourite, RxFavouriteItem } from "@/lib/types";

export interface FavouriteDraft {
  name: string; diagnosis: string; advice: string; shared: boolean; items: RxFavouriteItem[]; labTestIds: string[];
}

export function draftOf(f: RxFavourite): FavouriteDraft {
  return { name: f.name, diagnosis: f.diagnosis ?? "", advice: f.advice ?? "", shared: f.shared, items: f.items, labTestIds: f.labTests.map((t) => t.id) };
}

const frequencies = ["1-0-1", "1-1-1", "1-0-0", "0-0-1", "0-1-0", "1-1-1-1", "SOS", "Once a week"];

/** Create or change a favourite: same medicine format as the consultation's prescription. */
export function FavouriteEditor({ initial, id, onSaved, onCancel }: {
  initial: FavouriteDraft; id?: string; onSaved: (f: RxFavourite) => void; onCancel: () => void;
}) {
  const [d, setD] = useState<FavouriteDraft>(initial);
  const [labs, setLabs] = useState<LabTest[]>([]);
  const [q, setQ] = useState("");
  const [matches, setMatches] = useState<Medicine[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => { api<LabTest[]>("/lab/tests").then(setLabs).catch(() => undefined); }, []);
  useEffect(() => {
    if (q.trim().length < 2) { setMatches([]); return; }
    const t = setTimeout(() => api<Medicine[]>(`/medicines?q=${encodeURIComponent(q.trim())}`).then(setMatches).catch(() => undefined), 200);
    return () => clearTimeout(t);
  }, [q]);

  const setItem = (i: number, patch: Partial<RxFavouriteItem>) => setD({ ...d, items: d.items.map((x, j) => (j === i ? { ...x, ...patch } : x)) });
  const add = (name: string, medicineId: string | null) => {
    setD({ ...d, items: [...d.items, { medicineId, medicineName: name, dose: "1 tablet", frequency: "1-0-1", duration: "5 days", instructions: "After food" }] });
    setQ(""); setMatches([]);
  };

  async function save() {
    setBusy(true); setError(null);
    try {
      const f = await api<RxFavourite>(id ? `/favourites/${id}` : "/favourites", { method: id ? "PUT" : "POST", body: JSON.stringify(d) });
      onSaved(f);
    } catch (err) {
      setError(err instanceof ApiError ? (Object.values(err.fields ?? {})[0] ?? err.message) : "Could not save the favourite");
    }
    setBusy(false);
  }

  return (
    // A div, not a form: this editor also opens inside the consultation's own form. Enter does not submit either.
    <div className="space-y-4" onKeyDown={(e) => { if (e.key === "Enter" && (e.target as HTMLElement).tagName === "INPUT") e.preventDefault(); }}>
      <ErrorBanner message={error} />
      <div className="grid gap-4 sm:grid-cols-2">
        <Field label="Name *"><input className="input" maxLength={100} value={d.name} onChange={(e) => setD({ ...d, name: e.target.value })} placeholder="Viral fever" /></Field>
        <Field label="Diagnosis words" hint="Used to suggest this favourite when you type a diagnosis. Separate with commas.">
          <input className="input" maxLength={300} value={d.diagnosis} onChange={(e) => setD({ ...d, diagnosis: e.target.value })} placeholder="viral fever, pyrexia, body ache" />
        </Field>
      </div>
      <div>
        <p className="mb-1 text-sm font-medium">Medicines</p>
        <div className="space-y-2">
          {d.items.map((it, i) => (
            <div key={i} className="space-y-2 rounded-md border border-rule bg-paper p-2.5">
              <div className="flex gap-2">
                <span className="w-6 shrink-0 pt-2 text-right text-sm font-medium text-slate-500">{i + 1}.</span>
                <input className="input font-medium" aria-label="Medicine" maxLength={200} value={it.medicineName} onChange={(e) => setItem(i, { medicineName: e.target.value })} />
                <button type="button" className="px-2 text-slate-400 hover:text-red-600" aria-label="Remove medicine" onClick={() => setD({ ...d, items: d.items.filter((_, j) => j !== i) })}>✕</button>
              </div>
              <div className="grid grid-cols-2 gap-2 pl-8 sm:grid-cols-4">
                <label className="text-xs text-slate-500">Dose<input className="input mt-0.5" maxLength={50} value={it.dose ?? ""} onChange={(e) => setItem(i, { dose: e.target.value })} /></label>
                <label className="text-xs text-slate-500">Frequency<input className="input mt-0.5" list="fav-frequencies" maxLength={50} value={it.frequency ?? ""} onChange={(e) => setItem(i, { frequency: e.target.value })} /></label>
                <label className="text-xs text-slate-500">Duration<input className="input mt-0.5" maxLength={50} value={it.duration ?? ""} onChange={(e) => setItem(i, { duration: e.target.value })} /></label>
                <label className="text-xs text-slate-500">Instructions<input className="input mt-0.5" maxLength={200} value={it.instructions ?? ""} onChange={(e) => setItem(i, { instructions: e.target.value })} /></label>
              </div>
            </div>
          ))}
        </div>
        <datalist id="fav-frequencies">{frequencies.map((f) => <option key={f} value={f} />)}</datalist>
        <div className="relative mt-2">
          <input className="input" placeholder="Add medicine: type at least 2 letters" value={q} onChange={(e) => setQ(e.target.value)} />
          {q.trim().length >= 2 && (
            <ul className="absolute z-10 mt-1 max-h-64 w-full overflow-y-auto rounded-md border border-rule bg-white text-sm">
              {matches.map((m) => <li key={m.id}><button type="button" className="block w-full px-3 py-2 text-left hover:bg-brand-50" onClick={() => add(m.displayName, m.id)}>{m.displayName}</button></li>)}
              <li><button type="button" className="block w-full px-3 py-2 text-left font-medium text-brand-600 hover:bg-brand-50" onClick={() => add(q.trim(), null)}>Add “{q.trim()}” as typed</button></li>
            </ul>
          )}
        </div>
      </div>
      <Field label="Advice"><textarea className="input min-h-20" maxLength={2000} value={d.advice} onChange={(e) => setD({ ...d, advice: e.target.value })} /></Field>
      <Field label="Lab tests">
        <div className="flex flex-wrap gap-1.5">
          {labs.map((t) => {
            const on = d.labTestIds.includes(t.id);
            return (
              <button key={t.id} type="button" onClick={() => setD({ ...d, labTestIds: on ? d.labTestIds.filter((x) => x !== t.id) : [...d.labTestIds, t.id] })}
                      className={`rounded-full border px-3 py-1 text-xs font-medium ${on ? "border-brand-600 bg-brand-600 text-white" : "border-rule bg-white hover:bg-brand-50"}`}>
                {t.code === "CBC" ? "CBC" : t.name}
              </button>
            );
          })}
        </div>
      </Field>
      <label className="flex items-start gap-2 text-sm">
        <input type="checkbox" className="mt-1" checked={d.shared} onChange={(e) => setD({ ...d, shared: e.target.checked })} />
        <span>Share with the hospital&apos;s doctors<span className="block text-xs text-slate-500">They can use and copy it; only you can change it.</span></span>
      </label>
      <div className="flex gap-2">
        <button type="button" className="btn-primary" disabled={busy} onClick={save}>{busy ? "Saving…" : id ? "Save changes" : "Save favourite"}</button>
        <button type="button" className="btn-secondary" onClick={onCancel}>Cancel</button>
      </div>
    </div>
  );
}
