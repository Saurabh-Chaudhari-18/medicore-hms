"use client";

import { Plus } from "lucide-react";
import Link from "next/link";
import { useEffect, useState } from "react";
import { Badge, Empty, Loading } from "@/components/ui";
import { api } from "@/lib/api";
import { surgeryBadge, surgeryStatusLabel } from "@/lib/clinical";
import { formatDate, formatRupees, formatTime } from "@/lib/format";
import type { SurgerySummary } from "@/lib/types";

/** The admission page's Surgery tab: this stay's operations, with a link to book one. */
export function AdmissionSurgeries({ admissionId, canBook }: { admissionId: string; canBook: boolean }) {
  const [list, setList] = useState<SurgerySummary[] | null>(null);
  useEffect(() => { api<SurgerySummary[]>(`/ot/surgeries?admissionId=${admissionId}`).then(setList).catch(() => setList([])); }, [admissionId]);
  return (
    <div className="space-y-4">
      {canBook && (
        <div className="flex justify-end">
          <Link href={`/ot/book?admissionId=${admissionId}`} className="btn-primary"><Plus className="h-4 w-4" aria-hidden />Book surgery</Link>
        </div>
      )}
      <div className="card p-0">
        {list === null ? <Loading /> : list.length === 0 ? <Empty>No surgery booked during this stay.</Empty> : (
          <ul className="divide-y divide-rule">
            {list.map((s) => (
              <li key={s.id}>
                <Link href={`/ot/${s.id}`} className="flex flex-wrap items-center gap-3 px-5 py-3 hover:bg-paper">
                  <div className="min-w-0 flex-1">
                    <p className="font-medium">{s.plannedProcedure}</p>
                    <p className="text-xs text-slate-500">
                      {s.surgeryNumber} · {formatDate(s.scheduledDate)} {formatTime(s.startTime)} · {s.otRoomName} · {s.surgeonName}
                    </p>
                  </div>
                  <span className="text-sm tabular-nums text-slate-500">{formatRupees(s.chargeAmount)}</span>
                  <Badge value={surgeryBadge[s.status]} label={surgeryStatusLabel[s.status]} />
                </Link>
              </li>
            ))}
          </ul>
        )}
      </div>
    </div>
  );
}
