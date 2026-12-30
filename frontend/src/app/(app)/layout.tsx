"use client";

import { ArrowUpRight, ChevronDown, LogOut, Menu, X } from "lucide-react";
import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import { QuickSearch } from "@/components/QuickSearch";
import { Mark } from "@/components/ui";
import { api, ApiError, roleLabel, type Me } from "@/lib/api";
import { deskName, marathiDate, navMarathi, sectionNames } from "@/lib/marathi";
import { navFor, type NavItem } from "@/lib/navigation";
import { SessionContext } from "@/lib/session";
import { useTheme } from "@/lib/theme";
import { RegisterFrame, type FrameSection } from "@/components/RegisterFrame";

function initials(name: string): string {
  return name.replace(/^Dr\.?\s+/i, "").split(/\s+/).filter(Boolean).slice(0, 2).map((p) => p[0]).join("").toUpperCase();
}

// Sections that fold away (rarely used setup screens), so the menu fits a 1366×768 screen.
const FOLDING = new Set(["Registers", "Hospital setup"]);
// Items of this section are shown in the signed-in block at the foot of the menu.
const PERSONAL = "You";

function useNow(everyMs: number) {
  const [now, setNow] = useState<Date | null>(null);
  useEffect(() => {
    setNow(new Date());
    const t = setInterval(() => setNow(new Date()), everyMs);
    return () => clearInterval(t);
  }, [everyMs]);
  return now;
}

export default function AppLayout({ children }: { children: React.ReactNode }) {
  const router = useRouter();
  const pathname = usePathname();
  const [me, setMe] = useState<Me | null>(null);
  const [failed, setFailed] = useState(false);
  const [menuOpen, setMenuOpen] = useState(false);
  const [unfolded, setUnfolded] = useState<Record<string, boolean>>({});
  const now = useNow(15000);
  const theme = useTheme();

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

  useEffect(() => {
    setMenuOpen(false);
  }, [pathname]);

  useEffect(() => {
    if (me?.mustChangePassword && pathname !== "/account") {
      router.replace("/account");
    }
  }, [me, pathname, router]);

  useEffect(() => {
    try {
      setUnfolded(JSON.parse(localStorage.getItem("medicore.menu") ?? "{}"));
    } catch {
      /* first visit */
    }
  }, []);

  function toggle(section: string, open: boolean) {
    const next = { ...unfolded, [section]: open };
    setUnfolded(next);
    localStorage.setItem("medicore.menu", JSON.stringify(next));
  }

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

  const isPrint = pathname.startsWith("/print");
  const items = navFor(me.role);
  const isActive = (item: NavItem) => !item.external && (pathname === item.href || pathname.startsWith(item.href + "/"));
  const sections: { title?: string; items: NavItem[] }[] = [];
  const personal: NavItem[] = [];
  for (const item of items) {
    if (item.section === PERSONAL) {
      personal.push(item);
      continue;
    }
    const last = sections[sections.length - 1];
    if (last && last.title === item.section) {
      last.items.push(item);
    } else {
      sections.push({ title: item.section, items: [item] });
    }
  }
  const canSearch = me.role === "ADMIN" || me.role === "RECEPTIONIST" || me.role === "DOCTOR";
  const desk = deskName[me.role];

  if (theme === "register") {
    // Index tabs are taller than the classic menu rows, so a long menu (the owner's) folds every named section.
    const folds = (section: FrameSection) => !!section.title && (FOLDING.has(section.title) || items.length > 16);
    return (
      <SessionContext.Provider value={me}>
        <RegisterFrame me={me} sections={sections} personal={personal} isActive={isActive} folds={folds} unfolded={unfolded}
                       toggle={toggle} logout={logout} now={now} canSearch={canSearch} desk={desk} isPrint={isPrint}
                       menuOpen={menuOpen} setMenuOpen={setMenuOpen}>
          {children}
        </RegisterFrame>
      </SessionContext.Provider>
    );
  }

  const sidebar = (
    <aside
      className={`fixed inset-y-0 left-0 z-40 flex w-[256px] shrink-0 flex-col border-r border-rule bg-wall transition-transform print:hidden
        lg:sticky lg:top-0 lg:h-screen lg:translate-x-0 ${menuOpen ? "translate-x-0" : "-translate-x-full"}`}
      aria-label="Main menu"
    >
      {/* The counter board: which hospital, which desk. */}
      <div className="relative bg-brand-800 px-5 pb-3 pt-3.5 text-white">
        <div className="flex items-center gap-2">
          <Mark size={26} />
          <span className="wordmark text-[15px] text-brand-100">MediCore</span>
          <button className="ml-auto rounded p-1 text-brand-100 hover:bg-white/10 lg:hidden" onClick={() => setMenuOpen(false)} aria-label="Close menu">
            <X className="h-5 w-5" />
          </button>
        </div>
        <p className="mt-2.5 font-display text-[17px] font-semibold leading-[1.2]" title={me.hospitalName}>{me.hospitalName}</p>
        <div className="mt-2.5 flex items-baseline justify-between gap-2 border-t border-white/15 pt-2">
          <span className="text-sm font-semibold text-marigold-400">{desk.en}</span>
          <span lang="mr" className="text-sm text-brand-100">{desk.mr}</span>
        </div>
      </div>

      <nav className="flex-1 overflow-y-auto px-3 py-2.5">
        {sections.map((section, i) => {
          const name = section.title ? sectionNames[section.title] ?? { en: section.title, mr: "" } : null;
          const folds = !!section.title && FOLDING.has(section.title);
          const hasActive = section.items.some(isActive);
          const open = !folds || hasActive || !!unfolded[section.title!];
          return (
            <div key={section.title ?? `main-${i}`} className={i > 0 ? "mt-2 border-t border-rule pt-2" : ""}>
              {name && (
                folds ? (
                  <button onClick={() => toggle(section.title!, !open)} aria-expanded={open} disabled={hasActive}
                          className="flex w-full items-baseline gap-2 rounded px-3 pb-1.5 text-left text-xs text-slate-600 hover:text-ink disabled:cursor-default">
                    <span className="font-semibold">{name.en}</span>
                    {name.mr && <span lang="mr">{name.mr}</span>}
                    {!hasActive && <ChevronDown className={`ml-auto h-4 w-4 self-center transition-transform ${open ? "" : "-rotate-90"}`} aria-hidden />}
                  </button>
                ) : (
                  <p className="flex items-baseline gap-2 px-3 pb-1.5 text-xs text-slate-600">
                    <span className="font-semibold">{name.en}</span>
                    {name.mr && <span lang="mr">{name.mr}</span>}
                  </p>
                )
              )}
              {open && (
                <div className="space-y-0.5">
                  {section.items.map((item) => <NavLink key={item.href} item={item} active={isActive(item)} />)}
                </div>
              )}
            </div>
          );
        })}
      </nav>

      <div className="border-t border-rule px-3 py-2.5">
        <div className="flex items-center gap-1">
          {(() => {
            // The signed-in person; their name opens their own page (the first "You" item, My account).
            const own = personal[0];
            const active = own ? isActive(own) : false;
            const inner = (
              <>
                <span className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full bg-brand-700 text-sm font-semibold text-white" aria-hidden>{initials(me.fullName)}</span>
                <span className="min-w-0 flex-1">
                  <span className="block truncate text-sm font-semibold leading-tight text-ink">{me.fullName}</span>
                  <span className="block truncate text-xs text-slate-600">{roleLabel[me.role]}</span>
                </span>
              </>
            );
            return own ? (
              <Link href={own.href} aria-current={active ? "page" : undefined} title={own.label}
                    className={`flex min-w-0 flex-1 items-center gap-3 rounded-md px-2 py-1.5 ${active ? "bg-white ring-2 ring-brand-600" : "hover:bg-white"}`}>{inner}</Link>
            ) : <div className="flex min-w-0 flex-1 items-center gap-3 px-2 py-1.5">{inner}</div>;
          })()}
          <button onClick={logout} className="rounded-md p-2 text-slate-600 hover:bg-white hover:text-ink" title="Sign out" aria-label="Sign out">
            <LogOut className="h-[18px] w-[18px]" />
          </button>
        </div>
        {personal.length > 1 && (
          <div className="mt-1.5 flex flex-wrap gap-1 px-1">
            {personal.slice(1).map((item) => {
              const Icon = item.icon;
              const active = isActive(item);
              return (
                <Link key={item.href} href={item.href} aria-current={active ? "page" : undefined}
                      className={`inline-flex items-center gap-1.5 rounded-md px-2 py-1 text-xs ${active ? "bg-brand-600 font-semibold text-white" : "text-slate-700 hover:bg-white hover:text-ink"}`}>
                  <Icon className="h-3.5 w-3.5" aria-hidden />{item.label}
                </Link>
              );
            })}
          </div>
        )}
      </div>
    </aside>
  );

  return (
    <SessionContext.Provider value={me}>
      <div className="flex min-h-screen print:block">
        {sidebar}
        {menuOpen && <div className="fixed inset-0 z-30 bg-ink/40 lg:hidden print:hidden" onClick={() => setMenuOpen(false)} aria-hidden />}

        <div className="flex min-w-0 flex-1 flex-col">
          <header className="sticky top-0 z-20 flex h-[68px] items-center gap-4 border-b border-rule bg-paper/95 px-5 backdrop-blur sm:px-8 print:hidden">
            <button className="-ml-1 rounded-md p-2 text-ink hover:bg-white lg:hidden" onClick={() => setMenuOpen(true)} aria-label="Open menu">
              <Menu className="h-5 w-5" />
            </button>
            {canSearch ? <QuickSearch /> : <div />}
            {now && (
              <div className="ml-auto hidden items-center gap-3 text-right md:flex">
                <div className="hidden leading-tight lg:block">
                  <p className="text-sm text-ink">
                    {new Intl.DateTimeFormat("en-IN", { weekday: "long", day: "numeric", month: "long", timeZone: "Asia/Kolkata" }).format(now)}
                  </p>
                  <p lang="mr" className="text-xs text-slate-600">{marathiDate(now)}</p>
                </div>
                <p className="font-condensed lg:border-l lg:border-rule lg:pl-3 text-[28px] font-semibold leading-none tabular-nums text-ink">
                  {new Intl.DateTimeFormat("en-IN", { hour: "numeric", minute: "2-digit", hour12: true, timeZone: "Asia/Kolkata" })
                    .format(now).replace(/\s?(am|pm)$/i, "")}
                  <span className="ml-1 text-sm font-medium text-slate-600">
                    {new Intl.DateTimeFormat("en-IN", { hour: "numeric", hour12: true, timeZone: "Asia/Kolkata" }).format(now).match(/am|pm/i)?.[0]}
                  </span>
                </p>
              </div>
            )}
          </header>
          <main className={`mx-auto w-full max-w-[1280px] flex-1 px-5 py-7 sm:px-8 print:max-w-none print:p-0 ${isPrint ? "print-classic" : ""}`}>{children}</main>
        </div>
      </div>
    </SessionContext.Provider>
  );
}

function NavLink({ item, active }: { item: NavItem; active: boolean }) {
  const Icon = item.icon;
  const mr = navMarathi[item.href];
  const className = `group flex items-center gap-3 rounded-md px-3 py-[5px] transition-colors ${
    active ? "bg-brand-600 text-white" : "text-ink-700 hover:bg-white hover:text-ink"
  }`;
  const body = (
    <>
      <Icon className={`h-[18px] w-[18px] shrink-0 ${active ? "text-marigold-400" : "text-brand-700"}`} aria-hidden />
      <span className="min-w-0 flex-1 leading-tight">
        <span className={`block truncate text-sm ${active ? "font-semibold" : "font-medium"}`}>{item.label}</span>
        {mr && <span lang="mr" className={`block truncate text-xs ${active ? "text-brand-100" : "text-slate-600"}`}>{mr}</span>}
      </span>
      {item.external && <ArrowUpRight className={`h-3.5 w-3.5 ${active ? "text-brand-100" : "text-slate-500"}`} aria-label="opens in a new tab" />}
    </>
  );
  return item.external ? (
    <a href={item.href} target="_blank" rel="noopener" className={className}>{body}</a>
  ) : (
    <Link href={item.href} aria-current={active ? "page" : undefined} className={className}>{body}</Link>
  );
}
