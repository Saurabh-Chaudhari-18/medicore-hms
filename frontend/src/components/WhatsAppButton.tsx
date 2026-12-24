"use client";

import { MessageCircle, X } from "lucide-react";
import { useEffect, useState } from "react";
import { api, ApiError } from "@/lib/api";
import { formatShortDateTime } from "@/lib/format";
import { useSession } from "@/lib/session";
import { consentFor, messageSenders, openWhatsApp, shortReason } from "@/lib/whatsapp";
import type { MessageType, WhatsAppPreview } from "@/lib/types";

/**
 * A "Send on WhatsApp" button for one message about one record (an appointment, a prescription, a report...).
 * Only ids go to the backend; it finds the patient, checks their agreement and number, writes the message in
 * their language and logs it. When the patient has not agreed, the button is disabled and says why.
 */
export function WhatsAppButton({ type, refId, patientId, label = "WhatsApp", small = false, allowed, reason, onSent }: {
  type: MessageType;
  refId: string;
  /** For the consent check before the button is pressed. */
  patientId?: string | null;
  label?: string;
  small?: boolean;
  /** Already known (for example from a list): skips the consent check. */
  allowed?: boolean;
  reason?: string | null;
  onSent?: () => void;
}) {
  const [state, setState] = useState<{ allowed: boolean; reason: string | null } | null>(
    allowed === undefined ? null : { allowed, reason: reason ?? null });
  const [open, setOpen] = useState(false);
  const me = useSession();
  const maySend = messageSenders[type].includes(me.role);

  useEffect(() => {
    if (!maySend) return;
    if (allowed !== undefined) {
      setState({ allowed, reason: reason ?? null });
      return;
    }
    if (!patientId) {
      setState({ allowed: true, reason: null });
      return;
    }
    let live = true;
    consentFor(patientId).then((c) => {
      if (live) setState(c ? { allowed: c.allowed, reason: c.reason } : { allowed: true, reason: null });
    });
    return () => { live = false; };
  }, [patientId, allowed, reason, maySend]);

  if (!maySend) return null;
  const disabled = state !== null && !state.allowed;
  const size = small ? "px-2.5 py-1 text-xs" : "";
  return (
    <span className="inline-flex flex-col items-start">
      <button type="button" className={`btn-secondary ${size}`} disabled={disabled || state === null}
              title={disabled ? state?.reason ?? undefined : `Open WhatsApp with this message`}
              onClick={() => setOpen(true)}>
        <MessageCircle className={`${small ? "h-3.5 w-3.5" : "h-4 w-4"} text-emerald-700`} aria-hidden />{label}
      </button>
      {disabled && <span className="mt-0.5 max-w-48 text-[11px] leading-tight text-slate-500" title={state?.reason ?? undefined}>{shortReason(state?.reason)}</span>}
      {open && <WhatsAppDialog type={type} refId={refId} onClose={() => setOpen(false)} onSent={onSent} />}
    </span>
  );
}

function WhatsAppDialog({ type, refId, onClose, onSent }: {
  type: MessageType; refId: string; onClose: () => void; onSent?: () => void;
}) {
  const [preview, setPreview] = useState<WhatsAppPreview | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [sent, setSent] = useState(false);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    api<WhatsAppPreview>(`/whatsapp/preview?type=${type}&refId=${encodeURIComponent(refId)}`)
      .then(setPreview)
      .catch((err) => setError(err instanceof ApiError ? err.message : "Could not prepare the message"));
  }, [type, refId]);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => { if (e.key === "Escape") onClose(); };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [onClose]);

  async function send() {
    setBusy(true);
    setError(null);
    try {
      await openWhatsApp({ type, refId });
      setSent(true);
      onSent?.();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not open WhatsApp");
    }
    setBusy(false);
  }

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-ink/40 p-4 text-left" role="dialog" aria-modal="true"
         aria-label="Send on WhatsApp" onClick={onClose}>
      <div className="card w-full max-w-lg" onClick={(e) => e.stopPropagation()}>
        <div className="mb-3 flex items-start justify-between gap-3">
          <div>
            <h2 className="text-base font-semibold">{preview?.label ?? "WhatsApp message"}</h2>
            {preview && (
              <p className="text-sm text-slate-500">
                To {preview.patientName} on {preview.phone} · {preview.language === "mr" ? "Marathi" : "English"}
              </p>
            )}
          </div>
          <button type="button" className="text-slate-400 hover:text-ink" onClick={onClose} aria-label="Close"><X className="h-5 w-5" /></button>
        </div>
        {error && <p role="alert" className="mb-3 rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-800">{error}</p>}
        {!preview && !error && <p className="py-6 text-center text-sm text-slate-500">Preparing the message…</p>}
        {preview && (
          <>
            {preview.text && (
              <pre className="mb-3 max-h-80 overflow-y-auto whitespace-pre-wrap rounded-md border border-rule bg-paper p-3 font-sans text-sm text-ink"
                   lang={preview.language}>{preview.text}</pre>
            )}
            {!preview.allowed && (
              <p className="mb-3 rounded-md border border-marigold-100 bg-marigold-50 px-3 py-2 text-sm text-marigold-700">{preview.reason}</p>
            )}
            {preview.lastSentAt && !sent && (
              <p className="mb-3 text-xs text-slate-500">This message was already opened in WhatsApp on {formatShortDateTime(preview.lastSentAt)}.</p>
            )}
            {sent ? (
              <div className="flex items-center justify-between gap-3">
                <p className="text-sm text-emerald-800">WhatsApp is open in a new tab. Check the message and press send there. This message is now in the patient&apos;s message log.</p>
                <button type="button" className="btn-secondary" onClick={onClose}>Done</button>
              </div>
            ) : (
              <div className="flex flex-wrap items-center gap-2">
                <button type="button" className="btn-primary" disabled={!preview.allowed || busy} onClick={send}>
                  <MessageCircle className="h-4 w-4" aria-hidden />{busy ? "Opening…" : "Open in WhatsApp"}
                </button>
                <button type="button" className="btn-secondary" onClick={onClose}>Cancel</button>
                <p className="w-full text-xs text-slate-500">Goes only to the patient&apos;s registered number. Opening it is recorded in the message log.</p>
              </div>
            )}
          </>
        )}
      </div>
    </div>
  );
}
