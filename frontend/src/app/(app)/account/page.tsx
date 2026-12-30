"use client";

import { FormEvent, useState } from "react";
import { ErrorBanner, Field, PageHeader, SuccessBanner } from "@/components/ui";
import { api, ApiError, roleLabel } from "@/lib/api";
import { useSession } from "@/lib/session";
import { DesignSwitch } from "@/components/DesignSwitch";

export default function AccountPage() {
  const me = useSession();
  const [form, setForm] = useState({ currentPassword: "", newPassword: "", confirm: "" });
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setError(null);
    setNotice(null);
    if (form.newPassword !== form.confirm) {
      setError("The new passwords do not match");
      return;
    }
    try {
      await api("/auth/password", {
        method: "POST",
        body: JSON.stringify({ currentPassword: form.currentPassword, newPassword: form.newPassword }),
      });
      setForm({ currentPassword: "", newPassword: "", confirm: "" });
      if (me.mustChangePassword) {
        window.location.href = "/dashboard";
        return;
      }
      setNotice("Password changed. You are now signed out on every other computer.");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Something went wrong");
    }
  }

  return (
    <div className="max-w-md">
      <PageHeader title="My account" subtitle={`${me.fullName} · ${roleLabel[me.role]} · ${me.email}`} />
      {me.mustChangePassword && (
        <div className="alert-strip mb-4">The admin has reset your password. Choose your own password to continue; the one you were given stops working.</div>
      )}
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />
      <form onSubmit={submit} className="card space-y-4">
        <h2 className="text-sm font-semibold text-slate-700">Change password</h2>
        <Field label="Current password">
          <input className="input" type="password" autoComplete="current-password" required
                 value={form.currentPassword} onChange={(e) => setForm({ ...form, currentPassword: e.target.value })} />
        </Field>
        <Field label="New password" hint="At least 8 characters with a letter and a number, not a common one like Password1">
          <input className="input" type="password" autoComplete="new-password" required
                 value={form.newPassword} onChange={(e) => setForm({ ...form, newPassword: e.target.value })} />
        </Field>
        <Field label="Repeat new password">
          <input className="input" type="password" autoComplete="new-password" required
                 value={form.confirm} onChange={(e) => setForm({ ...form, confirm: e.target.value })} />
        </Field>
        <button className="btn-primary">Change password</button>
      </form>
      <DesignSwitch />
    </div>
  );
}
