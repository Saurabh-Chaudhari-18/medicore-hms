// Labels and small helpers for the stores screens: controlled drugs, the consumables store, biomedical waste.
import { ApiError } from "./api";
import type { BmwLocation, DrugSchedule, StoreCategory, StoreIssueKind } from "./types";

export const scheduleLabel: Record<DrugSchedule, string> = {
  NONE: "Not scheduled", H: "Schedule H", H1: "Schedule H1", X: "Schedule X", NARCOTIC: "Narcotic (NDPS)",
};

/** What each schedule means at the counter, in a line the pharmacist can act on. */
export const scheduleRule: Record<DrugSchedule, string> = {
  NONE: "Sold without a prescription.",
  H: "Sold on a doctor's prescription.",
  H1: "Prescription needed. A counter sale records the doctor's name, address and registration number, and goes into the H1 register.",
  X: "Never at the counter: only against this hospital's consultation or admission. Kept in the Schedule X register.",
  NARCOTIC: "Never at the counter: only against this hospital's consultation or admission. Kept in the narcotics register.",
};

export const storeCategoryLabel: Record<StoreCategory, string> = {
  GLOVES: "Gloves", SYRINGES: "Syringes and needles", IV: "IV cannulas and sets", SUTURES: "Sutures", CATHETERS: "Catheters and tubes",
  DRESSINGS: "Gauze and dressings", MASKS_GOWNS: "Masks, gowns and caps", DRAPES: "Drapes", OTHER: "Other",
};

export const issueKindLabel: Record<StoreIssueKind, string> = {
  TO_WARD: "To a ward", TO_OT: "To the theatre store", PATIENT: "To a patient", SURGERY: "To a surgery", USE: "Ward / theatre use",
};

export const storeMoveLabel: Record<string, string> = {
  RECEIPT: "Received", TRANSFER_OUT: "Sent on", TRANSFER_IN: "Arrived", ISSUE: "Issued", RETURN: "Returned",
};

export const bmwLocationLabel: Record<BmwLocation, string> = { HOSPITAL: "Whole hospital", WARD: "Ward", OT: "Operation theatre" };

/** The four colour categories of the Bio-Medical Waste Management Rules, 2016. */
export const bmwCategories = [
  { key: "yellow", label: "Yellow", mr: "पिवळा", hint: "Soiled dressings, body parts, discarded medicines", dot: "bg-marigold-400" },
  { key: "red", label: "Red", mr: "लाल", hint: "Contaminated plastics: tubing, catheters, gloves, IV sets", dot: "bg-red-600" },
  { key: "white", label: "White", mr: "पांढरा", hint: "Sharps in the translucent puncture-proof box", dot: "bg-white ring-1 ring-slate-400" },
  { key: "blue", label: "Blue", mr: "निळा", hint: "Glass: broken vials, ampoules, slides", dot: "bg-brand-600" },
] as const;
export type BmwColour = (typeof bmwCategories)[number]["key"];

/** "2026-12" for today in India. */
export function thisMonth(): string {
  return new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Kolkata", year: "numeric", month: "2-digit" }).format(new Date()).slice(0, 7);
}

/** "2026-12" -> "December 2026" */
export function monthLabel(month: string): string {
  const [y, m] = month.split("-").map(Number);
  return new Intl.DateTimeFormat("en-IN", { month: "long", year: "numeric", timeZone: "UTC" }).format(new Date(Date.UTC(y, m - 1, 1)));
}

export function kg(value: number | string | null | undefined): string {
  return Number(value ?? 0).toLocaleString("en-IN", { minimumFractionDigits: 2, maximumFractionDigits: 2 });
}

/** The first field error ("Red kg: must be less than or equal to 1000") if there is one, else the message. */
export function errorText(err: unknown, fallback: string): string {
  if (!(err instanceof ApiError)) return fallback;
  const first = Object.entries(err.fields ?? {})[0];
  if (!first) return err.message;
  const field = first[0].replace(/^lines\[(\d+)\]\./, (_, n) => `line ${Number(n) + 1}, `)
    .replace(/([a-z])([A-Z])/g, "$1 $2").replace(/Kg$/, "kg").toLowerCase();
  return `Check ${field}: ${first[1]}`;
}

export function newKey(): string {
  return typeof crypto !== "undefined" && "randomUUID" in crypto ? crypto.randomUUID() : `${Date.now()}-${Math.random()}`;
}
