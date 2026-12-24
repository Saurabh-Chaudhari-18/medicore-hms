"use client";

import { MessageCircle } from "lucide-react";
import { useEffect, useState } from "react";
import { api } from "@/lib/api";
import { formatDateTime, formatShortDateTime } from "@/lib/format";
import { messageTypeLabel } from "@/lib/whatsapp";
import type { PatientDetail, WhatsAppLogEntry } from "@/lib/types";

/** On the patient's page: the language they read, their WhatsApp agreement, and every message sent to them. */
export function PatientMessagesPanel({ patient }: { patient: PatientDetail }) {
  const [log, setLog] = useState<WhatsAppLogEntry[] | null>(null);
  const [showAll, setShowAll] = useState(false);

  useEffect(() => {
    api<WhatsAppLogEntry[]>(`/whatsapp/messages?patientId=${patient.id}`).then(setLog).catch(() => setLog([]));
  }, [patient.id, patient.whatsappConsent]);

  const shown = showAll ? log ?? [] : (log ?? []).slice(0, 5);
  return (
    <div className="border-t border-rule pt-4">
      <dl className="mb-3 space-y-3 text-sm">
        <div>
          <dt className="text-[13px] text-slate-500">Language</dt>
          <dd className="mt-0.5">{patient.preferredLanguage === "mr" ? "मराठी (Marathi)" : "English"}</dd>
        </div>
        <div>
          <dt className="text-[13px] text-slate-500">WhatsApp messages</dt>
          <dd className="mt-0.5">
            {patient.whatsappConsent
              ? <>Agreed{patient.whatsappConsentAt ? ` on ${formatDateTime(patient.whatsappConsentAt).split(",")[0]}` : ""}, to {patient.phone}</>
              : <span className="text-slate-600">Not agreed. Messages cannot be sent until the patient says yes (Edit details).</span>}
          </dd>
        </div>
      </dl>
      <p className="mb-2 flex items-center gap-1.5 text-[13px] text-slate-500"><MessageCircle className="h-3.5 w-3.5" aria-hidden />Message log</p>
      {log === null ? <p className="text-sm text-slate-500">Loading…</p> : log.length === 0 ? (
        <p className="text-sm text-slate-500">No WhatsApp messages yet.</p>
      ) : (
        <ul className="space-y-2 text-sm">
          {shown.map((m) => (
            <li key={m.id}>
              <p className="font-medium">{messageTypeLabel[m.type] ?? m.label}</p>
              <p className="text-xs text-slate-500">
                {formatShortDateTime(m.sentAt)} · {m.sentByName ?? "—"} · to {m.phone} · {m.language === "mr" ? "Marathi" : "English"}
              </p>
              {m.body && (
                <details className="mt-1">
                  <summary className="cursor-pointer text-xs text-brand-600">Show message</summary>
                  <p className="mt-1 whitespace-pre-line rounded bg-paper p-2 text-xs text-slate-700" lang={m.language}>{m.body}</p>
                </details>
              )}
            </li>
          ))}
        </ul>
      )}
      {log && log.length > 5 && (
        <button type="button" className="mt-2 text-xs text-brand-600 hover:underline" onClick={() => setShowAll(!showAll)}>
          {showAll ? "Show fewer" : `Show all ${log.length}`}
        </button>
      )}
      <p className="mt-2 text-[11px] text-slate-400">Each entry is a message opened in WhatsApp by the staff member named.</p>
    </div>
  );
}
