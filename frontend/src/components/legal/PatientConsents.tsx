"use client";

import { FilePen, Plus } from "lucide-react";
import Link from "next/link";
import { useEffect, useState } from "react";
import { Badge } from "@/components/ui";
import { api } from "@/lib/api";
import { formatShortDateTime } from "@/lib/format";
import { consentBadge, consentKindShort, consentStatusLabel } from "@/lib/legal";
import type { ConsentSummary } from "@/lib/types";

/** The consents of a patient, or of one admission, with a way to prepare a new one. */
export function PatientConsents({ patientId, admissionId, canPrepare = true, compact = false }: {
  patientId: string;
  admissionId?: string;
  canPrepare?: boolean;
  compact?: boolean;
}) {
  const [list, setList] = useState<ConsentSummary[] | null>(null);
  useEffect(() => {
    api<ConsentSummary[]>(`/consents?${admissionId ? `admissionId=${admissionId}` : `patientId=${patientId}`}`)
      .then(setList).catch(() => setList([]));
  }, [patientId, admissionId]);
  const newHref = `/consents/new?patientId=${patientId}${admissionId ? `&admissionId=${admissionId}` : ""}`;
  if (list === null) return null;
  const shown = compact ? list.slice(0, 6) : list;

  return (
    <div className={compact ? "border-t border-rule pt-4" : "card space-y-3"}>
      <div className="mb-2 flex items-center justify-between gap-2">
        <p className={compact ? "text-sm font-semibold" : "font-semibold"}>Consent forms</p>
        {canPrepare && <Link href={newHref} className="inline-flex items-center gap-1 text-sm text-brand-600 hover:underline"><Plus className="h-3.5 w-3.5" aria-hidden />Prepare</Link>}
      </div>
      {list.length === 0 ? <p className="text-sm text-slate-500">No consent forms yet.</p> : (
        <ul className="space-y-2 text-sm">
          {shown.map((c) => (
            <li key={c.id} className="flex items-start justify-between gap-2">
              <span className="min-w-0">
                <Link href={`/consents/${c.id}`} className="inline-flex items-center gap-1 font-medium text-brand-600 hover:underline">
                  <FilePen className="h-3.5 w-3.5 shrink-0" aria-hidden />{consentKindShort[c.kind]}
                </Link>
                <span className="block text-xs text-slate-500">
                  {c.consentNumber}, {formatShortDateTime(c.signedAt ?? c.createdAt)}{c.surgeryNumber ? `, ${c.surgeryNumber}` : ""}
                  {c.signerName ? `, signed by ${c.signerName}` : ""}
                </span>
              </span>
              <Badge value={consentBadge[c.status]} label={consentStatusLabel[c.status]} />
            </li>
          ))}
        </ul>
      )}
      {compact && list.length > shown.length && <p className="mt-2 text-xs text-slate-500">{list.length - shown.length} older on the patient&apos;s admissions.</p>}
    </div>
  );
}
