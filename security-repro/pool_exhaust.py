#!/usr/bin/env python3
"""Pool exhaustion by one lab technician: P parallel lab-result saves on the same order, each with N repeated
lines. Each request holds a database connection (Hikari pool of 10) while it works or waits for the order's row
lock, so other staff requests wait for a connection. Times a receptionist's patient search meanwhile.
  python3 -I pool_exhaust.py <base> <order-id> <item-id> <N> <P> <lab-jar> <other-jar>"""
import http.client, json, sys, threading, time, urllib.parse
u = urllib.parse.urlparse(sys.argv[1]); order, item, n, p = sys.argv[2], sys.argv[3], int(sys.argv[4]), int(sys.argv[5])
def ck(jar): return "MC_SESSION=" + [l.split("\t")[6].strip() for l in open(jar) if "\tMC_SESSION\t" in l][0]
lab, other = ck(sys.argv[6]), ck(sys.argv[7])
body = json.dumps({"items": [{"itemId": item, "results": [{"name": f"R{i}", "value": str(i)} for i in range(60)]}] * n,
                   "complete": False}).encode()
def call(method, path, cookie, data=None, timeout=900):
    c = http.client.HTTPConnection(u.hostname, u.port, timeout=timeout); t = time.time()
    try:
        c.request(method, path, data, {"Content-Type": "application/json", "Cookie": cookie}); r = c.getresponse(); r.read()
        return r.status, round(time.time() - t, 1)
    except Exception as e:
        return "ERR " + type(e).__name__, round(time.time() - t, 1)
res = []
ts = [threading.Thread(target=lambda: res.append(call("POST", f"/api/lab/orders/{order}/results", lab, body))) for _ in range(p)]
start = time.time(); [t.start() for t in ts]; time.sleep(2)
while any(t.is_alive() for t in ts):
    print(f"t+{time.time()-start:5.1f}s receptionist GET /api/patients?q=pa ->", call("GET", "/api/patients?q=pa", other, timeout=60), flush=True)
    time.sleep(3)
print("lab saves:", sorted(res, key=lambda r: r[1]))
