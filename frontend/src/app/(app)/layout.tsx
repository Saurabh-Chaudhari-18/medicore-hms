"use client";

import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import { api, ApiError, roleLabel, type Me } from "@/lib/api";
import { navFor, type NavItem } from "@/lib/navigation";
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

  const items = navFor(me.role);
  const sections: { title?: string; items: NavItem[] }[] = [];
  for (const item of items) {
    const last = sections[sections.length - 1];
    if (last && last.title === item.section) {
      last.items.push(item);
    } else {
      sections.push({ title: item.section, items: [item] });
    }
  }

  return (
    <SessionContext.Provider value={me}>
      <div className="flex min-h-screen print:block">
        <aside className="w-60 shrink-0 border-r border-slate-200 bg-white print:hidden">
          <div className="border-b border-slate-200 px-5 py-4">
            <p className="text-lg font-semibold text-brand-700">MediCore HMS</p>
            <p className="text-xs text-slate-500">{me.hospitalName}</p>
          </div>
          <nav className="space-y-4 p-3">
            {sections.map((section, i) => (
              <div key={section.title ?? `main-${i}`}>
                {section.title && (
                  <p className="px-3 pb-1 text-[11px] font-semibold uppercase tracking-wide text-slate-400">{section.title}</p>
                )}
                <div className="space-y-1">
                  {section.items.map((item) => {
                    const active = pathname === item.href || pathname.startsWith(item.href + "/");
                    return (
                      <Link key={item.href} href={item.href}
                            className={`block rounded-md px-3 py-2 text-sm ${
                              active ? "bg-brand-50 font-medium text-brand-700" : "text-slate-700 hover:bg-slate-100"
                            }`}>
                        {item.label}
                      </Link>
                    );
                  })}
                </div>
              </div>
            ))}
          </nav>
        </aside>

        <div className="flex min-w-0 flex-1 flex-col">
          <header className="flex items-center justify-end gap-4 border-b border-slate-200 bg-white px-6 py-3 print:hidden">
            <div className="text-right">
              <p className="text-sm font-medium">{me.fullName}</p>
              <p className="text-xs text-slate-500">{roleLabel[me.role]} · {me.hospitalCode}</p>
            </div>
            <button onClick={logout} className="btn-secondary">Sign out</button>
          </header>
          <main className="flex-1 p-6 print:p-0">{children}</main>
        </div>
      </div>
    </SessionContext.Provider>
  );
}
