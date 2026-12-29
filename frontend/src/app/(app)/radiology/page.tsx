"use client";

import { ScanLine } from "lucide-react";
import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { Empty, ErrorBanner, Loading, PageHeader, StatStrip, SuccessBanner } from "@/components/ui";
import { api, ApiError } from "@/lib/api";
import { ageGender, formatShortDateTime } from "@/lib/format";
import { modalityLabel } from "@/lib/radiology";
import { useSession } from "@/lib/session";
import type { ImagingOrderSummary, ImagingStatus, Modality } from "@/lib/types";

const TABS: [ImagingStatus, string][] = [["ORDERED", "Waiting"], ["PERFORMED", "Done, report pending"], ["REPORTED", "Reports signed today"]];

/** The X-ray and sonography room's list: what to do now, what waits for the doctor's report, what is ready. */
export default function RadiologyWorklist() {
  const me = useSession();
  const [orders, setOrders] = useState<ImagingOrderSummary[] | null>(null);
  const [tab, setTab] = useState<ImagingStatus>("ORDERED");
  const [modality, setModality] = useState<Modality | "ALL">("ALL");
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const xrayStaff = me.role === "LAB_TECH" || me.role === "NURSE";
  const desk = me.role === "RECEPTIONIST" || me.role === "ADMIN";

  const load = useCallback(() => {
    api<ImagingOrderSummary[]>("/radiology/orders").then(setOrders).catch((err) => setError(err instanceof ApiError ? err.message : "Could not load the worklist"));
  }, []);
  useEffect(() => {
    load();
    const t = setInterval(load, 20000);
    return () => clearInterval(t);
  }, [load]);

  async function markDone(o: ImagingOrderSummary) {
    setError(null); setNotice(null);
    try {
      await api(`/radiology/orders/${o.id}/perform`, { method: "POST" });
      setNotice(`${o.studyName} for ${o.patientName} marked done. It now waits for the doctor's report.`);
      load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not mark the X-ray done");
    }
  }

  const inModality = (orders ?? []).filter((o) => modality === "ALL" || o.modality === modality);
  const count = (s: ImagingStatus) => inModality.filter((o) => o.status === s).length;
  const shown = inModality.filter((o) => o.status === tab);
  const formFOpen = (orders ?? []).filter((o) => o.obstetric && o.status === "ORDERED" && !o.formFDeclarationRecorded).length;

  return (
    <div>
      <PageHeader title="X-ray and sonography" subtitle="Studies ordered in OPD and on the wards, and walk-ins booked at reception."
        actions={<>
          {desk && <Link href="/radiology/book" className="btn-primary"><ScanLine className="h-4 w-4" aria-hidden />Book a study</Link>}
          {(me.role === "ADMIN" || me.role === "DOCTOR") && <Link href="/radiology/form-f-monthly" className="btn-secondary">Form F monthly report</Link>}
        </>} />
      <SuccessBanner message={notice} />
      <ErrorBanner message={error} />
      <div className="mb-6">
        <StatStrip items={[
          { label: "Waiting", value: orders ? count("ORDERED") : "…" },
          { label: "Done, report pending", value: orders ? count("PERFORMED") : "…" },
          { label: "Reports signed today", value: orders ? count("REPORTED") : "…" },
          { label: "Form F to complete before the scan", value: orders ? formFOpen : "…", hint: formFOpen > 0 ? "Her details and declaration first" : "None waiting" },
        ]} />
      </div>
      <div className="mb-4 flex flex-wrap items-end justify-between gap-3 border-b border-rule">
        <div role="tablist" className="flex gap-1">
          {TABS.map(([key, label]) => (
            <button key={key} role="tab" aria-selected={tab === key} onClick={() => setTab(key)}
                    className={`-mb-px border-b-2 px-4 py-2 text-sm ${tab === key ? "border-ink font-medium text-ink" : "border-transparent text-slate-500 hover:text-ink"}`}>
              {label} <span className="ml-1 rounded-full bg-paper px-1.5 text-xs text-slate-600">{count(key)}</span>
            </button>
          ))}
        </div>
        <div className="mb-1.5 flex gap-1 text-sm" role="radiogroup" aria-label="Modality">
          {(["ALL", "XRAY", "USG"] as const).map((m) => (
            <button key={m} role="radio" aria-checked={modality === m} onClick={() => setModality(m)}
                    className={`rounded px-3 py-1 ${modality === m ? "bg-ink text-white" : "text-slate-600 hover:bg-white"}`}>
              {m === "ALL" ? "All" : modalityLabel[m]}
            </button>
          ))}
        </div>
      </div>
      <div className="card overflow-x-auto p-0">
        {orders === null ? <Loading /> : shown.length === 0 ? <Empty>Nothing here right now.</Empty> : (
          <table className="w-full text-left text-sm">
            <thead className="register-head">
              <tr><th className="px-4">Order</th><th className="px-4">Patient</th><th className="px-4">From</th><th className="px-4">Study</th><th className="px-4">{tab === "REPORTED" ? "Signed" : tab === "PERFORMED" ? "Done" : "Ordered"}</th><th className="px-4" /></tr>
            </thead>
            <tbody className="divide-y divide-rule">
              {shown.map((o) => (
                <tr key={o.id}>
                  <td className="whitespace-nowrap px-4 py-2.5">
                    {o.urgent && <span className="mr-2 rounded bg-red-50 px-1.5 py-0.5 text-xs font-semibold text-red-700 ring-1 ring-inset ring-red-100">Urgent</span>}
                    <span className="text-xs text-slate-500">{o.orderNumber.replace(/^RAD\/\d{4}-\d{2}\//, "#")}</span>
                  </td>
                  <td className="min-w-44 px-4 py-2.5"><span className="whitespace-nowrap font-medium">{o.patientName}</span><span className="block whitespace-nowrap text-xs text-slate-500">{ageGender(o.age, o.gender)}, {o.uhid}</span></td>
                  <td className="whitespace-nowrap px-4 py-2.5">
                    {o.source === "IPD" ? <span>Ward <b className="font-condensed text-base">{o.bedCode}</b></span> : o.source === "OPD" ? "OPD" : "Walk-in"}
                    <span className="block max-w-56 truncate text-xs text-slate-500">{o.referredBy}</span>
                  </td>
                  <td className="min-w-56 px-4 py-2.5">
                    {o.studyName}
                    {o.obstetric && (
                      <span className={`ml-2 rounded px-1.5 py-0.5 text-xs font-medium ${o.formFStatus === "FINISHED" ? "bg-emerald-50 text-emerald-800" : o.formFDeclarationRecorded ? "bg-brand-50 text-brand-700" : "bg-amber-50 text-amber-900"}`}>
                        Form F {o.formFStatus === "FINISHED" ? "finished" : o.formFDeclarationRecorded ? "ready for scan" : "to complete"}
                      </span>
                    )}
                    {!o.billed && o.source === "OPD" && <span className="ml-2 text-xs text-slate-500">(bill pending)</span>}
                  </td>
                  <td className="whitespace-nowrap px-4 py-2.5">{formatShortDateTime(tab === "REPORTED" ? o.signedAt : tab === "PERFORMED" ? o.performedAt : o.orderedAt)}</td>
                  <td className="whitespace-nowrap px-4 py-2.5 text-right">
                    <span className="inline-flex items-center gap-3">
                      {o.obstetric && o.formFId && o.status === "ORDERED" && !o.formFDeclarationRecorded && me.role !== "LAB_TECH" && me.role !== "ADMIN" && (
                        <Link href={`/radiology/form-f/${o.formFId}`} className="btn-secondary py-1.5">Fill in Form F</Link>
                      )}
                      {xrayStaff && o.status === "ORDERED" && o.modality !== "USG" && <button className="btn-primary py-1.5" onClick={() => markDone(o)}>Mark X-ray done</button>}
                      {me.role === "DOCTOR" && o.status === "PERFORMED" && <Link href={`/radiology/${o.id}`} className="btn-primary py-1.5">Write report</Link>}
                      {me.role === "DOCTOR" && o.status === "ORDERED" && o.modality === "USG" && <Link href={`/radiology/${o.id}`} className="btn-primary py-1.5">Open scan</Link>}
                      {o.status === "REPORTED" && me.role !== "ADMIN" && <Link href={`/print/radiology/${o.id}`} className="text-brand-600 hover:underline">Report</Link>}
                      {me.role !== "ADMIN" && <Link href={`/radiology/${o.id}`} className="text-brand-600 hover:underline">Details</Link>}
                    </span>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>
      <p className="mt-3 text-xs text-slate-500">
        X-rays are marked done by the X-ray technician or a nurse. Ultrasounds are done and reported by a doctor. An obstetric ultrasound waits for
        Form F: her details and her signed declaration before the scan, the doctor&apos;s declaration before the report is signed.
        {me.role === "ADMIN" && " Reports are clinical records: doctors and the X-ray room open them; the admin sees the list only."}
      </p>
    </div>
  );
}
