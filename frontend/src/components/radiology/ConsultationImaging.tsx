"use client";

import { ScanLine } from "lucide-react";
import { useCallback, useEffect, useState } from "react";
import { ErrorBanner, SuccessBanner } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import type { ImagingOrderResult, ImagingOrderSummary, ImagingStudy } from "@/lib/types";
import { OrderedStudies } from "./OrderedStudies";
import { StudyPicker } from "./StudyPicker";

/**
 * Imaging from the consultation screen. Ordered at once (the patient can go to X-ray while the visit goes on) and
 * billed on the visit's OPD bill: added to it if the cashier has made it, otherwise put on it when it is made.
 */
export function ConsultationImaging({ consultationId, patientId, canOrder, female }: {
  consultationId: string; patientId: string; canOrder: boolean; female: boolean;
}) {
  const [orders, setOrders] = useState<ImagingOrderSummary[]>([]);
  const [studies, setStudies] = useState<ImagingStudy[]>([]);
  const [picked, setPicked] = useState<string[]>([]);
  const [note, setNote] = useState("");
  const [urgent, setUrgent] = useState(false);
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const load = useCallback(() => {
    api<ImagingOrderSummary[]>(`/radiology/orders?consultationId=${consultationId}`).then(setOrders).catch(() => undefined);
  }, [consultationId]);
  useEffect(load, [load]);
  useEffect(() => {
    if (canOrder) api<ImagingStudy[]>("/radiology/studies").then(setStudies).catch(() => undefined);
  }, [canOrder]);

  async function order() {
    setBusy(true); setError(null); setNotice(null);
    try {
      const r = await api<ImagingOrderResult>("/radiology/orders", {
        method: "POST",
        body: JSON.stringify({ patientId, consultationId, studyIds: picked, clinicalNote: note || null, urgent }),
      });
      setNotice(`${r.orders.map((o) => o.studyName).join(", ")} ordered. ${r.message}${r.orders.some((o) => o.obstetric) ? " Reception fills in Form F with her before the scan." : ""}`);
      setPicked([]); setNote(""); setUrgent(false); setOpen(false);
      load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not order the study");
    } finally {
      setBusy(false);
    }
  }

  if (!canOrder && orders.length === 0) return null;
  return (
    <div className="card">
      <div className="mb-2 flex flex-wrap items-center justify-between gap-2">
        <h2 className="text-base font-semibold">X-ray and ultrasound</h2>
        {canOrder && !open && (
          <button type="button" className="btn-secondary py-1.5" onClick={() => setOpen(true)}><ScanLine className="h-4 w-4" aria-hidden />Order imaging</button>
        )}
      </div>
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />
      {orders.length > 0 && <OrderedStudies orders={orders} />}
      {orders.length === 0 && !open && <p className="text-sm text-slate-500">No imaging ordered in this visit.</p>}
      {open && (
        <div className="mt-2 space-y-3 border-t border-rule pt-3">
          <StudyPicker studies={studies} picked={picked} onChange={setPicked} allowObstetric={female} />
          <input className="input" maxLength={500} placeholder="Clinical details for the X-ray or sonography room (optional)"
                 value={note} onChange={(e) => setNote(e.target.value)} aria-label="Clinical details" />
          <div className="flex flex-wrap items-center gap-3">
            <label className="flex items-center gap-2 text-sm"><input type="checkbox" checked={urgent} onChange={(e) => setUrgent(e.target.checked)} />Urgent</label>
            <button type="button" className="btn-primary" disabled={busy || picked.length === 0} onClick={order}>
              {busy ? "Ordering…" : picked.length > 1 ? `Order ${picked.length} studies` : "Order study"}
            </button>
            <button type="button" className="btn-secondary" onClick={() => { setOpen(false); setPicked([]); }}>Cancel</button>
          </div>
          <p className="text-xs text-slate-500">Goes to the X-ray and sonography worklist at once and on this visit&apos;s OPD bill.</p>
        </div>
      )}
    </div>
  );
}
