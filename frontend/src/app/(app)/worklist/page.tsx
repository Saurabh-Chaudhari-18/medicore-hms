"use client";

import { useRouter } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { Badge, Empty, ErrorBanner, Loading, PageHeader } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { ageGender, appointmentStatusLabel, formatDate, formatTime, todayIST } from "@/lib/format";
import type { Appointment, Consultation } from "@/lib/types";

export default function WorklistPage() {
  const router = useRouter();
  const [list, setList] = useState<Appointment[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [opening, setOpening] = useState<string | null>(null);

  const load = useCallback(() => {
    api<Appointment[]>("/appointments?mine=true")
      .then(setList)
      .catch((err) => setError(err instanceof ApiError ? err.message : "Could not load your worklist"));
  }, []);

  useEffect(() => {
    load();
    const timer = setInterval(load, 15000);
    return () => clearInterval(timer);
  }, [load]);

  async function open(a: Appointment) {
    setOpening(a.id);
    setError(null);
    try {
      const c = await api<Consultation>("/consultations", { method: "POST", body: JSON.stringify({ appointmentId: a.id }) });
      router.push(`/consultations/${c.id}`);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not open the consultation");
      setOpening(null);
    }
  }

  const waiting = list?.filter((a) => a.status === "WAITING").length ?? 0;
  const done = list?.filter((a) => a.status === "COMPLETED").length ?? 0;

  return (
    <div className="max-w-5xl">
      <PageHeader title="My worklist" subtitle={`Today, ${formatDate(todayIST())} · ${waiting} waiting · ${done} seen`} />
      <ErrorBanner message={error} />
      <div className="card overflow-x-auto p-0">
        {list === null ? <Loading /> : list.length === 0 ? <Empty>No patients in your queue today.</Empty> : (
          <table className="w-full text-left text-sm">
            <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase text-slate-500">
              <tr>
                <th className="px-3 py-2">Token</th>
                <th className="px-3 py-2">Patient</th>
                <th className="px-3 py-2">Visit</th>
                <th className="px-3 py-2">Note</th>
                <th className="px-3 py-2">Status</th>
                <th className="px-3 py-2 text-right" />
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {list.map((a) => {
                const canOpen = a.status === "WAITING" || a.status === "IN_CONSULTATION" || a.status === "COMPLETED";
                const label = a.status === "WAITING" ? "Start consultation" : a.status === "IN_CONSULTATION" ? "Continue" : "View";
                return (
                  <tr key={a.id} className={a.status === "CANCELLED" ? "text-slate-400" : ""}>
                    <td className="px-3 py-2 text-lg font-semibold">{a.tokenNumber ?? "—"}</td>
                    <td className="px-3 py-2">
                      <span className="font-medium">{a.patientName}</span>
                      <p className="text-xs text-slate-500">{a.uhid} · {ageGender(a.patientAge, a.patientGender)}</p>
                    </td>
                    <td className="px-3 py-2">
                      {a.visitType === "FOLLOW_UP" ? "Follow-up" : "New"}
                      <p className="text-xs text-slate-500">{a.walkIn ? "Walk-in" : `Booked ${formatTime(a.time)}`}</p>
                    </td>
                    <td className="px-3 py-2 text-slate-600">{a.notes ?? ""}</td>
                    <td className="px-3 py-2"><Badge value={a.status} label={appointmentStatusLabel[a.status]} /></td>
                    <td className="px-3 py-2 text-right">
                      {canOpen && (
                        <button className={a.status === "COMPLETED" ? "btn-secondary" : "btn-primary"}
                                disabled={opening === a.id} onClick={() => open(a)}>
                          {opening === a.id ? "Opening…" : label}
                        </button>
                      )}
                      {a.status === "BOOKED" && <span className="text-xs text-slate-500">Not checked in</span>}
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
