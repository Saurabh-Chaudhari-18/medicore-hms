import type { Hospital } from "@/lib/types";

/** Hospital letterhead for printed documents. */
export function PrintHeader({ hospital, title }: { hospital: Hospital | null; title: string }) {
  return (
    <div className="mb-6 flex items-start justify-between border-b-2 border-slate-800 pb-3">
      <div>
        <p className="text-xl font-bold">{hospital?.name ?? ""}</p>
        {hospital?.address && <p className="text-sm">{hospital.address}</p>}
        {hospital?.phone && <p className="text-sm">Phone: {hospital.phone}</p>}
      </div>
      <p className="text-lg font-semibold uppercase tracking-wide">{title}</p>
    </div>
  );
}

export function PrintActions({ backHref, backLabel }: { backHref: string; backLabel: string }) {
  return (
    <div className="mb-6 flex gap-2 print:hidden">
      <button className="btn-primary" onClick={() => window.print()}>Print or save as PDF</button>
      <a href={backHref} className="btn-secondary">{backLabel}</a>
    </div>
  );
}
