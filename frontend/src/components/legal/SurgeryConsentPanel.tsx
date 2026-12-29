"use client";

import { Check, FilePen, TriangleAlert } from "lucide-react";
import Link from "next/link";
import { useState } from "react";
import { Badge, Field } from "@/components/ui";
import { formatDateTime } from "@/lib/format";
import { consentBadge, consentStatusLabel } from "@/lib/legal";
import type { ConsentBrief, SurgeryDetail } from "@/lib/types";

/**
 * The consent gate on a surgery: the signed consent for the operation and for anaesthesia, made for this surgery.
 * Without them only the operating surgeon can take an emergency case into theatre, with a reason that is kept.
 */
export function SurgeryConsentPanel({ d, onOverride }: { d: SurgeryDetail; onOverride: (reason: string) => void }) {
  const s = d.surgery;
  const gate = d.consentForms;
  const [reason, setReason] = useState("");
  const [open, setOpen] = useState(false);
  const scheduled = s.status === "SCHEDULED";
  const base = `/consents/new?patientId=${s.patientId}&surgeryId=${s.id}${s.admissionId ? `&admissionId=${s.admissionId}` : ""}`;
  return (
    <section className="card space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 className="font-semibold">Consent</h2>
        {gate.ready && <span className="inline-flex items-center gap-1 text-sm text-emerald-800"><Check className="h-4 w-4" aria-hidden />Both signed</span>}
      </div>
      <ul className="divide-y divide-rule text-sm">
        <Row label="Consent for the operation" c={gate.surgeryConsent} href={`${base}&kind=SURGERY`} canPrepare={s.status !== "CANCELLED" && s.status !== "COMPLETED"} />
        <Row label="Consent for anaesthesia" c={gate.anaesthesiaConsent} href={`${base}&kind=ANAESTHESIA`} canPrepare={s.status !== "CANCELLED" && s.status !== "COMPLETED"} />
      </ul>
      {(s.status !== "CANCELLED" && s.status !== "COMPLETED") && (
        <p className="text-xs text-slate-500">Other forms for this surgery (high-risk, blood): <Link className="text-brand-600 hover:underline" href={`${base}&kind=HIGH_RISK`}>high-risk</Link>, <Link className="text-brand-600 hover:underline" href={`${base}&kind=BLOOD_TRANSFUSION`}>blood transfusion</Link>.</p>
      )}
      {d.consentOverride && (
        <div className="alert-strip">
          <TriangleAlert className="mt-0.5 h-4 w-4 shrink-0 text-red-700" aria-hidden />
          <span>Taken into theatre without signed consent by {d.consentOverride.byName} on {formatDateTime(d.consentOverride.at)}: {d.consentOverride.reason}</span>
        </div>
      )}
      {scheduled && !gate.ready && d.canOverrideConsent && (
        <div className="border-t border-rule pt-3">
          {!open ? (
            <button className="text-sm text-red-700 hover:underline" onClick={() => setOpen(true)}>Emergency: go ahead without signed consent</button>
          ) : (
            <div className="space-y-2 rounded-md border border-red-200 bg-red-50 p-3">
              <Field label="Why the operation cannot wait for signed consent" hint="Kept on the surgery with your name and the time. Take the consent from the family as soon as you can.">
                <textarea className="input min-h-16" maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)}
                          placeholder="For example: unconscious after the accident, no relative reachable, bleeding" />
              </Field>
              <div className="flex gap-2">
                <button className="btn-primary" disabled={reason.trim().length < 10} onClick={() => onOverride(reason)}>Move into theatre now</button>
                <button className="btn-secondary" onClick={() => setOpen(false)}>Cancel</button>
              </div>
            </div>
          )}
        </div>
      )}
    </section>
  );
}

function Row({ label, c, href, canPrepare }: { label: string; c: ConsentBrief | null; href: string; canPrepare: boolean }) {
  return (
    <li className="flex flex-wrap items-center justify-between gap-2 py-2">
      <span className="min-w-0">
        <span className="font-medium">{label}</span>
        <span className="block text-xs text-slate-500">
          {!c ? "Not prepared yet" : c.status === "SIGNED" ? `${c.consentNumber}, signed by ${c.signerName} on ${formatDateTime(c.signedAt)}` : `${c.consentNumber}, not signed yet`}
        </span>
      </span>
      <span className="flex items-center gap-3">
        {c && <Badge value={consentBadge[c.status]} label={consentStatusLabel[c.status]} />}
        {c ? <Link href={`/consents/${c.id}`} className="inline-flex items-center gap-1 text-brand-600 hover:underline"><FilePen className="h-3.5 w-3.5" aria-hidden />Open</Link>
          : canPrepare && <Link href={href} className="btn-secondary">Prepare</Link>}
      </span>
    </li>
  );
}
