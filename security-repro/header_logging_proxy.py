#!/usr/bin/env python3
"""Stands in for the backend behind a production build of the web app: logs the X-Forwarded-For /
remote address each request arrives with, then forwards it to the real backend.
   python3 -I header_logging_proxy.py <listen port> <backend port> <log file>"""
import http.client, http.server, sys

LISTEN, BACKEND, LOG = int(sys.argv[1]), int(sys.argv[2]), sys.argv[3]

class H(http.server.BaseHTTPRequestHandler):
    def _go(self):
        n = int(self.headers.get("Content-Length") or 0)
        body = self.rfile.read(n) if n else None
        with open(LOG, "a") as f:
            f.write(f"{self.command} {self.path} peer={self.client_address[0]} "
                    f"xff={self.headers.get('X-Forwarded-For')!r}\n")
        c = http.client.HTTPConnection("127.0.0.1", BACKEND, timeout=30)
        hdrs = {k: v for k, v in self.headers.items() if k.lower() not in ("host", "connection")}
        c.request(self.command, self.path, body=body, headers=hdrs)
        r = c.getresponse(); data = r.read()
        self.send_response(r.status)
        for k, v in r.getheaders():
            if k.lower() not in ("transfer-encoding", "connection", "content-length"):
                self.send_header(k, v)
        self.send_header("Content-Length", str(len(data))); self.end_headers(); self.wfile.write(data)
    do_GET = do_POST = do_PUT = do_DELETE = do_PATCH = _go
    def log_message(self, *a): pass

http.server.ThreadingHTTPServer(("127.0.0.1", LISTEN), H).serve_forever()
