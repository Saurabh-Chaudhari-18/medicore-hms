# Security

A full security review was run in December 2026 by four reviewers working separately (money and records,
sign-in and roles, the public booking page, and crashes and overload). Each problem they found was first proven
with an automated test that failed; the tests are in `backend/src/test/java/com/medicore/hms/security/` and now
all pass. The scripts they used to attack a running copy are in `security-repro/` (some change data: use a
throwaway database).

## What is protected

**Hospitals are kept apart.** Every query is limited to the signed-in user's hospital, and the hospital and role
are checked against the account on every request, not taken from the session token. A test tries every endpoint
with every role of another hospital.

**Sessions**
- The session is an HttpOnly, SameSite=Strict cookie, `__Host-MC_SESSION` on HTTPS servers.
- It ends at once on sign-out, a password change, an admin reset, or switching the account off or on.
- Requests that the browser marks as started by another website are refused.

**Sign-in**
- 10 wrong passwords lock the account for 15 minutes, and one address gets 50 wrong tries in 15 minutes.
- A wrong email takes as long as a wrong password, so nobody can find out which emails exist.
- Common passwords and passwords over 72 bytes are refused.
- After an admin reset the person must choose their own password before they can do anything else.

**Money**
- Only the cashier or the admin gives refunds.
- Whoever recorded an insurer's or scheme's approval cannot also give the refund that follows from it.
- The payer cannot be changed once money has been refunded, and only the admin can change it after discharge.
- Repeating a payment or sale key with different contents is refused.
- Amounts are capped.

**The public booking page**
- Its answers reveal nothing about other people's bookings.
- Look-ups are limited per address and per mobile number.
- The limiter's memory is bounded.
- The admin can switch the page off.

**Input limits**
- Request bodies over 1 MB and text values over 200,000 characters are refused.
- Dates must fall between the years 1900 and 2200.
- Out-of-range values get a 400, not a crash.
- Lists are capped and cannot hold empty entries.
- Statements time out after 60 s and lock waits after 15 s.

**Pages**
- Every page sends a Content-Security-Policy, X-Frame-Options, nosniff and a Referrer-Policy.
- Stored text is always shown as text.
- CSV exports neutralise cells that look like formulas.

## Settings a server must have

`deploy/docker-compose.prod.yml` sets the following. Do the same anywhere else the app is reachable by others.

| Setting | Why |
|---|---|
| `JWT_SECRET` | Your own random key, at least 32 characters. The example values are refused. Without one, a random key is made at start-up and everyone is signed out on restart. |
| `DEMO_PASSWORD` | Your own password. The public `Demo@12345` is refused on an HTTPS server. |
| `COOKIE_SECURE=true`, `COOKIE_NAME=__Host-MC_SESSION` | The cookie only travels over HTTPS, and no other site under the same domain can set it. |
| `TRUSTED_PROXY_HOPS=1` | Only with Caddy (or another proxy that replaces X-Forwarded-For) in front. Otherwise use `0`. |
| `API_DOCS_ENABLED` | Off by default. Turn it on only on your own computer. |
| Caddy in front | Its body-size limit, request buffering and timeouts stop slow-upload and large-upload attacks. Tomcat alone cannot fully stop a caller who sends one byte every few seconds. |
| `NEXT_PUBLIC_SHOW_DEMO_ACCOUNTS=false` | The login page does not list staff emails. |

Use the hospital's own domain rather than an `sslip.io` address once one is available.

## Not done yet (recommended before real patients' data)

- **A one-time code (SMS or WhatsApp) for online bookings.** Until then a stranger can book on someone else's
  number. The limits above keep the damage small.
- **A display-only sign-in for the waiting-room TV.** It now needs a reception or admin session.
- **Doctors can read every consultation in the hospital, not only their own patients'.** Reception can see
  discharge summaries. This is a policy choice for the hospital.
- **The 180-day report loads every record into memory.** It should add up in the database before a hospital has
  years of data.
- **Backups are unencrypted and kept on the same disk.** Copy them, encrypted, somewhere else.
- **The server pulls GitHub `main` when it updates, so whoever can push to `main` controls the server.** Protect
  the branch, and keep the repository private.
- **Upgrades.** Spring Boot 3.4 is out of free support, so plan the upgrade to 3.5. Tomcat 10.1.40 has later
  fixes for multipart overload.
