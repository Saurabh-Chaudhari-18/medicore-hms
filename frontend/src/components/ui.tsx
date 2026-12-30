import { CircleCheck, TriangleAlert } from "lucide-react";
import Link from "next/link";
import type { ReactNode } from "react";

// Shared look for both designs ("Register and seal" and "Classic", see DESIGN.md and src/lib/theme.ts). Every export and prop here is used by other screens:
// restyle freely, never rename.

export function PageHeader({ title, subtitle, actions }: { title: string; subtitle?: ReactNode; actions?: ReactNode }) {
  return (
    <div className="mb-6 flex flex-wrap items-end justify-between gap-x-6 gap-y-3">
      <div className="min-w-0">
        <h1 className="page-title font-display text-[30px] font-semibold leading-[1.1] tracking-[-0.01em] text-ink">{title}</h1>
        {subtitle && <p className="mt-1.5 text-sm text-slate-600">{subtitle}</p>}
      </div>
      {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
    </div>
  );
}

export function ErrorBanner({ message }: { message: string | null | undefined }) {
  if (!message) return null;
  return (
    <p role="alert" className="alert-strip mb-4">
      <TriangleAlert className="mt-0.5 h-4 w-4 shrink-0 text-red-700" aria-hidden />
      <span>{message}</span>
    </p>
  );
}

export function SuccessBanner({ message }: { message: string | null | undefined }) {
  if (!message) return null;
  return (
    <p role="status" className="mb-4 flex items-start gap-2 rounded-md border border-emerald-200 border-l-4 border-l-emerald-600 bg-emerald-50 px-4 py-2.5 text-sm text-emerald-900">
      <CircleCheck className="mt-0.5 h-4 w-4 shrink-0 text-emerald-700" aria-hidden />
      <span>{message}</span>
    </p>
  );
}

export function Field({ label, hint, error, children, className = "" }: {
  label: string;
  hint?: string;
  error?: string;
  children: ReactNode;
  className?: string;
}) {
  return (
    <label className={`block ${className}`}>
      <span className="mb-1 block text-sm font-medium text-ink">{label}</span>
      {children}
      {hint && !error && <span className="mt-1 block text-xs text-slate-500">{hint}</span>}
      {error && <span className="mt-1 flex items-center gap-1 text-xs font-medium text-red-700"><TriangleAlert className="h-3.5 w-3.5" aria-hidden />{error}</span>}
    </label>
  );
}

// Status colours. Haldi = waiting / in progress at the desk; teal (solid) = with the doctor now;
// emerald = done or paid; red = money owed or refused; amber = waiting on someone's decision.
const badgeColours: Record<string, string> = {
  BOOKED: "bg-white text-slate-700 ring-1 ring-inset ring-line",
  WAITING: "bg-marigold-100 text-marigold-700 ring-1 ring-inset ring-marigold-200",
  IN_CONSULTATION: "bg-brand-600 text-white",
  COMPLETED: "bg-emerald-50 text-emerald-800 ring-1 ring-inset ring-emerald-200",
  CANCELLED: "bg-slate-100 text-slate-500 line-through",
  DRAFT: "bg-marigold-50 text-marigold-700 ring-1 ring-inset ring-marigold-200",
  FINALIZED: "bg-emerald-50 text-emerald-800 ring-1 ring-inset ring-emerald-200",
  UNPAID: "bg-red-50 text-red-800 ring-1 ring-inset ring-red-200",
  PARTIALLY_PAID: "bg-amber-50 text-amber-900 ring-1 ring-inset ring-amber-200",
  PAID: "bg-emerald-50 text-emerald-800 ring-1 ring-inset ring-emerald-200",
  PENDING: "bg-amber-50 text-amber-900 ring-1 ring-inset ring-amber-200",
  APPROVED: "bg-emerald-50 text-emerald-800 ring-1 ring-inset ring-emerald-200",
  REJECTED: "bg-red-50 text-red-800 ring-1 ring-inset ring-red-200",
};

export function Badge({ value, label }: { value: string; label?: string }) {
  return (
    <span className={`badge inline-block whitespace-nowrap rounded-full px-2.5 py-0.5 text-xs font-semibold ${badgeColours[value] ?? "bg-slate-100 text-slate-700"}`}>
      {label ?? value}
    </span>
  );
}

/** The OPD token number, shown the same way on every screen: a small haldi slip. */
export function Token({ value }: { value: number | null | undefined }) {
  if (value === null || value === undefined) return <span className="text-slate-400">—</span>;
  return <span className="token" aria-label={`Token ${value}`}>{value}</span>;
}

export function Empty({ children }: { children: ReactNode }) {
  return <p className="px-5 py-10 text-center text-sm text-slate-500">{children}</p>;
}

export function Loading() {
  return (
    <p className="flex items-center justify-center gap-2 px-5 py-10 text-sm text-slate-500" aria-live="polite">
      <span className="h-1.5 w-1.5 animate-pulse rounded-full bg-brand-500" aria-hidden />Loading…
    </p>
  );
}

export function LinkButton({ href, children, primary = false }: { href: string; children: ReactNode; primary?: boolean }) {
  return <Link href={href} className={primary ? "btn-primary" : "btn-secondary"}>{children}</Link>;
}

/** One sheet split into figure cells, read left to right like a register's totals row. */
export function StatStrip({ items }: { items: { label: string; value: ReactNode; hint?: ReactNode }[] }) {
  const cols = items.length >= 4 ? "sm:grid-cols-2 lg:grid-cols-4" : items.length === 3 ? "sm:grid-cols-3" : "sm:grid-cols-2";
  return (
    <div className={`sheet grid overflow-hidden rounded-sheet border border-rule bg-sheet ${cols}`}>
      {items.map((s, i) => (
        <div key={s.label} className={`px-5 py-4 ${i > 0 ? "border-t border-rule sm:border-t-0 sm:border-l" : ""} ${items.length >= 4 && i === 2 ? "sm:border-l-0 lg:border-l" : ""} ${items.length >= 4 && i >= 2 ? "sm:border-t lg:border-t-0" : ""}`}>
          <p className="text-sm text-slate-600">{s.label}</p>
          <p className="figure mt-1.5 text-[40px]">{s.value}</p>
          {s.hint && <div className="mt-2 text-xs text-slate-500">{s.hint}</div>}
        </div>
      ))}
    </div>
  );
}

/** Kept for older screens; renders a single figure as its own sheet. */
export function Stat({ label, value, hint }: { label: string; value: ReactNode; hint?: string }) {
  return (
    <div className="card">
      <p className="text-sm text-slate-600">{label}</p>
      <p className="figure mt-1.5 text-[40px]">{value}</p>
      {hint && <p className="mt-2 text-xs text-slate-500">{hint}</p>}
    </div>
  );
}

// ---- New shared pieces -------------------------------------------------------------------------

function notch(size: number) {
  const r = Math.max(2, Math.round(size / 10));
  return `radial-gradient(circle ${r}px at 0 50%, transparent 97%, #000) left / 51% 100% no-repeat, radial-gradient(circle ${r}px at 100% 50%, transparent 97%, #000) right / 51% 100% no-repeat`;
}

/** The MediCore mark: an "M" on a haldi token slip. */
export function Mark({ size = 32 }: { size?: number }) {
  return (
    <span className="token-lg shrink-0 px-0" style={{ width: size, height: size, fontSize: size * 0.66, borderRadius: Math.round(size / 6), WebkitMask: notch(size), mask: notch(size) }} aria-hidden>M</span>
  );
}

/** A sheet with a title row: the usual way to frame a list or table on a screen. */
export function Sheet({ title, aside, children, className = "", tone }: {
  title?: ReactNode; aside?: ReactNode; children: ReactNode; className?: string; tone?: "alert";
}) {
  return (
    <section className={`sheet overflow-hidden rounded-sheet border bg-sheet ${tone === "alert" ? "border-red-200 border-t-4 border-t-red-700" : "border-rule"} ${className}`}>
      {(title || aside) && (
        <div className="sheet-head">
          {title && <h2 className={`sheet-title ${tone === "alert" ? "text-red-800" : ""}`}>{title}</h2>}
          {aside && <div className="text-sm">{aside}</div>}
        </div>
      )}
      {children}
    </section>
  );
}

/** A seal: someone's initials stamped in red, the mark that a record was signed, received or checked.
 *  With no initials it is an empty dashed box: "not signed yet". */
export function Seal({ name, title, size = 36 }: { name?: string | null; title?: string; size?: number }) {
  const initials = (name ?? "").replace(/^Dr\.?\s+/i, "").split(/\s+/).filter(Boolean).slice(0, 2).map((p) => p[0]).join("").toUpperCase();
  return (
    <span className={`seal ${initials ? "" : "seal-empty"}`} style={{ width: size, height: size, fontSize: size * 0.39 }}
          title={title ?? (initials ? `Signed by ${name}` : "Not signed yet")} aria-label={title ?? (initials ? `Signed by ${name}` : "Not signed yet")}>
      {initials}
    </span>
  );
}
