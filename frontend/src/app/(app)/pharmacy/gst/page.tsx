"use client";

import { Search } from "lucide-react";
import { useCallback, useEffect, useMemo, useState } from "react";
import { Empty, ErrorBanner, Loading, PageHeader, SuccessBanner } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import type { MedicineTaxRate } from "@/lib/types";

const RATES = [0, 5, 12, 18];

export default function MedicineGstPage() {
  const [list, setList] = useState<MedicineTaxRate[] | null>(null);
  const [q, setQ] = useState("");
  const [edits, setEdits] = useState<Record<string, { hsnCode: string; gstRate: number }>>({});
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const load = useCallback(() => {
    api<MedicineTaxRate[]>("/pharmacy/tax-rates").then(setList).catch(() => setError("Could not load the medicines"));
  }, []);
  useEffect(load, [load]);

  const shown = useMemo(() => (list ?? []).filter((m) => m.name.toLowerCase().includes(q.trim().toLowerCase())), [list, q]);
  const samples = (list ?? []).filter((m) => m.sample).length;

  async function save(m: MedicineTaxRate, e: { hsnCode: string; gstRate: number }) {
    setError(null);
    try {
      const saved = await api<MedicineTaxRate>(`/pharmacy/tax-rates/${m.medicineId}`, { method: "PUT", body: JSON.stringify(e) });
      setList((l) => l?.map((x) => (x.medicineId === saved.medicineId ? saved : x)) ?? null);
      setEdits((x) => { const n = { ...x }; delete n[m.medicineId]; return n; });
      setNotice(`${saved.name}: HSN ${saved.hsnCode ?? "—"}, GST ${Number(saved.gstRate)}%. Bills from now on use this rate.`);
    } catch (err) {
      setError(err instanceof ApiError ? (Object.values(err.fields ?? {})[0] ?? err.message) : "Could not save");
    }
  }

  return (
    <div className="max-w-4xl">
      <PageHeader title="Medicine GST rates" subtitle="HSN code and GST rate for each medicine. Counter bills work the tax backwards from the MRP." />
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />
      {samples > 0 && (
        <p className="mb-4 rounded-md border border-marigold-100 bg-marigold-50 px-4 py-2.5 text-sm text-marigold-700">
          {samples} medicines still carry the demo&apos;s <b>sample</b> HSN code and rate. Ask the hospital&apos;s accountant to confirm each one;
          most medicines have been at 5% since 22-09-2025. Saving a row marks it as confirmed.
        </p>
      )}
      <label className="relative mb-4 block max-w-md">
        <Search className="pointer-events-none absolute left-3 top-2.5 h-4 w-4 text-slate-400" aria-hidden />
        <input className="input pl-9" placeholder="Find a medicine" value={q} onChange={(e) => setQ(e.target.value)} />
      </label>
      <div className="card overflow-x-auto p-0">
        {list === null ? <Loading /> : shown.length === 0 ? <Empty>No medicine matches.</Empty> : (
          <table className="w-full text-left text-sm">
            <thead className="register-head"><tr><th className="px-4">Medicine</th><th className="px-4">HSN code</th><th className="px-4">GST rate</th><th className="px-4" /></tr></thead>
            <tbody className="divide-y divide-rule">
              {shown.map((m) => {
                const e = edits[m.medicineId] ?? { hsnCode: m.hsnCode ?? "", gstRate: Number(m.gstRate) };
                const changed = Boolean(edits[m.medicineId]);
                return (
                  <tr key={m.medicineId}>
                    <td className="px-4 py-2">{m.name}{m.sample && <span className="ml-2 rounded bg-marigold-50 px-1.5 py-0.5 text-xs text-marigold-700">sample</span>}</td>
                    <td className="px-4 py-2">
                      <input className="input w-32 font-mono" inputMode="numeric" maxLength={8} aria-label={`HSN code for ${m.name}`} value={e.hsnCode}
                             onChange={(ev) => setEdits({ ...edits, [m.medicineId]: { ...e, hsnCode: ev.target.value.replace(/\D/g, "") } })} />
                    </td>
                    <td className="px-4 py-2">
                      <select className="input w-24" aria-label={`GST rate for ${m.name}`} value={e.gstRate}
                              onChange={(ev) => setEdits({ ...edits, [m.medicineId]: { ...e, gstRate: Number(ev.target.value) } })}>
                        {RATES.map((r) => <option key={r} value={r}>{r}%</option>)}
                      </select>
                    </td>
                    <td className="px-4 py-2 text-right">
                      <button className={changed ? "btn-primary" : "btn-secondary"} onClick={() => save(m, e)}
                              disabled={!changed && !m.sample}>{changed ? "Save" : m.sample ? "Confirm" : "Saved"}</button>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        )}
      </div>
    </div>
  );
}
