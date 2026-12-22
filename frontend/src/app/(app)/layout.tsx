"use client";

import { ArrowUpRight, LogOut } from "lucide-react";
import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import { QuickSearch } from "@/components/QuickSearch";
import { api, ApiError, roleLabel, type Me } from "@/lib/api";
import { navFor, type NavItem } from "@/lib/navigation";
import { SessionContext } from "@/lib/session";

function initials(name: string): string {
  return name.replace(/^Dr\.?\s+/i, "").split(/\s+/).filter(Boolean).slice(0, 2).map((p) => p[0]).join("").toUpperCase();
}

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
  const canSearch = me.role === "ADMIN" || me.role === "RECEPTIONIST" || me.role === "DOCTOR";

  return (
    <SessionContext.Provider value={me}>
      <div className="flex min-h-screen print:block">
        <aside className="sticky top-0 flex h-screen w-64 shrink-0 flex-col bg-ink text-ink-300 print:hidden">
          <div className="px-5 pb-5 pt-6">
            <div className="flex items-center gap-2.5">
              <span className="flex h-8 w-8 items-center justify-center rounded-md bg-marigold-400 font-condensed text-lg font-bold text-ink" aria-hidden>M</span>
              <span className="text-[17px] font-semibold tracking-tight text-white">MediCore</span>
            </div>
            <p className="mt-3 text-sm leading-snug text-white/90">{me.hospitalName}</p>
            <p className="text-xs text-ink-400">Hospital code {me.hospitalCode}</p>
          </div>
          <nav className="flex-1 space-y-5 overflow-y-auto px-3 pb-4">
            {sections.map((section, i) => (
              <div key={section.title ?? `main-${i}`}>
                {section.title && <p className="px-3 pb-1.5 text-xs text-ink-400">{section.title}</p>}
                <div className="space-y-0.5">
                  {section.items.map((item) => {
                    const active = !item.external && (pathname === item.href || pathname.startsWith(item.href + "/"));
                    const Icon = item.icon;
                    const className = `relative flex items-center gap-3 rounded-md px-3 py-2 text-sm transition-colors ${
                      active ? "bg-ink-700 font-medium text-white" : "hover:bg-ink-700/60 hover:text-white"
                    }`;
                    const body = (
                      <>
                        {active && <span className="absolute inset-y-1.5 left-0 w-[3px] rounded-r bg-marigold-400" aria-hidden />}
                        <Icon className={`h-[18px] w-[18px] shrink-0 ${active ? "text-marigold-400" : "text-ink-400"}`} aria-hidden />
                        <span className="flex-1">{item.label}</span>
                        {item.external && <ArrowUpRight className="h-3.5 w-3.5 text-ink-400" aria-label="opens in a new tab" />}
                      </>
                    );
                    return item.external ? (
                      <a key={item.href} href={item.href} target="_blank" rel="noopener" className={className}>{body}</a>
                    ) : (
                      <Link key={item.href} href={item.href} aria-current={active ? "page" : undefined} className={className}>{body}</Link>
                    );
                  })}
                </div>
              </div>
            ))}
          </nav>
          <div className="border-t border-white/10 p-3">
            <div className="flex items-center gap-3 rounded-md px-2 py-2">
              <span className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full bg-ink-600 text-sm font-semibold text-white">{initials(me.fullName)}</span>
              <div className="min-w-0 flex-1">
                <p className="truncate text-sm font-medium text-white">{me.fullName}</p>
                <p className="text-xs text-ink-400">{roleLabel[me.role]}</p>
              </div>
              <button onClick={logout} className="rounded-md p-2 text-ink-400 hover:bg-ink-700 hover:text-white" title="Sign out" aria-label="Sign out">
                <LogOut className="h-4 w-4" />
              </button>
            </div>
          </div>
        </aside>

        <div className="flex min-w-0 flex-1 flex-col">
          <header className="sticky top-0 z-20 flex h-16 items-center gap-4 border-b border-rule bg-white/95 px-8 backdrop-blur print:hidden">
            {canSearch ? <QuickSearch /> : <div />}
            <p className="ml-auto hidden text-sm text-slate-500 md:block">
              {new Intl.DateTimeFormat("en-IN", { weekday: "long", day: "numeric", month: "long", timeZone: "Asia/Kolkata" }).format(new Date())}
            </p>
          </header>
          <main className="mx-auto w-full max-w-[1280px] flex-1 px-8 py-7 print:max-w-none print:p-0">{children}</main>
        </div>
      </div>
    </SessionContext.Provider>
  );
}
