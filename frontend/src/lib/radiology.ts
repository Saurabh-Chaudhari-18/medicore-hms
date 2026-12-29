import type { ImagingStatus, Modality } from "./types";

export const modalityLabel: Record<Modality, string> = { XRAY: "X-ray", USG: "Ultrasound", OTHER: "Other" };

export const imagingStatusLabel: Record<ImagingStatus, string> = {
  ORDERED: "Waiting",
  PERFORMED: "Done, report pending",
  REPORTED: "Report signed",
};

/** Badge colours from the shared set: haldi = waiting, teal = in progress, emerald = done. */
export const imagingStatusBadge: Record<ImagingStatus, string> = {
  ORDERED: "WAITING",
  PERFORMED: "IN_CONSULTATION",
  REPORTED: "COMPLETED",
};

export const sourceLabel: Record<string, string> = { OPD: "OPD", IPD: "Ward", WALK_IN: "Walk-in" };

export const procedures = [
  "Ultrasonography, transabdominal",
  "Ultrasonography, transvaginal",
  "Ultrasonography with colour Doppler",
];

/** The law on the sex of the foetus, shown on every obstetric ultrasound screen and printed on Form F. */
export const sexNotice = {
  en: "Disclosure of the sex of the foetus is prohibited by law (PC&PNDT Act, 1994). Sex determination is not done at this centre.",
  // Marathi wording for the hospital to check against the notice displayed in its ultrasound room.
  mr: "गर्भाचे लिंग सांगणे कायद्याने प्रतिबंधित आहे (पीसीपीएनडीटी कायदा, १९९४). या केंद्रात गर्भलिंग निदान केले जात नाही.",
};

export function womanDeclaration(name: string | null | undefined) {
  const n = name?.trim() || "________________";
  return {
    en: `I, Mrs. ${n} (name of the pregnant woman), declare that by undergoing ultrasonography/image scanning etc. I do not want to know the sex of my foetus.`,
    // Marathi wording marked for the hospital to check against its printed Marathi Form F.
    mr: `मी, श्रीमती ${n} (गर्भवती स्त्रीचे नाव), असे जाहीर करते की सोनोग्राफी / इमेज स्कॅनिंग इत्यादी करून घेताना मला माझ्या गर्भाचे लिंग जाणून घ्यायचे नाही.`,
  };
}

export function doctorDeclaration(doctor: string | null | undefined, woman: string | null | undefined) {
  return `I, ${doctor?.trim() || "________________"} (name of the person conducting ultrasonography/image scanning), declare that while `
    + `conducting ultrasonography/image scanning on Ms. ${woman?.trim() || "________________"} (name of the pregnant woman), I have neither `
    + "detected nor disclosed the sex of her foetus to anybody in any manner.";
}

export const indicationsHelp = "The list follows Form F, Section B (non-invasive). Check the numbers and wording against the printed Form F "
  + "your hospital uses before relying on this list; tell the admin if they differ.";

/** "12 weeks 3 days" */
export function gaText(weeks: number | null | undefined, days: number | null | undefined): string {
  if (weeks === null || weeks === undefined) return "—";
  return `${weeks} week${weeks === 1 ? "" : "s"}${days ? ` ${days} day${days === 1 ? "" : "s"}` : ""}`;
}

/** The previous month as YYYY-MM in India time. */
export function lastMonthIST(): string {
  const today = new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Kolkata" }).format(new Date());
  const [y, m] = today.split("-").map(Number);
  const d = new Date(Date.UTC(y, m - 2, 1));
  return `${d.getUTCFullYear()}-${String(d.getUTCMonth() + 1).padStart(2, "0")}`;
}

export function monthName(month: string): string {
  const [y, m] = month.split("-").map(Number);
  return new Date(Date.UTC(y, m - 1, 1)).toLocaleDateString("en-IN", { month: "long", year: "numeric", timeZone: "UTC" });
}

/** A datetime-local value ("2026-12-29T10:15") for now in India time. */
export function nowLocalIST(): string {
  const parts = new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Kolkata", year: "numeric", month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit", hour12: false,
  }).formatToParts(new Date());
  const get = (t: string) => parts.find((p) => p.type === t)?.value ?? "00";
  return `${get("year")}-${get("month")}-${get("day")}T${get("hour") === "24" ? "00" : get("hour")}:${get("minute")}`;
}

/** "2026-12-29T10:15" typed as India time, to an ISO instant. */
export function istLocalToIso(local: string): string {
  return new Date(`${local}:00+05:30`).toISOString();
}
