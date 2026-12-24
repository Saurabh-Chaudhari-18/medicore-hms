"use client";

import { useRouter } from "next/navigation";
import { FormEvent, useEffect, useState } from "react";
import { Mark } from "@/components/ui";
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

// The left panel is the directory board in a hospital lobby: every desk MediCore runs, in Marathi and English.
const directory: { en: string; mr: string; where: string }[] = [
  { en: "Reception", mr: "स्वागत कक्ष", where: "Registration, tokens, appointments" },
  { en: "Consulting rooms", mr: "तपासणी कक्ष", where: "Notes, prescriptions, lab orders" },
  { en: "Cash counter", mr: "कॅश काउंटर", where: "OPD bills, receipts, discounts" },
  { en: "Wards and ICU", mr: "वॉर्ड आणि आयसीयू", where: "Beds, rounds, inpatient bills" },
  { en: "Laboratory", mr: "प्रयोगशाळा", where: "Samples, results, reports" },
  { en: "Pharmacy", mr: "औषध विभाग", where: "Dispensing, stock, expiry" },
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
    <main className="grid min-h-screen lg:grid-cols-[1.1fr_1fr]">
      <section className="relative hidden overflow-hidden bg-brand-800 px-14 py-11 text-white lg:flex lg:flex-col [@media(max-height:820px)]:py-8">
        <div className="flex items-center gap-2.5">
          <Mark size={34} />
          <span className="wordmark text-[22px] text-white">MediCore</span>
        </div>

        <div className="my-auto max-w-[560px] py-10 [@media(max-height:820px)]:py-6">
          <h1 className="font-display text-[44px] font-semibold leading-[1.08] tracking-[-0.01em] text-white">
            Every desk in your hospital, on one record.
          </h1>
          <p lang="mr" className="mt-3 text-xl text-brand-100">रुग्णालयाचा प्रत्येक विभाग, एकाच नोंदीवर.</p>

          <ul className="mt-10 border-t border-white/15 [@media(max-height:820px)]:mt-6" aria-label="Desks MediCore runs">
            {directory.map((d) => (
              <li key={d.en} className="grid grid-cols-[1fr_auto] items-baseline gap-x-6 border-b border-white/15 py-3 [@media(max-height:820px)]:py-2">
                <span>
                  <span className="block text-lg font-semibold leading-tight">{d.en}</span>
                  <span className="block text-sm text-brand-100/80 [@media(max-height:820px)]:hidden">{d.where}</span>
                </span>
                <span lang="mr" className="font-display text-xl font-medium text-marigold-400">{d.mr}</span>
              </li>
            ))}
          </ul>
        </div>

        <p className="text-sm text-brand-100/80">Built for independent hospitals in Maharashtra.</p>
      </section>

      <section className="flex items-center justify-center bg-paper px-6 py-12">
        <div className="w-full max-w-[400px]">
          <div className="mb-8 flex items-center gap-2.5 lg:hidden">
            <Mark size={30} />
            <span className="wordmark text-xl text-ink">MediCore</span>
          </div>
          <div className="rounded-sheet border border-rule bg-white p-7">
            <h2 className="font-display text-[28px] font-semibold leading-tight">Sign in <span lang="mr" className="ml-1 text-xl font-normal text-slate-600">लॉग इन</span></h2>
            <p className="mt-1 text-sm text-slate-600">Use the account your hospital admin gave you.</p>

            <form onSubmit={onSubmit} className="mt-7 space-y-5">
              <div>
                <label htmlFor="email" className="mb-1.5 block text-sm font-medium">Email</label>
                <input id="email" type="email" autoComplete="username" required className="input h-11"
                       value={email} onChange={(e) => setEmail(e.target.value)} />
              </div>
              <div>
                <label htmlFor="password" className="mb-1.5 block text-sm font-medium">Password</label>
                <input id="password" type="password" autoComplete="current-password" required className="input h-11"
                       value={password} onChange={(e) => setPassword(e.target.value)} />
              </div>
              {error && <p role="alert" className="alert-strip">{error}</p>}
              <button type="submit" className="btn-primary h-11 w-full text-base" disabled={busy}>
                {busy ? "Signing in…" : "Sign in"}
              </button>
            </form>
          </div>

          {process.env.NEXT_PUBLIC_SHOW_DEMO_ACCOUNTS !== "false" && (
            <div className="mt-8 text-sm">
              <p className="font-semibold">Demo accounts</p>
              <p className="mt-0.5 text-slate-600">
                {onThisComputer ? "Synthetic data. The password is in the project README." : "Synthetic data. Ask the MediCore team for the password."}
              </p>
              <ul className="mt-3 divide-y divide-rule overflow-hidden rounded-sheet border border-rule bg-white">
                {demoAccounts.map((a) => (
                  <li key={a.email}>
                    <button type="button" onClick={() => setEmail(a.email)} aria-pressed={email === a.email}
                            className={`flex w-full items-center justify-between gap-3 border-l-4 px-3 py-2 text-left ${email === a.email ? "border-l-brand-600 bg-brand-50" : "border-l-transparent hover:bg-paper"}`}>
                      <span className="text-ink">{a.role}</span>
                      <span className="truncate text-xs text-slate-600">{a.email}</span>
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
