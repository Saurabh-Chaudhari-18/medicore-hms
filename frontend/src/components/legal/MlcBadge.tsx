"use client";

import { Siren } from "lucide-react";
import Link from "next/link";
import { useEffect, useState } from "react";
import { api } from "@/lib/api";
import { formatDateTime } from "@/lib/format";
import { useSession } from "@/lib/session";
import type { MlcFlag } from "@/lib/types";

/**
 * "MLC" on a patient or an admission that is a medico-legal case, so nobody discharges, transfers or hands over
 * belongings without remembering the police. Nurses see the badge only; doctors, reception and the admin can open it.
 */
export function MlcBadge({ patientId, admissionId }: { patientId?: string; admissionId?: string }) {
  const me = useSession();
  const [flags, setFlags] = useState<MlcFlag[]>([]);
  useEffect(() => {
    const q = admissionId ? `admissionId=${admissionId}` : patientId ? `patientId=${patientId}` : null;
    if (!q) return;
    api<MlcFlag[]>(`/mlc/flags?${q}`).then(setFlags).catch(() => setFlags([]));
  }, [patientId, admissionId]);
  if (flags.length === 0) return null;
  const f = flags[0];
  const canOpen = me.role === "ADMIN" || me.role === "RECEPTIONIST" || me.role === "DOCTOR";
  const label = (
    <>
      <Siren className="h-3.5 w-3.5" aria-hidden />
      <span>MLC</span>
      <span className="font-normal">{f.mlcNumber}, {f.caseTypeLabel.toLowerCase()}, {formatDateTime(f.arrivedAt).slice(0, 10)}</span>
      {!f.policeInformed && <span className="font-normal">· police not yet informed</span>}
      {flags.length > 1 && <span className="font-normal">· {flags.length - 1} more</span>}
    </>
  );
  const cls = "inline-flex flex-wrap items-center gap-1.5 rounded-full bg-red-50 px-2.5 py-0.5 text-xs font-semibold text-red-800 ring-1 ring-inset ring-red-200";
  return canOpen
    ? <Link href={`/mlc/${f.id}`} className={`${cls} hover:bg-red-100`} title="Medico-legal case: open the MLC record">{label}</Link>
    : <span className={cls} title="Medico-legal case: keep clothes and samples, and tell the doctor before discharge">{label}</span>;
}
