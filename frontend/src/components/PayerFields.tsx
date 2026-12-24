"use client";

import { Field } from "@/components/ui";
import { isScheme, payerLabel, payerTypes } from "@/lib/money";
import type { AdmissionPayer, PayerType } from "@/lib/types";

export interface PayerForm {
  payerType: PayerType;
  cardNumber: string;
  insurerName: string;
  tpaName: string;
  contactName: string;
  contactPhone: string;
  notes: string;
}

export const emptyPayer: PayerForm = {
  payerType: "SELF", cardNumber: "", insurerName: "", tpaName: "", contactName: "", contactPhone: "", notes: "",
};

export function payerFormFrom(p: AdmissionPayer | null | undefined): PayerForm {
  if (!p) return emptyPayer;
  return {
    payerType: p.payerType, cardNumber: p.cardNumber ?? "", insurerName: p.insurerName ?? "", tpaName: p.tpaName ?? "",
    contactName: p.contactName ?? "", contactPhone: p.contactPhone ?? "", notes: p.notes ?? "",
  };
}

/** The JSON the backend takes, or null for plain self pay. */
export function payerBody(f: PayerForm) {
  if (f.payerType === "SELF") return { payerType: "SELF" };
  const blank = (s: string) => (s.trim() === "" ? null : s.trim());
  return {
    payerType: f.payerType, cardNumber: blank(f.cardNumber), insurerName: blank(f.insurerName),
    tpaName: isScheme(f.payerType) ? null : blank(f.tpaName), contactName: blank(f.contactName),
    contactPhone: blank(f.contactPhone), notes: blank(f.notes),
  };
}

const cardLabel: Record<PayerType, string> = {
  SELF: "", PMJAY: "Ayushman card number", MJPJAY: "MJPJAY / ration card number", INSURANCE: "Policy number",
  CORPORATE: "Employee ID or letter number",
};

/** Who pays for the stay: used on the admit screen and on the admission. */
export function PayerFields({ value, onChange, errors = {}, narrow = false }: {
  value: PayerForm; onChange: (v: PayerForm) => void; errors?: Record<string, string>; narrow?: boolean;
}) {
  const set = (k: keyof PayerForm, v: string) => onChange({ ...value, [k]: v });
  const t = value.payerType;
  return (
    <div className={`grid gap-4 ${narrow ? "" : "sm:grid-cols-2"}`}>
      <Field label="Who pays" error={errors["payer.payerType"]} className="sm:col-span-2">
        <div className="flex flex-wrap gap-2" role="radiogroup" aria-label="Who pays">
          {payerTypes.map((p) => (
            <button key={p} type="button" role="radio" aria-checked={t === p} onClick={() => set("payerType", p)}
                    className={`rounded-full border px-3 py-1.5 text-sm ${t === p ? "border-brand-600 bg-brand-600 text-white" : "border-rule bg-white hover:border-brand-500"}`}>
              {payerLabel[p]}
            </button>
          ))}
        </div>
      </Field>
      {t !== "SELF" && (
        <>
          <Field label={cardLabel[t]} error={errors["payer.cardNumber"]} className={isScheme(t) && !narrow ? "sm:col-span-2 sm:max-w-sm" : ""}>
            <input className="input" required maxLength={40} value={value.cardNumber} onChange={(e) => set("cardNumber", e.target.value)} />
          </Field>
          {t === "INSURANCE" && (
            <Field label="Insurance company" error={errors["payer.insurerName"]}>
              <input className="input" required maxLength={150} value={value.insurerName} onChange={(e) => set("insurerName", e.target.value)}
                     placeholder="For example: Star Health and Allied Insurance" />
            </Field>
          )}
          {t === "CORPORATE" && (
            <Field label="Company paying" error={errors["payer.insurerName"]}>
              <input className="input" required maxLength={150} value={value.insurerName} onChange={(e) => set("insurerName", e.target.value)} />
            </Field>
          )}
          {(t === "INSURANCE" || t === "CORPORATE") && (
            <Field label="TPA" hint="Leave empty if the insurer settles directly">
              <input className="input" maxLength={150} value={value.tpaName} onChange={(e) => set("tpaName", e.target.value)} placeholder="For example: Medi Assist TPA" />
            </Field>
          )}
          <div className={`grid gap-4 sm:col-span-2 ${narrow ? "" : "sm:grid-cols-2"}`}>
            <Field label="Claim contact" hint={isScheme(t) ? "Usually the Arogyamitra at the scheme desk" : "TPA desk or HR person who follows up"}>
              <input className="input" maxLength={150} value={value.contactName} onChange={(e) => set("contactName", e.target.value)} />
            </Field>
            <Field label="Contact's phone" error={errors["payer.contactPhone"]}>
              <input className="input" inputMode="numeric" maxLength={12} value={value.contactPhone} onChange={(e) => set("contactPhone", e.target.value.replace(/\D/g, ""))} />
            </Field>
          </div>
          <Field label="Note" className="sm:col-span-2">
            <input className="input" maxLength={300} value={value.notes} onChange={(e) => set("notes", e.target.value)}
                   placeholder={isScheme(t) ? "For example: card verified on the portal" : "For example: cashless, ₹3 lakh sum insured"} />
          </Field>
          <p className="text-xs text-slate-500 sm:col-span-2">
            {isScheme(t)
              ? "Cashless: the patient pays nothing for treatment the package covers. A draft claim opens with the admission."
              : "The patient pays what the payer does not approve. A draft claim opens with the admission."}
          </p>
        </>
      )}
    </div>
  );
}
