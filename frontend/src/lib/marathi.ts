import type { Role } from "./api";

// Marathi names shown under the English ones in the menu and on the counter board, the way the
// hospital's own boards are painted. Plain words staff use (with the English loanwords they say aloud:
// ओपीडी, बिल, स्क्रीन). A screen missing from this list simply shows its English name.
// Other modules may add their own entries here, keyed by the menu item's href.
export const navMarathi: Record<string, string> = {
  "/dashboard": "आजचा आढावा",
  "/patients": "रुग्ण",
  "/appointments": "भेटी आणि रांग",
  "/worklist": "माझी यादी",
  "/billing": "ओपीडी बिल",
  "/ipd": "खाटा आणि दाखल रुग्ण",
  "/lab": "प्रयोगशाळा",
  "/pharmacy": "औषध विभाग",
  "/display": "प्रतीक्षा कक्षाची स्क्रीन",
  "/settings/online-booking": "ऑनलाइन बुकिंग",
  "/settings/doctors": "डॉक्टर",
  "/settings/services": "सेवा आणि शुल्क",
  "/departments": "विभाग",
  "/settings/staff": "कर्मचारी खाती",
  "/audit": "बदलांची नोंद",
  "/account": "माझे खाते",
  "/follow-ups": "पुढील तपासणी आणि आठवण",
  "/ot": "शस्त्रक्रिया विभाग (ओटी)",
  "/icu": "आयसीयू आणि पीआयसीयू",
  "/maternity": "प्रसूती विभाग",
  "/maternity/births": "जन्म नोंदवही",
  "/ipd/medicine-round": "औषधांची फेरी",
  "/settings/ot": "ओटी आणि शस्त्रक्रिया यादी",
  "/daily-summary": "दिवसाचा सारांश",
  "/claims": "योजना आणि विमा दावे",
  "/cash": "दिवसअखेर रोख",
  "/accounts/export": "लेखापालासाठी फाइल",
  "/settings/whatsapp": "व्हॉट्सॲप संदेश",
  "/settings/hospital": "रुग्णालयाची माहिती आणि GSTIN",
  "/settings/packages": "योजना पॅकेज",
  "/pharmacy/gst": "औषधांचे GST दर",
  "/radiology": "क्ष-किरण आणि सोनोग्राफी",
  "/radiology/form-f-monthly": "फॉर्म एफ मासिक अहवाल",
  "/settings/radiology": "क्ष-किरण, सोनोग्राफी यादी आणि PCPNDT",
  "/mlc": "एमएलसी नोंदवही",
  "/settings/consent-forms": "संमतीपत्रांचे नमुने",
  "/favourites": "नेहमीची प्रिस्क्रिप्शन",
  "/ward/handover": "शिफ्ट हँडओव्हर",
  "/ward/diet": "आहार यादी",
  "/settings/ward-shifts": "शिफ्टच्या वेळा",
  "/pharmacy/counter": "काउंटर विक्री",
  "/pharmacy/controlled": "नियंत्रित औषधे नोंदवही",
  "/store": "ओटी व वॉर्ड साहित्य भांडार",
  "/bmw": "जैव-वैद्यकीय कचरा नोंदवही",
};

/** Menu section names as shown (the data in navigation.ts keeps its own names). */
export const sectionNames: Record<string, { en: string; mr: string }> = {
  Hospital: { en: "Hospital", mr: "रुग्णालय" },
  Registers: { en: "Registers", mr: "नोंदवह्या" },
  "Hospital setup": { en: "Hospital setup", mr: "व्यवस्था" },
  Clinical: { en: "Clinical", mr: "उपचार विभाग" },
  Money: { en: "Money", mr: "पैसे आणि हिशोब" },
};

/** The desk each role works at, for the counter board at the top of the menu. */
export const deskName: Record<Role, { en: string; mr: string }> = {
  ADMIN: { en: "Administration", mr: "प्रशासन" },
  RECEPTIONIST: { en: "Reception desk", mr: "स्वागत कक्ष" },
  DOCTOR: { en: "Consulting room", mr: "तपासणी कक्ष" },
  CASHIER: { en: "Cash counter", mr: "कॅश काउंटर" },
  NURSE: { en: "Nursing station", mr: "परिचारिका कक्ष" },
  LAB_TECH: { en: "Laboratory", mr: "प्रयोगशाळा" },
  PHARMACIST: { en: "Pharmacy counter", mr: "औषध विभाग" },
};

/** Today's date in Marathi, with Devanagari digits: "शुक्रवार, २५ डिसेंबर". */
export function marathiDate(d: Date): string {
  return new Intl.DateTimeFormat("mr-IN", { weekday: "long", day: "numeric", month: "long", timeZone: "Asia/Kolkata" }).format(d);
}
