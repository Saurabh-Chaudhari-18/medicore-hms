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

export const deliveryModeLabel: Record<string, string> = {
  NORMAL: "Normal vaginal", VACUUM: "Vacuum-assisted", FORCEPS: "Forceps-assisted", BREECH: "Assisted breech", LSCS: "Caesarean (LSCS)",
};
/** Method of delivery as the civil birth report puts it. */
export const reportMethodLabel: Record<string, string> = {
  NORMAL: "Natural", VACUUM: "Forceps / vacuum", FORCEPS: "Forceps / vacuum", BREECH: "Natural", LSCS: "Caesarean",
};
export const labourOnsetLabel: Record<string, string> = { SPONTANEOUS: "Spontaneous", INDUCED: "Induced", NO_LABOUR: "No labour (planned caesarean)" };
export const perineumLabel: Record<string, string> = {
  INTACT: "Intact", EPISIOTOMY: "Episiotomy", TEAR_1: "First-degree tear", TEAR_2: "Second-degree tear", TEAR_3: "Third-degree tear",
  TEAR_4: "Fourth-degree tear", NOT_APPLICABLE: "Not applicable",
};
export const sexLabel: Record<string, string> = { MALE: "Boy", FEMALE: "Girl", AMBIGUOUS: "Ambiguous" };
export const resuscitationLabel: Record<string, string> = {
  NONE: "None needed", STIMULATION: "Stimulation", SUCTION: "Suction", BAG_MASK: "Bag and mask", INTUBATION: "Intubation", CPR: "Chest compressions",
};

/** "2.95 kg" from grams. */
export function kg(grams: number): string {
  return `${(grams / 1000).toFixed(2)} kg`;
}

/** Naegele's rule, as the server works it out: LMP plus one year, minus three months, plus seven days. */
export function eddNaegele(lmp: string): string {
  const [y, m, d] = lmp.split("-").map(Number);
  const targetMonth = m - 1 + 9; // +1 year -3 months
  const ty = y + Math.floor(targetMonth / 12);
  const tm = targetMonth % 12;
  const last = new Date(Date.UTC(ty, tm + 1, 0)).getUTCDate();
  return new Date(Date.UTC(ty, tm, Math.min(d, last) + 7)).toISOString().slice(0, 10);
}

function dayNumber(iso: string): number {
  const [y, m, d] = iso.split("-").map(Number);
  return Date.UTC(y, m - 1, d) / 86400000;
}

/** Gestational age in days on a date: from the LMP, or back from the scan EDD when there is one. */
export function gaDays(lmp: string, eddUsg: string | null, on: string): number {
  return eddUsg ? 280 - (dayNumber(eddUsg) - dayNumber(on)) : dayNumber(on) - dayNumber(lmp);
}

export function gaText(days: number): string {
  if (days < 0) return "before the LMP";
  const w = Math.floor(days / 7), d = days % 7;
  return `${w} week${w === 1 ? "" : "s"}${d ? ` ${d} day${d === 1 ? "" : "s"}` : ""}`;
}

/**
 * Colours for recharts, which needs plain colour strings. Kept in one place, matching the brand, slate and red
 * tokens in tailwind.config.ts and the existing IPD vitals chart, so a new theme changes them here only.
 */
export const CHART = {
  line: "#257de0", second: "#94a3b8", third: "#d97706", grid: "#E2E6EE", tick: "#64748b", alert: "#dc2626", good: "#059669",
};

export const fluidKindLabel: Record<string, string> = {
  ORAL: "Oral", IV: "IV fluids", FEED: "Feeds (RT)", BLOOD: "Blood products", URINE: "Urine", DRAIN: "Drain",
  NG_ASPIRATE: "RT aspirate", VOMIT: "Vomit", STOOL: "Stool",
};
export const INTAKE_KINDS = ["ORAL", "IV", "FEED", "BLOOD"];
export const OUTPUT_KINDS = ["URINE", "DRAIN", "NG_ASPIRATE", "VOMIT", "STOOL"];
export const VENT_MODES = ["VC-AC", "PC-AC", "SIMV", "PSV", "CPAP", "BiPAP", "NIV", "HFNC", "T-piece"];
export const INFUSION_UNITS = ["ml/hr", "mcg/kg/min", "mcg/min", "mg/hr", "units/hr", "mg/kg/hr"];

/** "+1,250 ml" / "−300 ml" */
export function ml(n: number, signed = false): string {
  const s = new Intl.NumberFormat("en-IN").format(Math.abs(n));
  return `${signed ? (n > 0 ? "+" : n < 0 ? "−" : "") : n < 0 ? "−" : ""}${s} ml`;
}

export const frequencyLabel: Record<string, string> = {
  OD: "Once a day", BD: "Twice a day", TDS: "Three times a day", QID: "Four times a day", Q4H: "Every 4 hours", Q6H: "Every 6 hours",
  Q8H: "Every 8 hours", Q12H: "Every 12 hours", HS: "At bedtime", STAT: "Once, now", SOS: "When needed",
};
export const routeLabel: Record<string, string> = {
  PO: "By mouth", IV: "IV", IM: "IM", SC: "Subcutaneous", SL: "Under the tongue", PR: "Rectal", NEB: "Nebulised", INH: "Inhaled",
  TOP: "On the skin", NG: "Through RT",
};

/** "14:00" in India time. */
export function clock(instant: string): string {
  return new Intl.DateTimeFormat("en-GB", { hour: "2-digit", minute: "2-digit", hour12: false, timeZone: "Asia/Kolkata" }).format(new Date(instant));
}
