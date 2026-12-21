"use client";

import { roleLabel } from "@/lib/api";
import { useSession } from "@/lib/session";

const nextUp: Record<string, string[]> = {
  ADMIN: ["Set up departments, doctors and fees", "Manage staff accounts", "See today's summary"],
  RECEPTIONIST: ["Find or register patients", "Book appointments and walk-ins", "Run the token queue"],
  DOCTOR: ["Work through your queue", "Record vitals, notes and diagnosis", "Write and print prescriptions"],
  CASHIER: ["Raise OPD invoices", "Record cash, UPI and card payments", "Print receipts"],
};

export default function DashboardPage() {
  const me = useSession();
  return (
    <div className="max-w-3xl space-y-6">
      <div>
        <h1 className="text-xl font-semibold">Welcome, {me.fullName}</h1>
        <p className="text-sm text-slate-500">
          Signed in as {roleLabel[me.role].toLowerCase()} at {me.hospitalName}.
        </p>
      </div>
      <div className="card">
        <h2 className="mb-3 text-sm font-semibold text-slate-700">What you will do here</h2>
        <ul className="list-disc space-y-1 pl-5 text-sm text-slate-600">
          {nextUp[me.role].map((line) => <li key={line}>{line}</li>)}
        </ul>
        <p className="mt-4 text-xs text-slate-400">These screens arrive in the next MVP steps.</p>
      </div>
    </div>
  );
}
