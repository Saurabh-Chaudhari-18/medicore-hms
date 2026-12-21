"use client";

import { useRouter } from "next/navigation";
import { FormEvent, useState } from "react";
import { api, ApiError, type Me } from "@/lib/api";

const demoAccounts = [
  { email: "admin@hospital-a.demo", role: "Admin, Hospital A" },
  { email: "reception@hospital-a.demo", role: "Receptionist" },
  { email: "doctor@hospital-a.demo", role: "Doctor" },
  { email: "cashier@hospital-a.demo", role: "Cashier" },
  { email: "admin@hospital-b.demo", role: "Admin, Hospital B" },
];

export default function LoginPage() {
  const router = useRouter();
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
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
      setError(err instanceof ApiError ? err.message : "Cannot reach the server. Is the backend running?");
      setBusy(false);
    }
  }

  return (
    <main className="flex min-h-screen items-center justify-center px-4">
      <div className="w-full max-w-md">
        <div className="mb-6 text-center">
          <h1 className="text-2xl font-semibold text-brand-700">MediCore HMS</h1>
          <p className="mt-1 text-sm text-slate-500">Sign in to your hospital workspace</p>
        </div>

        <form onSubmit={onSubmit} className="card space-y-4">
          <div>
            <label htmlFor="email" className="mb-1 block text-sm font-medium">Email</label>
            <input id="email" type="email" autoComplete="username" required className="input"
                   value={email} onChange={(e) => setEmail(e.target.value)} />
          </div>
          <div>
            <label htmlFor="password" className="mb-1 block text-sm font-medium">Password</label>
            <input id="password" type="password" autoComplete="current-password" required className="input"
                   value={password} onChange={(e) => setPassword(e.target.value)} />
          </div>
          {error && <p role="alert" className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700">{error}</p>}
          <button type="submit" className="btn-primary w-full" disabled={busy}>
            {busy ? "Signing in…" : "Sign in"}
          </button>
        </form>

        {process.env.NEXT_PUBLIC_SHOW_DEMO_ACCOUNTS !== "false" && (
          <div className="mt-4 rounded-lg border border-dashed border-slate-300 p-4 text-sm text-slate-600">
            <p className="mb-2 font-medium text-slate-700">Demo accounts (synthetic data)</p>
            <ul className="space-y-1">
              {demoAccounts.map((a) => (
                <li key={a.email}>
                  <button type="button" className="text-brand-600 hover:underline"
                          onClick={() => setEmail(a.email)}>{a.email}</button>
                  <span className="text-slate-400"> · {a.role}</span>
                </li>
              ))}
            </ul>
            <p className="mt-2 text-slate-500">The demo password is in the project README.</p>
          </div>
        )}
      </div>
    </main>
  );
}
