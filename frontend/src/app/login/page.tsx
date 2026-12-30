"use client";

import { useRouter } from "next/navigation";
import { FormEvent, useEffect, useState } from "react";
import { Mark } from "@/components/ui";
import { api, ApiError, type Me } from "@/lib/api";
import { useTheme } from "@/lib/theme";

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

// What the sign-in page and its seal say. The page is shown before anyone signs in, so it cannot ask the server
// which hospital it is: each hospital's copy sets these when the web app is built (defaults: Patil Hospital).
const sealWords = {
  name: process.env.NEXT_PUBLIC_HOSPITAL_NAME || "Patil Hospital Multispeciality and Critical Care",
  initials: process.env.NEXT_PUBLIC_SEAL_INITIALS || "PH",
  mr: process.env.NEXT_PUBLIC_SEAL_MARATHI || "पाटील हॉस्पिटल",
  town: process.env.NEXT_PUBLIC_SEAL_TOWN || "Chopda",
};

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
  const [showPassword, setShowPassword] = useState(false);
  const theme = useTheme();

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

  const showDemo = process.env.NEXT_PUBLIC_SHOW_DEMO_ACCOUNTS !== "false";

  if (theme === "register") {
    // "The big seal": the hospital's seal pressed on a ruled register page, the sign-in written beside it.
    return (
      <main className="relative min-h-screen overflow-hidden bg-paper">
        <span aria-hidden className="pointer-events-none absolute inset-0 bg-[repeating-linear-gradient(to_bottom,transparent_0_53px,#E3E9F1_53px_54px)]" />
        <span aria-hidden className="absolute inset-y-0 left-[28px] w-[2px] bg-seal sm:left-[100px]" />
        <span aria-hidden className="absolute inset-y-0 left-[34px] w-px bg-seal/45 sm:left-[106px]" />

        <svg width="0" height="0" className="absolute" aria-hidden>
          <filter id="seal-ink" x="-5%" y="-5%" width="110%" height="110%">
            <feTurbulence type="fractalNoise" baseFrequency="0.9" numOctaves="2" seed="7" result="grain" />
            <feColorMatrix in="grain" type="matrix" values="0 0 0 0 0  0 0 0 0 0  0 0 0 0 0  0 0 0 -1.7 1.75" result="holes" />
            <feComposite in="SourceGraphic" in2="holes" operator="in" result="speckled" />
            <feTurbulence type="fractalNoise" baseFrequency="0.035" numOctaves="2" seed="3" result="warp" />
            <feDisplacementMap in="speckled" in2="warp" scale="4" xChannelSelector="R" yChannelSelector="G" />
          </filter>
        </svg>

        <div aria-hidden className="pointer-events-none absolute right-[6vw] top-1/2 hidden aspect-square w-[min(40vw,560px)] -translate-y-1/2 -rotate-6 text-seal [filter:url(#seal-ink)] lg:block">
          <div className="absolute inset-0 rounded-[16px] border-[12px] border-seal" />
          <div className="absolute inset-[22px] rounded-[6px] border-[3px] border-seal" />
          <div className="absolute inset-[22px] flex flex-col items-center justify-center">
            <span lang="mr" className="text-[clamp(24px,2.8vw,40px)] font-medium leading-none">{sealWords.mr}</span>
            <span className="mb-1 mt-4 block h-[3px] w-[54%] bg-seal" />
            <span className="text-[clamp(140px,19vw,270px)] leading-none [font-family:var(--font-seal)]">{sealWords.initials}</span>
            <span className="mb-3.5 block h-[3px] w-[54%] bg-seal" />
            <span className="text-[clamp(24px,2.7vw,38px)] font-extrabold uppercase leading-none tracking-[0.08em] [font-stretch:75%]">{sealWords.town}</span>
          </div>
        </div>

        <div className="relative flex min-h-screen flex-col pl-[52px] pr-6 sm:pl-[160px] sm:pr-10">
          <form onSubmit={onSubmit} className="my-auto w-full max-w-[500px] py-14">
            <p className="text-[17px] text-slate-600">{sealWords.name}</p>
            <h1 className="mt-1 text-[clamp(72px,8vw,108px)] font-extrabold leading-[0.88] tracking-[-0.01em] text-ink [font-stretch:72%]">Sign in</h1>
            <p lang="mr" className="mt-2.5 text-[22px] text-ink-700">प्रवेश करा</p>

            <label htmlFor="email" className="mt-11 block border-b-[1.5px] border-ink pb-2.5 focus-within:border-seal">
              <span className="block text-sm text-slate-600">Email <span lang="mr">ईमेल</span></span>
              <input id="email" type="email" autoComplete="username" required placeholder="name@patilhospital.org"
                     className="mt-1 w-full bg-transparent text-[23px] text-ink outline-none placeholder:text-ink-400 focus-visible:ring-0 focus-visible:ring-offset-0"
                     value={email} onChange={(e) => setEmail(e.target.value)} />
            </label>
            <div className="mt-6 border-b-[1.5px] border-ink pb-2.5 focus-within:border-seal">
              <label htmlFor="password" className="block text-sm text-slate-600">Password <span lang="mr">पासवर्ड</span></label>
              <div className="mt-1 flex items-center gap-3">
                <input id="password" type={showPassword ? "text" : "password"} autoComplete="current-password" required
                       className="min-w-0 flex-1 bg-transparent text-[23px] text-ink outline-none focus-visible:ring-0 focus-visible:ring-offset-0"
                       value={password} onChange={(e) => setPassword(e.target.value)} />
                <button type="button" onClick={() => setShowPassword((v) => !v)} aria-pressed={showPassword} aria-controls="password"
                        className="text-sm font-semibold text-ink underline underline-offset-[3px]">{showPassword ? "Hide" : "Show"}</button>
              </div>
            </div>

            {error && <p role="alert" className="alert-strip mt-6">{error}</p>}
            <button type="submit" className="btn-primary mt-9 h-[58px] w-full text-[19px]" disabled={busy}>
              {busy ? "Signing in…" : <>Sign in <span lang="mr" className="font-medium opacity-80">प्रवेश</span></>}
            </button>
            <p className="mt-4 text-[15px] text-slate-600">Forgot your password? Ask the hospital admin to reset it.</p>

            {showDemo && (
              <details className="mt-8 text-sm">
                <summary className="cursor-pointer font-semibold text-ink">Demo accounts</summary>
                <p className="mt-1 text-slate-600">
                  {onThisComputer ? "Synthetic data. The password is in the project README." : "Synthetic data. Ask the MediCore team for the password."}
                </p>
                <ul className="mt-2 border-t-2 border-ink">
                  {demoAccounts.map((a) => (
                    <li key={a.email} className="border-b border-rule">
                      <button type="button" onClick={() => setEmail(a.email)} aria-pressed={email === a.email}
                              className={`flex w-full items-center justify-between gap-3 px-2 py-1.5 text-left ${email === a.email ? "bg-brand-50 font-semibold" : "hover:bg-brand-50/60"}`}>
                        <span className="text-ink">{a.role}</span>
                        <span className="truncate text-xs text-slate-600">{a.email}</span>
                      </button>
                    </li>
                  ))}
                </ul>
              </details>
            )}
          </form>
          <p className="flex flex-wrap justify-between gap-x-6 gap-y-1 pb-7 text-sm text-slate-600">
            <span>MediCore hospital system. For hospital staff only.</span>
            <span>After 10 wrong tries the account rests for 15 minutes.</span>
          </p>
        </div>
      </main>
    );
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

          {showDemo && (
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
