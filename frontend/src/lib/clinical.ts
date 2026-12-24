import { ApiError } from "./api";

// Labels and small helpers for the clinical modules (operation theatre, maternity, ICU chart, medication chart).

export const anaesthesiaLabel: Record<string, string> = {
  GENERAL: "General", SPINAL: "Spinal", EPIDURAL: "Epidural", COMBINED_SPINAL_EPIDURAL: "Combined spinal-epidural",
  REGIONAL_BLOCK: "Regional block", LOCAL: "Local", SEDATION: "Sedation",
};

export const surgeryStatusLabel: Record<string, string> = {
  SCHEDULED: "Scheduled", IN_THEATRE: "In theatre", COMPLETED: "Completed", CANCELLED: "Cancelled",
};

/** Maps a surgery status onto the shared badge colours. */
export const surgeryBadge: Record<string, string> = {
  SCHEDULED: "BOOKED", IN_THEATRE: "IN_CONSULTATION", COMPLETED: "COMPLETED", CANCELLED: "CANCELLED",
};

export const checklistOptionLabel: Record<string, string> = {
  YES: "Yes", NO: "No", NOT_APPLICABLE: "Not applicable", YES_EQUIPMENT_READY: "Yes, equipment and help available",
  YES_ACCESS_PLANNED: "Yes, two IV lines or central access and fluids planned", NONE: "None", REPORTED: "Yes, written in remarks",
};

export const phaseShort: Record<string, string> = { SIGN_IN: "Sign in", TIME_OUT: "Time out", SIGN_OUT: "Sign out" };

/** "Tue, 24 Dec 2026" for a YYYY-MM-DD date. */
export function longDate(iso: string): string {
  const [y, m, d] = iso.split("-").map(Number);
  return new Intl.DateTimeFormat("en-IN", { weekday: "short", day: "numeric", month: "short", year: "numeric", timeZone: "UTC" })
    .format(new Date(Date.UTC(y, m - 1, d)));
}

/** Adds days to a YYYY-MM-DD date. */
export function addDays(iso: string, days: number): string {
  const [y, m, d] = iso.split("-").map(Number);
  return new Date(Date.UTC(y, m - 1, d + days)).toISOString().slice(0, 10);
}

/** The local date and time as a value for <input type="datetime-local">, in IST. */
export function nowLocalInput(): string {
  const parts = new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Kolkata", year: "numeric", month: "2-digit", day: "2-digit",
    hour: "2-digit", minute: "2-digit", hour12: false }).formatToParts(new Date());
  const get = (t: string) => parts.find((p) => p.type === t)?.value ?? "00";
  return `${get("year")}-${get("month")}-${get("day")}T${get("hour") === "24" ? "00" : get("hour")}:${get("minute")}`;
}

/** An IST datetime-local value ("2026-12-24T10:30") as an ISO instant. */
export function istToInstant(local: string): string {
  return new Date(`${local}:00+05:30`).toISOString();
}

/** Errors from the API as a message for the screen. */
export function messageOf(err: unknown, fallback: string): string {
  return err instanceof ApiError ? err.message : fallback;
}
