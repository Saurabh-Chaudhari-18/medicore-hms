"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import { Badge, Empty, ErrorBanner, Field, Loading, PageHeader, SuccessBanner } from "@/components/ui";
import { api, ApiError, roleLabel } from "@/lib/api";
import { formatDate } from "@/lib/format";
import { useSession } from "@/lib/session";
import type { Staff } from "@/lib/types";

export default function StaffPage() {
  const me = useSession();
  const [staff, setStaff] = useState<Staff[] | null>(null);
  const [form, setForm] = useState<{ fullName: string; email: string; role: string; password: string } | null>(null);
  const [resetFor, setResetFor] = useState<{ id: string; name: string; password: string } | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const load = useCallback(() => {
    api<Staff[]>("/staff").then(setStaff).catch(() => setError("Could not load staff"));
  }, []);

  useEffect(load, [load]);

  async function run(path: string, body: unknown, success: string) {
    setError(null);
    setNotice(null);
    try {
      await api(path, { method: "POST", body: JSON.stringify(body) });
      setNotice(success);
      load();
      return true;
    } catch (err) {
      setError(err instanceof ApiError ? (Object.values(err.fields ?? {})[0] ?? err.message) : "Something went wrong");
      return false;
    }
  }

  async function create(e: FormEvent) {
    e.preventDefault();
    if (form && await run("/staff", form, `Account created for ${form.fullName}.`)) setForm(null);
  }

  async function reset(e: FormEvent) {
    e.preventDefault();
    if (resetFor && await run(`/staff/${resetFor.id}/password`, { newPassword: resetFor.password },
      `Password reset for ${resetFor.name}. Share the new password with them in person.`)) setResetFor(null);
  }

  return (
    <div className="max-w-5xl">
      <PageHeader title="Staff accounts" subtitle="Who can sign in to this hospital, and in which role. Add doctors from the Doctors screen."
                  actions={!form && <button className="btn-primary" onClick={() => setForm({ fullName: "", email: "", role: "RECEPTIONIST", password: "" })}>Add staff member</button>} />
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />

      {form && (
        <form onSubmit={create} className="card mb-6 grid gap-4 sm:grid-cols-2">
          <Field label="Full name *"><input className="input" required value={form.fullName} onChange={(e) => setForm({ ...form, fullName: e.target.value })} /></Field>
          <Field label="Email (sign-in name) *"><input className="input" type="email" required value={form.email} onChange={(e) => setForm({ ...form, email: e.target.value })} /></Field>
          <Field label="Role *">
            <select className="input" value={form.role} onChange={(e) => setForm({ ...form, role: e.target.value })}>
              <option value="RECEPTIONIST">Receptionist</option>
              <option value="CASHIER">Cashier</option>
              <option value="NURSE">Nurse</option>
              <option value="LAB_TECH">Lab technician</option>
              <option value="PHARMACIST">Pharmacist</option>
              <option value="ADMIN">Hospital admin</option>
            </select>
          </Field>
          <Field label="Initial password *" hint="At least 8 characters with a letter and a number">
            <input className="input" type="password" autoComplete="new-password" required value={form.password} onChange={(e) => setForm({ ...form, password: e.target.value })} />
          </Field>
          <div className="flex gap-2 sm:col-span-2">
            <button className="btn-primary">Create account</button>
            <button type="button" className="btn-secondary" onClick={() => setForm(null)}>Cancel</button>
          </div>
        </form>
      )}

      {resetFor && (
        <form onSubmit={reset} className="card mb-6 flex flex-wrap items-end gap-3">
          <Field label={`New password for ${resetFor.name}`} hint="At least 8 characters with a letter and a number" className="min-w-64 flex-1">
            <input className="input" type="password" autoComplete="new-password" required value={resetFor.password}
                   onChange={(e) => setResetFor({ ...resetFor, password: e.target.value })} />
          </Field>
          <button className="btn-primary">Reset password</button>
          <button type="button" className="btn-secondary" onClick={() => setResetFor(null)}>Cancel</button>
        </form>
      )}

      <div className="card overflow-x-auto p-0">
        {staff === null ? <Loading /> : staff.length === 0 ? <Empty>No staff yet.</Empty> : (
          <table className="w-full text-left text-sm">
            <thead className="register-head">
              <tr>
                <th className="px-4 py-2">Name</th>
                <th className="px-4 py-2">Email</th>
                <th className="px-4 py-2">Role</th>
                <th className="px-4 py-2">Status</th>
                <th className="px-4 py-2">Added</th>
                <th className="px-4 py-2" />
              </tr>
            </thead>
            <tbody className="divide-y divide-rule">
              {staff.map((s) => (
                <tr key={s.id} className={s.active ? "" : "text-slate-400"}>
                  <td className="px-4 py-2 font-medium">{s.fullName}{s.id === me.userId && <span className="text-slate-500"> (you)</span>}</td>
                  <td className="px-4 py-2">{s.email}</td>
                  <td className="px-4 py-2">{roleLabel[s.role]}</td>
                  <td className="px-4 py-2">{s.active ? <Badge value="COMPLETED" label="Active" /> : <Badge value="CANCELLED" label="Deactivated" />}</td>
                  <td className="px-4 py-2">{formatDate(s.createdAt)}</td>
                  <td className="px-4 py-2">
                    <div className="flex justify-end gap-2">
                      <button className="btn-secondary" onClick={() => { setResetFor({ id: s.id, name: s.fullName, password: "" }); setNotice(null); }}>Reset password</button>
                      {s.id !== me.userId && (
                        <button className="btn-secondary"
                                onClick={() => run(`/staff/${s.id}/status`, { active: !s.active },
                                  s.active ? `${s.fullName} can no longer sign in.` : `${s.fullName} can sign in again.`)}>
                          {s.active ? "Deactivate" : "Reactivate"}
                        </button>
                      )}
                    </div>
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
