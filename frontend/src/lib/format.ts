// Display helpers. Dates and times are shown in India Standard Time, as DD-MM-YYYY.

const inr = new Intl.NumberFormat("en-IN", { style: "currency", currency: "INR", minimumFractionDigits: 2 });

export function formatINR(value: number | string | null | undefined): string {
  return inr.format(Number(value ?? 0));
}

/** "2026-12-22" -> "22-12-2026" */
export function formatDate(isoDate: string | null | undefined): string {
  if (!isoDate) return "—";
  const [y, m, d] = isoDate.slice(0, 10).split("-");
  return `${d}-${m}-${y}`;
}

const dateTime = new Intl.DateTimeFormat("en-IN", {
  day: "2-digit",
  month: "2-digit",
  year: "numeric",
  hour: "2-digit",
  minute: "2-digit",
  timeZone: "Asia/Kolkata",
});

/** "22-12-2026, 12:54 pm" in IST, matching formatDate. */
export function formatDateTime(instant: string | null | undefined): string {
  return instant ? dateTime.format(new Date(instant)).replace(/\//g, "-") : "—";
}

/** "14:30:00" -> "14:30" */
export function formatTime(time: string | null | undefined): string {
  return time ? time.slice(0, 5) : "—";
}

/** Today's date in IST as YYYY-MM-DD, whatever the computer's own time zone. */
export function todayIST(): string {
  return new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Kolkata" }).format(new Date());
}

export const genderLabel: Record<string, string> = { MALE: "Male", FEMALE: "Female", OTHER: "Other" };

export function ageGender(age: number, gender: string | null | undefined): string {
  return `${age} y${gender ? ", " + (genderLabel[gender] ?? gender) : ""}`;
}

export const appointmentStatusLabel: Record<string, string> = {
  BOOKED: "Booked",
  WAITING: "Waiting",
  IN_CONSULTATION: "With doctor",
  COMPLETED: "Completed",
  CANCELLED: "Cancelled",
};

export const invoiceStatusLabel: Record<string, string> = {
  UNPAID: "Unpaid",
  PARTIALLY_PAID: "Part paid",
  PAID: "Paid",
};

export const paymentModeLabel: Record<string, string> = { CASH: "Cash", UPI: "UPI", CARD: "Card", BANK: "Bank transfer" };

/** A fresh key for one payment attempt, so a retried request is recorded only once. */
export function newIdempotencyKey(): string {
  if (typeof crypto !== "undefined" && "randomUUID" in crypto) {
    return crypto.randomUUID();
  }
  return `${Date.now()}-${Math.random().toString(36).slice(2)}`;
}

export const wardTypeLabel: Record<string, string> = {
  GENERAL: "General", SEMI_PRIVATE: "Semi-private", PRIVATE: "Private", ICU: "ICU",
};

export const chargeCategoryLabel: Record<string, string> = {
  BED: "Bed charges", DOCTOR_VISIT: "Doctor visits", SERVICE: "Services", PROCEDURE: "Procedures",
  LAB: "Laboratory", PHARMACY: "Pharmacy", OT: "Operation theatre", RADIOLOGY: "X-ray and ultrasound", CONSUMABLES: "Consumables",
};

export const labStatusLabel: Record<string, string> = {
  ORDERED: "Sample due", COLLECTED: "In progress", COMPLETED: "Report ready", CANCELLED: "Cancelled",
};

/** "22 Dec, 10:40 am" in IST: compact, for lists and timelines. */
export function formatShortDateTime(instant: string | null | undefined): string {
  if (!instant) return "—";
  return new Intl.DateTimeFormat("en-IN", { day: "numeric", month: "short", hour: "numeric", minute: "2-digit", timeZone: "Asia/Kolkata" })
    .format(new Date(instant));
}

/** Whole rupees, for big figures: "₹1,24,500". */
export function formatRupees(value: number | string | null | undefined): string {
  return new Intl.NumberFormat("en-IN", { style: "currency", currency: "INR", maximumFractionDigits: 0 }).format(Number(value ?? 0));
}
