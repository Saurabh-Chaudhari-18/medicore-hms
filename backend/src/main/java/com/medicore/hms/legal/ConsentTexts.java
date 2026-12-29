package com.medicore.hms.legal;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The built-in wording of the consent forms, in English and Marathi. Each hospital starts with this as version 1 and
 * the admin can change it (every change is a new version). The Marathi is written in plain words for patients and
 * families; it is a draft for the hospital to check with its own legal adviser and Marathi readers before use.
 *
 * <p>Blanks are written {{name}}. Those filled from the records: patientName, age, gender, uhid, hospitalName. The
 * rest are filled by staff when the consent is made, or left as a line to fill by hand.
 */
public final class ConsentTexts {

    private ConsentTexts() {
    }

    public record Text(String titleEn, String titleMr, String bodyEn, String bodyMr) {
    }

    public static final List<String> KINDS = List.of("GENERAL", "SURGERY", "ANAESTHESIA", "HIGH_RISK", "BLOOD_TRANSFUSION",
            "DAMA", "REFUSAL");

    /** Prepared and recorded only by doctors and nurses: these need a clinical explanation. */
    public static final List<String> CLINICAL_KINDS = List.of("SURGERY", "ANAESTHESIA", "HIGH_RISK", "BLOOD_TRANSFUSION",
            "DAMA", "REFUSAL");

    /** Kinds that can belong to a surgery booked in the operation theatre. */
    public static final List<String> SURGERY_KINDS = List.of("SURGERY", "ANAESTHESIA", "HIGH_RISK", "BLOOD_TRANSFUSION");

    /** Blanks filled from the patient record and the hospital profile, not typed. */
    public static final List<String> AUTO_FIELDS = List.of("patientName", "age", "gender", "uhid", "hospitalName");

    /** Blanks staff fill in, with the label shown on the form. */
    public static final Map<String, String> FIELD_LABELS;

    static {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("guardianName", "Name of the person signing (patient or guardian)");
        m.put("guardianRelationship", "Relationship to the patient");
        m.put("diagnosis", "Diagnosis or condition");
        m.put("procedure", "Operation, procedure or treatment");
        m.put("surgeon", "Surgeon");
        m.put("anaesthetist", "Anaesthetist");
        m.put("anaesthesiaType", "Type of anaesthesia");
        m.put("risks", "Risks explained");
        m.put("alternatives", "Alternatives explained");
        m.put("reason", "Reason given by the patient or family");
        m.put("doctorName", "Doctor who explained");
        m.put("date", "Date");
        FIELD_LABELS = java.util.Collections.unmodifiableMap(m);
    }

    public static final Map<String, String> KIND_LABELS = Map.of(
            "GENERAL", "General consent for admission and treatment",
            "SURGERY", "Consent for operation or procedure",
            "ANAESTHESIA", "Consent for anaesthesia",
            "HIGH_RISK", "High-risk consent",
            "BLOOD_TRANSFUSION", "Consent for blood transfusion",
            "DAMA", "Discharge against medical advice (DAMA / LAMA)",
            "REFUSAL", "Refusal of treatment");

    /** Anaesthesia types as written on a Marathi form. */
    public static final Map<String, String> ANAESTHESIA_MR = Map.of(
            "GENERAL", "पूर्ण (जनरल)", "SPINAL", "मणक्यातून (स्पायनल)", "EPIDURAL", "एपिड्यूरल",
            "COMBINED_SPINAL_EPIDURAL", "स्पायनल-एपिड्यूरल", "REGIONAL_BLOCK", "विशिष्ट भागाची (रिजनल ब्लॉक)",
            "LOCAL", "स्थानिक (लोकल)", "SEDATION", "गुंगीची (सेडेशन)");

    public static Text defaults(String kind) {
        return switch (kind) {
            case "GENERAL" -> new Text("Consent for admission and treatment", "दाखल होण्यासाठी व उपचारासाठी संमतीपत्र", """
                    I, {{guardianName}} ({{guardianRelationship}}), give my consent for {{patientName}}, aged {{age}} years (UHID {{uhid}}), to be admitted to {{hospitalName}} and to receive the examinations, tests, medicines, injections, nursing care and routine treatment that the treating doctors find necessary.

                    The doctor has explained to me, in a language I understand, the patient's condition ({{diagnosis}}) and the plan of treatment. I understand that every treatment carries some risk and that no result can be guaranteed.

                    I understand that a separate consent will be taken before any operation, anaesthesia, blood transfusion or high-risk procedure.

                    I agree to follow the hospital's rules. The hospital's charges have been explained to me and I am responsible for paying the bill.

                    I agree that the hospital keeps the patient's records, and shares them only when the law requires it or with my permission.

                    Treating doctor: {{doctorName}}
                    Date: {{date}}""", """
                    मी, {{guardianName}} ({{guardianRelationship}}), {{patientName}}, वय {{age}} वर्षे (UHID {{uhid}}), यांना {{hospitalName}} येथे दाखल करण्यास आणि उपचार करणाऱ्या डॉक्टरांना आवश्यक वाटतील त्या तपासण्या, चाचण्या, औषधे, इंजेक्शन, शुश्रूषा व नेहमीचे उपचार करण्यास संमती देत आहे.

                    डॉक्टरांनी मला समजेल अशा भाषेत रुग्णाचा आजार ({{diagnosis}}) आणि उपचाराची योजना समजावून सांगितली आहे. प्रत्येक उपचारात काही धोका असतो आणि कोणत्याही परिणामाची खात्री देता येत नाही, हे मला समजले आहे.

                    कोणतीही शस्त्रक्रिया, भूल (ॲनेस्थेसिया), रक्त देणे किंवा जास्त धोक्याची प्रक्रिया करण्यापूर्वी वेगळी संमती घेतली जाईल, हे मला समजले आहे.

                    मी रुग्णालयाचे नियम पाळीन. रुग्णालयाचे शुल्क मला समजावून सांगितले आहे आणि बिल भरण्याची जबाबदारी माझी आहे.

                    रुग्णाची कागदपत्रे रुग्णालयात ठेवण्यास आणि ती फक्त कायद्याने आवश्यक असेल तेव्हा किंवा माझ्या परवानगीने इतरांना देण्यास माझी संमती आहे.

                    उपचार करणारे डॉक्टर: {{doctorName}}
                    दिनांक: {{date}}""");
            case "SURGERY" -> new Text("Consent for operation or procedure", "शस्त्रक्रिया / प्रक्रियेसाठी संमतीपत्र", """
                    I, {{guardianName}} ({{guardianRelationship}}), give my consent for {{patientName}}, aged {{age}} years (UHID {{uhid}}), to undergo the following operation or procedure:

                    {{procedure}}

                    It will be done by {{surgeon}} and the team, helped by other doctors and staff as needed.

                    {{doctorName}} has explained to me, in a language I understand:
                    - the patient's condition: {{diagnosis}}
                    - why the operation is advised and what will be done;
                    - its risks, including: {{risks}}
                    - the other choices of treatment, and what may happen without the operation: {{alternatives}}

                    Any operation can have risks such as bleeding, infection, injury to nearby organs, blood clots, a reaction to medicines and, rarely, death. I understand that the result cannot be guaranteed.

                    If during the operation the surgeon finds something unexpected and must do more to save life or prevent serious harm, I agree to it.

                    I agree that tissue or organs removed may be sent for testing and then disposed of by the hospital as the rules require.

                    I was able to ask questions and they were answered. I sign this of my own free will.

                    Date: {{date}}""", """
                    मी, {{guardianName}} ({{guardianRelationship}}), {{patientName}}, वय {{age}} वर्षे (UHID {{uhid}}), यांच्यावर खालील शस्त्रक्रिया / प्रक्रिया करण्यास संमती देत आहे:

                    {{procedure}}

                    ही शस्त्रक्रिया {{surgeon}} आणि त्यांचे सहकारी करतील, आणि गरजेनुसार इतर डॉक्टर व कर्मचारी मदत करतील.

                    {{doctorName}} यांनी मला समजेल अशा भाषेत पुढील गोष्टी समजावून सांगितल्या आहेत:
                    - रुग्णाचा आजार: {{diagnosis}}
                    - शस्त्रक्रिया का करायला सांगितली आहे आणि त्यात काय केले जाईल;
                    - तिचे धोके, उदा.: {{risks}}
                    - उपचाराचे इतर पर्याय, आणि शस्त्रक्रिया न केल्यास काय होऊ शकते: {{alternatives}}

                    कोणत्याही शस्त्रक्रियेत रक्तस्राव, जंतुसंसर्ग, जवळच्या अवयवांना इजा, रक्ताच्या गुठळ्या, औषधांची रिॲक्शन आणि क्वचित मृत्यू असे धोके असतात. परिणामाची खात्री देता येत नाही, हे मला समजले आहे.

                    शस्त्रक्रिया चालू असताना अनपेक्षित काही आढळले आणि जीव वाचवण्यासाठी किंवा गंभीर हानी टाळण्यासाठी जास्त शस्त्रक्रिया करावी लागली, तर त्यास माझी संमती आहे.

                    शस्त्रक्रियेत काढलेला भाग किंवा अवयव तपासणीसाठी पाठवण्यास आणि नंतर नियमानुसार रुग्णालयाने त्याची विल्हेवाट लावण्यास माझी संमती आहे.

                    मला प्रश्न विचारता आले आणि त्यांची उत्तरे मिळाली. मी ही संमती स्वखुशीने देत आहे.

                    दिनांक: {{date}}""");
            case "ANAESTHESIA" -> new Text("Consent for anaesthesia", "भूल (ॲनेस्थेसिया) देण्यासाठी संमतीपत्र", """
                    I, {{guardianName}} ({{guardianRelationship}}), give my consent for {{patientName}}, aged {{age}} years (UHID {{uhid}}), to be given {{anaesthesiaType}} anaesthesia by {{anaesthetist}} for the operation: {{procedure}}.

                    The anaesthetist has explained the type of anaesthesia and how it is given. I understand that it may have to be changed to another type, including general anaesthesia, if the patient's safety needs it.

                    I understand the common effects, such as nausea, vomiting, sore throat, shivering, headache or back pain, and the rare but serious risks, such as a severe allergic reaction, breathing or heart problems, nerve injury, waking during anaesthesia, brain damage or death. Risks particular to this patient: {{risks}}

                    As far as I know, I have told the doctor about the patient's illnesses, medicines, allergies, any earlier anaesthesia, and when the patient last ate or drank.

                    I agree to the medicines, injections, drips, blood tests and monitoring needed for safe anaesthesia.

                    Date: {{date}}""", """
                    मी, {{guardianName}} ({{guardianRelationship}}), {{patientName}}, वय {{age}} वर्षे (UHID {{uhid}}), यांना {{procedure}} या शस्त्रक्रियेसाठी {{anaesthetist}} यांनी {{anaesthesiaType}} भूल देण्यास संमती देत आहे.

                    भूलतज्ज्ञांनी मला भुलीचा प्रकार आणि ती कशी दिली जाते, हे समजावून सांगितले आहे. रुग्णाच्या सुरक्षिततेसाठी गरज पडल्यास भुलीचा प्रकार बदलावा लागू शकतो (पूर्ण भूल देण्यासह), हे मला समजले आहे.

                    मळमळ, उलटी, घसा दुखणे, थंडी वाजणे, डोकेदुखी किंवा पाठदुखी असे नेहमीचे परिणाम, तसेच क्वचित होणारे पण गंभीर धोके, जसे तीव्र ॲलर्जी, श्वासाचा किंवा हृदयाचा त्रास, नसांना इजा, भुलीत असताना जाग येणे, मेंदूला इजा किंवा मृत्यू, हे मला समजले आहेत. या रुग्णाबाबतचे विशेष धोके: {{risks}}

                    माझ्या माहितीप्रमाणे रुग्णाचे आजार, चालू औषधे, ॲलर्जी, आधी कधी दिलेली भूल आणि रुग्णाने शेवटचे केव्हा खाल्ले-प्यायले, हे मी डॉक्टरांना सांगितले आहे.

                    सुरक्षित भुलीसाठी आवश्यक औषधे, इंजेक्शन, सलाईन, रक्ताच्या चाचण्या आणि देखरेख यांना माझी संमती आहे.

                    दिनांक: {{date}}""");
            case "HIGH_RISK" -> new Text("High-risk consent", "जास्त धोक्याच्या उपचारांसाठी संमतीपत्र", """
                    I, {{guardianName}} ({{guardianRelationship}}), understand that {{patientName}}, aged {{age}} years (UHID {{uhid}}), is seriously ill. The patient's condition: {{diagnosis}}

                    {{doctorName}} has explained to me that the patient's condition is critical or high-risk, and that the following treatment or procedure is needed: {{procedure}}

                    I understand that, because of the patient's condition, the risk of complications is higher than usual, including: {{risks}} The patient may need ICU care, a ventilator, blood transfusion, another operation or referral to a higher centre, and despite every effort the patient may not survive.

                    The other choices, and what may happen without this treatment, have been explained to me: {{alternatives}}

                    I have understood these risks and I give my consent for the treatment.

                    Date: {{date}}""", """
                    मी, {{guardianName}} ({{guardianRelationship}}), हे समजून घेतले आहे की {{patientName}}, वय {{age}} वर्षे (UHID {{uhid}}), हे गंभीर आजारी आहेत. रुग्णाचा आजार: {{diagnosis}}

                    {{doctorName}} यांनी मला समजावून सांगितले आहे की रुग्णाची स्थिती गंभीर किंवा जास्त धोक्याची आहे, आणि पुढील उपचार किंवा प्रक्रिया आवश्यक आहे: {{procedure}}

                    रुग्णाच्या स्थितीमुळे गुंतागुंतीचा धोका नेहमीपेक्षा जास्त आहे, उदा.: {{risks}} रुग्णाला आयसीयू, व्हेंटिलेटर, रक्त देणे, पुन्हा शस्त्रक्रिया किंवा मोठ्या रुग्णालयात पाठवण्याची गरज पडू शकते, आणि सर्व प्रयत्न करूनही रुग्ण वाचू शकणार नाही अशी शक्यता आहे, हे मला समजले आहे.

                    इतर पर्याय, आणि हे उपचार न केल्यास काय होऊ शकते, हे मला सांगितले आहे: {{alternatives}}

                    हे धोके समजून घेऊन मी या उपचारांना संमती देत आहे.

                    दिनांक: {{date}}""");
            case "BLOOD_TRANSFUSION" -> new Text("Consent for blood transfusion", "रक्त देण्यासाठी संमतीपत्र", """
                    I, {{guardianName}} ({{guardianRelationship}}), give my consent for {{patientName}}, aged {{age}} years (UHID {{uhid}}), to receive blood or blood products: {{procedure}}

                    {{doctorName}} has explained why the transfusion is needed ({{diagnosis}}) and the other choices: {{alternatives}}

                    I understand that the blood is tested and cross-matched as the law requires, but that a transfusion can still cause a reaction such as fever, chills, a rash or, rarely, a serious reaction, and that a very small risk of infection (such as hepatitis B, hepatitis C, HIV, malaria or syphilis) remains despite testing. Other risks explained: {{risks}}

                    I agree that more than one unit may be given if the doctor finds it necessary. The patient will be watched closely during the transfusion.

                    Date: {{date}}""", """
                    मी, {{guardianName}} ({{guardianRelationship}}), {{patientName}}, वय {{age}} वर्षे (UHID {{uhid}}), यांना रक्त किंवा रक्तघटक देण्यास संमती देत आहे: {{procedure}}

                    {{doctorName}} यांनी रक्त देण्याची गरज का आहे ({{diagnosis}}) आणि इतर पर्याय कोणते आहेत, हे समजावून सांगितले आहे: {{alternatives}}

                    कायद्याप्रमाणे रक्ताची तपासणी व क्रॉस-मॅचिंग केले जाते, तरीही रक्त देताना ताप, थंडी वाजणे, अंगावर पुरळ किंवा क्वचित गंभीर रिॲक्शन येऊ शकते, आणि तपासणी करूनही काही जंतुसंसर्गांचा (उदा. हिपॅटायटिस बी, हिपॅटायटिस सी, एचआयव्ही, मलेरिया, सिफिलिस) अगदी थोडा धोका राहतो, हे मला समजले आहे. सांगितलेले इतर धोके: {{risks}}

                    डॉक्टरांना गरज वाटल्यास एकापेक्षा जास्त युनिट देण्यास माझी संमती आहे. रक्त देताना रुग्णावर बारकाईने लक्ष ठेवले जाईल.

                    दिनांक: {{date}}""");
            case "DAMA" -> new Text("Discharge against medical advice (DAMA / LAMA)", "वैद्यकीय सल्ल्याविरुद्ध रुग्णालय सोडणे (DAMA / LAMA)", """
                    I, {{guardianName}} ({{guardianRelationship}}), am taking {{patientName}}, aged {{age}} years (UHID {{uhid}}), away from {{hospitalName}} against the advice of the treating doctors.

                    {{doctorName}} has explained to me, in a language I understand, that the patient's condition ({{diagnosis}}) needs more treatment in hospital and that leaving now can be dangerous. The risks explained to me: {{risks}}, as well as the illness getting worse, permanent harm or death.

                    My reason for leaving: {{reason}}

                    This is my own decision, and I take full responsibility for any harm that may follow from leaving the hospital against medical advice. I have been told that I can bring the patient back at any time, and I have been given the treatment papers and advice for further care: {{alternatives}}

                    Date and time: {{date}}""", """
                    मी, {{guardianName}} ({{guardianRelationship}}), {{patientName}}, वय {{age}} वर्षे (UHID {{uhid}}), यांना उपचार करणाऱ्या डॉक्टरांच्या सल्ल्याविरुद्ध {{hospitalName}} मधून घेऊन जात आहे.

                    {{doctorName}} यांनी मला समजेल अशा भाषेत सांगितले आहे की रुग्णाच्या आजारासाठी ({{diagnosis}}) अजून रुग्णालयात उपचारांची गरज आहे, आणि आता रुग्णालय सोडणे धोकादायक ठरू शकते. मला सांगितलेले धोके: {{risks}}, तसेच आजार वाढणे, कायमची हानी किंवा मृत्यू.

                    रुग्णालय सोडण्याचे माझे कारण: {{reason}}

                    हा निर्णय माझा स्वतःचा आहे, आणि डॉक्टरांच्या सल्ल्याविरुद्ध रुग्णालय सोडल्यामुळे होणाऱ्या कोणत्याही परिणामाची संपूर्ण जबाबदारी माझी आहे. रुग्णाला केव्हाही परत आणता येईल, हे मला सांगितले आहे, आणि पुढील उपचारांसाठी कागदपत्रे व सल्ला मला दिला आहे: {{alternatives}}

                    दिनांक व वेळ: {{date}}""");
            case "REFUSAL" -> new Text("Refusal of treatment", "उपचारास नकार", """
                    I, {{guardianName}} ({{guardianRelationship}}), refuse the following treatment, test or procedure for {{patientName}}, aged {{age}} years (UHID {{uhid}}):

                    {{procedure}}

                    {{doctorName}} has explained to me, in a language I understand, why it is advised for the patient's condition ({{diagnosis}}) and what may happen if it is not done, including: {{risks}}

                    The other choices explained to me: {{alternatives}}

                    My reason: {{reason}}

                    I understand the risks of refusing, and I take responsibility for this decision. I know that I can change my mind and ask for the treatment at any time.

                    Date: {{date}}""", """
                    मी, {{guardianName}} ({{guardianRelationship}}), {{patientName}}, वय {{age}} वर्षे (UHID {{uhid}}), यांच्यासाठी खालील उपचार, तपासणी किंवा प्रक्रिया नाकारत आहे:

                    {{procedure}}

                    {{doctorName}} यांनी मला समजेल अशा भाषेत सांगितले आहे की रुग्णाच्या आजारासाठी ({{diagnosis}}) हे का आवश्यक आहे, आणि ते न केल्यास काय होऊ शकते, उदा.: {{risks}}

                    मला सांगितलेले इतर पर्याय: {{alternatives}}

                    माझे कारण: {{reason}}

                    नकार दिल्याचे धोके मला समजले आहेत आणि या निर्णयाची जबाबदारी माझी आहे. मी केव्हाही माझा निर्णय बदलून उपचार मागू शकतो / शकते, हे मला माहीत आहे.

                    दिनांक: {{date}}""");
            default -> throw new IllegalArgumentException(kind);
        };
    }
}
