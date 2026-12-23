"use client";

import { useRouter } from "next/navigation";
import { FormEvent, useEffect, useState } from "react";
import { api, ApiError, type Me } from "@/lib/api";

const demoAccounts = [
  { email: "admin@patilhospital.demo", role: "Owner / admin" },
  { email: "reception@patilhospital.demo", role: "Reception" },
  { email: "doctor@patilhospital.demo", role: "Dr. Sharad Patil, Medicine" },
  { email: "dr.pratibha@patilhospital.demo", role: "Dr. Pratibha Patil, Obs & Gyn" },
  { email: "cashier@patilhospital.demo", role: "Cashier" },
  { email: "nurse@patilhospital.demo", role: "Nurse" },
  { email: "lab@patilhospital.demo", role: "Lab technician" },
  { email: "pharmacy@patilhospital.demo", role: "Pharmacist" },
  { email: "admin@hospital-b.demo", role: "Admin, second hospital" },
];

// The left panel shows the product's own vocabulary: a day of OPD, read the way a hospital reads it.
const sampleDay = [
  { token: 14, doctor: "General Medicine", state: "With doctor" },
  { token: 9, doctor: "Paediatrics", state: "With doctor" },
  { token: 15, doctor: "General Medicine", state: "Next" },
];

export default function LoginPage() {
  const router = useRouter();
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  // The README password only works on a copy running on this computer; a hosted demo has its own.
  const [onThisComputer, setOnThisComputer] = useState(true);
  useEffect(() => {
    setOnThisComputer(["localhost", "127.0.0.1", "[::1]"].includes(window.location.hostname));
  }, []);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      await api<Me>("/auth/login", { method: "POST", body: JSON.stringify({ email, password }) });
      router.replace("/dashboard");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Cannot reach the server. Check that the backend is running.");
      setBusy(false);
    }
  }

  return (
    <main className="grid min-h-screen lg:grid-cols-[1.05fr_1fr]">
      <section className="relative hidden overflow-hidden bg-ink px-14 py-12 text-white lg:flex lg:flex-col">
        <div className="flex items-center gap-2.5">
          <span className="flex h-9 w-9 items-center justify-center rounded-md bg-marigold-400 font-condensed text-xl font-bold text-ink" aria-hidden>M</span>
          <span className="text-xl font-semibold tracking-tight">MediCore</span>
        </div>

        <div className="my-auto max-w-lg">
          <h1 className="text-[40px] font-semibold leading-[1.1] tracking-tight">
            Every desk in your hospital, on one record.
          </h1>
          <p className="mt-4 max-w-md text-base leading-relaxed text-ink-300">
            OPD, wards, lab, pharmacy and billing in one system, for hospitals of 20 to 100 beds.
          </p>

          <div className="mt-10 overflow-hidden rounded-xl border border-white/10 bg-ink-900/60" aria-hidden>
            <div className="flex items-center justify-between border-b border-white/10 px-5 py-3 text-sm text-ink-300">
              <span>Now serving</span>
              <span className="font-condensed text-base text-white">10:42</span>
            </div>
            {sampleDay.map((row) => (
              <div key={row.token} className="flex items-center gap-4 border-b border-white/5 px-5 py-3 last:border-0">
                <span className={`flex h-12 w-16 items-center justify-center rounded-lg font-condensed text-3xl font-bold ${
                  row.state === "Next" ? "bg-white/5 text-ink-300" : "bg-marigold-400 text-ink"}`}>{row.token}</span>
                <span className="flex-1 text-base">{row.doctor}</span>
                <span className={`text-sm ${row.state === "Next" ? "text-ink-400" : "text-marigold-400"}`}>{row.state}</span>
              </div>
            ))}
          </div>
        </div>

        <p className="text-xs text-ink-400">Built for independent hospitals in Maharashtra.</p>
      </section>

      <section className="flex items-center justify-center bg-white px-6 py-12">
        <div className="w-full max-w-sm">
          <div className="mb-8 flex items-center gap-2.5 lg:hidden">
            <span className="flex h-8 w-8 items-center justify-center rounded-md bg-marigold-400 font-condensed text-lg font-bold text-ink" aria-hidden>M</span>
            <span className="text-lg font-semibold">MediCore</span>
          </div>
          <h2 className="text-2xl font-semibold tracking-tight">Sign in</h2>
          <p className="mt-1 text-sm text-slate-500">Use the account your hospital admin gave you.</p>

          <form onSubmit={onSubmit} className="mt-8 space-y-5">
            <div>
              <label htmlFor="email" className="mb-1.5 block text-sm font-medium">Email</label>
              <input id="email" type="email" autoComplete="username" required className="input py-2.5"
                     value={email} onChange={(e) => setEmail(e.target.value)} />
            </div>
            <div>
              <label htmlFor="password" className="mb-1.5 block text-sm font-medium">Password</label>
              <input id="password" type="password" autoComplete="current-password" required className="input py-2.5"
                     value={password} onChange={(e) => setPassword(e.target.value)} />
            </div>
            {error && <p role="alert" className="rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-800">{error}</p>}
            <button type="submit" className="btn-primary w-full py-2.5" disabled={busy}>
              {busy ? "Signing in…" : "Sign in"}
            </button>
          </form>

          {process.env.NEXT_PUBLIC_SHOW_DEMO_ACCOUNTS !== "false" && (
            <div className="mt-10 border-t border-rule pt-6 text-sm">
              <p className="font-medium">Demo accounts</p>
              <p className="mt-0.5 text-slate-500">
                {onThisComputer ? "Synthetic data. The password is in the project README." : "Synthetic data. Ask the MediCore team for the password."}
              </p>
              <ul className="mt-3 divide-y divide-rule rounded-lg border border-rule">
                {demoAccounts.map((a) => (
                  <li key={a.email}>
                    <button type="button" onClick={() => setEmail(a.email)}
                            className={`flex w-full items-center justify-between px-3 py-2 text-left hover:bg-paper ${email === a.email ? "bg-brand-50" : ""}`}>
                      <span className="text-slate-700">{a.role}</span>
                      <span className="text-xs text-slate-500">{a.email}</span>
                    </button>
                  </li>
                ))}
              </ul>
            </div>
          )}
        </div>
      </section>
    </main>
  );
}
