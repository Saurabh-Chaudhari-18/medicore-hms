"use client";

import type { PatientForm, PatientLanguage } from "@/lib/types";

/**
 * The language the patient reads and their agreement to WhatsApp messages, on the registration and edit forms.
 * The question is printed in Marathi as well, so reception can read it out as written.
 */
export function PatientLanguageFields({ form, onChange, errors, phoneChanged }: {
  form: PatientForm;
  onChange: (form: PatientForm) => void;
  errors?: Record<string, string>;
  phoneChanged?: boolean;
}) {
  const options: { value: PatientLanguage; label: string; hint: string }[] = [
    { value: "mr", label: "मराठी (Marathi)", hint: "Messages and printouts in Marathi, with English" },
    { value: "en", label: "English", hint: "Messages and printouts in English" },
  ];
  return (
    <section>
      <h2 className="mb-3 text-sm font-semibold text-slate-700">Language and WhatsApp messages</h2>
      <div className="grid gap-4 sm:grid-cols-2">
        <fieldset>
          <legend className="mb-1 block text-sm font-medium text-ink">Language the patient reads</legend>
          <div className="flex flex-col gap-2">
            {options.map((o) => (
              <label key={o.value}
                     className={`flex cursor-pointer items-start gap-2 rounded-md border px-3 py-2 text-sm ${form.preferredLanguage === o.value ? "border-brand-500 bg-brand-50" : "border-rule"}`}>
                <input type="radio" name="preferredLanguage" className="mt-1" value={o.value}
                       checked={form.preferredLanguage === o.value}
                       onChange={() => onChange({ ...form, preferredLanguage: o.value })} />
                <span><span className="font-medium">{o.label}</span><span className="block text-xs text-slate-500">{o.hint}</span></span>
              </label>
            ))}
          </div>
          {errors?.preferredLanguage && <span className="mt-1 block text-xs text-red-700">{errors.preferredLanguage}</span>}
        </fieldset>
        <div>
          <p className="mb-1 block text-sm font-medium text-ink">WhatsApp</p>
          <div className="rounded-md border border-rule bg-paper px-3 py-2 text-sm">
            <p className="text-slate-600">Ask the patient, and tick only if they say yes:</p>
            <p className="mt-1 text-slate-800">“May the hospital send you appointment, medicine and report messages on WhatsApp at this number?”</p>
            <p className="mt-1 text-slate-800" lang="mr">“हॉस्पिटलकडून अपॉइंटमेंट, औषधे व रिपोर्टचे मेसेज या नंबरवर WhatsApp वर पाठवले तर चालेल का?”</p>
            <label className="mt-3 flex cursor-pointer items-center gap-2 font-medium">
              <input type="checkbox" checked={form.whatsappConsent}
                     onChange={(e) => onChange({ ...form, whatsappConsent: e.target.checked })} />
              Agrees to receive messages on WhatsApp{form.phone ? ` at ${form.phone}` : ""}
            </label>
            {phoneChanged && (
              <p className="mt-2 text-xs text-marigold-700">The mobile number has changed. Ask again before ticking: the earlier yes was for the old number.</p>
            )}
          </div>
        </div>
      </div>
    </section>
  );
}
