"use client";

import { useEffect, useState } from "react";
import { api } from "@/lib/api";
import type { ImagingOrderSummary } from "@/lib/types";
import { OrderedStudies } from "./OrderedStudies";

/** The patient's X-rays and ultrasounds, newest first, inside the patient page's side sheet. Nothing when there are none. */
export function PatientImaging({ patientId }: { patientId: string }) {
  const [orders, setOrders] = useState<ImagingOrderSummary[]>([]);
  useEffect(() => {
    api<ImagingOrderSummary[]>(`/radiology/orders?patientId=${patientId}`)
      .then((list) => setOrders([...list].sort((a, b) => b.orderedAt.localeCompare(a.orderedAt))))
      .catch(() => setOrders([]));
  }, [patientId]);
  if (orders.length === 0) return null;
  return (
    <div className="border-t border-rule pt-4">
      <p className="mb-1 text-sm font-semibold">X-ray and ultrasound</p>
      <OrderedStudies orders={orders.slice(0, 8)} />
    </div>
  );
}
