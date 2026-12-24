"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { FormEvent, useEffect, useState } from "react";
import type { StaffOnlineBooking } from "@/components/OnlineBookingsPanel";
import { dobFromAge, emptyPatientForm, PatientFormFields } from "@/components/PatientFormFields";
import { ErrorBanner, PageHeader } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { ageGender, formatDate } from "@/lib/format";
import type { Appointment, Gender, PatientDetail, PatientForm, PatientSummary } from "@/lib/types";

export default function NewPatientPage() {
  const router = useRouter();
  const [form, setForm] = useState<PatientForm>(emptyPatientForm);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [error, setError] = useState<string | null>(null);
  const [duplicates, setDuplicates] = useState<PatientSummary[] | null>(null);
  const [busy, setBusy] = useState(false);
  // Arriving from an online booking: the details the patient typed, to check with them at the desk.
  const [booking, setBooking] = useState<string | null>(null);

  useEffect(() => {
    const id = new URLSearchParams(window.location.search).get("booking");
    if (!id) return;
    setBooking(id);
    api<StaffOnlineBooking>(`/online-bookings/${encodeURIComponent(id)}`)
      .then((b) => {
        const parts = b.patientName.trim().split(/\s+/);
        setForm({
          ...emptyPatientForm,
          firstName: parts[0] ?? "",
          lastName: parts.slice(1).join(" "),
          phone: b.phone,
          gender: b.gender as Gender,
          dateOfBirth: dobFromAge(b.age),
          preferredLanguage: b.language === "en" ? "en" : "mr",
        });
      })
      .catch(() => setError("Could not load the online booking"));
  }, []);

  /** After registering (or picking the existing record), put the online booking in the queue. */
  async function checkInBooking(patientId: string) {
    const visit = await api<Appointment>(`/online-bookings/${booking}/arrive`, {
      method: "POST",
      body: JSON.stringify({ patientId }),
    });
    router.push(`/appointments?created=${visit.tokenNumber}&online=1`);
  }

  async function checkInExisting(patientId: string) {
    setBusy(true);
    setError(null);
    try {
      await checkInBooking(patientId);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Something went wrong");
      setBusy(false);
    }
  }

  async function register(confirmDuplicate: boolean) {
    setBusy(true);
    setError(null);
    setErrors({});
    try {
      const created = await api<PatientDetail>(`/patients${confirmDuplicate ? "?confirmDuplicate=true" : ""}`, {
        method: "POST",
        body: JSON.stringify(form),
      });
      if (booking) {
        try {
          await checkInBooking(created.id);
        } catch (err) {
          // The patient is registered; only the check-in failed, so send reception to the record.
          window.alert(err instanceof ApiError ? `Registered, but not checked in: ${err.message}` : "Registered, but not checked in");
          router.push(`/patients/${created.id}?registered=1`);
        }
        return;
      }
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
      <PageHeader title="Register new patient"
                  subtitle={booking ? "From an online booking. The patient is checked in as soon as you save." : "A UHID is issued when you save."} />
      {booking && (
        <p className="mb-4 rounded-md border border-brand-100 bg-brand-50 px-3 py-2 text-sm text-brand-700">
          These details were typed by the patient on the booking page. Check them with the patient. The date of birth is
          estimated from the age they gave; correct it if they know it.
        </p>
      )}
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
                {booking ? (
                  <button type="button" className="btn-primary shrink-0" disabled={busy} onClick={() => checkInExisting(d.id)}>
                    Same person, check in
                  </button>
                ) : (
                  <Link href={`/patients/${d.id}`} className="btn-secondary shrink-0">Open this record</Link>
                )}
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
          <button type="submit" className="btn-primary" disabled={busy}>{busy ? "Saving…" : booking ? "Register and check in" : "Register patient"}</button>
          <Link href={booking ? "/appointments" : "/patients"} className="btn-secondary">Cancel</Link>
        </div>
      </form>
    </div>
  );
}
