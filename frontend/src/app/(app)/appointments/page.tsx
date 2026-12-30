"use client";

import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { OnlineBookingsPanel } from "@/components/OnlineBookingsPanel";
import { WhatsAppButton } from "@/components/WhatsAppButton";
import { Stamp } from "@/components/Stamp";
import { Badge, Empty, ErrorBanner, LinkButton, Loading, PageHeader, SuccessBanner, Token } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { ageGender, appointmentStatusLabel, formatDate, formatTime, todayIST } from "@/lib/format";
import type { Appointment, Doctor } from "@/lib/types";

export default function AppointmentsPage() {
  const [date, setDate] = useState(todayIST());
  const [doctorId, setDoctorId] = useState("");
  const [doctors, setDoctors] = useState<Doctor[]>([]);
  const [list, setList] = useState<Appointment[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [rescheduling, setRescheduling] = useState<{ id: string; date: string; time: string } | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [cancelling, setCancelling] = useState<{ id: string; reason: string } | null>(null);

  useEffect(() => {
    // Arriving from "New appointment": show that day and the token that was issued.
    const query = new URLSearchParams(window.location.search);
    const wanted = query.get("date");
    if (wanted && /^\d{4}-\d{2}-\d{2}$/.test(wanted)) setDate(wanted);
    if (query.has("created")) {
      const token = query.get("created");
      if (query.has("online")) setNotice(`Online booking checked in. Token number ${token}.`);
      else setNotice(token ? `Walk-in added. Token number ${token}.` : "Appointment booked.");
    }
  }, []);

  const load = useCallback(() => {
    const params = new URLSearchParams({ date });
    if (doctorId) params.set("doctorId", doctorId);
    api<Appointment[]>(`/appointments?${params}`).then(setList).catch(() => setError("Could not load appointments"));
  }, [date, doctorId]);

  useEffect(() => {
    api<Doctor[]>("/doctors").then((d) => setDoctors(d.filter((x) => x.active))).catch(() => undefined);
  }, []);

  useEffect(() => {
    setList(null);
    load();
    // Keep the queue fresh while it is open at the reception desk.
    const timer = setInterval(load, 20000);
    return () => clearInterval(timer);
  }, [load]);

  async function act(path: string, body?: unknown) {
    setError(null);
    try {
      await api(path, { method: "POST", body: body === undefined ? undefined : JSON.stringify(body) });
      setRescheduling(null);
      load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Something went wrong");
    }
  }

  async function confirmCancel() {
    if (!cancelling) return;
    await act(`/appointments/${cancelling.id}/cancel`, { reason: cancelling.reason });
    setCancelling(null);
  }

  const isToday = date === todayIST();
  const waiting = list?.filter((a) => a.status === "WAITING").length ?? 0;

  return (
    <div>
      <PageHeader
        title="Appointments & queue"
        subtitle={isToday ? <>Today, {formatDate(date)}. <span className="font-semibold text-ink">{waiting} waiting</span></> : formatDate(date)}
        actions={<LinkButton href="/appointments/new" primary>New appointment or walk-in</LinkButton>}
      />
      <div className="mb-4 flex flex-wrap gap-3">
        <input type="date" className="input w-44" value={date} onChange={(e) => setDate(e.target.value)} />
        <select className="input w-64" value={doctorId} onChange={(e) => setDoctorId(e.target.value)}>
          <option value="">All doctors</option>
          {doctors.map((d) => <option key={d.id} value={d.id}>{d.fullName} · {d.departmentName}</option>)}
        </select>
        {!isToday && <button className="btn-secondary" onClick={() => setDate(todayIST())}>Today</button>}
      </div>
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />
      <OnlineBookingsPanel date={date} doctorId={doctorId} isToday={isToday}
                           onCheckedIn={(message) => { setNotice(message); load(); }} />

      <div className="card overflow-x-auto p-0">
        {list === null ? <Loading /> : list.length === 0 ? <Empty>No appointments for this day.</Empty> : (
          <table className="w-full text-left text-sm">
            <thead className="register-head">
              <tr>
                <th className="px-3 py-2">Token</th>
                <th className="px-3 py-2">Time</th>
                <th className="px-3 py-2">Patient</th>
                <th className="px-3 py-2">Doctor</th>
                <th className="px-3 py-2">Visit</th>
                <th className="px-3 py-2">Status</th>
                <th className="px-3 py-2 text-right">Actions</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-rule">
              {list.map((a) => (
                <tr key={a.id} className={a.status === "CANCELLED" ? "text-slate-500" : a.status === "IN_CONSULTATION" ? "bg-brand-50/70" : ""}>
                  <td className="px-3 py-2"><Token value={a.tokenNumber} /></td>
                  <td className="px-3 py-2">
                    {a.walkIn ? "Walk-in" : formatTime(a.time)}
                    {a.notes?.startsWith("Online booking") && (
                      <p className="mt-0.5 text-xs text-brand-600" title={a.notes}>Booked online</p>
                    )}
                  </td>
                  <td className="px-3 py-2">
                    <Link href={`/patients/${a.patientId}`} className="link">{a.patientName}</Link>
                    <p className="text-xs text-slate-600">{ageGender(a.patientAge, a.patientGender)}, {a.uhid}</p>
                  </td>
                  <td className="px-3 py-2">{a.doctorName}<p className="text-xs text-slate-600">{a.departmentName}</p></td>
                  <td className="px-3 py-2">{a.visitType === "FOLLOW_UP" ? "Follow-up" : "New"}</td>
                  <td className="px-3 py-2">
                    {a.status === "COMPLETED"
                      ? <Stamp name={a.doctorName} note={appointmentStatusLabel[a.status]} title={`Seen by ${a.doctorName}`}
                               classic={<Badge value={a.status} label={appointmentStatusLabel[a.status]} />} />
                      : <Badge value={a.status} label={appointmentStatusLabel[a.status]} />}
                    {a.cancelReason && <p className="mt-1 text-xs">{a.cancelReason}</p>}
                  </td>
                  <td className="px-3 py-2">
                    {cancelling?.id === a.id ? (
                      <div className="flex flex-wrap justify-end gap-2">
                        <input className="input w-48" autoFocus placeholder="Reason (optional)" maxLength={300}
                               value={cancelling.reason} onChange={(e) => setCancelling({ ...cancelling, reason: e.target.value })} />
                        <button className="btn-primary" onClick={confirmCancel}>Cancel visit</button>
                        <button className="btn-secondary" onClick={() => setCancelling(null)}>Back</button>
                      </div>
                    ) : rescheduling?.id === a.id ? (
                      <div className="flex flex-wrap justify-end gap-2">
                        <input type="date" className="input w-40" min={todayIST()} value={rescheduling.date}
                               onChange={(e) => setRescheduling({ ...rescheduling, date: e.target.value })} />
                        <input type="time" className="input w-28" value={rescheduling.time}
                               onChange={(e) => setRescheduling({ ...rescheduling, time: e.target.value })} />
                        <button className="btn-primary" onClick={() => act(`/appointments/${a.id}/reschedule`,
                          { date: rescheduling.date, time: rescheduling.time || null })}>Save</button>
                        <button className="btn-secondary" onClick={() => setRescheduling(null)}>Back</button>
                      </div>
                    ) : (
                      <div className="flex flex-wrap justify-end gap-2">
                        {a.status === "BOOKED" && isToday && (
                          <button className="btn-primary" onClick={() => act(`/appointments/${a.id}/check-in`)}>Check in</button>
                        )}
                        {a.status === "BOOKED" && (
                          <button className="btn-secondary"
                                  onClick={() => setRescheduling({ id: a.id, date: a.date, time: a.time?.slice(0, 5) ?? "" })}>
                            Reschedule
                          </button>
                        )}
                        {(a.status === "BOOKED" || a.status === "WAITING") && (
                          <button className="btn-secondary" onClick={() => { setRescheduling(null); setCancelling({ id: a.id, reason: "" }); }}>Cancel</button>
                        )}
                        {(a.status === "BOOKED" || a.status === "WAITING") && (
                          <WhatsAppButton type="APPOINTMENT_CONFIRMATION" refId={a.id} patientId={a.patientId} label="Send confirmation" />
                        )}
                      </div>
                    )}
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
