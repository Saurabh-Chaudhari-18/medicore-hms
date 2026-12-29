package com.medicore.hms.security;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * sec-auth regression (expected to PASS): every role of hospital B, against real ids of Patil Hospital records
 * of every kind, gets "forbidden" or "not found" and never a Patil patient, money or clinical detail back.
 * Reading, changing, cancelling, charging, printing, messaging, staff accounts: one request each.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "demo"})
class SecAuthTenantTests extends SecAuthTestSupport {

    static final List<String> ATTACKS = List.of(
            "GET /api/patients/{patients}",
            "PUT /api/patients/{patients} {\"firstName\":\"X\",\"lastName\":\"Y\",\"gender\":\"MALE\",\"dateOfBirth\":\"1990-01-01\",\"phone\":\"9876543210\"}",
            "GET /api/patients/{patients}/timeline",
            "GET /api/patients/{patients}/communication",
            "GET /api/patients?q=PHC-000001",
            "GET /api/appointments?patientId={patients}",
            "POST /api/appointments {\"patientId\":\"{patients}\",\"doctorId\":\"{doctors}\",\"walkIn\":true}",
            "POST /api/appointments/{appointments}/check-in",
            "POST /api/appointments/{appointments}/cancel {\"reason\":\"x\"}",
            "POST /api/appointments/{appointments}/reschedule {\"date\":\"2027-01-10\"}",
            "GET /api/consultations/{consultations}",
            "GET /api/consultations?patientId={patients}",
            "GET /api/consultations/{consultations}/amendments",
            "POST /api/consultations {\"appointmentId\":\"{appointments}\"}",
            "PUT /api/consultations/{consultations} {\"diagnosis\":\"x\",\"amendmentReason\":\"x\"}",
            "POST /api/consultations/{consultations}/finalize",
            "GET /api/prescriptions/{consultations}/directions",
            "GET /api/invoices/{invoices}",
            "POST /api/invoices {\"appointmentId\":\"{appointments}\"}",
            "POST /api/invoices/{invoices}/lines {\"serviceId\":\"{service_items}\",\"quantity\":1}",
            "DELETE /api/invoices/{invoices}/lines/{invoice_lines}",
            "POST /api/invoices/{invoices}/discount {\"amount\":1,\"reason\":\"x\"}",
            "POST /api/invoices/{invoices}/discount/decision {\"approve\":true}",
            "POST /api/invoices/{invoices}/payments {\"amount\":1,\"mode\":\"CASH\",\"idempotencyKey\":\"atk-1\"}",
            "GET /api/ipd/admissions/{admissions}",
            "GET /api/ipd/admissions?patientId={patients}",
            "POST /api/ipd/admissions/{admissions}/notes {\"note\":\"x\"}",
            "POST /api/ipd/admissions/{admissions}/charges {\"serviceId\":\"{service_items}\",\"quantity\":1}",
            "POST /api/ipd/admissions/{admissions}/payments {\"kind\":\"DEPOSIT\",\"amount\":1,\"mode\":\"CASH\",\"idempotencyKey\":\"atk-2\"}",
            "POST /api/ipd/admissions/{admissions}/transfer {\"bedId\":\"{beds}\"}",
            "POST /api/ipd/admissions/{admissions}/discharge {\"finalDiagnosis\":\"x\"}",
            "PUT /api/ipd/beds/{beds}/status {\"status\":\"BLOCKED\"}",
            "POST /api/ipd/admissions {\"patientId\":\"{patients}\",\"doctorId\":\"{doctors}\",\"bedId\":\"{beds}\",\"reason\":\"x\"}",
            "GET /api/lab/orders/{lab_orders}",
            "GET /api/lab/orders?patientId={patients}",
            "POST /api/lab/orders/{lab_orders}/collect",
            "POST /api/lab/orders/{lab_orders}/results {\"items\":[{\"itemId\":\"{lab_order_items}\",\"results\":[{\"name\":\"x\",\"value\":\"1\"}]}],\"complete\":false}",
            "POST /api/lab/orders {\"patientId\":\"{patients}\",\"testIds\":[\"{lab_tests}\"]}",
            "GET /api/pharmacy/sales/{pharmacy_sales}",
            "GET /api/pharmacy/prescriptions/{consultations}",
            "PUT /api/pharmacy/tax-rates/{medicines} {\"hsnCode\":\"3004\",\"gstRate\":12}",
            "POST /api/pharmacy/batches {\"medicineId\":\"{medicines}\",\"batchNumber\":\"X\",\"expiryDate\":\"2029-01-01\",\"quantity\":1,\"mrp\":1}",
            "POST /api/pharmacy/sales {\"consultationId\":\"{consultations}\",\"paymentMode\":\"CASH\",\"lines\":[{\"medicineId\":\"{medicines}\",\"quantity\":1}],\"idempotencyKey\":\"atk-3\"}",
            "GET /api/claims/{claims}",
            "PUT /api/claims/{claims} {\"preauthReference\":\"x\"}",
            "POST /api/claims/{claims}/actions {\"action\":\"REJECT_CLAIM\",\"note\":\"x\"}",
            "PUT /api/claims/{claims}/documents/discharge_summary {\"received\":true}",
            "GET /api/claims/admissions/{admissions}/payer",
            "PUT /api/claims/admissions/{admissions}/payer {\"payerType\":\"SELF\"}",
            "POST /api/claims {\"admissionId\":\"{admissions}\"}",
            "PUT /api/claims/packages/{scheme_packages} {\"scheme\":\"MJPJAY\",\"code\":\"X\",\"name\":\"X\",\"amount\":1}",
            "GET /api/ot/surgeries/{surgeries}",
            "GET /api/ot/surgeries?patientId={patients}",
            "PUT /api/ot/surgeries/{surgeries}/charge {\"chargeAmount\":1}",
            "POST /api/ot/surgeries/{surgeries}/cancel {\"reason\":\"x\"}",
            "POST /api/ot/surgeries/{surgeries}/start",
            "GET /api/ot/surgeries/{surgeries}/amendments",
            "PUT /api/ot/rooms/{ot_rooms} {\"name\":\"X\",\"active\":true}",
            "PUT /api/ot/procedures/{ot_procedures} {\"name\":\"X\",\"typicalMinutes\":30,\"defaultCharge\":1,\"active\":true}",
            "GET /api/maternity/pregnancies/{pregnancies}",
            "GET /api/maternity/pregnancies?patientId={patients}",
            "POST /api/maternity/pregnancies/{pregnancies}/end {\"reason\":\"x\"}",
            "POST /api/maternity/pregnancies/{pregnancies}/visits {\"weightKg\":50}",
            "PUT /api/maternity/visits/{antenatal_visits} {\"correctionReason\":\"x\"}",
            "GET /api/maternity/visits/{antenatal_visits}/amendments",
            "GET /api/maternity/deliveries/{deliveries}",
            "GET /api/maternity/deliveries?patientId={patients}",
            "POST /api/maternity/newborns/{newborns}/register",
            "GET /api/maternity/newborns/{newborns}/birth-report",
            "GET /api/icu/admissions/{icu_adm}/chart",
            "POST /api/icu/admissions/{icu_adm}/hours {\"hour\":\"2026-12-25T02:30:00Z\",\"pulse\":80}",
            "POST /api/icu/infusions/{icu_infusions}/stop",
            "POST /api/icu/fluids/{icu_fluids}/void {\"reason\":\"x\"}",
            "GET /api/medication/admissions/{admissions}",
            "POST /api/medication/orders/{medication_orders}/stop {\"reason\":\"x\"}",
            "POST /api/medication/orders/{medication_orders}/doses {\"status\":\"GIVEN\"}",
            "POST /api/medication/admissions/{admissions}/orders {\"medicineId\":\"{medicines}\",\"dose\":\"1\",\"route\":\"ORAL\",\"frequency\":\"OD\"}",
            "GET /api/whatsapp/preview?type=PRESCRIPTION&refId={consultations}",
            "GET /api/whatsapp/preview?type=LAB_REPORT_READY&refId={lab_orders}",
            "GET /api/whatsapp/preview?type=IPD_BILL&refId={admissions}",
            "GET /api/whatsapp/preview?type=OPD_RECEIPT&refId={payments}",
            "POST /api/whatsapp/send {\"type\":\"IPD_BILL\",\"refId\":\"{admissions}\"}",
            "GET /api/whatsapp/messages?patientId={patients}",
            "GET /api/whatsapp/consent?patientIds={patients}",
            "POST /api/follow-up-desk/marks {\"itemType\":\"APPOINTMENT\",\"refId\":\"{appointments}\",\"outcome\":\"BOOKED\"}",
            "GET /api/online-bookings/{online_bookings}",
            "POST /api/online-bookings/{online_bookings}/cancel {\"reason\":\"x\"}",
            "POST /api/online-bookings/{online_bookings}/arrive {\"patientId\":\"{patients}\"}",
            "GET /api/cash/day?userId={user_nurse}",
            "POST /api/cash/closes/{cash_day_closes}/reopen {\"reason\":\"x\"}",
            "POST /api/staff/{user_nurse}/status {\"active\":false}",
            "POST /api/staff/{user_admin}/password {\"newPassword\":\"Hacked123\"}",
            "GET /api/departments/{departments}",
            "PUT /api/doctors/{doctors} {\"fullName\":\"X\",\"departmentId\":\"{departments}\",\"feeNew\":1,\"feeFollowUp\":1,\"active\":false}",
            "PUT /api/services/{service_items} {\"name\":\"X\",\"price\":1,\"active\":true}",
            // Radiology and PC&PNDT Form F
            "GET /api/radiology/orders/{imaging_orders}",
            "GET /api/radiology/orders/{imaging_orders}/print",
            "GET /api/radiology/orders?patientId={patients}",
            "POST /api/radiology/orders/{imaging_orders}/perform",
            "PUT /api/radiology/orders/{imaging_orders}/report {\"findings\":\"x\",\"impression\":\"y\"}",
            "POST /api/radiology/orders/{imaging_orders}/sign {\"findings\":\"x\",\"impression\":\"y\"}",
            "POST /api/radiology/orders/{imaging_orders}/amend {\"findings\":\"x\",\"impression\":\"y\",\"reason\":\"x\"}",
            "POST /api/radiology/orders {\"patientId\":\"{patients}\",\"studyIds\":[\"{imaging_studies}\"],\"selfReferred\":true}",
            "PUT /api/radiology/studies/{imaging_studies} {\"name\":\"X\",\"modality\":\"XRAY\",\"price\":1,\"obstetric\":false}",
            "PUT /api/radiology/studies/{imaging_studies}/template {\"templateFindings\":\"x\"}",
            "GET /api/radiology/form-f/{form_f}",
            "GET /api/radiology/form-f/{form_f}/print",
            "PUT /api/radiology/form-f/{form_f}/section-a {\"patientName\":\"X\"}",
            "POST /api/radiology/form-f/{form_f}/declaration {\"signedOnPaper\":true,\"declaredAt\":\"2026-12-25T02:30:00Z\",\"witnessName\":\"x\"}",
            "PUT /api/radiology/form-f/{form_f}/section-b {\"result\":\"x\"}",
            "POST /api/radiology/form-f/{form_f}/finish {\"doctorDeclaration\":true}",
            "POST /api/radiology/form-f/{form_f}/amend {\"reason\":\"x\",\"sectionA\":{},\"sectionB\":{}}"
    );

    @Test
    void noRoleOfHospitalBReachesAnyPatilRecord() throws Exception {
        UUID patil = hospitalId("PHC");
        Cookie adminB = demo("admin@hospital-b.demo");
        Map<String, Cookie> roles = new LinkedHashMap<>();
        roles.put("ADMIN", adminB);
        roles.put("DOCTOR", demo("doctor@hospital-b.demo"));
        for (String r : List.of("NURSE", "LAB_TECH", "PHARMACIST", "CASHIER", "RECEPTIONIST")) {
            roles.put(r, session(newStaff(adminB, r)[1], TEMP_PASSWORD));
        }
        Map<String, String> ids = new LinkedHashMap<>();
        Pattern ph = Pattern.compile("\\{([a-z_]+)}");
        List<String> problems = new ArrayList<>();
        int checked = 0;
        for (String attack : ATTACKS) {
            Matcher m = ph.matcher(attack);
            StringBuilder resolved = new StringBuilder();
            boolean missing = false;
            while (m.find()) {
                String key = m.group(1);
                String id = ids.computeIfAbsent(key, k -> resolve(k, patil));
                if (id == null) { missing = true; id = UUID.randomUUID().toString(); }
                m.appendReplacement(resolved, id);
            }
            m.appendTail(resolved);
            if (missing) continue;
            String[] parts = resolved.toString().split(" ", 3);
            for (Map.Entry<String, Cookie> role : roles.entrySet()) {
                var req = request(HttpMethod.valueOf(parts[0]), parts[1]).cookie(role.getValue());
                if (parts.length == 3) req.contentType("application/json").content(parts[2]);
                var res = mvc.perform(req).andReturn().getResponse();
                String text = res.getContentAsString();
                int status = res.getStatus();
                checked++;
                boolean leaked = text.contains("PHC-") || text.contains(patil.toString());
                boolean emptyList = status == 200 && text.trim().equals("[]");
                if (leaked || !(status == 400 || status == 403 || status == 404 || emptyList)) {
                    problems.add(role.getKey() + " " + parts[0] + " " + parts[1] + " -> " + status + " "
                            + (text.length() > 120 ? text.substring(0, 120) : text));
                }
            }
        }
        assertThat(checked).isGreaterThan(500);
        assertThat(problems).as("requests by hospital B that reached Patil data").isEmpty();
    }

    private String resolve(String key, UUID patil) {
        UUID id = switch (key) {
            case "user_nurse" -> userId("nurse@patilhospital.demo");
            case "user_admin" -> userId("admin@patilhospital.demo");
            case "icu_adm" -> jdbc.queryForList("""
                    SELECT a.id FROM admissions a JOIN beds b ON b.id = a.bed_id JOIN wards w ON w.id = b.ward_id
                    WHERE a.hospital_id = ? AND w.ward_type = 'ICU' LIMIT 1""", UUID.class, patil).stream().findFirst().orElse(null);
            default -> anyId(key, patil);
        };
        return id == null ? null : id.toString();
    }
}
