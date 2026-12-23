# Put MediCore online

This puts the demo on a small server in Mumbai with HTTPS, so the client can open it on his own phone
and patients can use the booking page. It takes about 30 minutes, most of it waiting for the first build.

Everything on this server is **synthetic demo data**. Do not enter real patients until the checklist
at the end is done.

## What you need

- An AWS account (sign-up needs a card). The server is AWS Lightsail in the Mumbai region.
- An email address for HTTPS certificate notices.
- Optional: a domain, such as `hms.patilhospital.org` or `demo.medicorehms.in`. Without one the server
  gets a free address like `13-234-56-78.sslip.io`, which works with HTTPS too.

Cost: the Lightsail Linux plan with 2 GB memory is US$12 a month. AWS has offered three months free on
one plan of that size for new Lightsail users; check the Lightsail pricing page when you sign up.

## 1. Create the server

1. Open the Lightsail console and choose **Create instance**.
2. Region: **Mumbai (ap-south-1)**.
3. Platform **Linux/Unix**, blueprint **OS Only**, **Ubuntu 24.04 LTS**.
4. Plan: **2 GB memory** (the 1 GB plan is too small to build the app).
5. Name it `medicore-demo` and create it.

## 2. Give it a fixed address and open HTTPS

1. Open the instance, tab **Networking**.
2. **Attach static IP** and create one. Note the address, for example `13.234.56.78`.
3. Under **IPv4 Firewall**, add a rule for **HTTPS (TCP 443)**. SSH (22) and HTTP (80) are there already.
   HTTP is needed too: Let's Encrypt checks it when issuing the certificate, and Caddy sends visitors on
   to HTTPS.

If you have a domain, add an **A record** for it pointing to the static IP now, so it is ready by step 3.

## 3. Install MediCore

On the instance page, choose **Connect using SSH**. A terminal opens in the browser. Paste this, with
your email (and `--domain hms.example.in` at the end if you set one up):

```
curl -fsSL https://raw.githubusercontent.com/Saurabh-Chaudhari-18/medicore-hms/main/deploy/setup-server.sh | sudo bash -s -- --email you@example.com
```

It installs Docker, turns on the firewall and automatic security updates, adds swap, downloads the
code, writes the secrets, builds and starts everything. The first build takes 15 to 25 minutes on this
plan. At the end it prints:

```
MediCore is running at:   https://13-234-56-78.sslip.io
Patient booking page:     https://13-234-56-78.sslip.io/book/PHC
Demo password (all demo accounts): Mc-xxxxxxxxxx
```

Save the demo password. It is only on the server, in `/opt/medicore-hms/deploy/.env`, and it is not the
one in the main README. Sign in as `admin@patilhospital.demo` with it.

## After that

| To do this | Run on the server |
| --- | --- |
| Update to the latest code on GitHub (takes a backup first) | `sudo bash /opt/medicore-hms/deploy/update.sh` |
| Take a backup now | `sudo bash /opt/medicore-hms/deploy/backup-now.sh` |
| Go back to a backup | `sudo bash /opt/medicore-hms/deploy/restore.sh deploy/backups/<file>` |
| See what is running | `cd /opt/medicore-hms && sudo docker compose -f deploy/docker-compose.prod.yml --env-file deploy/.env ps` |
| Read the backend log | same, with `logs -f backend` instead of `ps` |
| Show the demo password again | `sudo grep DEMO_PASSWORD /opt/medicore-hms/deploy/.env` |

**Switching to your own domain later**: point its A record to the static IP, change `DOMAIN=` in
`/opt/medicore-hms/deploy/.env`, then run `sudo bash /opt/medicore-hms/deploy/update.sh`. Caddy fetches the new
certificate by itself. The booking link and QR poster in the app follow the new address.

**Backups**: a compressed copy of the database is written every night at 02:30 India time to
`/opt/medicore-hms/deploy/backups` and kept 14 days. Those sit on the same server, so also turn on
**automatic snapshots** for the instance in Lightsail (tab **Snapshots**), which keeps a copy of the
whole server.

## What is set up for safety

- Only ports 22, 80 and 443 are open. The database, backend and web app are reachable only inside Docker.
- HTTPS with a Let's Encrypt certificate that renews itself; browsers are told to use HTTPS only.
- New random database password, session-signing key and demo password for this server.
- Session cookies sent over HTTPS only. The API documentation pages are switched off.
- The public booking page is rate-limited per visitor address.
- Automatic Ubuntu security updates.

## Before real patients use it

This server is for the demo and the pilot discussion. Before any real patient data goes in:

- [ ] Start from an empty database without the demo data (`SPRING_PROFILES=prod`). This needs a
      first-time setup step for the hospital and its admin account, which is not built yet; staff then
      get their own accounts and passwords.
- [ ] Two-step sign-in for the admin and doctors.
- [ ] Backups copied off the server every night (for example to an S3 bucket in Mumbai), and a restore
      tested.
- [ ] Monitoring and alerts when the site is down or the disk is filling up.
- [ ] Privacy notice and consent records under the DPDP Act, a breach-response plan, and a data
      processing agreement with the hospital.
- [ ] A security review or penetration test.
- [ ] A bigger plan (4 GB) or a managed database once the hospital uses it every day.
