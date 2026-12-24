#!/usr/bin/env python3
"""WARNING: POSTs {} to every route, which changes demo data (for example {} to /api/staff/<nurse>/status
switches the nurse account off). Run it only against a throwaway database.
Sends malformed input to every backend route and lists every answer that is a 5xx or that leaks
internals (stack trace, SQL, class names, file paths). Uses the cookie jars written by login.sh.
  python3 -I fuzz.py [base-url] [backend-log]"""
import http.cookiejar, json, re, subprocess, sys, time, urllib.request, urllib.error
BASE = sys.argv[1] if len(sys.argv) > 1 else "http://localhost:8089"
LOG = sys.argv[2] if len(sys.argv) > 2 else "/tmp/app-secrobust-backend.log"
DB = "medicore_dev_secrobust"
ROLES = ["admin", "doctor", "nurse", "reception", "cashier", "lab", "pharmacy"]
ROUTES = "/tmp/sr-routes.txt"
SRC = __import__("os").path.join(__import__("os").path.dirname(__import__("os").path.abspath(__file__)), "..", "backend/src/main/java/com/medicore/hms")

def write_routes():
    import glob
    with open(ROUTES, "w") as out:
        for f in glob.glob(SRC + "/**/*Controller.java", recursive=True):
            s = open(f).read()
            m = re.search(r'@RequestMapping\("([^"]*)"\)\s*(?:@[^\n]*\n\s*)*public class', s)
            base = m.group(1) if m else ""
            for mm in re.finditer(r'@(Get|Post|Put|Delete|Patch)Mapping(?:\((?:value\s*=\s*)?"([^"]*)"[^)]*\))?', s):
                out.write(f"{mm.group(1).upper()} {base}{mm.group(2) or ''} {f}\n")

def sql(q):
    return subprocess.run(["su", "postgres", "-c", f"psql -h /tmp -d {DB} -tAc \"{q}\""],
                          capture_output=True, text=True).stdout.strip().split("\n")[0]

H = sql("select id from hospitals where code='PHC'")
def one(table, extra=""):
    return sql(f"select id from {table} where hospital_id='{H}' {extra} limit 1")
ADM = one("admissions", "and status='ADMITTED'")
IDS = {
    "/api/appointments/{id}": one("appointments", "and status='BOOKED'"),
    "/api/cash/closes/{id}": one("cash_day_closes"),
    "/api/claims/{id}": one("claims"),
    "/api/claims/packages/{id}": one("claim_packages"),
    "{admissionId}": ADM,
    "/api/consultations/{id}": one("consultations", "and status='DRAFT'") or one("consultations"),
    "/api/departments/{id}": one("departments"),
    "/api/doctors/{id}": one("doctors"),
    "/api/icu/fluids/{id}": one("icu_fluids"),
    "/api/icu/infusions/{id}": one("icu_infusions"),
    "/api/invoices/{id}": one("invoices", "and status<>'PAID'") or one("invoices"),
    "{lineId}": sql(f"select id from invoice_lines limit 1"),
    "/api/ipd/admissions/{id}": ADM,
    "/api/ipd/beds/{id}": one("beds"),
    "/api/lab/orders/{id}": one("lab_orders"),
    "/api/maternity/deliveries/{id}": one("deliveries"),
    "/api/maternity/newborns/{id}": one("newborns"),
    "/api/maternity/pregnancies/{id}": one("pregnancies"),
    "{visitId}": one("antenatal_visits"),
    "{orderId}": one("medication_orders"),
    "/api/online-bookings/{id}": one("online_bookings"),
    "/api/ot/procedures/{id}": one("ot_procedures"),
    "/api/ot/rooms/{id}": one("ot_rooms"),
    "/api/ot/surgeries/{id}": one("surgeries"),
    "/api/patients/{id}": one("patients"),
    "/api/pharmacy/sales/{id}": one("pharmacy_sales"),
    "{medicineId}": sql("select id from medicines limit 1"),
    "{consultationId}": one("consultations", "and status='FINALIZED'"),
    "/api/services/{id}": one("service_items"),
    "/api/staff/{id}": sql(f"select id from user_accounts where email='nurse@patilhospital.demo'"),
    "{code}": "PHC", "{doctorId}": one("doctors"), "{reference}": "XX", "{kind}": "claims",
    "{key}": "x", "{phase}": "SIGN_IN", "{type}": "DISCHARGE", "{language}": "en",
}
def fill(path):
    out = path
    for ph in re.findall(r"\{[A-Za-z]+\}", path):
        prefix = path[:path.index(ph) + len(ph)]
        val = IDS.get(prefix) or IDS.get(ph) or "00000000-0000-0000-0000-000000000000"
        out = out.replace(ph, val, 1)
    return out

COOKIES = {}
for r in ROLES:
    for line in open(f"/tmp/sr-{r}.jar"):
        parts = line.rstrip("\n").split("\t")
        if len(parts) == 7 and parts[5] == "MC_SESSION": COOKIES[r] = "MC_SESSION=" + parts[6]
opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))

LEAK = re.compile(r"(Exception|\tat |org\.springframework|com\.medicore|java\.|SQL|SELECT |postgres|/home/|\.java)", re.I)

def send(method, url, body=None, ctype="application/json"):
    for r in ROLES:
        req = urllib.request.Request(BASE + url, data=body, method=method)
        if body is not None: req.add_header("Content-Type", ctype)
        req.add_header("Cookie", COOKIES[r])
        t = time.time()
        try:
            resp = opener.open(req, timeout=60); code, text = resp.status, resp.read()[:4000]
        except urllib.error.HTTPError as e:
            code, text = e.code, e.read()[:4000]
        except Exception as e:
            code, text = 0, str(e).encode()
        dt = time.time() - t
        if code != 403: return r, code, text.decode("utf-8", "replace"), dt
    return r, code, text.decode("utf-8", "replace"), dt

def log_size():
    return int(subprocess.run(["stat", "-c", "%s", LOG], capture_output=True, text=True).stdout)
def root_cause(offset):
    with open(LOG, "rb") as f:
        f.seek(offset); chunk = f.read().decode("utf-8", "replace")
    m = re.findall(r"with root cause\s*\n(\S[^\n]*)", chunk) or re.findall(r"\n(\w[\w.$]*(?:Exception|Error)[^\n]*)", chunk)
    return m[-1][:200] if m else "?"

BODIES = [("invalid-json", b"{bad"), ("empty", b""), ("null", b"null"), ("array", b"[]"), ("string", b'"x"'),
          ("empty-object", b"{}"), ("deep-nesting", b'{"a":' + b"[" * 5000 + b"]" * 5000 + b"}")]
QUERY = ["date=2026-02-30", "date=99999-01-01", "date=+999999999-12-31", "from=2026-12-31&to=2026-01-01",
         "from=0001-01-01&to=9999-12-31", "days=100000", "days=-1", "days=2147483647", "days=abc",
         "overdueDays=-5", "overdueDays=2147483647", "status=NOPE", "payer=NOPE", "scheme=NOPE", "q=%25",
         "q=_", "patientId=not-a-uuid", "patientIds=", "type=NOPE&refId=x", "hour=2026-02-30T00:00:00Z",
         "hour=garbage", "admissionId=" + "0" * 40, "userId=x"]

findings = []
write_routes()
routes = [l.split()[:2] for l in open(ROUTES)]
for method, path in routes:
    url = fill(path)
    if path.startswith("/api/auth/logout"): continue
    cases = []
    if method in ("POST", "PUT"):
        cases = [(n, b) for n, b in BODIES]
    elif method == "GET":
        cases = [("q:" + q, None) for q in QUERY] + [("plain", None)]
    else:
        cases = [("plain", None)]
    # invalid UUID in path
    if "{" in path:
        bad = re.sub(r"\{[A-Za-z]+\}", "not-a-uuid", path, count=1)
        cases.append(("bad-path-id", b"{}" if method in ("POST", "PUT") else None, bad))
    for c in cases:
        name, body = c[0], c[1]
        u = c[2] if len(c) > 2 else url
        if name.startswith("q:"): u = url + "?" + name[2:]
        off = log_size()
        role, code, text, dt = send(method, u, body)
        leak = bool(LEAK.search(text)) and code >= 400
        if code >= 500 or code == 0 or leak or dt > 3:
            time.sleep(0.2)
            rc = root_cause(off) if code >= 500 else ""
            findings.append((method, u, name, role, code, round(dt, 2), text[:160].replace("\n", " "), rc))
            print(f"{code} {dt:5.2f}s {method} {u} [{name}] as {role} :: {text[:120]!r} :: {rc}", flush=True)
print(f"\n{len(findings)} problems in {len(routes)} routes")
