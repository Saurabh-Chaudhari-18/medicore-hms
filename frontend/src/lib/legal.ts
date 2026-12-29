// Labels for the legal records: the MLC register, consent forms and ABHA numbers.

export const mlcTypeLabel: Record<string, string> = {
  ROAD_ACCIDENT: "Road traffic accident", ASSAULT: "Assault", BURNS: "Burns", POISONING: "Poisoning", FALL: "Fall",
  DOG_BITE: "Dog bite", SNAKE_BITE: "Snake bite", SEXUAL_ASSAULT: "Sexual assault",
  UNKNOWN_UNCONSCIOUS: "Unknown or unconscious patient", BROUGHT_DEAD: "Brought dead", HANGING: "Hanging",
  DROWNING: "Drowning", ELECTRIC_SHOCK: "Electric shock", OTHER: "Other",
};

/** For the police letter in Marathi. Wording for the hospital to check. */
export const mlcTypeMarathi: Record<string, string> = {
  ROAD_ACCIDENT: "रस्ता अपघात", ASSAULT: "मारहाण", BURNS: "भाजणे", POISONING: "विषबाधा", FALL: "उंचावरून / खाली पडणे",
  DOG_BITE: "कुत्रा चावणे", SNAKE_BITE: "सर्पदंश", SEXUAL_ASSAULT: "लैंगिक अत्याचार",
  UNKNOWN_UNCONSCIOUS: "अनोळखी / बेशुद्ध रुग्ण", BROUGHT_DEAD: "मृतावस्थेत आणलेले", HANGING: "गळफास", DROWNING: "पाण्यात बुडणे",
  ELECTRIC_SHOCK: "विजेचा धक्का", OTHER: "इतर",
};

export const broughtByLabel: Record<string, string> = {
  POLICE: "Police", RELATIVE: "Relative", AMBULANCE_108: "Ambulance (108)", SELF: "Came by self", PASSER_BY: "Passer-by", OTHER: "Other",
};
export const broughtByMarathi: Record<string, string> = {
  POLICE: "पोलीस", RELATIVE: "नातेवाईक", AMBULANCE_108: "रुग्णवाहिका (१०८)", SELF: "स्वतः", PASSER_BY: "वाटसरू", OTHER: "इतर",
};

export const mlcOutcomeLabel: Record<string, string> = {
  ADMITTED: "Admitted", REFERRED: "Referred", DISCHARGED: "Discharged", DIED: "Died", ABSCONDED: "Absconded",
};
export const mlcOutcomeMarathi: Record<string, string> = {
  ADMITTED: "दाखल करून उपचार सुरू आहेत", REFERRED: "पुढील उपचारांसाठी पाठवले", DISCHARGED: "उपचार करून घरी सोडले",
  DIED: "मृत्यू", ABSCONDED: "न सांगता निघून गेले",
};

export const injuryNatureLabel: Record<string, string> = {
  ABRASION: "Abrasion", LACERATION: "Laceration", CONTUSION: "Contusion (bruise)", INCISED: "Incised wound", STAB: "Stab wound",
  PUNCTURE: "Puncture wound", BURN: "Burn", FRACTURE: "Fracture", BITE: "Bite", OTHER: "Other",
};

export const intimationModeLabel: Record<string, string> = { PHONE: "By phone", WRITTEN: "In writing", IN_PERSON: "In person" };

export const consentKindLabel: Record<string, string> = {
  GENERAL: "General consent for admission and treatment", SURGERY: "Consent for operation or procedure",
  ANAESTHESIA: "Consent for anaesthesia", HIGH_RISK: "High-risk consent", BLOOD_TRANSFUSION: "Consent for blood transfusion",
  DAMA: "Discharge against medical advice (DAMA / LAMA)", REFUSAL: "Refusal of treatment",
};
export const consentKindShort: Record<string, string> = {
  GENERAL: "General", SURGERY: "Operation", ANAESTHESIA: "Anaesthesia", HIGH_RISK: "High-risk", BLOOD_TRANSFUSION: "Blood",
  DAMA: "DAMA / LAMA", REFUSAL: "Refusal",
};
/** Made and recorded by doctors and nurses only. */
export const CLINICAL_CONSENTS = ["SURGERY", "ANAESTHESIA", "HIGH_RISK", "BLOOD_TRANSFUSION", "DAMA", "REFUSAL"];
export const SURGERY_CONSENTS = ["SURGERY", "ANAESTHESIA", "HIGH_RISK", "BLOOD_TRANSFUSION"];

export const consentStatusLabel: Record<string, string> = { PREPARED: "Waiting for signature", SIGNED: "Signed", WITHDRAWN: "Withdrawn" };
/** Consent status on the shared badge colours. */
export const consentBadge: Record<string, string> = { PREPARED: "PENDING", SIGNED: "COMPLETED", WITHDRAWN: "CANCELLED" };

export const relationshipMarathi: Record<string, string> = {
  Self: "स्वतः", Husband: "पती", Wife: "पत्नी", Father: "वडील", Mother: "आई", Son: "मुलगा", Daughter: "मुलगी", Brother: "भाऊ",
  Sister: "बहीण", Guardian: "पालक", "Other relative": "इतर नातेवाईक",
};

export const RELATIONSHIPS = ["Self", "Husband", "Wife", "Father", "Mother", "Son", "Daughter", "Brother", "Sister", "Guardian", "Other relative"];

/** "91-2345-6789-0123" while typing: digits only, dashes put in. */
export function formatAbhaInput(value: string): string {
  const d = value.replace(/\D/g, "").slice(0, 14);
  return [d.slice(0, 2), d.slice(2, 6), d.slice(6, 10), d.slice(10, 14)].filter(Boolean).join("-");
}

/** A month as "December 2026" for "2026-12". */
export function monthLabel(ym: string): string {
  const [y, m] = ym.split("-").map(Number);
  return new Intl.DateTimeFormat("en-IN", { month: "long", year: "numeric", timeZone: "UTC" }).format(new Date(Date.UTC(y, m - 1, 1)));
}

/** An ISO instant as an IST value for <input type="datetime-local">. */
export function instantToLocalInput(instant: string | null | undefined): string {
  if (!instant) return "";
  const parts = new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Kolkata", year: "numeric", month: "2-digit", day: "2-digit",
    hour: "2-digit", minute: "2-digit", hour12: false }).formatToParts(new Date(instant));
  const get = (t: string) => parts.find((p) => p.type === t)?.value ?? "00";
  return `${get("year")}-${get("month")}-${get("day")}T${get("hour") === "24" ? "00" : get("hour")}:${get("minute")}`;
}

/** The patient's address with the city, without saying the city twice. */
export function addressLine(address: string | null, city: string | null): string {
  if (!address) return city ?? "";
  return city && !address.toLowerCase().includes(city.toLowerCase()) ? `${address}, ${city}` : address;
}
