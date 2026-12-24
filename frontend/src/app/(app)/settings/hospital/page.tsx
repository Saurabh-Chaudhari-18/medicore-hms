"use client";

import { FormEvent, useEffect, useState } from "react";
import { ErrorBanner, Field, Loading, PageHeader, SuccessBanner } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import type { Hospital } from "@/lib/types";

export default function HospitalProfilePage() {
  const [h, setH] = useState<Hospital | null>(null);
  const [form, setForm] = useState({ address: "", phone: "", gstin: "" });
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  useEffect(() => {
    api<Hospital>("/hospital").then((x) => { setH(x); setForm({ address: x.address ?? "", phone: x.phone ?? "", gstin: x.gstin ?? "" }); })
      .catch(() => setError("Could not load the hospital profile"));
  }, []);

  async function save(e: FormEvent) {
    e.preventDefault();
    setError(null);
    setNotice(null);
    try {
      const saved = await api<Hospital>("/hospital", { method: "PUT", body: JSON.stringify(form) });
      setH(saved);
      setNotice("Saved. New bills and receipts carry these details.");
    } catch (err) {
      setError(err instanceof ApiError ? (Object.values(err.fields ?? {})[0] ?? err.message) : "Could not save");
    }
  }

  if (!h) return error ? <ErrorBanner message={error} /> : <Loading />;
  return (
    <div className="max-w-2xl">
      <PageHeader title="Hospital profile" subtitle="The letterhead on printed bills, receipts and reports." />
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />
      <form onSubmit={save} className="card space-y-4">
        <Field label="Hospital name" hint="As registered. Contact MediCore support to change it.">
          <input className="input" value={h.name} disabled />
        </Field>
        <Field label="Address">
          <textarea className="input min-h-20" maxLength={300} value={form.address} onChange={(e) => setForm({ ...form, address: e.target.value })} />
        </Field>
        <div className="grid gap-4 sm:grid-cols-2">
          <Field label="Phone">
            <input className="input" maxLength={20} value={form.phone} onChange={(e) => setForm({ ...form, phone: e.target.value })} />
          </Field>
          <Field label="GSTIN" hint="15 characters, from the GST registration certificate. Printed on pharmacy bills.">
            <input className="input font-mono uppercase" maxLength={15} value={form.gstin}
                   onChange={(e) => setForm({ ...form, gstin: e.target.value.toUpperCase().replace(/[^0-9A-Z]/g, "") })} placeholder="27AAAAA0000A1Z2" />
          </Field>
        </div>
        {h.gstin === "27AAAAA0000A1Z2" && (
          <p className="rounded-md border border-marigold-100 bg-marigold-50 px-3 py-2 text-sm text-marigold-700">
            The demo uses a made-up GSTIN. Enter the hospital&apos;s own number before printing real bills.
          </p>
        )}
        <button className="btn-primary">Save hospital profile</button>
      </form>
    </div>
  );
}
