"use client";

import { Star } from "lucide-react";
import { useEffect, useState } from "react";
import { api } from "@/lib/api";
import type { LabTest, PrescriptionItem, RxFavourite } from "@/lib/types";
import { FavouriteEditor } from "./FavouriteEditor";

export interface FavouritePatch {
  prescription?: PrescriptionItem[];
  treatmentPlan?: string;
  labTests?: string;
  diagnosis?: string;
}

/**
 * Prescription favourites on the consultation screen: suggestions for the diagnosis typed, a list of all, and
 * "save this prescription as a favourite". Picking one adds to what is already written; replacing the medicines
 * already there needs a second, explicit yes.
 */
export function FavouritePicker({ diagnosis, prescription, treatmentPlan, labTests, onApply }: {
  diagnosis: string; prescription: PrescriptionItem[]; treatmentPlan: string; labTests: string; onApply: (patch: FavouritePatch) => void;
}) {
  const [all, setAll] = useState<RxFavourite[]>([]);
  const [suggested, setSuggested] = useState<RxFavourite[]>([]);
  const [picked, setPicked] = useState<RxFavourite | null>(null);
  const [confirmReplace, setConfirmReplace] = useState(false);
  const [fillDiagnosis, setFillDiagnosis] = useState(true);
  const [saving, setSaving] = useState(false);
  const [labs, setLabs] = useState<LabTest[]>([]);
  const [notice, setNotice] = useState<string | null>(null);

  useEffect(() => { api<RxFavourite[]>("/favourites").then(setAll).catch(() => undefined); }, []);
  useEffect(() => {
    if (diagnosis.trim().length < 3) { setSuggested([]); return; }
    const t = setTimeout(() => {
      api<RxFavourite[]>("/favourites/suggest", { method: "POST", body: JSON.stringify({ diagnosis }) }).then(setSuggested).catch(() => undefined);
    }, 300);
    return () => clearTimeout(t);
  }, [diagnosis]);

  function apply(f: RxFavourite, replace: boolean) {
    const items: PrescriptionItem[] = f.items.map((i) => ({ medicineId: i.medicineId, medicineName: i.medicineName, dose: i.dose, frequency: i.frequency, duration: i.duration, instructions: i.instructions }));
    const have = new Set(prescription.map((p) => p.medicineName.trim().toLowerCase()));
    const fresh = replace ? items : items.filter((i) => !have.has(i.medicineName.trim().toLowerCase()));
    const skipped = items.length - fresh.length;
    const tests = labTests.split("\n").map((x) => x.trim()).filter(Boolean);
    const lower = tests.map((x) => x.toLowerCase());
    for (const t of f.labTests) if (!lower.includes(t.name.toLowerCase()) && !lower.includes(t.code.toLowerCase())) tests.push(t.name);
    const advice = f.advice && !treatmentPlan.includes(f.advice) ? (treatmentPlan.trim() ? `${treatmentPlan.trim()}\n${f.advice}` : f.advice) : treatmentPlan;
    const patch: FavouritePatch = { prescription: replace ? fresh : [...prescription, ...fresh], treatmentPlan: advice, labTests: tests.join("\n") };
    if (!diagnosis.trim() && fillDiagnosis) patch.diagnosis = f.name;
    onApply(patch);
    api(`/favourites/${f.id}/used`, { method: "POST" }).catch(() => undefined);
    setNotice(`“${f.name}” ${replace ? "replaced the medicines" : `added ${fresh.length} medicine${fresh.length === 1 ? "" : "s"}`}${skipped && !replace ? ` (${skipped} already written)` : ""}. Check doses before you finalize.`);
    setPicked(null); setConfirmReplace(false);
  }

  async function startSave() {
    if (labs.length === 0) setLabs(await api<LabTest[]>("/lab/tests").catch(() => []));
    setSaving(true); setPicked(null);
  }

  const chosen = labTests.split("\n").map((x) => x.trim().toLowerCase()).filter(Boolean);
  const labIds = labs.filter((t) => chosen.includes(t.name.toLowerCase()) || chosen.includes(t.code.toLowerCase())).map((t) => t.id);

  return (
    <div className="mb-3 rounded-md border border-rule bg-paper p-2.5 text-sm">
      <div className="flex flex-wrap items-center gap-2">
        <span className="inline-flex items-center gap-1 font-medium"><Star className="h-4 w-4 text-marigold-700" aria-hidden />Favourites</span>
        {suggested.map((f) => (
          <button key={f.id} type="button" onClick={() => { setPicked(f); setConfirmReplace(false); setNotice(null); }}
                  className={`rounded-full border px-3 py-0.5 text-xs font-medium ${picked?.id === f.id ? "border-brand-600 bg-brand-600 text-white" : "border-brand-500 bg-white text-brand-700 hover:bg-brand-50"}`}>
            {f.name}
          </button>
        ))}
        <select className="input w-auto max-w-60 py-1 text-sm" aria-label="Choose a favourite" value=""
                onChange={(e) => { const f = all.find((x) => x.id === e.target.value); if (f) { setPicked(f); setConfirmReplace(false); setNotice(null); } }}>
          <option value="">{suggested.length ? "Other favourites…" : "Choose a favourite…"}</option>
          {all.map((f) => <option key={f.id} value={f.id}>{f.name}{f.mine ? "" : ` (${f.ownerName})`}</option>)}
        </select>
        <button type="button" className="ml-auto text-brand-600 hover:underline" disabled={prescription.length === 0} onClick={startSave}>Save this prescription as a favourite</button>
      </div>
      {notice && <p className="mt-2 text-emerald-800">{notice}</p>}

      {picked && (
        <div className="mt-2.5 space-y-2 rounded-md border border-rule bg-white p-3">
          <p className="font-medium">{picked.name}{!picked.mine && <span className="font-normal text-slate-500">, shared by {picked.ownerName}</span>}</p>
          <ol className="list-decimal pl-5">
            {picked.items.map((i, k) => <li key={k}><span className="font-medium">{i.medicineName}</span> {[i.dose, i.frequency, i.duration, i.instructions].filter(Boolean).join(", ")}</li>)}
          </ol>
          {picked.labTests.length > 0 && <p><span className="text-slate-500">Tests:</span> {picked.labTests.map((t) => t.name).join(", ")}</p>}
          {picked.advice && <p><span className="text-slate-500">Advice:</span> {picked.advice}</p>}
          {!diagnosis.trim() && (
            <label className="flex items-center gap-2"><input type="checkbox" checked={fillDiagnosis} onChange={(e) => setFillDiagnosis(e.target.checked)} />Also write “{picked.name}” as the diagnosis</label>
          )}
          {confirmReplace ? (
            <div className="rounded-md border border-amber-300 bg-amber-50 p-2.5">
              <p className="mb-2">Replace the {prescription.length} medicine{prescription.length === 1 ? "" : "s"} already written with this favourite&apos;s? Advice and tests are still added, not replaced.</p>
              <div className="flex gap-2">
                <button type="button" className="btn-primary" onClick={() => apply(picked, true)}>Yes, replace the medicines</button>
                <button type="button" className="btn-secondary" onClick={() => setConfirmReplace(false)}>Keep them</button>
              </div>
            </div>
          ) : (
            <div className="flex flex-wrap gap-2">
              <button type="button" className="btn-primary" onClick={() => apply(picked, false)}>{prescription.length ? "Add to the prescription" : "Fill in the prescription"}</button>
              {prescription.length > 0 && <button type="button" className="btn-secondary" onClick={() => setConfirmReplace(true)}>Replace current medicines…</button>}
              <button type="button" className="btn-secondary" onClick={() => setPicked(null)}>Close</button>
            </div>
          )}
        </div>
      )}

      {saving && (
        <div className="mt-2.5 rounded-md border border-rule bg-white p-3">
          <p className="mb-2 font-medium">Save as a favourite</p>
          <FavouriteEditor initial={{ name: diagnosis.split(/[,.]/)[0].trim().slice(0, 100), diagnosis: diagnosis.slice(0, 300), advice: treatmentPlan.slice(0, 2000), shared: false,
                             items: prescription.map((p) => ({ ...p })), labTestIds: labIds }}
                           onCancel={() => setSaving(false)}
                           onSaved={(f) => { setSaving(false); setAll([...all.filter((x) => x.id !== f.id), f]); setNotice(`Saved “${f.name}” to your favourites.`); }} />
        </div>
      )}
    </div>
  );
}
