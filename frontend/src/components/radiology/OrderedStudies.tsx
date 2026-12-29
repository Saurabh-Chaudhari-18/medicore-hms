"use client";

import Link from "next/link";
import { Badge } from "@/components/ui";
import { formatShortDateTime } from "@/lib/format";
import { imagingStatusBadge, imagingStatusLabel } from "@/lib/radiology";
import type { ImagingOrderSummary } from "@/lib/types";

/** A short list of studies with their status and a link to the signed report (used on consultations, admissions, patients). */
export function OrderedStudies({ orders, linkToWorklist = true }: { orders: ImagingOrderSummary[]; linkToWorklist?: boolean }) {
  return (
    <ul className="divide-y divide-rule">
      {orders.map((o) => (
        <li key={o.id} className="flex flex-wrap items-center justify-between gap-2 py-2 text-sm">
          <div className="min-w-0">
            <p className="font-medium">
              {linkToWorklist ? <Link href={`/radiology/${o.id}`} className="link">{o.studyName}</Link> : o.studyName}
              {o.urgent && <span className="ml-2 rounded bg-red-50 px-1.5 py-0.5 text-xs font-semibold text-red-700">Urgent</span>}
            </p>
            <p className="text-xs text-slate-500">
              {formatShortDateTime(o.orderedAt)}{o.referredBy ? `, ${o.referredBy}` : ""}
              {o.formFSerial && <>, Form F {o.formFSerial}</>}
              {o.amendmentCount > 0 && <>, corrected {o.amendmentCount}×</>}
            </p>
          </div>
          <div className="flex items-center gap-2">
            <Badge value={imagingStatusBadge[o.status]} label={imagingStatusLabel[o.status]} />
            {o.status === "REPORTED" && <Link href={`/print/radiology/${o.id}`} className="text-sm text-brand-600 hover:underline">Report</Link>}
          </div>
        </li>
      ))}
    </ul>
  );
}
