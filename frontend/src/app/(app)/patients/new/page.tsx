"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { FormEvent, useState } from "react";
import { emptyPatientForm, PatientFormFields } from "@/components/PatientFormFields";
import { ErrorBanner, PageHeader } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { ageGender, formatDate } from "@/lib/format";
import type { PatientDetail, PatientForm, PatientSummary } from "@/lib/types";

export default function NewPatientPage() {
  const router = useRouter();
  const [form, setForm] = useState<PatientForm>(emptyPatientForm);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [error, setError] = useState<string | null>(null);
  const [duplicates, setDuplicates] = useState<PatientSummary[] | null>(null);
  const [busy, setBusy] = useState(false);

  async function register(confirmDuplicate: boolean) {
    setBusy(true);
    setError(null);
    setErrors({});
    try {
      const created = await api<PatientDetail>(`/patients${confirmDuplicate ? "?confirmDuplicate=true" : ""}`, {
        method: "POST",
        body: JSON.stringify(form),
      });
      router.push(`/patients/${created.id}?registered=1`);
    } catch (err) {
      window.scrollTo({ top: 0, behavior: "smooth" });
      if (err instanceof ApiError && err.status === 409 && Array.isArray(err.body?.duplicates)) {
        setDuplicates(err.body.duplicates as PatientSummary[]);
      } else if (err instanceof ApiError) {
        setError(err.message);
        setErrors(err.fields ?? {});
      } else {
        setError("Something went wrong");
      }
      setBusy(false);
    }
  }

  function onSubmit(e: FormEvent) {
    e.preventDefault();
    register(false);
  }

  return (
    <div className="max-w-3xl">
      <PageHeader title="Register new patient" subtitle="A UHID is issued when you save." />
      <ErrorBanner message={error} />

      {duplicates && (
        <div className="mb-6 rounded-lg border border-marigold-400 bg-marigold-50 p-4">
          <p className="font-medium text-marigold-700">This patient may already be registered</p>
          <p className="mb-3 text-sm text-marigold-700">
            These records match on at least two of mobile number, name and date of birth. Open the existing record if it is the same person.
          </p>
          <ul className="mb-4 divide-y divide-amber-200 rounded border border-amber-200 bg-white text-sm">
            {duplicates.map((d) => (
              <li key={d.id} className="flex items-center justify-between gap-3 px-3 py-2">
                <span>
                  <span className="text-xs text-slate-600">{d.uhid}</span> · <span className="font-medium">{d.fullName}</span> ·{" "}
                  {ageGender(d.age, d.gender)} · born {formatDate(d.dateOfBirth)} · {d.phone}
                </span>
                <Link href={`/patients/${d.id}`} className="btn-secondary shrink-0">Open this record</Link>
              </li>
            ))}
          </ul>
          <div className="flex gap-2">
            <button type="button" className="btn-secondary" disabled={busy} onClick={() => register(true)}>
              It is a different person, register anyway
            </button>
            <button type="button" className="btn-secondary" onClick={() => setDuplicates(null)}>Edit details</button>
          </div>
        </div>
      )}

      <form onSubmit={onSubmit} className="card space-y-6">
        <PatientFormFields form={form} onChange={setForm} errors={errors} />
        <div className="flex gap-2 border-t border-rule pt-4">
          <button type="submit" className="btn-primary" disabled={busy}>{busy ? "Saving…" : "Register patient"}</button>
          <Link href="/patients" className="btn-secondary">Cancel</Link>
        </div>
      </form>
    </div>
  );
}
