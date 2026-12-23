// Words on the public booking page, in English and Marathi.
// The Marathi is written for patients around Chopda; have a native speaker at the hospital read it
// once before the page goes live.

export type Lang = "en" | "mr";

export const bookingText = {
  en: {
    pageTitle: "Book an OPD appointment",
    pageLead: "Choose a doctor and a time. Pay the fee at the hospital when you come.",
    call: "Call",
    steps: ["Doctor", "Day and time", "Your details"],
    chooseDoctor: "Choose a doctor",
    fee: "Fee",
    opd: "OPD",
    callToBook: "Call the hospital to book",
    walkIn: "Open 24 hours. Come straight to the hospital, no booking needed.",
    visiting: "Visiting doctor",
    chooseTime: "Choose a day and time",
    change: "Change",
    today: "Today",
    tomorrow: "Tomorrow",
    closed: "No OPD",
    full: "Full",
    free: (n: number) => (n === 1 ? "1 place" : `${n} places`),
    morning: "Morning",
    afternoon: "Afternoon",
    evening: "Evening",
    noSlots: "No free time on this day. Please choose another day.",
    loading: "Loading…",
    yourDetails: "Patient details",
    name: "Patient's full name",
    namePlaceholder: "e.g. Ramesh Shinde",
    phone: "Mobile number",
    phoneHint: "We use this number to find your booking. No OTP is sent.",
    age: "Age in years",
    gender: "Gender",
    male: "Male",
    female: "Female",
    other: "Other",
    reason: "Reason for the visit (optional)",
    reasonPlaceholder: "e.g. fever for 3 days",
    consent: "I agree that the hospital may use these details to manage this appointment.",
    confirm: "Confirm booking",
    booking: "Booking…",
    back: "Back",
    confirmed: "Your appointment is booked",
    bookingNumber: "Booking number",
    showAtDesk: "Show this number at the reception counter and come 10 minutes early. You will get your token number there.",
    payAtHospital: "Fee, paid at the hospital",
    share: "Send to WhatsApp",
    bookAnother: "Book another appointment",
    manage: "View or cancel a booking",
    manageLead: "Enter the booking number and the mobile number used to book.",
    find: "Find booking",
    cancelBooking: "Cancel this booking",
    cancelSure: "Yes, cancel it",
    keep: "Keep it",
    cancelled: "This booking is cancelled",
    arrived: "You have checked in at the hospital",
    token: "Token",
    emergency: "In an emergency, do not wait for a booking. Come straight to Casualty or call",
    errors: {
      name: "Enter the patient's name",
      phone: "Enter a 10-digit mobile number",
      age: "Enter an age between 0 and 120",
      gender: "Choose a gender",
      consent: "Please tick the box to agree",
      SLOT_FULL: "This time was just taken. Please choose another time.",
      ALREADY_BOOKED: "This mobile number already has a booking with this doctor on that day.",
      TOO_MANY_OPEN: "This mobile number already has 3 upcoming bookings.",
      SLOT_NOT_OFFERED: "This time is no longer available. Please choose another time.",
      DATE_OUT_OF_RANGE: "Please choose a day within the next week.",
      BOOKING_NOT_FOUND: "No booking matches this number and mobile number.",
      CANNOT_CANCEL: "This booking can no longer be cancelled online. Please call the hospital.",
      HOSPITAL_NOT_FOUND: "This booking link is not valid. Please check it with the hospital.",
      TOO_MANY: "Too many attempts. Please wait a while and try again, or call the hospital.",
      generic: "Something went wrong. Please try again or call the hospital.",
    },
  },
  mr: {
    pageTitle: "ओपीडी अपॉइंटमेंट बुक करा",
    pageLead: "डॉक्टर आणि वेळ निवडा. फी हॉस्पिटलमध्ये आल्यावर भरा.",
    call: "फोन करा",
    steps: ["डॉक्टर", "दिवस व वेळ", "तुमची माहिती"],
    chooseDoctor: "डॉक्टर निवडा",
    fee: "फी",
    opd: "ओपीडी",
    callToBook: "बुकिंगसाठी हॉस्पिटलला फोन करा",
    walkIn: "२४ तास सुरू. बुकिंगची गरज नाही, थेट हॉस्पिटलमध्ये या.",
    visiting: "भेट देणारे डॉक्टर",
    chooseTime: "दिवस आणि वेळ निवडा",
    change: "बदला",
    today: "आज",
    tomorrow: "उद्या",
    closed: "ओपीडी नाही",
    full: "भरले",
    free: (n: number) => `${n} जागा`,
    morning: "सकाळ",
    afternoon: "दुपार",
    evening: "संध्याकाळ",
    noSlots: "या दिवशी वेळ उपलब्ध नाही. कृपया दुसरा दिवस निवडा.",
    loading: "लोड होत आहे…",
    yourDetails: "रुग्णाची माहिती",
    name: "रुग्णाचे पूर्ण नाव",
    namePlaceholder: "उदा. रमेश शिंदे",
    phone: "मोबाईल नंबर",
    phoneHint: "तुमचे बुकिंग शोधण्यासाठी हा नंबर वापरला जातो. OTP येणार नाही.",
    age: "वय (वर्षे)",
    gender: "लिंग",
    male: "पुरुष",
    female: "स्त्री",
    other: "इतर",
    reason: "भेटीचे कारण (ऐच्छिक)",
    reasonPlaceholder: "उदा. ३ दिवसांपासून ताप",
    consent: "या अपॉइंटमेंटसाठी हॉस्पिटलने ही माहिती वापरण्यास माझी संमती आहे.",
    confirm: "बुकिंग निश्चित करा",
    booking: "बुकिंग होत आहे…",
    back: "मागे",
    confirmed: "तुमची अपॉइंटमेंट बुक झाली",
    bookingNumber: "बुकिंग क्रमांक",
    showAtDesk: "हा क्रमांक रिसेप्शनवर दाखवा आणि १० मिनिटे आधी या. टोकन नंबर तिथे मिळेल.",
    payAtHospital: "फी (हॉस्पिटलमध्ये भरावी)",
    share: "WhatsApp वर पाठवा",
    bookAnother: "आणखी एक अपॉइंटमेंट बुक करा",
    manage: "बुकिंग पहा किंवा रद्द करा",
    manageLead: "बुकिंग क्रमांक आणि बुकिंगसाठी वापरलेला मोबाईल नंबर लिहा.",
    find: "बुकिंग शोधा",
    cancelBooking: "हे बुकिंग रद्द करा",
    cancelSure: "होय, रद्द करा",
    keep: "रद्द करू नका",
    cancelled: "हे बुकिंग रद्द झाले आहे",
    arrived: "तुम्ही हॉस्पिटलमध्ये नोंद केली आहे",
    token: "टोकन",
    emergency: "आपत्कालीन स्थितीत बुकिंगची वाट पाहू नका. थेट कॅज्युअल्टीमध्ये या किंवा फोन करा",
    errors: {
      name: "रुग्णाचे नाव लिहा",
      phone: "१० अंकी मोबाईल नंबर लिहा",
      age: "वय ० ते १२० मध्ये लिहा",
      gender: "लिंग निवडा",
      consent: "पुढे जाण्यासाठी संमतीच्या चौकटीत खूण करा",
      SLOT_FULL: "ही वेळ नुकतीच भरली. कृपया दुसरी वेळ निवडा.",
      ALREADY_BOOKED: "या मोबाईल नंबरवर त्या दिवशी या डॉक्टरांचे बुकिंग आधीच आहे.",
      TOO_MANY_OPEN: "या मोबाईल नंबरवर आधीच ३ बुकिंग आहेत.",
      SLOT_NOT_OFFERED: "ही वेळ आता उपलब्ध नाही. कृपया दुसरी वेळ निवडा.",
      DATE_OUT_OF_RANGE: "कृपया पुढील आठवड्यातील दिवस निवडा.",
      BOOKING_NOT_FOUND: "हा बुकिंग क्रमांक आणि मोबाईल नंबर जुळणारे बुकिंग सापडले नाही.",
      CANNOT_CANCEL: "हे बुकिंग आता ऑनलाइन रद्द करता येणार नाही. कृपया हॉस्पिटलला फोन करा.",
      HOSPITAL_NOT_FOUND: "ही बुकिंग लिंक चुकीची आहे. कृपया हॉस्पिटलकडून तपासा.",
      TOO_MANY: "खूप वेळा प्रयत्न झाले. थोड्या वेळाने पुन्हा प्रयत्न करा किंवा हॉस्पिटलला फोन करा.",
      generic: "काहीतरी चुकले. कृपया पुन्हा प्रयत्न करा किंवा हॉस्पिटलला फोन करा.",
    },
  },
} as const;

export type BookingText = (typeof bookingText)["en"];

/** Department names patients know them by. Anything not listed shows as the hospital wrote it. */
const departmentMr: Record<string, string> = {
  "General Medicine": "जनरल मेडिसिन (फिजिशियन)",
  "Obstetrics & Gynaecology": "स्त्रीरोग व प्रसूती",
  "Gynaecology": "स्त्रीरोग",
  "Orthopaedics": "अस्थिरोग (हाडांचे डॉक्टर)",
  "Paediatrics": "बालरोग",
  "General Surgery": "जनरल सर्जरी",
  "Casualty & Emergency": "कॅज्युअल्टी व आपत्कालीन",
  "ENT": "कान, नाक, घसा",
  "Ophthalmology": "नेत्ररोग",
  "Cardiology": "हृदयरोग",
};

export function departmentName(name: string, lang: Lang): string {
  return lang === "mr" ? departmentMr[name] ?? name : name;
}

const dayMr: Record<string, string> = {
  mon: "सोम", tue: "मंगळ", wed: "बुध", thu: "गुरु", fri: "शुक्र", sat: "शनि", sun: "रवि",
};

/** "Mon to Sat" → "सोम ते शनि". Text it does not recognise is left as it is. */
export function opdDaysText(days: string | null, lang: Lang): string {
  if (!days) return "";
  if (lang === "en") return days;
  if (/^(all days|daily|every day)$/i.test(days.trim())) return "रोज";
  return days
    .replace(/\b(mon|tue|wed|thu|fri|sat|sun)[a-z]*\b/gi, (m) => dayMr[m.slice(0, 3).toLowerCase()] ?? m)
    .replace(/\bto\b/gi, "ते")
    .replace(/\band\b/gi, "व");
}

/** "18:15" → "6:15", shown under a Morning / Afternoon / Evening heading. */
export function slotLabel(time: string): string {
  const [h, m] = time.split(":").map(Number);
  const hour = h % 12 === 0 ? 12 : h % 12;
  return `${hour}:${String(m).padStart(2, "0")}`;
}

export function slotPart(time: string): "morning" | "afternoon" | "evening" {
  const h = Number(time.split(":")[0]);
  return h < 12 ? "morning" : h < 16 ? "afternoon" : "evening";
}

/** A slot with its part of the day, for the confirmation: "Thu 24 Dec, 6:15 evening". */
export function slotWithPart(time: string, lang: Lang): string {
  const part = bookingText[lang][slotPart(time)];
  return lang === "mr" ? `${part} ${slotLabel(time)}` : `${slotLabel(time)} ${part.toLowerCase()}`;
}

export function dayLabel(iso: string, lang: Lang, today: string): { top: string; bottom: string } {
  const d = new Date(`${iso}T00:00:00`);
  const t = bookingText[lang];
  const tomorrow = new Date(`${today}T00:00:00`);
  tomorrow.setDate(tomorrow.getDate() + 1);
  const isTomorrow = d.getTime() === tomorrow.getTime();
  const locale = lang === "mr" ? "mr-IN" : "en-IN";
  const weekday = new Intl.DateTimeFormat(locale, { weekday: "short" }).format(d);
  const date = new Intl.DateTimeFormat(locale, { day: "numeric", month: "short" }).format(d);
  return { top: iso === today ? t.today : isTomorrow ? t.tomorrow : weekday, bottom: date };
}

export function longDate(iso: string, lang: Lang): string {
  const d = new Date(`${iso}T00:00:00`);
  return new Intl.DateTimeFormat(lang === "mr" ? "mr-IN" : "en-IN", { weekday: "long", day: "numeric", month: "long" }).format(d);
}
