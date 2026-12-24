#!/usr/bin/env python3
"""Stored-XSS sweep: puts script-carrying values into the places where users type text (patient
record, public booking reason, WhatsApp template edited by the admin), then opens the screens and
print pages that show them and checks that nothing ran.

   python3 -I security-repro/xss_stored_values.py <web port> <patient id> <admission id> <invoice id> \
           <payment id> <consultation id> <lab order id>

Each payload sets window.__xss when it runs. The script prints, per page, whether a payload ran,
whether a dialog opened, and whether the payload text is visible on the page as plain text
(which is what a safe page shows). The patient record is put back as it was at the end.
"""
import json, random, sys
from datetime import date, timedelta
from playwright.sync_api import sync_playwright

port, patient, admission, invoice, payment, consultation, lab = sys.argv[1:8]
base = f"http://localhost:{port}"
P = {
    "first": '<img src=x onerror="window.__xss=\'first\'">',
    "last": '"><svg onload="window.__xss=\'last\'">',
    "allergies": "<script>window.__xss='allergy'</script>",
    "address": "javascript:window.__xss='addr'//",
    "reason": "<img src=x onerror=\"window.__xss='reason'\"> =HYPERLINK(\"http://evil.example\")",
    "template": "<img src=x onerror=\"window.__xss='tpl'\"> {patient} {doctor} {date} {time}",
}

with sync_playwright() as p:
    b = p.chromium.launch(executable_path="/usr/bin/google-chrome", headless=True, args=["--no-sandbox"])
    ctx = b.new_context(viewport={"width": 1440, "height": 900}, locale="en-IN", timezone_id="Asia/Kolkata")
    req = ctx.request
    assert req.post(base + "/api/auth/login", data={"email": "admin@patilhospital.demo", "password": "Demo@12345"}).ok

    original = req.get(f"{base}/api/patients/{patient}").json()
    body = {k: original.get(k) for k in ("firstName", "lastName", "gender", "dateOfBirth", "phone", "email", "address", "city",
                                         "bloodGroup", "emergencyContactName", "emergencyContactPhone", "allergies",
                                         "medicalHistory", "preferredLanguage", "whatsappConsent")}
    evil = dict(body, firstName=P["first"], lastName=P["last"], allergies=P["allergies"], address=P["address"])
    r = req.put(f"{base}/api/patients/{patient}", data=evil)
    print("patient update", r.status, r.text()[:200] if not r.ok else "")

    # A public booking (no sign-in) with a script in the reason, for the reception list.
    pub = req.get(base + "/api/public/hospitals/PHC").json()
    doc = next(d for dep in pub["departments"] for d in dep["doctors"] if d["bookable"])
    days = req.get(f"{base}/api/public/hospitals/PHC/doctors/{doc['id']}/availability").json()["days"]
    slot_day = next((d for d in days if d["open"] and any(s["free"] for s in d["slots"])), None)
    booked_day = None
    if slot_day:
        slot = next(s for s in slot_day["slots"] if s["free"])
        r = req.post(base + "/api/public/hospitals/PHC/bookings",
                     headers={"X-Forwarded-For": f"10.77.{random.randint(0,255)}.{random.randint(0,255)}"},
                     data={"doctorId": doc["id"], "date": slot_day["date"], "time": slot["time"], "name": "Xss Reason Test",
                           "phone": "7" + str(random.randint(100000000, 999999999)), "age": 30, "gender": "MALE",
                           "reason": P["reason"], "language": "en", "consent": True})
        print("public booking", r.status, r.text()[:160])
        booked_day = slot_day["date"]

    r = req.put(base + "/api/whatsapp/templates/APPOINTMENT_CONFIRMATION/en", data={"body": P["template"]})
    print("template save", r.status, r.text()[:160] if not r.ok else "")

    pages = [
        f"/patients/{patient}", "/patients", f"/appointments?date={booked_day or date.today()}",
        f"/ipd/{admission}", "/settings/whatsapp", "/follow-ups", "/billing", f"/billing/{invoice}",
        f"/print/receipt/{invoice}/{payment}", f"/print/prescription/{consultation}", f"/print/lab/{lab}",
        f"/consultations/{consultation}", "/lab", "/dashboard", "/audit",
    ]
    page = ctx.new_page()
    dialogs = []
    page.on("dialog", lambda d: (dialogs.append(d.message), d.dismiss()))
    for path in pages:
        try:
            page.goto(base + path, wait_until="networkidle", timeout=60000)
            page.wait_for_timeout(800)
        except Exception as e:  # keep going, report it
            print(f"{path}: load problem {e}"[:200]); continue
        ran = page.evaluate("window.__xss || null")
        text = page.inner_text("body")
        markers = {"first": "first", "last": "last", "allergies": "allergy", "address": "addr", "reason": "reason", "template": "tpl"}
        shown = [k for k, m in markers.items() if ("__xss='" + m + "'") in text]
        injected = page.evaluate("""[...document.querySelectorAll('img, svg, script')].filter(e =>
            (e.getAttribute('onerror') || e.getAttribute('onload') || e.textContent || '').includes('__xss')).length""")
        print(f"{path}: ran={ran} dialogs={len(dialogs)} payload-as-text={shown} injected-elements={injected}")
    page.goto(f"{base}/print/receipt/{invoice}/{payment}", wait_until="networkidle")
    page.screenshot(path="/home/claude/work/sec-public/security-repro/xss-receipt.png")

    # Put things back.
    print("restore patient", req.put(f"{base}/api/patients/{patient}", data=body).status)
    print("reset template", req.delete(base + "/api/whatsapp/templates/APPOINTMENT_CONFIRMATION/en").status)
    b.close()
