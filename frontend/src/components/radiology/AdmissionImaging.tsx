"use client";

import { useCallback, useEffect, useState } from "react";
import { Empty, ErrorBanner, SuccessBanner } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import type { ImagingOrderResult, ImagingOrderSummary, ImagingStudy } from "@/lib/types";
import { OrderedStudies } from "./OrderedStudies";
import { StudyPicker } from "./StudyPicker";

/** The admission's imaging tab: studies ordered on the ward, charged to the inpatient bill. */
export function AdmissionImaging({ admissionId, patientId, canOrder, female }: {
  admissionId: string; patientId: string; canOrder: boolean; female: boolean;
}) {
  const [orders, setOrders] = useState<ImagingOrderSummary[] | null>(null);
  const [studies, setStudies] = useState<ImagingStudy[]>([]);
  const [picked, setPicked] = useState<string[]>([]);
  const [urgent, setUrgent] = useState(false);
  const [note, setNote] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const load = useCallback(() => {
    api<ImagingOrderSummary[]>(`/radiology/orders?admissionId=${admissionId}`).then(setOrders).catch(() => setOrders([]));
  }, [admissionId]);
  useEffect(load, [load]);
  useEffect(() => {
    if (canOrder) api<ImagingStudy[]>("/radiology/studies").then(setStudies).catch(() => undefined);
  }, [canOrder]);

  async function order() {
    setBusy(true); setError(null); setNotice(null);
    try {
      const r = await api<ImagingOrderResult>("/radiology/orders", {
        method: "POST", body: JSON.stringify({ patientId, admissionId, studyIds: picked, urgent, clinicalNote: note || null }),
      });
      setNotice(`${r.orders.map((o) => o.studyName).join(", ")} ordered. ${r.message}`);
      setPicked([]); setUrgent(false); setNote("");
      load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not order the study");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="space-y-4">
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />
      {canOrder && (
        <div className="card space-y-3">
          <h3 className="font-semibold">Order X-ray or ultrasound</h3>
          <StudyPicker studies={studies} picked={picked} onChange={setPicked} allowObstetric={female} />
          <input className="input" maxLength={500} placeholder="Clinical details (optional)" value={note} onChange={(e) => setNote(e.target.value)} aria-label="Clinical details" />
          <div className="flex flex-wrap items-center gap-3">
            <label className="flex items-center gap-2 text-sm"><input type="checkbox" checked={urgent} onChange={(e) => setUrgent(e.target.checked)} />Urgent</label>
            <button className="btn-primary" disabled={busy || picked.length === 0} onClick={order}>{busy ? "Ordering…" : "Order"}</button>
          </div>
          <p className="text-xs text-slate-500">Goes to the X-ray and sonography worklist at once and is added to the inpatient bill.</p>
        </div>
      )}
      <div className="card">
        {orders === null ? null : orders.length === 0 ? <Empty>No imaging in this admission.</Empty> : <OrderedStudies orders={orders} />}
      </div>
    </div>
  );
}
