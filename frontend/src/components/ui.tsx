import Link from "next/link";
import type { ReactNode } from "react";

export function PageHeader({ title, subtitle, actions }: { title: string; subtitle?: ReactNode; actions?: ReactNode }) {
  return (
    <div className="mb-6 flex flex-wrap items-end justify-between gap-3">
      <div>
        <h1 className="text-[26px] font-semibold leading-tight tracking-tight">{title}</h1>
        {subtitle && <p className="mt-1 text-sm text-slate-500">{subtitle}</p>}
      </div>
      {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
    </div>
  );
}

export function ErrorBanner({ message }: { message: string | null | undefined }) {
  if (!message) return null;
  return <p role="alert" className="mb-4 rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-800">{message}</p>;
}

export function SuccessBanner({ message }: { message: string | null | undefined }) {
  if (!message) return null;
  return <p role="status" className="mb-4 rounded-md border border-emerald-200 bg-emerald-50 px-3 py-2 text-sm text-emerald-800">{message}</p>;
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
      {error && <span className="mt-1 block text-xs text-red-700">{error}</span>}
    </label>
  );
}

const badgeColours: Record<string, string> = {
  BOOKED: "bg-slate-100 text-slate-700",
  WAITING: "bg-marigold-50 text-marigold-700 ring-1 ring-inset ring-marigold-100",
  IN_CONSULTATION: "bg-brand-50 text-brand-700 ring-1 ring-inset ring-brand-100",
  COMPLETED: "bg-emerald-50 text-emerald-800 ring-1 ring-inset ring-emerald-100",
  CANCELLED: "bg-slate-100 text-slate-400 line-through",
  DRAFT: "bg-marigold-50 text-marigold-700 ring-1 ring-inset ring-marigold-100",
  FINALIZED: "bg-emerald-50 text-emerald-800 ring-1 ring-inset ring-emerald-100",
  UNPAID: "bg-red-50 text-red-700 ring-1 ring-inset ring-red-100",
  PARTIALLY_PAID: "bg-marigold-50 text-marigold-700 ring-1 ring-inset ring-marigold-100",
  PAID: "bg-emerald-50 text-emerald-800 ring-1 ring-inset ring-emerald-100",
  PENDING: "bg-marigold-50 text-marigold-700 ring-1 ring-inset ring-marigold-100",
  APPROVED: "bg-emerald-50 text-emerald-800 ring-1 ring-inset ring-emerald-100",
  REJECTED: "bg-red-50 text-red-700 ring-1 ring-inset ring-red-100",
};

export function Badge({ value, label }: { value: string; label?: string }) {
  return (
    <span className={`inline-block whitespace-nowrap rounded-full px-2.5 py-0.5 text-xs font-medium ${badgeColours[value] ?? "bg-slate-100 text-slate-700"}`}>
      {label ?? value}
    </span>
  );
}

/** The OPD token number, shown the same way on every screen. */
export function Token({ value }: { value: number | null | undefined }) {
  if (value === null || value === undefined) return <span className="text-slate-400">—</span>;
  return <span className="token" aria-label={`Token ${value}`}>{value}</span>;
}

export function Empty({ children }: { children: ReactNode }) {
  return <p className="px-5 py-8 text-center text-sm text-slate-500">{children}</p>;
}

export function Loading() {
  return <p className="px-5 py-8 text-center text-sm text-slate-500">Loading…</p>;
}

export function LinkButton({ href, children, primary = false }: { href: string; children: ReactNode; primary?: boolean }) {
  return <Link href={href} className={primary ? "btn-primary" : "btn-secondary"}>{children}</Link>;
}

/** One sheet split into figure cells, read left to right like a register's totals row. */
export function StatStrip({ items }: { items: { label: string; value: ReactNode; hint?: ReactNode }[] }) {
  return (
    <div className="grid overflow-hidden rounded-lg border border-rule bg-white sm:grid-cols-2 lg:grid-cols-4">
      {items.map((s, i) => (
        <div key={s.label} className={`px-5 py-4 ${i > 0 ? "border-t border-rule sm:border-t-0 sm:border-l" : ""} ${i === 2 ? "sm:border-l-0 lg:border-l" : ""} ${i >= 2 ? "sm:border-t lg:border-t-0" : ""}`}>
          <p className="text-[13px] text-slate-500">{s.label}</p>
          <p className="mt-1 font-condensed text-[34px] font-semibold leading-none tracking-tight">{s.value}</p>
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
      <p className="text-[13px] text-slate-500">{label}</p>
      <p className="mt-1 font-condensed text-[34px] font-semibold leading-none">{value}</p>
      {hint && <p className="mt-2 text-xs text-slate-500">{hint}</p>}
    </div>
  );
}
