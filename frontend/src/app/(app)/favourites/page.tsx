"use client";

import { Copy, Plus, Share2 } from "lucide-react";
import { useCallback, useEffect, useState } from "react";
import { Empty, ErrorBanner, Loading, PageHeader, SuccessBanner } from "@/components/ui";
import { draftOf, FavouriteEditor } from "@/components/favourites/FavouriteEditor";
import { api } from "@/lib/api";
import { messageOf } from "@/lib/clinical";
import type { RxFavourite } from "@/lib/types";

/** The doctor's prescription favourites and the ones colleagues share. Doctors only. */
export default function FavouritesPage() {
  const [list, setList] = useState<RxFavourite[] | null>(null);
  const [editing, setEditing] = useState<RxFavourite | "new" | null>(null);
  const [q, setQ] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [confirm, setConfirm] = useState<string | null>(null);

  const load = useCallback(() => { api<RxFavourite[]>("/favourites").then(setList).catch((err) => setError(messageOf(err, "Could not load favourites"))); }, []);
  useEffect(load, [load]);

  async function act(path: string, method: string, done: string) {
    setError(null); setNotice(null);
    try { await api(path, { method }); setNotice(done); load(); } catch (err) { setError(messageOf(err, "Could not do that")); }
  }

  if (!list) return error ? <ErrorBanner message={error} /> : <Loading />;
  const text = q.trim().toLowerCase();
  const match = (f: RxFavourite) => !text || f.name.toLowerCase().includes(text) || (f.diagnosis ?? "").toLowerCase().includes(text);
  const mine = list.filter((f) => f.mine && match(f));
  const shared = list.filter((f) => !f.mine && match(f));

  return (
    <div>
      <PageHeader title="Prescription favourites" subtitle="Saved prescriptions for common conditions. Pick one on the consultation screen to fill in the prescription."
                  actions={!editing && <button className="btn-primary" onClick={() => setEditing("new")}><Plus className="h-4 w-4" aria-hidden />New favourite</button>} />
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />
      {editing && (
        <div className="card mb-6">
          <h2 className="mb-3 text-base font-semibold">{editing === "new" ? "New favourite" : `Change “${editing.name}”`}</h2>
          <FavouriteEditor id={editing === "new" ? undefined : editing.id}
                           initial={editing === "new" ? { name: "", diagnosis: "", advice: "", shared: false, items: [], labTestIds: [] } : draftOf(editing)}
                           onCancel={() => setEditing(null)} onSaved={(f) => { setEditing(null); setNotice(`Saved “${f.name}”.`); load(); }} />
        </div>
      )}
      <input className="input mb-5 max-w-md" placeholder="Find by name or diagnosis" value={q} onChange={(e) => setQ(e.target.value)} />
      <h2 className="mb-2 text-base font-semibold">Mine ({mine.length})</h2>
      {mine.length === 0 ? <div className="card mb-6"><Empty>No favourites yet. Save one here or from a consultation.</Empty></div> : (
        <div className="mb-8 grid gap-3 lg:grid-cols-2">
          {mine.map((f) => (
            <Card key={f.id} f={f}>
              <button className="text-brand-600 hover:underline" onClick={() => setEditing(f)}>Change</button>
              {confirm === f.id ? (
                <span className="inline-flex items-center gap-2">Remove it?
                  <button className="font-medium text-red-700 hover:underline" onClick={() => { setConfirm(null); act(`/favourites/${f.id}`, "DELETE", `Removed “${f.name}”.`); }}>Yes, remove</button>
                  <button className="text-slate-600 hover:underline" onClick={() => setConfirm(null)}>No</button></span>
              ) : <button className="text-slate-600 hover:underline" onClick={() => setConfirm(f.id)}>Remove</button>}
            </Card>
          ))}
        </div>
      )}
      <h2 className="mb-2 text-base font-semibold">Shared by colleagues ({shared.length})</h2>
      {shared.length === 0 ? <div className="card"><Empty>No colleague has shared a favourite yet.</Empty></div> : (
        <div className="grid gap-3 lg:grid-cols-2">
          {shared.map((f) => (
            <Card key={f.id} f={f}>
              <button className="inline-flex items-center gap-1 text-brand-600 hover:underline" onClick={() => act(`/favourites/${f.id}/copy`, "POST", `Copied “${f.name}” to your favourites.`)}>
                <Copy className="h-3.5 w-3.5" aria-hidden />Copy to mine
              </button>
            </Card>
          ))}
        </div>
      )}
    </div>
  );
}

function Card({ f, children }: { f: RxFavourite; children: React.ReactNode }) {
  return (
    <section className="card space-y-2 text-sm">
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <h3 className="font-semibold">{f.name}</h3>
        <span className="text-xs text-slate-500">
          {f.shared && <span className="mr-2 inline-flex items-center gap-1"><Share2 className="h-3 w-3" aria-hidden />Shared</span>}
          {!f.mine && f.ownerName}
        </span>
      </div>
      {f.diagnosis && <p className="text-xs text-slate-500">For: {f.diagnosis}</p>}
      <ol className="list-decimal space-y-0.5 pl-5">
        {f.items.map((i, k) => <li key={k}><span className="font-medium">{i.medicineName}</span> {[i.dose, i.frequency, i.duration, i.instructions].filter(Boolean).join(", ")}</li>)}
      </ol>
      {f.labTests.length > 0 && <p><span className="text-slate-500">Tests:</span> {f.labTests.map((t) => (t.code === "CBC" ? "CBC" : t.name)).join(", ")}</p>}
      {f.advice && <p className="text-slate-700"><span className="text-slate-500">Advice:</span> {f.advice}</p>}
      <div className="flex flex-wrap gap-4 border-t border-rule pt-2">{children}</div>
    </section>
  );
}
