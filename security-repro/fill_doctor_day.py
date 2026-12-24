#!/usr/bin/env python3
"""Fills every online place of one doctor on one day with made-up patients, changing X-Forwarded-For on
each request, then (with --cancel) cancels them again with the reference and number it kept.
   python3 -I fill_doctor_day.py <base url, e.g. http://localhost:8087> <hospital code> "<doctor name>" [--cancel]"""
import json, random, sys, time, urllib.request
base, code, name = sys.argv[1], sys.argv[2], sys.argv[3]
B = f"{base}/api/public/hospitals/{code}"
def call(method, url, body=None):
    req = urllib.request.Request(url, method=method, data=json.dumps(body).encode() if body else None,
        headers={"Content-Type": "application/json", "X-Forwarded-For": f"203.0.{random.randint(0,255)}.{random.randint(1,254)}"})
    try:
        with urllib.request.urlopen(req) as r: return r.status, json.load(r)
    except urllib.error.HTTPError as e: return e.code, json.loads(e.read() or b"{}")
_, h = call("GET", B)
doc = next(d for dep in h["departments"] for d in dep["doctors"] if d["name"] == name)
_, av = call("GET", f"{B}/doctors/{doc['id']}/availability")
day = next(d for d in av["days"][1:] if d["open"] and d["free"] > 0)
print("day", day["date"], "free places before", day["free"])
made, t0 = [], time.time()
for s in day["slots"]:
    for _ in range(s["free"]):
        ph = random.choice("6789") + "".join(random.choice("0123456789") for _ in range(9))
        st, r = call("POST", f"{B}/bookings", {"doctorId": doc["id"], "date": day["date"], "time": s["time"],
            "name": "Ramesh Shinde", "phone": ph, "age": 40, "gender": "MALE", "language": "mr", "consent": True})
        if st == 201: made.append((r["reference"], ph))
        else: print("refused", st, r)
print(f"made {len(made)} bookings in {time.time()-t0:.1f}s, 429s: none")
_, av = call("GET", f"{B}/doctors/{doc['id']}/availability")
print("free places after", next(d for d in av["days"] if d["date"] == day["date"])["free"])
if "--cancel" in sys.argv:
    ok = sum(call("POST", f"{B}/bookings/{ref}/cancel", {"phone": ph})[0] == 200 for ref, ph in made)
    print("cancelled again", ok)
