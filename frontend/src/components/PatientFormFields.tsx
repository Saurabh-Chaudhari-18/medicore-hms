"use client";

import { Field } from "@/components/ui";
import { PatientLanguageFields } from "@/components/PatientLanguageFields";
import { AbhaFields } from "@/components/legal/AbhaFields";
import type { PatientDetail, PatientForm } from "@/lib/types";

export const emptyPatientForm: PatientForm = {
  firstName: "",
  lastName: "",
  gender: "",
  dateOfBirth: "",
  phone: "",
  email: "",
  address: "",
  city: "",
  bloodGroup: "",
  emergencyContactName: "",
  emergencyContactPhone: "",
  allergies: "",
  medicalHistory: "",
  // Most patients at the hospital read Marathi; nobody gets WhatsApp messages until they agree.
  preferredLanguage: "mr",
  whatsappConsent: false,
  abhaNumber: "",
  abhaAddress: "",
};

export function formFromPatient(p: PatientDetail): PatientForm {
  return {
    firstName: p.firstName,
    lastName: p.lastName,
    gender: p.gender,
    dateOfBirth: p.dateOfBirth,
    phone: p.phone,
    email: p.email ?? "",
    address: p.address ?? "",
    city: p.city ?? "",
    bloodGroup: p.bloodGroup ?? "",
    emergencyContactName: p.emergencyContactName ?? "",
    emergencyContactPhone: p.emergencyContactPhone ?? "",
    allergies: p.allergies ?? "",
    medicalHistory: p.medicalHistory ?? "",
    preferredLanguage: p.preferredLanguage ?? "mr",
    whatsappConsent: p.whatsappConsent ?? false,
    abhaNumber: p.abhaNumber ?? "",
    abhaAddress: p.abhaAddress ?? "",
  };
}

/** Removes spaces, dashes and a leading +91 or 0 from a mobile number. */
export function cleanPhone(value: string): string {
  let digits = value.replace(/\D/g, "");
  if (digits.length === 12 && digits.startsWith("91")) digits = digits.slice(2);
  if (digits.length === 11 && digits.startsWith("0")) digits = digits.slice(1);
  return digits;
}

/** Turns an age in years into an approximate date of birth (1 January of that year). */
export function dobFromAge(age: number): string {
  const year = new Date().getFullYear() - age;
  return `${year}-01-01`;
}

const bloodGroups = ["", "A+", "A-", "B+", "B-", "AB+", "AB-", "O+", "O-"];

export function PatientFormFields({ form, onChange, errors, originalPhone }: {
  form: PatientForm;
  onChange: (form: PatientForm) => void;
  errors?: Record<string, string>;
  /** On an edit: the number the patient agreed to WhatsApp messages on. */
  originalPhone?: string;
}) {
  const set = (key: keyof PatientForm) => (e: React.ChangeEvent<HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement>) =>
    onChange({ ...form, [key]: e.target.value });

  return (
    <div className="space-y-6">
      <section>
        <h2 className="mb-3 text-sm font-semibold text-slate-700">Patient details</h2>
        <div className="grid gap-4 sm:grid-cols-2">
          <Field label="First name *" error={errors?.firstName}>
            <input className="input" required maxLength={100} value={form.firstName} onChange={set("firstName")} />
          </Field>
          <Field label="Last name *" error={errors?.lastName}>
            <input className="input" required maxLength={100} value={form.lastName} onChange={set("lastName")} />
          </Field>
          <Field label="Gender *" error={errors?.gender}>
            <select className="input" required value={form.gender} onChange={set("gender")}>
              <option value="">Select</option>
              <option value="FEMALE">Female</option>
              <option value="MALE">Male</option>
              <option value="OTHER">Other</option>
            </select>
          </Field>
          <Field label="Date of birth *" error={errors?.dateOfBirth}
                 hint="If only the age is known, enter it in the age box">
            <div className="flex gap-2">
              <input className="input" type="date" required value={form.dateOfBirth} onChange={set("dateOfBirth")} />
              <input className="input w-24" type="number" min={0} max={120} placeholder="Age"
                     aria-label="Age in years"
                     onChange={(e) => {
                       const age = Number(e.target.value);
                       if (e.target.value !== "" && age >= 0 && age <= 120) onChange({ ...form, dateOfBirth: dobFromAge(age) });
                     }} />
            </div>
          </Field>
          <Field label="Mobile number *" error={errors?.phone} hint="10 digits">
            <input className="input" required inputMode="tel" value={form.phone}
                   onChange={(e) => onChange({ ...form, phone: e.target.value })}
                   onBlur={(e) => {
                     const phone = cleanPhone(e.target.value);
                     // A yes to WhatsApp was for the old number: ask again for a new one.
                     const changed = originalPhone !== undefined && phone !== originalPhone;
                     onChange({ ...form, phone, whatsappConsent: changed ? false : form.whatsappConsent });
                   }} />
          </Field>
          <Field label="Email" error={errors?.email}>
            <input className="input" type="email" maxLength={255} value={form.email} onChange={set("email")} />
          </Field>
          <Field label="Address" error={errors?.address} className="sm:col-span-2">
            <input className="input" maxLength={300} value={form.address} onChange={set("address")} />
          </Field>
          <Field label="City" error={errors?.city}>
            <input className="input" maxLength={100} value={form.city} onChange={set("city")} />
          </Field>
          <Field label="Blood group" error={errors?.bloodGroup}>
            <select className="input" value={form.bloodGroup} onChange={set("bloodGroup")}>
              {bloodGroups.map((g) => <option key={g} value={g}>{g || "Not known"}</option>)}
            </select>
          </Field>
        </div>
      </section>

      <AbhaFields form={form} onChange={onChange} errors={errors} />

      <PatientLanguageFields form={form} onChange={onChange} errors={errors}
                             phoneChanged={originalPhone !== undefined && form.phone !== originalPhone} />

      <section>
        <h2 className="mb-3 text-sm font-semibold text-slate-700">Emergency contact</h2>
        <div className="grid gap-4 sm:grid-cols-2">
          <Field label="Name" error={errors?.emergencyContactName}>
            <input className="input" maxLength={200} value={form.emergencyContactName} onChange={set("emergencyContactName")} />
          </Field>
          <Field label="Phone" error={errors?.emergencyContactPhone}>
            <input className="input" inputMode="tel" value={form.emergencyContactPhone}
                   onChange={set("emergencyContactPhone")}
                   onBlur={(e) => onChange({ ...form, emergencyContactPhone: cleanPhone(e.target.value) })} />
          </Field>
        </div>
      </section>

      <section>
        <h2 className="mb-3 text-sm font-semibold text-slate-700">Medical background</h2>
        <div className="grid gap-4">
          <Field label="Allergies" error={errors?.allergies} hint="Medicines or foods. Shown prominently to the doctor.">
            <input className="input" maxLength={1000} value={form.allergies} onChange={set("allergies")} />
          </Field>
          <Field label="Medical history" error={errors?.medicalHistory}>
            <textarea className="input" rows={3} maxLength={2000} value={form.medicalHistory} onChange={set("medicalHistory")} />
          </Field>
        </div>
      </section>
    </div>
  );
}
