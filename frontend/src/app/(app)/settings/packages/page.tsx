"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import { Empty, ErrorBanner, Field, Loading, PageHeader } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { money, payerLabel, payerShort } from "@/lib/money";
import type { PayerType, SchemePackage } from "@/lib/types";

type Scheme = Exclude<PayerType, "SELF">;
const schemes: Scheme[] = ["MJPJAY", "PMJAY", "INSURANCE", "CORPORATE"];
interface Form { scheme: Scheme; code: string; name: string; speciality: string; amount: string; active: boolean }
const blank: Form = { scheme: "MJPJAY", code: "", name: "", speciality: "", amount: "", active: true };

export default function PackagesPage() {
  const [scheme, setScheme] = useState<Scheme>("MJPJAY");
  const [list, setList] = useState<SchemePackage[] | null>(null);
  const [form, setForm] = useState<Form>(blank);
  const [editing, setEditing] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(() => {
    api<SchemePackage[]>(`/claims/packages?scheme=${scheme}&all=true`).then(setList).catch(() => setError("Could not load the packages"));
  }, [scheme]);
  useEffect(load, [load]);

  async function save(e: FormEvent) {
    e.preventDefault();
    setError(null);
    const body = { ...form, amount: Number(form.amount), speciality: form.speciality || null };
    try {
      await api(editing ? `/claims/packages/${editing}` : "/claims/packages", { method: editing ? "PUT" : "POST", body: JSON.stringify(body) });
      setForm({ ...blank, scheme });
      setEditing(null);
      load();
    } catch (err) {
      setError(err instanceof ApiError ? (Object.values(err.fields ?? {})[0] ?? err.message) : "Could not save");
    }
  }

  const samples = (list ?? []).some((p) => p.sample);
  return (
    <div className="max-w-5xl">
      <PageHeader title="Scheme and TPA packages"
                  subtitle="The hospital's own list of package rates, used when a claim is prepared. Keep it in line with the scheme's current rate list." />
      <ErrorBanner message={error} />
      <div className="mb-4 flex flex-wrap gap-1.5" role="group" aria-label="Scheme">
        {schemes.map((s) => (
          <button key={s} type="button" aria-pressed={scheme === s} onClick={() => { setScheme(s); setForm({ ...blank, scheme: s }); setEditing(null); }}
                  className={`rounded-full border px-3 py-1 text-sm ${scheme === s ? "border-ink bg-ink text-white" : "border-rule bg-white hover:border-ink-300"}`}>
            {payerLabel[s]}
          </button>
        ))}
      </div>
      {samples && (
        <p className="mb-4 rounded-md border border-marigold-100 bg-marigold-50 px-4 py-2.5 text-sm text-marigold-700">
          Rows marked <b>sample rate</b> are demo figures, not official scheme rates. Replace them with the rates on your empanelment
          letter or the scheme&apos;s current package list; saving a row marks it as yours.
        </p>
      )}

      <form onSubmit={save} className="card mb-5 grid gap-3 sm:grid-cols-[110px_1fr_200px_130px_auto] sm:items-end">
        <Field label="Code"><input className="input" required maxLength={20} value={form.code} onChange={(e) => setForm({ ...form, code: e.target.value })} /></Field>
        <Field label="Package name"><input className="input" required maxLength={200} value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} /></Field>
        <Field label="Speciality"><input className="input" maxLength={100} value={form.speciality} onChange={(e) => setForm({ ...form, speciality: e.target.value })} /></Field>
        <Field label="Amount (₹)"><input className="input" required inputMode="decimal" value={form.amount} onChange={(e) => setForm({ ...form, amount: e.target.value.replace(/[^\d.]/g, "") })} /></Field>
        <div className="flex gap-2">
          {editing && (
            <label className="flex items-center gap-1.5 text-sm"><input type="checkbox" checked={form.active} onChange={(e) => setForm({ ...form, active: e.target.checked })} />In use</label>
          )}
          <button className="btn-primary">{editing ? "Save package" : `Add ${payerShort[scheme]} package`}</button>
          {editing && <button type="button" className="btn-secondary" onClick={() => { setEditing(null); setForm({ ...blank, scheme }); }}>Cancel</button>}
        </div>
      </form>

      <div className="card overflow-x-auto p-0">
        {list === null ? <Loading /> : list.length === 0 ? <Empty>No packages for {payerLabel[scheme]} yet.</Empty> : (
          <table className="w-full text-left text-sm">
            <thead className="register-head"><tr><th className="px-4">Code</th><th className="px-4">Package</th><th className="px-4">Speciality</th><th className="px-4 text-right">Amount</th><th className="px-4" /></tr></thead>
            <tbody className="divide-y divide-rule">
              {list.map((p) => (
                <tr key={p.id} className={p.active ? "" : "text-slate-400"}>
                  <td className="px-4 py-2.5 font-medium">{p.code}</td>
                  <td className="px-4 py-2.5">{p.name}{p.sample && <span className="ml-2 rounded bg-marigold-50 px-1.5 py-0.5 text-xs text-marigold-700">sample rate</span>}{!p.active && " (not in use)"}</td>
                  <td className="px-4 py-2.5 text-slate-600">{p.speciality ?? "—"}</td>
                  <td className="px-4 py-2.5 text-right tabular-nums">{money(p.amount)}</td>
                  <td className="px-4 py-2.5 text-right">
                    <button className="btn-secondary" onClick={() => { setEditing(p.id); setForm({ scheme: p.scheme, code: p.code, name: p.name, speciality: p.speciality ?? "", amount: String(p.amount), active: p.active }); window.scrollTo({ top: 0, behavior: "smooth" }); }}>Edit</button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>
    </div>
  );
}
