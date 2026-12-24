"use client";

import { ShieldCheck } from "lucide-react";
import Link from "next/link";
import { FormEvent, useCallback, useEffect, useState } from "react";
import { payerBody, PayerFields, payerFormFrom, type PayerForm } from "@/components/PayerFields";
import { Badge, ErrorBanner } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { claimBadge, claimStatusLabel } from "@/lib/money";
import { useSession } from "@/lib/session";
import type { AdmissionPayer } from "@/lib/types";

/** Who pays for this stay, the claim's status, and a way to change the payer. Sits in the admission's side panel. */
export function AdmissionPayerCard({ admissionId, onChanged }: { admissionId: string; onChanged?: () => void }) {
  const me = useSession();
  const [payer, setPayer] = useState<AdmissionPayer | null>(null);
  const [editing, setEditing] = useState(false);
  const [form, setForm] = useState<PayerForm | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [busy, setBusy] = useState(false);
  const seesClaims = ["ADMIN", "CASHIER", "RECEPTIONIST"].includes(me.role);

  const load = useCallback(() => {
    api<AdmissionPayer>(`/claims/admissions/${admissionId}/payer`).then(setPayer).catch(() => setPayer(null));
  }, [admissionId]);
  useEffect(load, [load]);

  if (!payer) return null;

  async function save(e: FormEvent) {
    e.preventDefault();
    if (!form) return;
    setBusy(true);
    setError(null);
    setErrors({});
    try {
      const saved = await api<AdmissionPayer>(`/claims/admissions/${admissionId}/payer`, { method: "PUT", body: JSON.stringify(payerBody(form)) });
      setPayer(saved);
      setEditing(false);
      onChanged?.();
    } catch (err) {
      if (err instanceof ApiError) {
        setError(err.message);
        setErrors(Object.fromEntries(Object.entries(err.fields ?? {}).map(([k, v]) => [`payer.${k}`, v])));
      }
    }
    setBusy(false);
  }

  return (
    <div className="border-t border-rule pt-3">
      <div className="flex items-center justify-between">
        <p className="text-[13px] text-slate-500">Payment by</p>
        {payer.canEdit && !editing && (
          <button type="button" className="text-sm text-brand-600 hover:underline" onClick={() => { setForm(payerFormFrom(payer)); setEditing(true); }}>
            Change
          </button>
        )}
      </div>
      {!editing ? (
        <div className="mt-0.5 space-y-1">
          <p className="flex items-center gap-1.5 font-medium">
            {payer.payerType !== "SELF" && <ShieldCheck className="h-4 w-4 text-brand-600" aria-hidden />}{payer.payerLabel}
          </p>
          {payer.cardNumber && <p className="text-slate-600">{payer.payerType === "INSURANCE" ? "Policy" : payer.payerType === "CORPORATE" ? "ID" : "Card"} {payer.cardNumber}</p>}
          {(payer.insurerName || payer.tpaName) && <p className="text-slate-600">{[payer.insurerName, payer.tpaName].filter(Boolean).join(" · ")}</p>}
          {payer.contactName && <p className="text-slate-600">Contact: {payer.contactName}{payer.contactPhone ? `, ${payer.contactPhone}` : ""}</p>}
          {payer.claim && (
            <p className="flex flex-wrap items-center gap-2 pt-1">
              {seesClaims
                ? <Link href={`/claims/${payer.claim.id}`} className="text-brand-600 hover:underline">{payer.claim.claimNumber}</Link>
                : <span>{payer.claim.claimNumber}</span>}
              <Badge value={claimBadge[payer.claim.status]} label={claimStatusLabel[payer.claim.status]} />
            </p>
          )}
        </div>
      ) : form && (
        <form onSubmit={save} className="mt-2 space-y-3">
          <ErrorBanner message={error} />
          <PayerFields value={form} onChange={setForm} errors={errors} narrow />
          <div className="flex gap-2">
            <button className="btn-primary" disabled={busy}>{busy ? "Saving…" : "Save payer"}</button>
            <button type="button" className="btn-secondary" onClick={() => setEditing(false)}>Cancel</button>
          </div>
        </form>
      )}
    </div>
  );
}
