import type { Consciousness, News2Risk, ShiftName } from "./types";

// Labels and small helpers for the ward nursing screens: vitals chart with NEWS2, handover, diet, favourites.

export const riskLabel: Record<News2Risk, string> = {
  LOW: "Low", LOW_MEDIUM: "Low-medium", MEDIUM: "Medium", HIGH: "High",
};

/** What the RCP asks the ward to do at each risk level, in the words used on the ward. */
export const riskAction: Record<News2Risk, string> = {
  LOW: "Continue routine observations.",
  LOW_MEDIUM: "One reading scored 3: tell the nurse in charge and the duty doctor now.",
  MEDIUM: "Urgent review by the duty doctor. Observations every hour.",
  HIGH: "Emergency: call the doctor at once and consider ICU. Watch continuously.",
};

/** Pill classes for the risk. Alert colours only for low-medium and above; low stays quiet. */
export const riskPill: Record<News2Risk, string> = {
  LOW: "bg-slate-100 text-slate-700",
  LOW_MEDIUM: "bg-amber-50 text-amber-900 ring-1 ring-inset ring-amber-300",
  MEDIUM: "bg-red-50 text-red-800 ring-1 ring-inset ring-red-300",
  HIGH: "bg-red-700 text-white",
};

export const consciousnessLabel: Record<Consciousness, string> = {
  ALERT: "Alert", CONFUSION: "New confusion", VOICE: "Responds to voice", PAIN: "Responds to pain", UNRESPONSIVE: "Unresponsive",
};
export const consciousnessShort: Record<Consciousness, string> = { ALERT: "A", CONFUSION: "C", VOICE: "V", PAIN: "P", UNRESPONSIVE: "U" };

export const shiftLabel: Record<ShiftName, string> = { MORNING: "Morning", EVENING: "Evening", NIGHT: "Night" };
export const shiftMarathi: Record<ShiftName, string> = { MORNING: "सकाळ", EVENING: "संध्याकाळ", NIGHT: "रात्र" };

export const partLabel: Record<string, string> = {
  respRate: "Resp. rate", spo2: "SpO₂", oxygen: "Air or oxygen", bpSystolic: "Upper BP", pulse: "Pulse",
  consciousness: "Consciousness", temperatureC: "Temperature",
};

/** Diet names in English and Marathi, as the kitchen list prints them (the server sends the same). */
export const dietNames: Record<string, [string, string]> = {
  NORMAL: ["Normal diet", "साधा आहार"], SOFT: ["Soft diet", "मऊ आहार"], LIQUID: ["Liquid diet", "पातळ आहार"],
  CLEAR_LIQUID: ["Clear liquid diet", "पारदर्शक पातळ आहार"], DIABETIC: ["Diabetic diet", "मधुमेही आहार"], LOW_SALT: ["Low salt diet", "कमी मिठाचा आहार"],
  RENAL: ["Renal (kidney) diet", "किडनीसाठी आहार"], HIGH_PROTEIN: ["High protein diet", "जास्त प्रथिनयुक्त आहार"],
  NIL_BY_MOUTH: ["Nil by mouth", "तोंडाने काहीही देऊ नये"], OTHER: ["Other", "इतर"],
};

export const dietOrder = ["NORMAL", "SOFT", "LIQUID", "CLEAR_LIQUID", "DIABETIC", "LOW_SALT", "RENAL", "HIGH_PROTEIN", "NIL_BY_MOUTH", "OTHER"];

/** "08:00:00" or "08:00" as "8:00 am". */
export function clockTime(t: string): string {
  const [h, m] = t.split(":").map(Number);
  const suffix = h >= 12 ? "pm" : "am";
  const hour = h % 12 === 0 ? 12 : h % 12;
  return `${hour}:${String(m).padStart(2, "0")} ${suffix}`;
}

/** The time of an instant in India, "2:35 pm". */
export function istClock(instant: string): string {
  return new Intl.DateTimeFormat("en-IN", { hour: "numeric", minute: "2-digit", hour12: true, timeZone: "Asia/Kolkata" })
    .format(new Date(instant)).toLowerCase();
}

/** "29-12 2:35 pm": short day and time for chart tables. */
export function dayClock(instant: string): string {
  const d = new Date(instant);
  const parts = new Intl.DateTimeFormat("en-GB", { day: "2-digit", month: "2-digit", timeZone: "Asia/Kolkata" }).format(d).replace("/", "-");
  return `${parts} ${istClock(instant)}`;
}

/** Fahrenheit to Celsius, one decimal. */
export function fToC(f: number): number {
  return Math.round(((f - 32) * 5) / 9 * 10) / 10;
}
export function cToF(c: number): number {
  return Math.round((c * 9) / 5 * 10 + 320) / 10;
}

/** A number field's text as a number or null. */
export function num(v: string): number | null {
  return v.trim() === "" ? null : Number(v);
}

export function mlText(n: number | null | undefined): string {
  return n === null || n === undefined ? "—" : `${n.toLocaleString("en-IN")}`;
}
