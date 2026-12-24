// WhatsApp messages through ordinary wa.me links: the backend writes the message, logs it and returns the link;
// the browser opens WhatsApp with the message ready, and a staff member presses send there.

import { api, type Role } from "./api";
import type { MessageType, WhatsAppConsent, WhatsAppSendResult } from "./types";

export const messageTypeLabel: Record<MessageType, string> = {
  APPOINTMENT_CONFIRMATION: "Appointment confirmation",
  APPOINTMENT_REMINDER: "Appointment reminder",
  PRESCRIPTION: "Prescription",
  LAB_REPORT_READY: "Lab report ready",
  OPD_RECEIPT: "OPD payment receipt",
  IPD_BILL: "Inpatient bill amount",
  DISCHARGE: "Discharge advice",
  FOLLOW_UP_REMINDER: "Follow-up reminder",
  DAILY_SUMMARY: "Owner's daily summary",
};

/** Who may send each message; the backend enforces the same rule. Used only to hide buttons. */
export const messageSenders: Record<MessageType, Role[]> = {
  APPOINTMENT_CONFIRMATION: ["ADMIN", "RECEPTIONIST"],
  APPOINTMENT_REMINDER: ["ADMIN", "RECEPTIONIST"],
  PRESCRIPTION: ["DOCTOR", "PHARMACIST"],
  LAB_REPORT_READY: ["ADMIN", "RECEPTIONIST", "LAB_TECH", "DOCTOR"],
  OPD_RECEIPT: ["ADMIN", "CASHIER"],
  IPD_BILL: ["ADMIN", "CASHIER", "RECEPTIONIST"],
  DISCHARGE: ["ADMIN", "RECEPTIONIST", "DOCTOR", "NURSE"],
  FOLLOW_UP_REMINDER: ["ADMIN", "RECEPTIONIST"],
  DAILY_SUMMARY: ["ADMIN"],
};

/** A short reason for a disabled button; the full sentence goes in its tooltip. */
export function shortReason(reason: string | null | undefined): string {
  if (!reason) return "";
  if (reason.startsWith("The patient has not agreed")) return "No WhatsApp consent";
  if (reason.startsWith("The registered mobile number")) return "Mobile number not valid";
  if (reason.startsWith("Your role")) return "Not for your role";
  if (reason.startsWith("This number is not a registered")) return "Not registered: call instead";
  return reason;
}

// Many buttons on one screen ask about consent together: one request per screen, not one per row.
const cache = new Map<string, { value: WhatsAppConsent; at: number }>();
let pending: { ids: Set<string>; waiters: (() => void)[] } | null = null;
const CACHE_MS = 30_000;

export function forgetConsent(patientId: string) {
  cache.delete(patientId);
}

export function consentFor(patientId: string): Promise<WhatsAppConsent | null> {
  const hit = cache.get(patientId);
  if (hit && Date.now() - hit.at < CACHE_MS) return Promise.resolve(hit.value);
  if (!pending) {
    const batch = { ids: new Set<string>(), waiters: [] as (() => void)[] };
    pending = batch;
    setTimeout(async () => {
      pending = null;
      try {
        const list = await api<WhatsAppConsent[]>(`/whatsapp/consent?patientIds=${[...batch.ids].join(",")}`);
        const now = Date.now();
        list.forEach((c) => cache.set(c.patientId, { value: c, at: now }));
      } catch {
        // Leave the cache empty: the buttons then ask again when pressed.
      }
      batch.waiters.forEach((w) => w());
    }, 30);
  }
  const batch = pending;
  batch.ids.add(patientId);
  return new Promise((resolve) => batch.waiters.push(() => resolve(cache.get(patientId)?.value ?? null)));
}

/**
 * Opens WhatsApp with the message. The new tab is opened at once (inside the click), so the browser does not
 * block it, and pointed at WhatsApp when the backend has logged the message and returned the link.
 */
export async function openWhatsApp(body: { type: MessageType; refId: string } | null, sendPath = "/whatsapp/send"): Promise<WhatsAppSendResult> {
  const tab = window.open("about:blank", "_blank");
  try {
    const result = await api<WhatsAppSendResult>(sendPath, { method: "POST", body: body ? JSON.stringify(body) : undefined });
    if (tab) {
      tab.opener = null;
      tab.location.href = result.url;
    } else {
      window.location.href = result.url;
    }
    return result;
  } catch (err) {
    tab?.close();
    throw err;
  }
}
