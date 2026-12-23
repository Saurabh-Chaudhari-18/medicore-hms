"use client";

import { Globe } from "lucide-react";
import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { Token } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { ageGender, formatTime } from "@/lib/format";
import type { Appointment } from "@/lib/types";

export interface StaffOnlineBooking {
  id: string;
  reference: string;
  date: string;
  time: string;
  patientName: string;
  phone: string;
  age: number;
  gender: "MALE" | "FEMALE" | "OTHER";
  reason: string | null;
  language: "en" | "mr";
  doctorId: string;
  doctorName: string;
  departmentName: string;
  status: "BOOKED" | "ARRIVED" | "CANCELLED";
  cancelledBy: "PATIENT" | "HOSPITAL" | null;
  cancelReason: string | null;
  createdAt: string;
  patientId: string | null;
  appointmentId: string | null;
  tokenNumber: number | null;
  matches: { id: string; uhid: string; fullName: string; age: number; gender: string }[];
}

/**
 * The registration page for someone who booked online but has no record yet. Only the booking's id
 * goes in the address; the page loads the details, so names and numbers stay out of browser history.
 */
export function registerHref(b: StaffOnlineBooking): string {
  return `/patients/new?booking=${encodeURIComponent(b.id)}`;
}

/**
 * Requests from the hospital's public booking page for the chosen day. Reception checks the person
 * in against their existing record (matched by mobile number) or registers them first.
 */
export function OnlineBookingsPanel({ date, doctorId, isToday, onCheckedIn }: {
  date: string;
  doctorId: string;
  isToday: boolean;
  onCheckedIn: (message: string) => void;
}) {
  const [list, setList] = useState<StaffOnlineBooking[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  const [cancelling, setCancelling] = useState<{ id: string; reason: string } | null>(null);
  const [showDone, setShowDone] = useState(false);

  const load = useCallback(() => {
    api<StaffOnlineBooking[]>(`/online-bookings?date=${date}`).then(setList).catch(() => setError("Could not load online bookings"));
  }, [date]);

  useEffect(() => {
    setList(null);
    load();
    const timer = setInterval(load, 20000);
    return () => clearInterval(timer);
  }, [load]);

  async function arrive(b: StaffOnlineBooking, patientId: string) {
    setBusy(b.id);
    setError(null);
    try {
      const visit = await api<Appointment>(`/online-bookings/${b.id}/arrive`, { method: "POST", body: JSON.stringify({ patientId }) });
      onCheckedIn(`${visit.patientName} checked in from online booking ${b.reference}. Token number ${visit.tokenNumber}.`);
      load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Something went wrong");
    } finally {
      setBusy(null);
    }
  }

  async function cancel() {
    if (!cancelling) return;
    setError(null);
    try {
      await api(`/online-bookings/${cancelling.id}/cancel`, { method: "POST", body: JSON.stringify({ reason: cancelling.reason }) });
      setCancelling(null);
      load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Something went wrong");
    }
  }

  if (list === null) return null;
  const shown = list.filter((b) => !doctorId || b.doctorId === doctorId);
  const open = shown.filter((b) => b.status === "BOOKED");
  const handled = shown.filter((b) => b.status !== "BOOKED");
  if (shown.length === 0) return null;
  const rows = showDone ? [...open, ...handled] : open;

  return (
    <section className="card mb-5 p-0" aria-labelledby="online-heading">
      <div className="flex flex-wrap items-center justify-between gap-2 border-b border-rule px-4 py-3">
        <div className="flex items-center gap-2">
          <Globe className="h-4 w-4 text-brand-600" aria-hidden />
          <h2 id="online-heading" className="font-semibold">Online bookings</h2>
          <span className="rounded-full bg-brand-50 px-2 py-0.5 text-xs font-medium text-brand-700">
            {open.length} to arrive
          </span>
        </div>
        {handled.length > 0 && (
          <button type="button" className="text-sm text-brand-600 hover:underline" onClick={() => setShowDone(!showDone)}>
            {showDone ? "Hide checked-in and cancelled" : `Show checked-in and cancelled (${handled.length})`}
          </button>
        )}
      </div>
      {error && <p role="alert" className="mx-4 mt-3 rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-800">{error}</p>}
      {rows.length === 0 ? (
        <p className="px-4 py-4 text-sm text-slate-500">Everyone who booked online for this day has been checked in.</p>
      ) : (
        <table className="w-full text-left text-sm">
          <thead className="register-head">
            <tr>
              <th className="px-3 py-2">Time</th>
              <th className="px-3 py-2">Booking</th>
              <th className="px-3 py-2">Patient as entered</th>
              <th className="px-3 py-2">Doctor</th>
              <th className="px-3 py-2 text-right">At the desk</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-rule">
            {rows.map((b) => (
              <tr key={b.id} className={b.status === "CANCELLED" ? "text-slate-400" : ""}>
                <td className="px-3 py-2 tabular-nums">{formatTime(b.time)}</td>
                <td className="px-3 py-2">
                  <span className="font-condensed text-base font-semibold tracking-wider">{b.reference}</span>
                  {b.language === "mr" && <p className="text-xs text-slate-500">Booked in Marathi</p>}
                </td>
                <td className="px-3 py-2">
                  <p className="font-medium">{b.patientName}</p>
                  <p className="text-xs text-slate-500">{ageGender(b.age, b.gender)} · {b.phone}</p>
                  {b.reason && <p className="mt-0.5 text-xs text-slate-600">“{b.reason}”</p>}
                </td>
                <td className="px-3 py-2">{b.doctorName}<p className="text-xs text-slate-500">{b.departmentName}</p></td>
                <td className="px-3 py-2">
                  <div className="flex flex-wrap items-center justify-end gap-2">
                    {b.status === "ARRIVED" && <><span className="text-xs text-slate-500">Checked in</span><Token value={b.tokenNumber} /></>}
                    {b.status === "CANCELLED" && (
                      <span className="text-xs">
                        Cancelled by {b.cancelledBy === "PATIENT" ? "the patient online" : "the hospital"}
                        {b.cancelReason ? `: ${b.cancelReason}` : ""}
                      </span>
                    )}
                    {b.status === "BOOKED" && cancelling?.id === b.id && (
                      <>
                        <input className="input w-44" autoFocus placeholder="Reason (optional)" maxLength={300}
                               value={cancelling.reason} onChange={(e) => setCancelling({ ...cancelling, reason: e.target.value })} />
                        <button className="btn-primary" onClick={cancel}>Cancel booking</button>
                        <button className="btn-secondary" onClick={() => setCancelling(null)}>Back</button>
                      </>
                    )}
                    {b.status === "BOOKED" && cancelling?.id !== b.id && (
                      <>
                        {isToday && b.matches.slice(0, 2).map((m) => (
                          <button key={m.id} className="btn-primary" disabled={busy === b.id} onClick={() => arrive(b, m.id)}
                                  title={`Check in as ${m.fullName}, ${m.uhid}`}>
                            Check in as {m.fullName.split(" ")[0]} · {m.uhid}
                          </button>
                        ))}
                        {isToday && (
                          <Link href={registerHref(b)} className={b.matches.length === 0 ? "btn-primary" : "btn-secondary"}>
                            {b.matches.length === 0 ? "Register and check in" : "New patient"}
                          </Link>
                        )}
                        <button className="btn-secondary" onClick={() => setCancelling({ id: b.id, reason: "" })}>Cancel</button>
                      </>
                    )}
                  </div>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      {!isToday && open.length > 0 && (
        <p className="border-t border-rule px-4 py-2 text-xs text-slate-500">Patients are checked in on the day of their booking.</p>
      )}
    </section>
  );
}
