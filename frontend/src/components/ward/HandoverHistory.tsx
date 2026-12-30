"use client";

import { Stamp } from "@/components/Stamp";
import { CircleCheck, History } from "lucide-react";
import { useEffect, useState } from "react";
import { Empty, ErrorBanner, Field, Loading } from "@/components/ui";
import { api } from "@/lib/api";
import { longDate, messageOf } from "@/lib/clinical";
import { formatShortDateTime } from "@/lib/format";
import type { ClinicalAmendment, HandoverNote } from "@/lib/types";
import { shiftLabel } from "@/lib/ward";

const PARTS = [["situation", "S", "Situation"], ["background", "B", "Background"], ["assessment", "A", "Assessment"], ["recommendation", "R", "Recommendation"]] as const;

/** Every handover note for one admission, newest first. */
export function HandoverHistory({ admissionId }: { admissionId: string }) {
  const [list, setList] = useState<HandoverNote[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    api<HandoverNote[]>(`/ward/admissions/${admissionId}/handovers`).then(setList).catch((err) => setError(messageOf(err, "Could not load the handover notes")));
  }, [admissionId]);
  if (!list) return error ? <ErrorBanner message={error} /> : <Loading />;
  if (list.length === 0) return <div className="card"><Empty>No handover notes yet. Nurses write them on the Ward handover screen.</Empty></div>;
  return <ol className="space-y-3">{list.map((n) => <li key={n.id}><HandoverNoteCard note={n} showShift /></li>)}</ol>;
}

/** One SBAR note with who wrote it and who received it; nurses can receive it or correct it with a reason. */
export function HandoverNoteCard({ note, showShift = false, canAmend = false, onChanged }: {
  note: HandoverNote; showShift?: boolean; canAmend?: boolean; onChanged?: (n: HandoverNote) => void;
}) {
  const [n, setN] = useState(note);
  const [amending, setAmending] = useState(false);
  const [draft, setDraft] = useState({ situation: note.situation, background: note.background ?? "", assessment: note.assessment ?? "", recommendation: note.recommendation ?? "", reason: "" });
  const [history, setHistory] = useState<ClinicalAmendment[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => setN(note), [note]);

  async function receive() {
    setError(null);
    try {
      const x = await api<HandoverNote>(`/ward/handovers/${n.id}/receive`, { method: "POST" });
      setN(x); onChanged?.(x);
    } catch (err) { setError(messageOf(err, "Could not mark it received")); }
  }
  async function amend() {
    setError(null);
    try {
      const x = await api<HandoverNote>(`/ward/handovers/${n.id}/amend`, { method: "POST", body: JSON.stringify(draft) });
      setN(x); setAmending(false); setHistory(null); onChanged?.(x);
    } catch (err) { setError(messageOf(err, "Could not save the correction")); }
  }

  return (
    <div className="rounded-md border border-rule bg-white p-3 text-sm">
      {showShift && <p className="mb-1.5 text-[13px] font-medium text-slate-600">{shiftLabel[n.shift]} shift, {longDate(n.shiftDate)} · bed {n.bedCode}, {n.wardName}</p>}
      <ErrorBanner message={error} />
      {amending ? (
        <div className="space-y-2">
          {PARTS.map(([k, , label]) => (
            <Field key={k} label={label}>
              <textarea className="input min-h-12" maxLength={1000} value={draft[k]} onChange={(e) => setDraft({ ...draft, [k]: e.target.value })} />
            </Field>
          ))}
          <Field label="Reason for the correction *"><input className="input" maxLength={300} value={draft.reason} onChange={(e) => setDraft({ ...draft, reason: e.target.value })} /></Field>
          <div className="flex gap-2"><button className="btn-primary" onClick={amend}>Save correction</button><button className="btn-secondary" onClick={() => setAmending(false)}>Cancel</button></div>
        </div>
      ) : (
        <dl className="grid grid-cols-[1.5rem_1fr] gap-x-2 gap-y-1">
          {PARTS.map(([k, letter, label]) => n[k] ? [
            <dt key={`${k}t`} className="font-condensed text-base font-semibold text-brand-700" title={label}>{letter}</dt>,
            <dd key={`${k}d`} className="whitespace-pre-line">{n[k]}</dd>,
          ] : null)}
        </dl>
      )}
      <div className="mt-2 flex flex-wrap items-center gap-x-3 gap-y-1 border-t border-rule pt-2 text-xs text-slate-600">
        <span>Written by {n.writtenByName}, {formatShortDateTime(n.writtenAt)}</span>
        {n.receivedAt ? (
          <Stamp name={n.receivedByName} note={<>Received by {n.receivedByName}, {formatShortDateTime(n.receivedAt)}</>} title={`Received by ${n.receivedByName}`}
                 classic={<span className="inline-flex items-center gap-1 text-emerald-800"><CircleCheck className="h-3.5 w-3.5" aria-hidden />Received by {n.receivedByName}, {formatShortDateTime(n.receivedAt)}</span>} />
        ) : <span className="font-medium text-amber-900">Not yet received</span>}
        {n.amendmentCount > 0 && (
          <button className="inline-flex items-center gap-1 text-amber-900 hover:underline" onClick={async () => {
            setHistory(history ? null : await api<ClinicalAmendment[]>(`/ward/handovers/${n.id}/amendments`));
          }}><History className="h-3.5 w-3.5" aria-hidden />Corrected {n.amendmentCount}×</button>
        )}
        <span className="ml-auto flex gap-2">
          {n.canReceive && <button className="btn-primary px-3 py-1 text-xs" onClick={receive}>Mark received</button>}
          {canAmend && !amending && <button className="text-brand-600 hover:underline" onClick={() => setAmending(true)}>Correct</button>}
        </span>
      </div>
      {history && (
        <ul className="mt-2 space-y-1 rounded bg-amber-50 px-3 py-2 text-xs">
          {history.map((a) => <li key={a.id}><b>{a.amendedByName}</b>, {formatShortDateTime(a.createdAt)}: {a.reason}. <span className="text-slate-600">Before: {String(a.previous.situation ?? "")}</span></li>)}
        </ul>
      )}
    </div>
  );
}
