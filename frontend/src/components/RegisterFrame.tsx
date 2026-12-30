"use client";

import { ArrowUpRight, ChevronDown, LogOut, Menu, X } from "lucide-react";
import Link from "next/link";
import type { ReactNode } from "react";
import { QuickSearch } from "@/components/QuickSearch";
import { roleLabel, type Me } from "@/lib/api";
import { marathiDate, navMarathi, sectionNames } from "@/lib/marathi";
import type { NavItem } from "@/lib/navigation";

// The "Register and seal" frame around every signed-in screen: the page is a sheet of a register with a red
// margin line, and the menu is the register's index tabs down its right edge. The open screen's tab is the
// colour of the page and joins it; the others sit back on the desk. (The classic frame is in (app)/layout.tsx.)

export interface FrameSection { title?: string; items: NavItem[] }

export function RegisterFrame({
  me, sections, personal, isActive, folds, unfolded, toggle, logout, now, canSearch, desk, isPrint, menuOpen, setMenuOpen, children,
}: {
  me: Me;
  sections: FrameSection[];
  personal: NavItem[];
  isActive: (item: NavItem) => boolean;
  folds: (section: FrameSection) => boolean;
  unfolded: Record<string, boolean>;
  toggle: (section: string, open: boolean) => void;
  logout: () => void;
  now: Date | null;
  canSearch: boolean;
  desk: { en: string; mr: string };
  isPrint: boolean;
  menuOpen: boolean;
  setMenuOpen: (open: boolean) => void;
  children: ReactNode;
}) {
  const own = personal[0];

  const rail = (
    <aside
      className={`fixed inset-y-0 right-0 z-40 flex w-[236px] shrink-0 flex-col bg-wall py-5 transition-transform print:hidden
        lg:sticky lg:top-0 lg:h-screen lg:translate-x-0 ${menuOpen ? "translate-x-0" : "translate-x-full"}`}
      aria-label="Main menu"
    >
      <div className="px-5 pb-4">
        <div className="flex items-start gap-2">
          <p className="min-w-0 flex-1 font-display text-[17px] font-extrabold leading-[1.08] text-ink [font-stretch:78%]" title={me.hospitalName}>{me.hospitalName}</p>
          <button className="-mr-2 rounded p-1 text-ink hover:bg-sheet lg:hidden" onClick={() => setMenuOpen(false)} aria-label="Close menu">
            <X className="h-5 w-5" />
          </button>
        </div>
        <p className="mt-2 flex items-baseline justify-between gap-2 border-t border-line pt-2 text-sm">
          <span className="font-semibold text-ink">{desk.en}</span>
          <span lang="mr" className="text-slate-600">{desk.mr}</span>
        </p>
      </div>

      <nav className="flex-1 space-y-1 overflow-y-auto pb-3 pr-3">
        {sections.map((section, i) => {
          const name = section.title ? sectionNames[section.title] ?? { en: section.title, mr: "" } : null;
          const folding = folds(section);
          const hasActive = section.items.some(isActive);
          const open = !folding || hasActive || !!unfolded[section.title!];
          return (
            <div key={section.title ?? `main-${i}`} className={name ? "pt-2" : ""}>
              {name && (
                folding ? (
                  <button onClick={() => toggle(section.title!, !open)} aria-expanded={open} disabled={hasActive}
                          className="flex w-full items-baseline gap-2 pb-1 pl-5 pr-1 text-left text-xs text-slate-600 hover:text-ink disabled:cursor-default">
                    <span className="font-semibold">{name.en}</span>
                    {name.mr && <span lang="mr">{name.mr}</span>}
                    {!hasActive && <ChevronDown className={`ml-auto h-4 w-4 self-center transition-transform ${open ? "" : "-rotate-90"}`} aria-hidden />}
                  </button>
                ) : (
                  <p className="flex items-baseline gap-2 pb-1 pl-5 text-xs text-slate-600">
                    <span className="font-semibold">{name.en}</span>
                    {name.mr && <span lang="mr">{name.mr}</span>}
                  </p>
                )
              )}
              {open && <div className="space-y-1">{section.items.map((item) => <IndexTab key={item.href} item={item} active={isActive(item)} />)}</div>}
            </div>
          );
        })}
      </nav>

      <div className="mx-5 border-t border-line pt-3">
        <div className="flex items-center gap-2">
          {own ? (
            <Link href={own.href} aria-current={isActive(own) ? "page" : undefined} title={own.label}
                  className={`min-w-0 flex-1 rounded px-1 py-0.5 ${isActive(own) ? "bg-paper" : "hover:bg-sheet"}`}>
              <span className="block truncate text-sm font-semibold leading-tight text-ink">{me.fullName}</span>
              <span className="block truncate text-xs text-slate-600">{roleLabel[me.role]}</span>
            </Link>
          ) : (
            <span className="min-w-0 flex-1">
              <span className="block truncate text-sm font-semibold text-ink">{me.fullName}</span>
              <span className="block truncate text-xs text-slate-600">{roleLabel[me.role]}</span>
            </span>
          )}
          <button onClick={logout} className="rounded p-2 text-ink hover:bg-sheet" title="Sign out" aria-label="Sign out">
            <LogOut className="h-[18px] w-[18px]" />
          </button>
        </div>
        {personal.length > 1 && (
          <div className="mt-1 flex flex-wrap gap-x-3 gap-y-1 px-1 text-xs">
            {personal.slice(1).map((item) => (
              <Link key={item.href} href={item.href} aria-current={isActive(item) ? "page" : undefined}
                    className={isActive(item) ? "font-semibold text-ink underline underline-offset-2" : "text-slate-700 hover:text-ink hover:underline"}>{item.label}</Link>
            ))}
          </div>
        )}
        <p className="mt-3 px-1 text-xs text-slate-500"><span className="font-bold text-ink">MediCore</span> hospital system</p>
      </div>
    </aside>
  );

  return (
    <div className="flex min-h-screen bg-wall print:block print:bg-white">
      <div className="relative flex min-w-0 flex-1 flex-col bg-paper print:bg-white">
        <span aria-hidden className="pointer-events-none absolute inset-y-0 left-[44px] z-[25] hidden w-[2px] bg-seal sm:block print:hidden" />
        <header className="sticky top-0 z-20 flex h-[64px] items-center gap-4 border-b border-rule bg-paper/95 pl-5 pr-5 backdrop-blur sm:pl-[76px] sm:pr-10 print:hidden">
          {canSearch ? <QuickSearch /> : <div />}
          {now && (
            <div className="ml-auto hidden items-baseline gap-3 text-right md:flex">
              <div className="hidden leading-tight lg:block">
                <p className="text-sm text-ink">
                  {new Intl.DateTimeFormat("en-IN", { weekday: "long", day: "numeric", month: "long", timeZone: "Asia/Kolkata" }).format(now)}
                </p>
                <p lang="mr" className="text-xs text-slate-600">{marathiDate(now)}</p>
              </div>
              <p className="font-condensed text-[30px] font-bold leading-none tabular-nums text-ink lg:border-l lg:border-line lg:pl-3">
                {new Intl.DateTimeFormat("en-IN", { hour: "numeric", minute: "2-digit", hour12: true, timeZone: "Asia/Kolkata" })
                  .format(now).replace(/\s?(am|pm)$/i, "")}
                <span className="ml-1 text-sm font-medium text-slate-600">
                  {new Intl.DateTimeFormat("en-IN", { hour: "numeric", hour12: true, timeZone: "Asia/Kolkata" }).format(now).match(/am|pm/i)?.[0]}
                </span>
              </p>
            </div>
          )}
          <button className="-mr-1 ml-auto rounded p-2 text-ink hover:bg-sheet md:ml-0 lg:hidden" onClick={() => setMenuOpen(true)} aria-label="Open menu">
            <Menu className="h-5 w-5" />
          </button>
        </header>
        <main className={`w-full max-w-[1360px] flex-1 px-5 py-7 sm:pl-[76px] sm:pr-10 print:max-w-none print:p-0 ${isPrint ? "print-classic" : ""}`}>{children}</main>
      </div>
      {rail}
      {menuOpen && <div className="fixed inset-0 z-30 bg-ink/40 lg:hidden print:hidden" onClick={() => setMenuOpen(false)} aria-hidden />}
    </div>
  );
}

function IndexTab({ item, active }: { item: NavItem; active: boolean }) {
  const mr = navMarathi[item.href];
  const className = `group flex items-center gap-2 rounded-r-md py-[7px] pr-3 leading-tight transition-[margin,background-color] ${
    active ? "ml-0 bg-paper pl-5 text-ink" : "ml-2 bg-[#C9D4E3] pl-3 text-ink hover:ml-1 hover:bg-[#D6DFEC]"
  }`;
  const body = (
    <>
      <span className="min-w-0 flex-1">
        <span className={`block truncate text-[14px] [font-stretch:88%] ${active ? "font-bold" : "font-semibold"}`}>{item.label}</span>
        {mr && <span lang="mr" className="block truncate text-[12.5px] text-slate-600">{mr}</span>}
      </span>
      {item.external && <ArrowUpRight className="h-3.5 w-3.5 text-slate-600" aria-label="opens in a new tab" />}
    </>
  );
  return item.external ? (
    <a href={item.href} target="_blank" rel="noopener" className={className}>{body}</a>
  ) : (
    <Link href={item.href} aria-current={active ? "page" : undefined} className={className}>{body}</Link>
  );
}
