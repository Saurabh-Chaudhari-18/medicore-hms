"use client";

import { Download, FileCode2, FileSpreadsheet } from "lucide-react";
import { useState } from "react";
import { Field, PageHeader } from "@/components/ui";
import { formatDate, todayIST } from "@/lib/format";

const FILES: { kind: string; title: string; text: string }[] = [
  { kind: "receipts", title: "Sales and receipts register", text: "Every rupee received: OPD bills, inpatient deposits and payments, claim settlements from schemes and insurers, and pharmacy counter sales, with mode and reference." },
  { kind: "refunds", title: "Refunds", text: "Deposits returned to inpatients, with receipt number, mode and who paid out." },
  { kind: "pharmacy-gst", title: "Pharmacy GST summary", text: "Counter sales by GST rate and HSN code: taxable value, CGST and SGST, for the GST return. Medicines issued to inpatients are not included." },
  { kind: "claims", title: "Claims", text: "Scheme, insurance and corporate claims opened in the period or still open: amounts claimed, approved, deducted and paid, with UTR and ageing." },
];

export default function AccountantExportPage() {
  const today = todayIST();
  const [from, setFrom] = useState(today.slice(0, 8) + "01");
  const [to, setTo] = useState(today);
  const [tallyDay, setTallyDay] = useState(today);
  const bad = to < from;

  return (
    <div className="max-w-4xl">
      <PageHeader title="Accountant export"
                  subtitle="Files for the hospital's accountant. The CSV files open in Excel; the XML file imports into Tally." />
      <section className="card mb-5 flex flex-wrap items-end gap-4">
        <Field label="From"><input type="date" className="input w-44" max={today} value={from} onChange={(e) => setFrom(e.target.value)} /></Field>
        <Field label="To"><input type="date" className="input w-44" max={today} value={to} onChange={(e) => setTo(e.target.value)} /></Field>
        <p className={`pb-2 text-sm ${bad ? "text-red-700" : "text-slate-500"}`}>
          {bad ? "The to date is before the from date." : `${formatDate(from)} to ${formatDate(to)}, India time. At most one year at a time.`}
        </p>
      </section>

      <ul className="space-y-3">
        {FILES.map((f) => (
          <li key={f.kind} className="card flex flex-wrap items-center gap-4">
            <FileSpreadsheet className="h-6 w-6 shrink-0 text-emerald-700" aria-hidden />
            <div className="min-w-60 flex-1">
              <p className="font-medium">{f.title}</p>
              <p className="text-sm text-slate-500">{f.text}</p>
            </div>
            <a className={`btn-secondary ${bad ? "pointer-events-none opacity-60" : ""}`} aria-disabled={bad}
               href={`/api/exports/${f.kind}.csv?from=${from}&to=${to}`} download>
              <Download className="h-4 w-4" aria-hidden />Download CSV
            </a>
          </li>
        ))}
        <li className="card flex flex-wrap items-center gap-4">
          <FileCode2 className="h-6 w-6 shrink-0 text-brand-600" aria-hidden />
          <div className="min-w-60 flex-1">
            <p className="font-medium">Tally receipts for one day</p>
            <p className="text-sm text-slate-500">
              A Receipt voucher for each payment and a Payment voucher for each refund. In Tally: Gateway of Tally, Import, Vouchers.
              Create these ledgers once: Cash, UPI collections (bank), Card collections (bank), Bank account, OPD fees and services,
              Inpatient deposits (advance), Inpatient bills, Pharmacy sales, Output CGST, Output SGST, and the claims receivable ledgers.
            </p>
          </div>
          <div className="flex items-end gap-2">
            <Field label="Day"><input type="date" className="input w-44" max={today} value={tallyDay} onChange={(e) => setTallyDay(e.target.value)} /></Field>
            <a className="btn-secondary" href={`/api/exports/tally-receipts.xml?date=${tallyDay}`} download><Download className="h-4 w-4" aria-hidden />Download XML</a>
          </div>
        </li>
      </ul>
      <p className="mt-5 text-xs text-slate-500">Each download is recorded in the audit log. The tax treatment of pharmacy items on inpatient bills is for the hospital&apos;s accountant to confirm.</p>
    </div>
  );
}
