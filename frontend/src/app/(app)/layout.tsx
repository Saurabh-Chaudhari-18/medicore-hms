"use client";

import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import { api, ApiError, roleLabel, type Me } from "@/lib/api";
import { navFor } from "@/lib/navigation";
import { SessionContext } from "@/lib/session";

export default function AppLayout({ children }: { children: React.ReactNode }) {
  const router = useRouter();
  const pathname = usePathname();
  const [me, setMe] = useState<Me | null>(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    api<Me>("/auth/me")
      .then(setMe)
      .catch((err) => {
        if (err instanceof ApiError && err.status === 401) {
          router.replace("/login");
        } else {
          setFailed(true);
        }
      });
  }, [router]);

  async function logout() {
    await api("/auth/logout", { method: "POST" }).catch(() => undefined);
    router.replace("/login");
  }

  if (failed) {
    return <p className="p-8 text-sm text-red-700">Cannot reach the server. Check that the backend is running.</p>;
  }
  if (!me) {
    return <p className="p-8 text-sm text-slate-500">Loading…</p>;
  }

  return (
    <SessionContext.Provider value={me}>
      <div className="flex min-h-screen">
        <aside className="w-60 shrink-0 border-r border-slate-200 bg-white">
          <div className="border-b border-slate-200 px-5 py-4">
            <p className="text-lg font-semibold text-brand-700">MediCore HMS</p>
            <p className="text-xs text-slate-500">{me.hospitalName}</p>
          </div>
          <nav className="space-y-1 p-3">
            {navFor(me.role).map((item) =>
              item.comingSoon ? (
                <span key={item.href} title="Coming in a later MVP step"
                      className="flex items-center justify-between rounded-md px-3 py-2 text-sm text-slate-400">
                  {item.label}
                  <span className="rounded bg-slate-100 px-1.5 py-0.5 text-[10px] uppercase">soon</span>
                </span>
              ) : (
                <Link key={item.href} href={item.href}
                      className={`block rounded-md px-3 py-2 text-sm ${
                        pathname === item.href ? "bg-brand-50 font-medium text-brand-700" : "text-slate-700 hover:bg-slate-100"
                      }`}>
                  {item.label}
                </Link>
              ),
            )}
          </nav>
        </aside>

        <div className="flex min-w-0 flex-1 flex-col">
          <header className="flex items-center justify-end gap-4 border-b border-slate-200 bg-white px-6 py-3">
            <div className="text-right">
              <p className="text-sm font-medium">{me.fullName}</p>
              <p className="text-xs text-slate-500">{roleLabel[me.role]} · {me.hospitalCode}</p>
            </div>
            <button onClick={logout} className="btn-secondary">Sign out</button>
          </header>
          <main className="flex-1 p-6">{children}</main>
        </div>
      </div>
    </SessionContext.Provider>
  );
}
