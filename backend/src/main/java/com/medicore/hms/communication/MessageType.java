package com.medicore.hms.communication;

import com.medicore.hms.identity.Role;

import java.util.List;
import java.util.Set;

/**
 * The WhatsApp messages the hospital sends, who may send each one, the placeholders its wording can use,
 * and the built-in wording in English and Marathi (used until the admin writes the hospital's own).
 *
 * The Marathi was written for ordinary rural patients; a native Marathi speaker at the hospital should
 * read it once before it is used with patients.
 */
public enum MessageType {

    APPOINTMENT_CONFIRMATION("Appointment confirmation",
            Set.of(Role.ADMIN, Role.RECEPTIONIST),
            List.of("patient", "doctor", "department", "date", "time", "token", "hospital", "hospital_phone"),
            """
            Namaste {patient}.
            Your appointment with {doctor} ({department}) at {hospital} is confirmed for {date}, {time}.
            Token number: {token}.
            Please come 10 minutes early and bring your old prescriptions and reports.
            For help call {hospital_phone}.""",
            """
            नमस्कार {patient}.
            {hospital} येथे {doctor} ({department}) यांच्याकडे तुमची अपॉइंटमेंट {date}, {time} ला निश्चित झाली आहे.
            टोकन क्रमांक: {token}.
            कृपया १० मिनिटे आधी या आणि जुनी औषधांची चिठ्ठी व रिपोर्ट सोबत आणा.
            मदतीसाठी फोन: {hospital_phone}."""),

    APPOINTMENT_REMINDER("Appointment reminder",
            Set.of(Role.ADMIN, Role.RECEPTIONIST),
            List.of("patient", "doctor", "department", "date", "time", "hospital", "hospital_phone"),
            """
            Namaste {patient}.
            Reminder: your appointment with {doctor} ({department}) at {hospital} is on {date}, {time}.
            Please come 10 minutes early. If you cannot come, please call {hospital_phone}.""",
            """
            नमस्कार {patient}.
            आठवण: {hospital} येथे {doctor} ({department}) यांच्याकडे तुमची अपॉइंटमेंट {date}, {time} ला आहे.
            कृपया १० मिनिटे आधी या. येणे शक्य नसल्यास {hospital_phone} वर फोन करा."""),

    PRESCRIPTION("Prescription",
            Set.of(Role.DOCTOR, Role.PHARMACIST),
            List.of("patient", "doctor", "date", "medicines", "follow_up", "hospital", "hospital_phone"),
            """
            Namaste {patient}.
            Your medicines from {doctor} ({date}):
            {medicines}
            Next check-up: {follow_up}.
            Take the medicines as written. If you feel worse, come to the hospital at once.
            {hospital}, {hospital_phone}""",
            """
            नमस्कार {patient}.
            {doctor} यांनी {date} ला दिलेली औषधे:
            {medicines}
            पुढील तपासणी: {follow_up}.
            औषधे सांगितल्याप्रमाणे घ्या. त्रास वाढल्यास लगेच हॉस्पिटलमध्ये या.
            {hospital}, फोन: {hospital_phone}"""),

    LAB_REPORT_READY("Lab report ready",
            Set.of(Role.ADMIN, Role.RECEPTIONIST, Role.LAB_TECH, Role.DOCTOR),
            List.of("patient", "doctor", "report_no", "date", "hospital", "hospital_phone"),
            """
            Namaste {patient}.
            Your lab report ({report_no}) is ready at {hospital}.
            Please collect it from the lab counter and show it to {doctor}. Bring this message or your hospital card.
            For questions call {hospital_phone}.""",
            """
            नमस्कार {patient}.
            {hospital} येथे तुमचा लॅब रिपोर्ट ({report_no}) तयार आहे.
            कृपया लॅब काउंटरवरून रिपोर्ट घ्या आणि {doctor} यांना दाखवा. येताना हा मेसेज किंवा हॉस्पिटल कार्ड सोबत आणा.
            अधिक माहितीसाठी फोन: {hospital_phone}."""),

    OPD_RECEIPT("OPD payment receipt",
            Set.of(Role.ADMIN, Role.CASHIER),
            List.of("patient", "amount", "date", "receipt_no", "bill_no", "total", "balance", "hospital", "hospital_phone"),
            """
            Namaste {patient}.
            {hospital} has received {amount} on {date}. Receipt no. {receipt_no}.
            Bill {bill_no}: total {total}, balance due {balance}.
            Thank you.""",
            """
            नमस्कार {patient}.
            {hospital} येथे {date} ला {amount} जमा झाले. पावती क्रमांक {receipt_no}.
            बिल {bill_no}: एकूण {total}, बाकी {balance}.
            धन्यवाद."""),

    IPD_BILL("Inpatient bill amount",
            Set.of(Role.ADMIN, Role.CASHIER, Role.RECEPTIONIST),
            List.of("patient", "admission_no", "date", "total", "paid", "balance", "hospital", "hospital_phone"),
            """
            Namaste.
            Bill for {patient} ({admission_no}) at {hospital} up to {date}:
            Total {total}, paid {paid}, balance {balance}.
            For details please meet the billing counter or call {hospital_phone}.""",
            """
            नमस्कार.
            {hospital} येथे {patient} ({admission_no}) यांचे {date} पर्यंतचे बिल:
            एकूण {total}, भरलेले {paid}, बाकी {balance}.
            अधिक माहितीसाठी बिलिंग काउंटरला भेटा किंवा {hospital_phone} वर फोन करा."""),

    DISCHARGE("Discharge advice",
            Set.of(Role.ADMIN, Role.RECEPTIONIST, Role.DOCTOR, Role.NURSE),
            List.of("patient", "doctor", "date", "advice", "follow_up", "hospital", "hospital_phone"),
            """
            Namaste {patient}.
            You were discharged from {hospital} on {date}.
            Doctor's advice: {advice}
            Next check-up: {follow_up} with {doctor}.
            Come back at once if there is high fever, bleeding, breathlessness, severe pain or drowsiness. Phone {hospital_phone}.""",
            """
            नमस्कार {patient}.
            {date} ला {hospital} मधून तुम्हाला डिस्चार्ज मिळाला.
            डॉक्टरांचा सल्ला: {advice}
            पुढील तपासणी: {follow_up}, {doctor}.
            जास्त ताप, रक्तस्राव, दम लागणे, खूप वेदना किंवा गुंगी आल्यास लगेच हॉस्पिटलमध्ये या. फोन: {hospital_phone}."""),

    FOLLOW_UP_REMINDER("Follow-up reminder",
            Set.of(Role.ADMIN, Role.RECEPTIONIST),
            List.of("patient", "doctor", "date", "hospital", "hospital_phone"),
            """
            Namaste {patient}.
            Your follow-up check-up date with {doctor}: {date}.
            Please come to the {hospital} OPD, or call {hospital_phone} to fix a time.
            Bring your prescription and reports.""",
            """
            नमस्कार {patient}.
            {doctor} यांच्याकडे पुढील तपासणीची तारीख: {date}.
            कृपया {hospital} ओपीडीमध्ये या, किंवा वेळ ठरवण्यासाठी {hospital_phone} वर फोन करा.
            येताना औषधांची चिठ्ठी व रिपोर्ट सोबत आणा."""),

    DAILY_SUMMARY("Owner's daily summary",
            Set.of(Role.ADMIN),
            List.of("hospital", "date", "summary"),
            """
            {hospital}
            Daily summary for {date}
            {summary}""",
            """
            {hospital}
            {date} चा दैनंदिन अहवाल
            {summary}""");

    private final String label;
    private final Set<Role> senders;
    private final List<String> placeholders;
    private final String defaultEnglish;
    private final String defaultMarathi;

    MessageType(String label, Set<Role> senders, List<String> placeholders, String defaultEnglish, String defaultMarathi) {
        this.label = label;
        this.senders = senders;
        this.placeholders = placeholders;
        this.defaultEnglish = defaultEnglish;
        this.defaultMarathi = defaultMarathi;
    }

    public String label() { return label; }
    public Set<Role> senders() { return senders; }
    public List<String> placeholders() { return placeholders; }

    public String defaultBody(String language) {
        return "mr".equals(language) ? defaultMarathi : defaultEnglish;
    }

    /** Messages that go to a patient; the daily summary goes to the owner instead. */
    public boolean toPatient() {
        return this != DAILY_SUMMARY;
    }
}
