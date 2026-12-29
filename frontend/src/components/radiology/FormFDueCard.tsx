"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { api } from "@/lib/api";
import { formatDate } from "@/lib/format";
import { monthName } from "@/lib/radiology";
import type { FormFMonthlyStatus } from "@/lib/types";

/**
 * For the owner's dashboard (not mounted here): last month's Form F count and whether the monthly PC&PNDT report
 * is due, sent or overdue. Admin and doctors only.
 */
export function FormFDueCard() {
  const [s, setS] = useState<FormFMonthlyStatus | null>(null);
  useEffect(() => {
    api<FormFMonthlyStatus>("/radiology/form-f/monthly-status").then(setS).catch(() => setS(null));
  }, []);
  if (!s) return null;
  const tone = s.sent ? "border-rule" : s.overdue ? "border-red-200 border-t-4 border-t-red-700" : "border-amber-300 border-t-4 border-t-amber-500";
  return (
    <section className={`overflow-hidden rounded-sheet border bg-white ${tone}`}>
      <div className="sheet-head">
        <h2 className="sheet-title">Form F monthly report</h2>
        <Link href={`/radiology/form-f-monthly?month=${s.month}`} className="link text-sm">Open</Link>
      </div>
      <div className="px-5 py-4">
        <p className="text-sm text-slate-600">{monthName(s.month)}</p>
        <p className="figure mt-1.5 text-[40px]">{s.formCount}</p>
        <p className="mt-1 text-sm text-slate-600">Form F{s.formCount === 1 ? "" : "s"}{s.unfinished > 0 && <span className="font-medium text-red-700">, {s.unfinished} not finished</span>}</p>
        <p className={`mt-3 text-sm ${s.sent ? "text-emerald-800" : s.overdue ? "font-semibold text-red-700" : "text-amber-900"}`}>
          {s.sent ? `Sent to the Appropriate Authority on ${formatDate(s.sent.sentOn)}.`
            : s.overdue ? `Overdue: it was due by ${formatDate(s.dueBy)}.`
            : `Due by ${formatDate(s.dueBy)}${s.daysLeft === 0 ? ", today" : `, ${s.daysLeft} day${s.daysLeft === 1 ? "" : "s"} left`}.`}
        </p>
      </div>
    </section>
  );
}
