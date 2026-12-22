"use client";

import { useEffect, useState } from "react";
import { api, ApiError } from "@/lib/api";

interface AuditEvent {
  id: string;
  userId: string | null;
  action: string;
  entityType: string | null;
  detail: string | null;
  createdAt: string;
}

const actionLabel: Record<string, string> = {
  LOGIN_SUCCEEDED: "Signed in",
  LOGIN_FAILED: "Failed sign-in",
  PASSWORD_CHANGED: "Changed own password",
  PASSWORD_RESET: "Password reset by admin",
  STAFF_CREATED: "Staff account created",
  STAFF_ACTIVATED: "Staff account reactivated",
  STAFF_DEACTIVATED: "Staff account deactivated",
  DEPARTMENT_CREATED: "Department added",
  DOCTOR_CREATED: "Doctor added",
  DOCTOR_UPDATED: "Doctor updated",
  SERVICE_CREATED: "Service added",
  SERVICE_UPDATED: "Service updated",
  PATIENT_REGISTERED: "Patient registered",
  PATIENT_REGISTERED_DESPITE_DUPLICATE: "Patient registered despite duplicate warning",
  PATIENT_UPDATED: "Patient details changed",
  PATIENT_VIEWED: "Patient record opened",
  APPOINTMENT_BOOKED: "Appointment booked",
  WALK_IN_ADDED: "Walk-in added",
  PATIENT_CHECKED_IN: "Patient checked in",
  APPOINTMENT_RESCHEDULED: "Appointment rescheduled",
  APPOINTMENT_CANCELLED: "Appointment cancelled",
  CONSULTATION_STARTED: "Consultation started",
  CONSULTATION_FINALIZED: "Consultation finalized",
  CONSULTATION_AMENDED: "Finalized consultation corrected",
  INVOICE_CREATED: "Bill created",
  INVOICE_CHANGED: "Bill changed",
  DISCOUNT_APPLIED: "Discount applied",
  DISCOUNT_REQUESTED: "Discount sent for approval",
  DISCOUNT_APPROVED: "Discount approved",
  DISCOUNT_REJECTED: "Discount rejected",
  PAYMENT_RECORDED: "Payment recorded",
};

const timeFormat = new Intl.DateTimeFormat("en-IN", {
  day: "2-digit", month: "2-digit", year: "numeric", hour: "2-digit", minute: "2-digit",
  timeZone: "Asia/Kolkata",
});

export default function AuditPage() {
  const [events, setEvents] = useState<AuditEvent[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    api<AuditEvent[]>("/audit")
      .then(setEvents)
      .catch((err) => setError(err instanceof ApiError ? err.message : "Could not load the audit log"));
  }, []);

  return (
    <div className="max-w-4xl space-y-6">
      <div>
        <h1 className="text-xl font-semibold">Audit log</h1>
        <p className="text-sm text-slate-500">The latest 100 sensitive actions in your hospital. Entries cannot be edited.</p>
      </div>
      {error && <p role="alert" className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700">{error}</p>}
      <div className="card overflow-x-auto p-0">
        <table className="w-full text-left text-sm">
          <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase text-slate-500">
            <tr>
              <th className="px-4 py-2">Time (IST)</th>
              <th className="px-4 py-2">Action</th>
              <th className="px-4 py-2">Detail</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-100">
            {events?.map((e) => (
              <tr key={e.id}>
                <td className="whitespace-nowrap px-4 py-2 text-slate-600">{timeFormat.format(new Date(e.createdAt))}</td>
                <td className="px-4 py-2">{actionLabel[e.action] ?? e.action}</td>
                <td className="px-4 py-2 text-slate-600">{e.detail ?? "—"}</td>
              </tr>
            ))}
          </tbody>
        </table>
        {events?.length === 0 && <p className="p-5 text-sm text-slate-500">No events yet.</p>}
      </div>
    </div>
  );
}
