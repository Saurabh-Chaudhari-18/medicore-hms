"use client";

import { Field } from "@/components/ui";
import { formatAbhaInput } from "@/lib/legal";
import type { PatientForm } from "@/lib/types";

/**
 * ABHA number and address on the registration and edit forms. Typed from the patient's ABHA card and checked for shape
 * only: linking with ABDM needs the hospital's registration with the National Health Authority first.
 */
export function AbhaFields({ form, onChange, errors }: {
  form: PatientForm;
  onChange: (form: PatientForm) => void;
  errors?: Record<string, string>;
}) {
  return (
    <section>
      <h2 className="mb-1 text-sm font-semibold text-slate-700">ABHA (Ayushman Bharat Health Account)</h2>
      <p className="mb-3 text-xs text-slate-500">
        Optional. Copy it from the patient&apos;s ABHA card. MediCore does not check it with ABDM yet: that needs the hospital&apos;s
        registration with the National Health Authority (facility registry, professional registry and sandbox keys).
      </p>
      <div className="grid gap-4 sm:grid-cols-2">
        <Field label="ABHA number" error={errors?.abhaNumber} hint="14 digits, like 91-1234-5678-9012">
          <input className="input tabular-nums" inputMode="numeric" maxLength={17} value={form.abhaNumber ?? ""}
                 placeholder="XX-XXXX-XXXX-XXXX"
                 onChange={(e) => onChange({ ...form, abhaNumber: formatAbhaInput(e.target.value) })} />
        </Field>
        <Field label="ABHA address" error={errors?.abhaAddress} hint="Like name@abdm">
          <input className="input" maxLength={60} autoCapitalize="none" spellCheck={false} value={form.abhaAddress ?? ""}
                 placeholder="name@abdm"
                 onChange={(e) => onChange({ ...form, abhaAddress: e.target.value.trim().toLowerCase() })} />
        </Field>
      </div>
    </section>
  );
}
