package com.medicore.hms;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Stores round: controlled-drug sale rules and registers, the OT and ward consumables store, and the biomedical waste
 * register. Every rule that protects patients, money or a legal record has a test here.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "demo"})
class StoresTests extends ClinicalTestSupport {

    @Autowired JdbcTemplate jdbc;

    static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    // ================================================================== controlled drugs

    @Test
    void h1CounterSaleNeedsThePrescriptionAndLandsInTheRegister() throws Exception {
        Cookie pharmacist = login("pharmacy@patilhospital.demo");
        JsonNode med = scheduled(pharmacist, "H1", 40);
        String medicineId = med.get("medicineId").asText();

        // No prescriber at all: refused, and the message names what is missing.
        Map<String, Object> sale = new HashMap<>(Map.of("customerName", "Walk-in H1 test",
                "lines", List.of(Map.of("medicineId", medicineId, "quantity", 2)), "paymentMode", "CASH",
                "idempotencyKey", uuid()));
        JsonNode refused = call(post("/api/pharmacy/sales"), pharmacist, sale, status().isBadRequest());
        assertThat(refused.get("message").asText()).contains("Schedule H1").contains("registration number");
        // Prescriber given, but not the walk-in patient's address.
        sale.putAll(Map.of("prescriberName", "Dr. Test Outside", "prescriberAddress", "Clinic, Main Road, Chopda",
                "prescriberRegNo", "MMC 2010/01/1234", "idempotencyKey", uuid()));
        assertThat(call(post("/api/pharmacy/sales"), pharmacist, sale, status().isBadRequest()).get("message").asText())
                .contains("patient's address");
        // A registration number that is not one.
        sale.putAll(Map.of("customerAddress", "Shivaji Nagar, Chopda", "prescriberRegNo", "<b>1</b>", "idempotencyKey", uuid()));
        call(post("/api/pharmacy/sales"), pharmacist, sale, status().isBadRequest());
        // Over-long prescriber text is refused, not cut.
        sale.putAll(Map.of("prescriberRegNo", "MMC 2010/01/1234", "prescriberAddress", "x".repeat(301), "idempotencyKey", uuid()));
        call(post("/api/pharmacy/sales"), pharmacist, sale, status().isBadRequest());

        String key = uuid();
        sale.putAll(Map.of("prescriberAddress", "Clinic, Main Road, Chopda", "idempotencyKey", key));
        JsonNode sold = call(post("/api/pharmacy/sales"), pharmacist, sale, status().isCreated());
        String number = sold.get("saleNumber").asText();
        // The same request again is the same sale; the same key with another prescriber is refused.
        assertThat(call(post("/api/pharmacy/sales"), pharmacist, sale, status().isCreated()).get("id").asText())
                .isEqualTo(sold.get("id").asText());
        Map<String, Object> other = new HashMap<>(sale);
        other.put("prescriberRegNo", "MMC 1999/09/9999");
        call(post("/api/pharmacy/sales"), pharmacist, other, status().isConflict());

        // The register row carries everything the rule asks for.
        String month = YearMonth.now(IST).toString();
        JsonNode reg = call(get("/api/pharmacy/controlled/h1-register?month=" + month), pharmacist, null, status().isOk());
        JsonNode row = null;
        for (JsonNode r : reg.get("rows")) if (r.get("saleNumber").asText().equals(number)) row = r;
        assertThat(row).as("sale %s in the H1 register", number).isNotNull();
        assertThat(row.get("patientName").asText()).isEqualTo("Walk-in H1 test");
        assertThat(row.get("patientAddress").asText()).isEqualTo("Shivaji Nagar, Chopda");
        assertThat(row.get("prescriberName").asText()).isEqualTo("Dr. Test Outside");
        assertThat(row.get("prescriberAddress").asText()).isEqualTo("Clinic, Main Road, Chopda");
        assertThat(row.get("prescriberRegNo").asText()).isEqualTo("MMC 2010/01/1234");
        assertThat(row.get("medicineName").asText()).isEqualTo(med.get("name").asText());
        assertThat(row.get("batchNumber").asText()).isNotBlank();
        assertThat(row.get("quantity").asInt()).isEqualTo(2);
        assertThat(row.get("soldByName").asText()).isEqualTo("Nikhil Bari");
        assertThat(row.get("prescriptionSource").asText()).isEqualTo("OUTSIDE");
        int serial = 0;
        for (JsonNode r : reg.get("rows")) assertThat(r.get("serial").asInt()).isEqualTo(++serial);

        // The register keeps the schedule the medicine had when it was sold, even if the classification changes later.
        call(put("/api/pharmacy/controlled/schedules/" + medicineId), pharmacist, Map.of("schedule", "H"), status().isOk());
        try {
            String again = call(get("/api/pharmacy/controlled/h1-register?month=" + month), pharmacist, null, status().isOk()).toString();
            assertThat(again).contains(number);
            // A Schedule H medicine sells at the counter without the H1 details.
            call(post("/api/pharmacy/sales"), pharmacist, Map.of("customerName", "Walk-in H test",
                    "lines", List.of(Map.of("medicineId", medicineId, "quantity", 1)), "paymentMode", "UPI",
                    "idempotencyKey", uuid()), status().isCreated());
        } finally {
            call(put("/api/pharmacy/controlled/schedules/" + medicineId), pharmacist, Map.of("schedule", "H1"), status().isOk());
        }

        // CSV: a download, Excel-safe, with the sale in it.
        var res = mvc.perform(get("/api/pharmacy/controlled/h1-register.csv?month=" + month).cookie(pharmacist))
                .andExpect(status().isOk()).andReturn().getResponse();
        assertThat(res.getContentType()).startsWith("text/csv");
        assertThat(res.getHeader("Content-Disposition")).contains("attachment").contains(".csv");
        assertThat(res.getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).startsWith("\uFEFFSr. no.").contains(number)
                .contains("MMC 2010/01/1234");

        // Never editable: no way to change or remove a register row.
        call(put("/api/pharmacy/controlled/h1-register"), pharmacist, Map.of("x", 1), status().isMethodNotAllowed());
        call(delete("/api/pharmacy/controlled/h1-register"), pharmacist, null, status().isMethodNotAllowed());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE action = 'H1_REGISTER_EXPORTED'", Integer.class))
                .isPositive();
        call(post("/api/pharmacy/controlled/printed?register=h1&month=" + month), pharmacist, null, status().isNoContent());
        call(get("/api/pharmacy/controlled/h1-register?month=2026-13"), pharmacist, null, status().isBadRequest());
        call(get("/api/pharmacy/controlled/h1-register?month=1999-01"), pharmacist, null, status().isBadRequest());
    }

    @Test
    void consultationAndAdmissionSalesCarryTheirDoctor() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        Cookie pharmacist = login("pharmacy@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        JsonNode h1 = scheduled(pharmacist, "H1", 40);

        // OPD: the consulting doctor is the prescriber; no extra details needed.
        String patientId = newPatient(reception, "Rxtest", "FEMALE", "1980-02-02");
        String consultationId = consultation(reception, doctor, patientId, h1.get("name").asText());
        JsonNode sale = call(post("/api/pharmacy/sales"), pharmacist, Map.of("consultationId", consultationId,
                "lines", List.of(Map.of("medicineId", h1.get("medicineId").asText(), "quantity", 2)), "paymentMode", "CASH",
                "idempotencyKey", uuid()), status().isCreated());
        JsonNode row = registerRow(pharmacist, sale.get("saleNumber").asText());
        assertThat(row.get("prescriberName").asText()).isEqualTo("Dr. Sharad Patil");
        assertThat(row.get("prescriberAddress").asText()).contains("Patil Hospital");
        assertThat(row.get("prescriptionSource").asText()).isEqualTo("CONSULTATION");
        assertThat(row.get("patientAddress").asText()).contains("Shivaji Nagar");

        // Ward: the admitting doctor is the prescriber.
        String admissionId = admit(reception, nurse, newPatient(reception, "Wardrx", "MALE", "1970-03-03"), "Dr. Sharad Patil",
                null, "Test");
        try {
            JsonNode issue = call(post("/api/pharmacy/sales"), pharmacist, Map.of("admissionId", admissionId,
                    "lines", List.of(Map.of("medicineId", h1.get("medicineId").asText(), "quantity", 1)), "idempotencyKey", uuid()),
                    status().isCreated());
            assertThat(issue.get("chargedToAdmission").asBoolean()).isTrue();
            JsonNode r2 = registerRow(pharmacist, issue.get("saleNumber").asText());
            assertThat(r2.get("prescriptionSource").asText()).isEqualTo("ADMISSION");
            assertThat(r2.get("prescriberName").asText()).isEqualTo("Dr. Sharad Patil");
        } finally {
            dischargeAndFreeBed(doctor, nurse, admissionId);
        }
    }

    @Test
    void narcoticsNeverAtTheCounterOnlyOnThisHospitalsPrescription() throws Exception {
        Cookie reception = login("reception@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        Cookie pharmacist = login("pharmacy@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        JsonNode morphine = medicine(pharmacist, "Morphine");
        assertThat(morphine.get("schedule").asText()).isEqualTo("NARCOTIC");
        String id = morphine.get("medicineId").asText();
        // Fresh stock, so the test does not depend on what is left.
        String batch = "T" + ThreadLocalRandom.current().nextInt(100000, 999999);
        call(post("/api/pharmacy/batches"), pharmacist, Map.of("medicineId", id, "batchNumber", batch,
                "expiryDate", LocalDate.now(IST).plusYears(1).toString(), "quantity", 10, "mrp", 38, "purchasePrice", 26),
                status().isCreated());

        // Counter: refused even with a full outside prescription.
        JsonNode refused = call(post("/api/pharmacy/sales"), pharmacist, Map.of("customerName", "Walk-in NDPS",
                "customerAddress", "Chopda", "lines", List.of(Map.of("medicineId", id, "quantity", 1)), "paymentMode", "CASH",
                "prescriberName", "Dr. Outside", "prescriberAddress", "Jalgaon", "prescriberRegNo", "MMC 2001/01/0001",
                "idempotencyKey", uuid()), status().isBadRequest());
        assertThat(refused.get("message").asText()).contains("narcotic").contains("cannot be sold at the counter");

        // OPD: only if the doctor prescribed morphine on that consultation.
        String patientId = newPatient(reception, "Ndps", "MALE", "1965-05-05");
        String plain = consultation(reception, doctor, patientId, "Paracetamol 650 mg Tablet");
        assertThat(call(post("/api/pharmacy/sales"), pharmacist, Map.of("consultationId", plain,
                "lines", List.of(Map.of("medicineId", id, "quantity", 1)), "paymentMode", "CASH", "idempotencyKey", uuid()),
                status().isBadRequest()).get("message").asText()).contains("not on this prescription");
        String withMorphine = consultation(reception, doctor, newPatient(reception, "Ndps", "FEMALE", "1960-06-06"),
                "Morphine 10 mg/ml Injection");
        JsonNode opd = call(post("/api/pharmacy/sales"), pharmacist, Map.of("consultationId", withMorphine,
                "lines", List.of(Map.of("medicineId", id, "quantity", 1)), "paymentMode", "CASH", "idempotencyKey", uuid()),
                status().isCreated());

        // Ward issue to a current admission.
        String month = YearMonth.now(IST).toString();
        JsonNode before = call(get("/api/pharmacy/controlled/ledger/" + id + "?month=" + month), pharmacist, null, status().isOk());
        String admissionId = admit(reception, nurse, newPatient(reception, "Ndpsward", "MALE", "1972-07-07"), "Dr. Sharad Patil",
                null, "Fracture femur, pain");
        JsonNode ward;
        try {
            ward = call(post("/api/pharmacy/sales"), pharmacist, Map.of("admissionId", admissionId,
                    "lines", List.of(Map.of("medicineId", id, "quantity", 2)), "idempotencyKey", uuid()), status().isCreated());
        } finally {
            dischargeAndFreeBed(doctor, nurse, admissionId);
        }

        // Register: balances add up and the ward issue is a line with the patient and admission.
        JsonNode ledger = call(get("/api/pharmacy/controlled/ledger/" + id + "?month=" + month), pharmacist, null, status().isOk());
        assertBalanced(ledger);
        assertThat(ledger.get("closing").asInt()).isEqualTo(ledger.get("bookBalanceNow").asInt());
        assertThat(ledger.get("issuedWard").asInt()).isEqualTo(before.get("issuedWard").asInt() + 2);
        assertThat(ledger.get("issuedSales").asInt()).isGreaterThanOrEqualTo(1);
        boolean found = false;
        for (JsonNode e : ledger.get("entries")) {
            if (ward.get("saleNumber").asText().equals(e.path("reference").asText())) {
                found = true;
                assertThat(e.get("kind").asText()).isEqualTo("WARD_ISSUE");
                assertThat(e.get("issued").asInt()).isEqualTo(2);
                assertThat(e.get("particulars").asText()).contains("admission").contains("Dr. Sharad Patil");
            }
        }
        assertThat(found).isTrue();
        assertThat(ledger.toString()).contains(opd.get("saleNumber").asText());
        // Running balance: each line is the previous one plus received, less issued and destroyed.
        int bal = ledger.get("opening").asInt();
        for (JsonNode e : ledger.get("entries")) {
            if (!e.get("kind").asText().equals("COUNT")) {
                bal += e.get("received").asInt() - e.get("issued").asInt() - e.get("destroyed").asInt() + e.get("adjusted").asInt();
            }
            assertThat(e.get("balance").asInt()).isEqualTo(bal);
        }
    }

    @Test
    void destructionsAndCountsAreWitnessedAndNeverChanged() throws Exception {
        Cookie pharmacist = login("pharmacy@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie admin = login("admin@patilhospital.demo");
        JsonNode fentanyl = medicine(pharmacist, "Fentanyl");
        String id = fentanyl.get("medicineId").asText();
        String batch = "D" + ThreadLocalRandom.current().nextInt(100000, 999999);
        call(post("/api/pharmacy/batches"), pharmacist, Map.of("medicineId", id, "batchNumber", batch,
                "expiryDate", LocalDate.now(IST).plusMonths(3).toString(), "quantity", 5, "mrp", 45, "purchasePrice", 31),
                status().isCreated());
        String month = YearMonth.now(IST).toString();
        JsonNode before = call(get("/api/pharmacy/controlled/ledger/" + id + "?month=" + month), pharmacist, null, status().isOk());
        String batchId = null;
        for (JsonNode b : before.get("batches")) if (b.get("batchNumber").asText().equals(batch)) batchId = b.get("batchId").asText();
        assertThat(batchId).isNotNull();

        Map<String, Object> d = new HashMap<>(Map.of("medicineId", id, "batchId", batchId, "quantity", 2, "reason", "DAMAGED",
                "details", "Two ampoules cracked in transit", "witness1Name", "Rekha Patil", "witness1Designation", "Nursing in-charge",
                "witness2Name", "rekha patil ", "witness2Designation", "Staff nurse"));
        call(post("/api/pharmacy/controlled/destructions"), pharmacist, d, status().isBadRequest());   // same witness twice
        d.put("witness2Name", "Dr. Chandrakant Barela");
        d.put("quantity", 6);
        call(post("/api/pharmacy/controlled/destructions"), pharmacist, d, status().isBadRequest());   // more than the batch has
        d.put("quantity", 0);
        call(post("/api/pharmacy/controlled/destructions"), pharmacist, d, status().isBadRequest());
        d.put("quantity", 2);
        d.put("reason", "LOST");
        call(post("/api/pharmacy/controlled/destructions"), pharmacist, d, status().isBadRequest());
        d.put("reason", "DAMAGED");
        Map<String, Object> noWitness = new HashMap<>(d);
        noWitness.remove("witness2Name");
        call(post("/api/pharmacy/controlled/destructions"), pharmacist, noWitness, status().isBadRequest());
        call(post("/api/pharmacy/controlled/destructions"), nurse, d, status().isForbidden());
        JsonNode after = call(post("/api/pharmacy/controlled/destructions"), pharmacist, d, status().isCreated());
        assertThat(after.get("destroyed").asInt()).isEqualTo(before.get("destroyed").asInt() + 2);
        assertThat(after.get("bookBalanceNow").asInt()).isEqualTo(before.get("bookBalanceNow").asInt() - 2);
        assertBalanced(after);
        JsonNode last = null;
        for (JsonNode e : after.get("entries")) if (e.get("kind").asText().equals("DESTROYED")) last = e;
        assertThat(last.get("particulars").asText()).contains("Rekha Patil").contains("Dr. Chandrakant Barela").contains("cracked");

        // Physical count: a difference needs a note; it is recorded and does not change the stock.
        int book = after.get("bookBalanceNow").asInt();
        call(post("/api/pharmacy/controlled/counts"), pharmacist, Map.of("medicineId", id, "countedQuantity", book - 1),
                status().isBadRequest());
        JsonNode count = call(post("/api/pharmacy/controlled/counts"), admin, Map.of("medicineId", id, "countedQuantity", book - 1,
                "note", "One ampoule missing, reported to the medical superintendent", "witnessName", "Rekha Patil"), status().isCreated());
        assertThat(count.get("difference").asInt()).isEqualTo(-1);
        assertThat(count.get("bookBalance").asInt()).isEqualTo(book);
        JsonNode same = call(post("/api/pharmacy/controlled/counts"), pharmacist, Map.of("medicineId", id, "countedQuantity", book),
                status().isCreated());
        assertThat(same.get("difference").asInt()).isZero();
        call(post("/api/pharmacy/controlled/counts"), pharmacist, Map.of("medicineId", id, "countedQuantity", -1), status().isBadRequest());
        JsonNode ledger = call(get("/api/pharmacy/controlled/ledger/" + id + "?month=" + month), pharmacist, null, status().isOk());
        assertThat(ledger.get("bookBalanceNow").asInt()).isEqualTo(book);
        assertThat(ledger.toString()).contains("difference -1");

        // Register entries cannot be changed: not through the API, not even directly in the database.
        call(put("/api/pharmacy/controlled/destructions"), pharmacist, d, status().isMethodNotAllowed());
        call(delete("/api/pharmacy/controlled/counts"), pharmacist, null, status().isMethodNotAllowed());
        assertThatThrownBy(() -> jdbc.update("UPDATE controlled_destructions SET quantity = 1 WHERE medicine_id = ?::uuid", id))
                .hasMessageContaining("never changed");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM controlled_counts WHERE medicine_id = ?::uuid", id))
                .hasMessageContaining("never changed");

        // Only narcotic and Schedule X medicines have this register.
        String h1 = scheduled(pharmacist, "H1", 0).get("medicineId").asText();
        call(get("/api/pharmacy/controlled/ledger/" + h1), pharmacist, null, status().isBadRequest());
        call(get("/api/pharmacy/controlled/ledger/" + id), nurse, null, status().isForbidden());
        call(post("/api/pharmacy/controlled/printed?register=narcotics&month=" + month + "&medicineId=" + id), pharmacist, null,
                status().isNoContent());
    }

    @Test
    void schedulesAreSetByThePharmacyOnly() throws Exception {
        Cookie pharmacist = login("pharmacy@patilhospital.demo");
        Cookie admin = login("admin@patilhospital.demo");
        JsonNode list = call(get("/api/pharmacy/controlled/schedules"), pharmacist, null, status().isOk());
        assertThat(list.toString()).contains("\"schedule\":\"H1\"").contains("\"schedule\":\"NARCOTIC\"");
        JsonNode none = null;
        for (JsonNode m : list) if (m.get("schedule").asText().equals("NONE")) { none = m; break; }
        String id = none.get("medicineId").asText();
        call(put("/api/pharmacy/controlled/schedules/" + id), pharmacist, Map.of("schedule", "SCHEDULE_Y"), status().isBadRequest());
        for (String who : List.of("doctor", "nurse", "reception", "cashier", "lab")) {
            Cookie c = login(who + "@patilhospital.demo");
            call(get("/api/pharmacy/controlled/schedules"), c, null, status().isForbidden());
            call(put("/api/pharmacy/controlled/schedules/" + id), c, Map.of("schedule", "H"), status().isForbidden());
        }
        JsonNode set = call(put("/api/pharmacy/controlled/schedules/" + id), admin, Map.of("schedule", "NONE"), status().isOk());
        assertThat(set.get("confirmed").asBoolean()).isTrue();
        assertThat(set.get("setByName").asText()).isEqualTo("Asha Kulkarni");
        call(put("/api/pharmacy/controlled/schedules/" + UUID.randomUUID()), pharmacist, Map.of("schedule", "H"), status().isNotFound());
    }

    // ================================================================== consumables store

    @Test
    void storeIssuesEarliestExpiryFirstAndBillsTheAdmission() throws Exception {
        Cookie pharmacist = login("pharmacy@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie reception = login("reception@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        String tag = String.valueOf(ThreadLocalRandom.current().nextInt(100000, 999999));
        LocalDate today = LocalDate.now(IST);

        // Items: billable needs a price; names are unique; amounts are capped.
        Map<String, Object> item = new HashMap<>(Map.of("name", "Test cannula " + tag, "category", "IV", "unit", "piece",
                "reorderLevel", 10, "billable", true));
        call(post("/api/store/items"), pharmacist, item, status().isBadRequest());
        item.put("patientPrice", new BigDecimal("100000"));
        call(post("/api/store/items"), pharmacist, item, status().isBadRequest());
        item.put("patientPrice", new BigDecimal("90.005"));
        call(post("/api/store/items"), pharmacist, item, status().isBadRequest());
        item.put("patientPrice", 90);
        item.put("category", "MEDICINE");
        call(post("/api/store/items"), pharmacist, item, status().isBadRequest());
        item.put("category", "IV");
        call(post("/api/store/items"), nurse, item, status().isForbidden());
        String itemId = call(post("/api/store/items"), pharmacist, item, status().isCreated()).get("id").asText();
        call(post("/api/store/items"), pharmacist, item, status().isConflict());
        call(get("/api/store/items"), reception, null, status().isForbidden());

        // Stock in: two batches, the later-expiring one received first; an expired batch is refused.
        String late = "LATE" + tag, early = "EARLY" + tag;
        receipt(pharmacist, itemId, late, today.plusYears(2), 6, status().isCreated());
        receipt(pharmacist, itemId, early, today.plusMonths(4), 4, status().isCreated());
        receipt(pharmacist, itemId, "OLD" + tag, today.minusDays(1), 4, status().isBadRequest());
        receipt(pharmacist, itemId, "BIG" + tag, today.plusYears(1), 100001, status().isBadRequest());
        call(post("/api/store/receipts"), nurse, Map.of("supplier", "X", "invoiceNumber", "1", "lines",
                List.of(Map.of("itemId", itemId, "batchNumber", "N" + tag, "quantity", 1, "unitCost", 1))), status().isForbidden());

        // To a ward: earliest expiry first, across batches.
        JsonNode wards = call(get("/api/store/wards"), pharmacist, null, status().isOk());
        String wardId = wards.get(0).get("id").asText();
        JsonNode toWard = issue(pharmacist, Map.of("kind", "TO_WARD", "from", "MAIN", "toWardId", wardId,
                "lines", List.of(Map.of("itemId", itemId, "quantity", 5))), status().isCreated());
        JsonNode line = toWard.get("lines").get(0);
        assertThat(line.get("batches").get(0).asText()).startsWith(early + " x4");
        assertThat(line.get("batches").get(1).asText()).startsWith(late + " x1");
        assertThat(line.get("billed").asBoolean()).isFalse();

        // Nurses: only from the ward's or theatre's stock, never moving stock out of the main store.
        String admissionId = admit(reception, nurse, newPatient(reception, "Store", "MALE", "1977-01-01"), "Dr. Sharad Patil", null, "Test");
        try {
            issue(nurse, Map.of("kind", "PATIENT", "from", "MAIN", "admissionId", admissionId,
                    "lines", List.of(Map.of("itemId", itemId, "quantity", 1))), status().isBadRequest());
            issue(nurse, Map.of("kind", "TO_WARD", "from", "MAIN", "toWardId", wardId,
                    "lines", List.of(Map.of("itemId", itemId, "quantity", 1))), status().isBadRequest());
            issue(nurse, Map.of("kind", "PATIENT", "from", "WARD", "fromWardId", wardId, "admissionId", admissionId,
                    "lines", List.of(Map.of("itemId", itemId, "quantity", 6))), status().isConflict());   // only 5 on the ward
            issue(nurse, Map.of("kind", "PATIENT", "from", "WARD", "fromWardId", wardId, "admissionId", admissionId,
                    "lines", List.of(Map.of("itemId", itemId, "quantity", 0))), status().isBadRequest());
            issue(nurse, Map.of("kind", "PATIENT", "from", "WARD", "fromWardId", wardId, "admissionId", admissionId,
                    "lines", List.of(Map.of("itemId", itemId, "quantity", 10001))), status().isBadRequest());
            List<Map<String, Object>> many = new ArrayList<>();
            for (int i = 0; i < 41; i++) many.add(Map.of("itemId", itemId, "quantity", 1));
            issue(nurse, Map.of("kind", "PATIENT", "from", "WARD", "fromWardId", wardId, "admissionId", admissionId,
                    "lines", many), status().isBadRequest());
            issue(nurse, Map.of("kind", "SURGERY", "from", "WARD", "fromWardId", wardId, "surgeryId", uuid(),
                    "lines", List.of(Map.of("itemId", itemId, "quantity", 1))), status().isBadRequest());

            // Billable item to the patient: on the IPD bill at the item's price.
            String key = uuid();
            Map<String, Object> toPatient = Map.of("kind", "PATIENT", "from", "WARD", "fromWardId", wardId, "admissionId", admissionId,
                    "lines", List.of(Map.of("itemId", itemId, "quantity", 2)), "idempotencyKey", key);
            JsonNode given = call(post("/api/store/issues"), nurse, toPatient, status().isCreated());
            assertThat(given.get("billedTotal").decimalValue()).isEqualByComparingTo("180");
            assertThat(given.get("lines").get(0).get("billed").asBoolean()).isTrue();
            assertThat(given.get("lines").get(0).get("batches").get(0).asText()).startsWith(early);
            assertThat(consumablesOnBill(nurse, admissionId, "Test cannula " + tag)).isEqualByComparingTo("180");
            // The same key again is the same issue (nothing billed twice); with other contents it is refused.
            assertThat(call(post("/api/store/issues"), nurse, toPatient, status().isCreated()).get("id").asText())
                    .isEqualTo(given.get("id").asText());
            assertThat(consumablesOnBill(nurse, admissionId, "Test cannula " + tag)).isEqualByComparingTo("180");
            Map<String, Object> changed = new HashMap<>(toPatient);
            changed.put("lines", List.of(Map.of("itemId", itemId, "quantity", 3)));
            call(post("/api/store/issues"), nurse, changed, status().isConflict());

            // Return one unused: back on the ward, off the bill. Not more than was issued.
            String issueId = given.get("id").asText();
            String lineId = given.get("lines").get(0).get("id").asText();
            call(post("/api/store/issues/" + issueId + "/returns"), nurse, Map.of("lines", List.of(Map.of("lineId", lineId, "quantity", 1))),
                    status().isBadRequest());   // no reason
            JsonNode back = call(post("/api/store/issues/" + issueId + "/returns"), nurse, Map.of("reason", "Cannula not needed",
                    "lines", List.of(Map.of("lineId", lineId, "quantity", 1))), status().isOk());
            assertThat(back.get("lines").get(0).get("returnedQuantity").asInt()).isEqualTo(1);
            assertThat(back.get("billedTotal").decimalValue()).isEqualByComparingTo("90");
            assertThat(consumablesOnBill(nurse, admissionId, "Test cannula " + tag)).isEqualByComparingTo("90");
            call(post("/api/store/issues/" + issueId + "/returns"), nurse, Map.of("reason", "x",
                    "lines", List.of(Map.of("lineId", lineId, "quantity", 2))), status().isBadRequest());
            // A nurse cannot take back what the main store sent to the ward.
            call(post("/api/store/issues/" + toWard.get("id").asText() + "/returns"), nurse, Map.of("reason", "x",
                    "lines", List.of(Map.of("lineId", line.get("id").asText(), "quantity", 1))), status().isBadRequest());

            // Ledger of the ward: 5 in, 2 out, 1 back = 4; whole hospital: 10 received, 2 used, 1 back = 9.
            JsonNode wardLedger = call(get("/api/store/items/" + itemId + "/ledger?scope=WARD&wardId=" + wardId), pharmacist, null,
                    status().isOk());
            assertThat(wardLedger.get("closing").asInt()).isEqualTo(4);
            assertThat(wardLedger.get("totalIn").asInt()).isEqualTo(6);
            assertThat(wardLedger.get("totalOut").asInt()).isEqualTo(2);
            JsonNode all = call(get("/api/store/items/" + itemId + "/ledger"), nurse, null, status().isOk());
            assertThat(all.get("closing").asInt()).isEqualTo(9);
            for (JsonNode r : all.get("rows")) assertThat(r.get("kind").asText()).doesNotStartWith("TRANSFER");
            assertThat(all.get("opening").asInt() + all.get("totalIn").asInt() - all.get("totalOut").asInt())
                    .isEqualTo(all.get("closing").asInt());
            JsonNode main = call(get("/api/store/items/" + itemId + "/ledger?scope=MAIN"), pharmacist, null, status().isOk());
            assertThat(main.get("closing").asInt()).isEqualTo(5);
            int bal = main.get("opening").asInt();
            for (JsonNode r : main.get("rows")) {
                bal += r.get("quantityIn").asInt() - r.get("quantityOut").asInt();
                assertThat(r.get("balance").asInt()).isEqualTo(bal);
            }
            JsonNode stock = null;
            for (JsonNode i : call(get("/api/store/items"), nurse, null, status().isOk())) {
                if (i.get("id").asText().equals(itemId)) stock = i;
            }
            assertThat(stock.get("onHand").asInt()).isEqualTo(9);
            assertThat(stock.get("mainStore").asInt()).isEqualTo(5);

            // The pharmacist takes the ward's 4 back into the main store; a fifth is no longer on the ward.
            call(post("/api/store/issues/" + toWard.get("id").asText() + "/returns"), pharmacist,
                    Map.of("reason", "Ward overstocked", "lines", List.of(Map.of("lineId", line.get("id").asText(), "quantity", 4))),
                    status().isOk());
            assertThat(call(get("/api/store/items/" + itemId + "/ledger?scope=MAIN"), pharmacist, null, status().isOk())
                    .get("closing").asInt()).isEqualTo(9);
            assertThat(call(get("/api/store/items/" + itemId + "/ledger?scope=WARD&wardId=" + wardId), pharmacist, null,
                    status().isOk()).get("closing").asInt()).isZero();
            JsonNode gone = call(post("/api/store/issues/" + toWard.get("id").asText() + "/returns"), pharmacist,
                    Map.of("reason", "Ward overstocked", "lines", List.of(Map.of("lineId", line.get("id").asText(), "quantity", 1))),
                    status().isConflict());
            assertThat(gone.get("message").asText()).contains("still in");
        } finally {
            dischargeAndFreeBed(doctor, nurse, admissionId);
        }

        // After discharge: nothing more to the admission, and billed items can no longer come back.
        issue(pharmacist, Map.of("kind", "PATIENT", "from", "MAIN", "admissionId", admissionId,
                "lines", List.of(Map.of("itemId", itemId, "quantity", 1))), status().isBadRequest());
        JsonNode issues = call(get("/api/store/issues?admissionId=" + admissionId), pharmacist, null, status().isOk());
        JsonNode billedIssue = issues.get(0);
        call(post("/api/store/issues/" + billedIssue.get("id").asText() + "/returns"), pharmacist, Map.of("reason", "Late return",
                "lines", List.of(Map.of("lineId", billedIssue.get("lines").get(0).get("id").asText(), "quantity", 1))),
                status().isBadRequest());

        // Alerts list low items (this one is under its reorder level of 10 now).
        JsonNode alerts = call(get("/api/store/alerts"), nurse, null, status().isOk());
        assertThat(alerts.toString()).contains("Test cannula " + tag);
        call(get("/api/store/alerts"), reception, null, status().isForbidden());

        // Another hospital sees none of it.
        Cookie adminB = login("admin@hospital-b.demo");
        call(get("/api/store/issues/" + billedIssue.get("id").asText()), adminB, null, status().isNotFound());
        call(get("/api/store/items/" + itemId + "/ledger"), adminB, null, status().isNotFound());
        call(get("/api/store/items/" + itemId + "/batches"), adminB, null, status().isNotFound());
        call(put("/api/store/items/" + itemId), adminB, item, status().isNotFound());
        assertThat(call(get("/api/store/items?all=true"), adminB, null, status().isOk()).toString()).doesNotContain(tag);
        call(post("/api/store/issues"), adminB, Map.of("kind", "TO_OT", "from", "MAIN", "lines",
                List.of(Map.of("itemId", itemId, "quantity", 1)), "idempotencyKey", uuid()), status().isNotFound());
        call(post("/api/store/issues/" + billedIssue.get("id").asText() + "/returns"), adminB, Map.of("reason", "x",
                "lines", List.of(Map.of("lineId", billedIssue.get("lines").get(0).get("id").asText(), "quantity", 1))),
                status().isNotFound());
        assertThat(call(get("/api/store/admissions"), adminB, null, status().isOk()).toString()).doesNotContain("PHC-");
    }

    @Test
    void nonBillableItemsAreNeverCharged() throws Exception {
        Cookie pharmacist = login("pharmacy@patilhospital.demo");
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie reception = login("reception@patilhospital.demo");
        Cookie doctor = login("doctor@patilhospital.demo");
        String tag = String.valueOf(ThreadLocalRandom.current().nextInt(100000, 999999));
        String itemId = call(post("/api/store/items"), pharmacist, Map.of("name", "Test gauze " + tag, "category", "DRESSINGS",
                "unit", "pack", "reorderLevel", 0, "billable", false, "patientPrice", 20), status().isCreated()).get("id").asText();
        receipt(pharmacist, itemId, "G" + tag, null, 10, status().isCreated());   // no expiry date: allowed
        String admissionId = admit(reception, nurse, newPatient(reception, "Gauze", "FEMALE", "1990-01-01"), "Dr. Sharad Patil", null, "Test");
        try {
            JsonNode given = issue(pharmacist, Map.of("kind", "PATIENT", "from", "MAIN", "admissionId", admissionId,
                    "lines", List.of(Map.of("itemId", itemId, "quantity", 3))), status().isCreated());
            assertThat(given.get("lines").get(0).get("billed").asBoolean()).isFalse();
            assertThat(given.get("billedTotal").decimalValue()).isEqualByComparingTo("0");
            assertThat(consumablesOnBill(nurse, admissionId, "Test gauze " + tag)).isEqualByComparingTo("0");
            // Ward use and theatre transfers come from the right places only.
            issue(pharmacist, Map.of("kind", "USE", "from", "MAIN", "lines", List.of(Map.of("itemId", itemId, "quantity", 1))),
                    status().isBadRequest());
            issue(pharmacist, Map.of("kind", "TO_OT", "from", "MAIN", "lines", List.of(Map.of("itemId", itemId, "quantity", 2))),
                    status().isCreated());
            issue(nurse, Map.of("kind", "USE", "from", "OT", "lines", List.of(Map.of("itemId", itemId, "quantity", 2))),
                    status().isCreated());
            issue(nurse, Map.of("kind", "USE", "from", "OT", "lines", List.of(Map.of("itemId", itemId, "quantity", 1))),
                    status().isConflict());
        } finally {
            dischargeAndFreeBed(doctor, nurse, admissionId);
        }
    }

    // ================================================================== biomedical waste

    @Test
    void wasteEntriesAreCorrectedByAmendmentNeverEdited() throws Exception {
        Cookie nurse = login("nurse@patilhospital.demo");
        Cookie admin = login("admin@patilhospital.demo");
        Cookie pharmacist = login("pharmacy@patilhospital.demo");
        LocalDate day = freeWasteDay();
        String month = YearMonth.from(day).toString();

        Map<String, Object> entry = new HashMap<>(Map.of("entryDate", day.toString(), "location", "HOSPITAL",
                "yellowKg", new BigDecimal("12.40"), "redKg", new BigDecimal("5.10"), "whiteKg", new BigDecimal("1.05"),
                "blueKg", new BigDecimal("0.80")));
        // Weights validated and capped.
        call(post("/api/bmw/entries"), nurse, with(entry, "yellowKg", new BigDecimal("1000.01")), status().isBadRequest());
        call(post("/api/bmw/entries"), nurse, with(entry, "redKg", new BigDecimal("-1")), status().isBadRequest());
        call(post("/api/bmw/entries"), nurse, with(entry, "whiteKg", new BigDecimal("1.005")), status().isBadRequest());
        call(post("/api/bmw/entries"), nurse, Map.of("entryDate", day.toString(), "location", "HOSPITAL", "yellowKg", 0, "redKg", 0,
                "whiteKg", 0, "blueKg", 0), status().isBadRequest());
        call(post("/api/bmw/entries"), nurse, with(entry, "entryDate", LocalDate.now(IST).plusDays(1).toString()), status().isBadRequest());
        call(post("/api/bmw/entries"), nurse, with(entry, "location", "WARD"), status().isBadRequest());   // no ward chosen
        call(post("/api/bmw/entries"), pharmacist, entry, status().isForbidden());

        JsonNode saved = call(post("/api/bmw/entries"), nurse, entry, status().isCreated());
        String id = saved.get("id").asText();
        assertThat(saved.get("totalKg").decimalValue()).isEqualByComparingTo("19.35");
        call(post("/api/bmw/entries"), nurse, entry, status().isConflict());   // the same place and day twice
        String wardId = call(get("/api/store/wards"), nurse, null, status().isOk()).get(0).get("id").asText();
        call(post("/api/bmw/entries"), nurse, with(with(entry, "location", "WARD"), "wardId", wardId), status().isConflict());

        // A correction needs a reason; the old weights are kept; date and place stay.
        Map<String, Object> fix = with(entry, "redKg", new BigDecimal("4.20"));
        call(put("/api/bmw/entries/" + id), nurse, fix, status().isBadRequest());
        call(put("/api/bmw/entries/" + id), nurse, with(with(fix, "correctionReason", "Moved"), "entryDate", day.minusDays(1).toString()),
                status().isBadRequest());
        JsonNode amended = call(put("/api/bmw/entries/" + id), nurse, with(fix, "correctionReason", "Red bag weighed twice"), status().isOk());
        assertThat(amended.get("redKg").decimalValue()).isEqualByComparingTo("4.20");
        assertThat(amended.get("amendmentCount").asInt()).isEqualTo(1);
        JsonNode history = call(get("/api/bmw/entries/" + id + "/amendments"), admin, null, status().isOk());
        assertThat(history.get(0).get("reason").asText()).isEqualTo("Red bag weighed twice");
        assertThat(history.get(0).get("previous").get("red_kg").asText()).isEqualTo("5.10");
        call(delete("/api/bmw/entries/" + id), admin, null, status().isMethodNotAllowed());

        // Handover to the CBWTF.
        String manifest = "TST/" + ThreadLocalRandom.current().nextInt(1000000, 9999999);
        Map<String, Object> h = new HashMap<>();
        h.putAll(Map.of("date", day.toString(), "time", "09:40", "operatorName", "Sachin Koli", "vehicleNumber", "mh 19 bm 4471",
                "manifestNumber", manifest, "receivedBy", "CBWTF supervisor"));
        h.putAll(Map.of("yellowBags", 3, "yellowKg", new BigDecimal("12.40"), "redBags", 2, "redKg", new BigDecimal("4.20"),
                "whiteBags", 1, "whiteKg", new BigDecimal("1.05"), "blueBags", 1, "blueKg", new BigDecimal("0.80")));
        call(post("/api/bmw/handovers"), nurse, with(h, "redBags", 0), status().isBadRequest());   // weight without bags
        call(post("/api/bmw/handovers"), nurse, with(h, "yellowBags", 501), status().isBadRequest());
        call(post("/api/bmw/handovers"), nurse, with(h, "vehicleNumber", "<script>"), status().isBadRequest());
        JsonNode handover = call(post("/api/bmw/handovers"), nurse, h, status().isCreated());
        assertThat(handover.get("vehicleNumber").asText()).isEqualTo("MH 19 BM 4471");
        assertThat(handover.get("totalBags").asInt()).isEqualTo(7);
        call(post("/api/bmw/handovers"), nurse, with(h, "manifestNumber", manifest.toLowerCase()), status().isConflict());
        call(put("/api/bmw/handovers/" + handover.get("id").asText()), nurse, with(h, "receivedBy", "Vaishali More"), status().isBadRequest());
        JsonNode fixed = call(put("/api/bmw/handovers/" + handover.get("id").asText()), nurse,
                with(with(h, "receivedBy", "Vaishali More"), "correctionReason", "Wrong name written"), status().isOk());
        assertThat(fixed.get("amendmentCount").asInt()).isEqualTo(1);

        // Reports: admin only; the entry and the handover are counted.
        call(get("/api/bmw/monthly?month=" + month), nurse, null, status().isForbidden());
        call(get("/api/bmw/annual?year=" + day.getYear()), nurse, null, status().isForbidden());
        JsonNode summary = call(get("/api/bmw/monthly?month=" + month), admin, null, status().isOk());
        JsonNode dayRow = null;
        for (JsonNode d : summary.get("days")) if (d.get("date").asText().equals(day.toString())) dayRow = d;
        assertThat(dayRow.get("generated").get("red").decimalValue()).isEqualByComparingTo("4.20");
        assertThat(dayRow.get("generated").get("total").decimalValue()).isEqualByComparingTo("18.45");
        assertThat(dayRow.get("manifests").toString()).contains(manifest);
        BigDecimal sum = BigDecimal.ZERO;
        for (JsonNode d : summary.get("days")) sum = sum.add(d.get("generated").get("total").decimalValue());
        assertThat(summary.get("generated").get("total").decimalValue()).isEqualByComparingTo(sum);
        JsonNode year = call(get("/api/bmw/annual?year=" + day.getYear()), admin, null, status().isOk());
        BigDecimal months = BigDecimal.ZERO;
        for (JsonNode m : year.get("months")) months = months.add(m.get("generated").get("total").decimalValue());
        assertThat(year.get("generated").get("total").decimalValue()).isEqualByComparingTo(months);
        assertThat(year.get("beds").asInt()).isEqualTo(62);
        var csv = mvc.perform(get("/api/bmw/monthly.csv?month=" + month).cookie(admin)).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(csv.getContentType()).startsWith("text/csv");
        assertThat(csv.getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).contains(manifest);
        mvc.perform(get("/api/bmw/annual.csv?year=" + day.getYear()).cookie(nurse)).andExpect(status().isForbidden());
        call(get("/api/bmw/annual?year=1999"), admin, null, status().isBadRequest());
        call(post("/api/bmw/printed?report=monthly&period=" + month), admin, null, status().isNoContent());
        call(post("/api/bmw/printed?report=monthly&period=<x>"), admin, null, status().isBadRequest());

        // Settings: admin only.
        JsonNode settings = call(get("/api/bmw/settings"), nurse, null, status().isOk());
        call(put("/api/bmw/settings"), nurse, Map.of("cbwtfName", "X"), status().isForbidden());
        call(put("/api/bmw/settings"), admin, Map.of("authorisationNumber", "MPCB-BMW-DEMO-0187",
                "authorisationValidUntil", "2029-03-31", "cbwtfName", settings.path("cbwtfName").asText("CBWTF"),
                "cbwtfAddress", settings.path("cbwtfAddress").asText("")), status().isOk());

        // Another hospital cannot read or correct these.
        Cookie adminB = login("admin@hospital-b.demo");
        call(get("/api/bmw/entries/" + id + "/amendments"), adminB, null, status().isNotFound());
        call(put("/api/bmw/entries/" + id), adminB, with(fix, "correctionReason", "x"), status().isNotFound());
        call(put("/api/bmw/handovers/" + handover.get("id").asText()), adminB, with(h, "correctionReason", "x"), status().isNotFound());
        assertThat(call(get("/api/bmw/monthly?month=" + month), adminB, null, status().isOk()).toString()).doesNotContain(manifest);
        assertThat(call(get("/api/bmw/entries?month=" + month), adminB, null, status().isOk()).toString()).doesNotContain(id);
    }

    // ================================================================== helpers

    /** An active medicine with the given schedule and at least this much in stock. */
    private JsonNode scheduled(Cookie pharmacist, String schedule, int minStock) throws Exception {
        for (JsonNode m : call(get("/api/pharmacy/controlled/schedules"), pharmacist, null, status().isOk())) {
            if (m.get("schedule").asText().equals(schedule) && m.get("onHand").asInt() >= minStock
                    && List.of("TABLET", "CAPSULE").contains(m.get("form").asText())) {
                return m;
            }
        }
        throw new AssertionError("No " + schedule + " medicine with stock");
    }

    private JsonNode medicine(Cookie pharmacist, String startsWith) throws Exception {
        for (JsonNode m : call(get("/api/pharmacy/controlled/schedules"), pharmacist, null, status().isOk())) {
            if (m.get("name").asText().startsWith(startsWith)) return m;
        }
        throw new AssertionError("No medicine " + startsWith);
    }

    /** A finalised consultation prescribing the one medicine. */
    private String consultation(Cookie reception, Cookie doctor, String patientId, String medicineName) throws Exception {
        JsonNode visit = call(post("/api/appointments"), reception, Map.of("patientId", patientId,
                "doctorId", doctorId(reception, "Dr. Sharad Patil"), "walkIn", true), status().isCreated());
        String id = call(post("/api/consultations"), doctor, Map.of("appointmentId", visit.get("id").asText()), status().isOk())
                .get("id").asText();
        call(put("/api/consultations/" + id), doctor, Map.of("symptoms", "Pain", "diagnosis", "Test",
                "prescription", List.of(Map.of("medicineName", medicineName, "dose", "1", "frequency", "OD", "duration", "3 days"))),
                status().isOk());
        call(post("/api/consultations/" + id + "/finalize"), doctor, null, status().isOk());
        return id;
    }

    private JsonNode registerRow(Cookie pharmacist, String saleNumber) throws Exception {
        JsonNode reg = call(get("/api/pharmacy/controlled/h1-register"), pharmacist, null, status().isOk());
        for (JsonNode r : reg.get("rows")) if (r.get("saleNumber").asText().equals(saleNumber)) return r;
        throw new AssertionError("Sale " + saleNumber + " not in the H1 register");
    }

    private static void assertBalanced(JsonNode l) {
        assertThat(l.get("opening").asInt() + l.get("received").asInt() - l.get("issuedSales").asInt() - l.get("issuedWard").asInt()
                - l.get("destroyed").asInt() + l.get("adjusted").asInt()).isEqualTo(l.get("closing").asInt());
    }

    private void receipt(Cookie who, String itemId, String batch, LocalDate expiry, int qty,
                         org.springframework.test.web.servlet.ResultMatcher expected) throws Exception {
        Map<String, Object> line = new HashMap<>(Map.of("itemId", itemId, "batchNumber", batch, "quantity", qty, "unitCost", 36));
        if (expiry != null) line.put("expiryDate", expiry.toString());
        call(post("/api/store/receipts"), who, Map.of("supplier", "Shree Surgicals, Jalgaon", "invoiceNumber", "T-" + batch,
                "lines", List.of(line)), expected);
    }

    private JsonNode issue(Cookie who, Map<String, Object> body, org.springframework.test.web.servlet.ResultMatcher expected)
            throws Exception {
        Map<String, Object> b = new HashMap<>(body);
        b.putIfAbsent("idempotencyKey", uuid());
        return call(post("/api/store/issues"), who, b, expected);
    }

    /** The admission's consumables charges for one item, as the cashier sees the bill. */
    private BigDecimal consumablesOnBill(Cookie ignored, String admissionId, String description) throws Exception {
        BigDecimal sum = BigDecimal.ZERO;
        Cookie cashier = login("cashier@patilhospital.demo");
        for (JsonNode c : call(get("/api/ipd/admissions/" + admissionId), cashier, null, status().isOk()).get("bill").get("charges")) {
            if (c.get("category").asText().equals("CONSUMABLES") && c.get("description").asText().equals(description)) {
                sum = sum.add(c.get("amount").decimalValue());
            }
        }
        return sum;
    }

    /** A day in the last three years with no waste entry yet, so the test runs again and again on one database. */
    private LocalDate freeWasteDay() {
        LocalDate today = LocalDate.now(IST);
        for (int i = 0; i < 200; i++) {
            LocalDate d = today.minusDays(200 + ThreadLocalRandom.current().nextInt(800));
            Integer n = jdbc.queryForObject("SELECT count(*) FROM bmw_entries e JOIN hospitals h ON h.id = e.hospital_id WHERE h.code = 'PHC' AND e.entry_date = ?",
                    Integer.class, d);
            if (n != null && n == 0) return d;
        }
        throw new AssertionError("No free day for a waste entry");
    }

    private static Map<String, Object> with(Map<String, Object> m, String k, Object v) {
        Map<String, Object> c = new HashMap<>(m);
        c.put(k, v);
        return c;
    }
}
