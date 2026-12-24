#!/usr/bin/env python3
"""Lab results with no limit on the number of test lines: sends one request whose items list repeats one real
line N times with 60 results each, times it, and meanwhile times another lab request on the same order (which
waits on the order's row lock).  python3 -I lab_bulk.py <base> <order-id> <item-id> <N> <cookie-jar>"""
import http.client, json, sys, threading, time, urllib.parse
u = urllib.parse.urlparse(sys.argv[1]); order, item, n, jar = sys.argv[2], sys.argv[3], int(sys.argv[4]), sys.argv[5]
cookie = "MC_SESSION=" + [l.split("\t")[6].strip() for l in open(jar) if "\tMC_SESSION\t" in l][0]
results = [{"name": f"R{i}", "value": str(i)} for i in range(60)]
body = json.dumps({"items": [{"itemId": item, "remarks": "x", "results": results}] * n, "complete": False}).encode()
print(f"body {len(body)/1e6:.1f} MB, {n} lines x 60 results", flush=True)
def call(method, path, data=None):
    c = http.client.HTTPConnection(u.hostname, u.port, timeout=900); t = time.time()
    c.request(method, path, data, {"Content-Type": "application/json", "Cookie": cookie}); r = c.getresponse(); txt = r.read()
    return r.status, round(time.time() - t, 2), txt[:100]
out = {}
t = threading.Thread(target=lambda: out.__setitem__("bulk", call("POST", f"/api/lab/orders/{order}/results", body)))
t.start(); time.sleep(3)
print("same order, small save while bulk runs:", call("POST", f"/api/lab/orders/{order}/results",
      json.dumps({"items": [{"itemId": item, "results": [{"name": "Hb", "value": "12"}]}], "complete": False}).encode())[:2], flush=True)
print("other request while bulk runs:", call("GET", "/api/lab/orders")[:2], flush=True)
t.join(); print("bulk:", out["bulk"])
