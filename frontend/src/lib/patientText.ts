// Marathi for the patient-facing parts of printouts (prescription, discharge summary, lab report), in the same
// spirit as lib/bookingText.ts. Written for ordinary rural patients around Chopda; a native Marathi speaker at
// the hospital should read it once before it is used with patients.

import type { Lang } from "./bookingText";

export type PrintLang = "en" | "both";

const headingMr: Record<string, string> = {
  "Prescription": "औषधांची चिठ्ठी",
  "Patient": "रुग्ण",
  "Medicine": "औषध",
  "Dose": "मात्रा",
  "Frequency": "केव्हा घ्यावे",
  "Duration": "किती दिवस",
  "Instructions": "सूचना",
  "Advice": "सल्ला",
  "Follow-up on": "पुढील तपासणी",
  "Diagnosis": "निदान",
  "Investigations": "तपासण्या",
  "Discharge summary": "डिस्चार्ज सारांश",
  "Reason for admission": "दाखल होण्याचे कारण",
  "Final diagnosis": "अंतिम निदान",
  "Course in hospital": "हॉस्पिटलमधील उपचार",
  "Key investigations": "महत्त्वाच्या तपासण्या",
  "Advice on discharge": "घरी गेल्यावर घ्यायची काळजी",
  "Condition at discharge": "डिस्चार्जच्या वेळी प्रकृती",
  "Follow-up": "पुढील तपासणी",
  "As needed": "गरज असल्यास",
  "Laboratory report": "प्रयोगशाळा अहवाल",
  "Test": "तपासणी",
  "Result": "निकाल",
  "Unit": "एकक",
  "Reference range": "सामान्य मर्यादा",
  "Remarks": "शेरा",
};

/** "Final diagnosis" or, with Marathi, "Final diagnosis / अंतिम निदान". Unknown headings stay in English. */
export function bi(english: string, lang: PrintLang): string {
  const mr = headingMr[english];
  return lang === "both" && mr ? `${english} / ${mr}` : english;
}

/** Whole sentences printed for the patient, in both languages. */
export const printSentence = {
  warning: {
    en: "Return to the hospital at once if there is high fever, bleeding, breathlessness, severe pain or drowsiness.",
    mr: "जास्त ताप, रक्तस्राव, दम लागणे, खूप वेदना किंवा गुंगी आल्यास लगेच हॉस्पिटलमध्ये या.",
  },
  labLegend: {
    en: "H = above, L = below the reference range; * = differs from the expected result. Interpret with clinical findings.",
    mr: "H = सामान्यपेक्षा जास्त, L = सामान्यपेक्षा कमी, * = अपेक्षित निकालापेक्षा वेगळा. हा रिपोर्ट तुमच्या डॉक्टरांना दाखवा.",
  },
  medicines: {
    en: "Take the medicines as written. Do not stop them early without asking the doctor.",
    mr: "औषधे लिहिल्याप्रमाणे वेळेवर घ्या. डॉक्टरांना विचारल्याशिवाय औषधे मध्येच बंद करू नका.",
  },
} satisfies Record<string, Record<Lang, string>>;
