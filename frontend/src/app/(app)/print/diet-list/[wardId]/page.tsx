"use client";

import { useParams } from "next/navigation";
import { useEffect, useState } from "react";
import { PrintActions, PrintHeader } from "@/components/PrintHeader";
import { ErrorBanner, Loading } from "@/components/ui";
import { dietText } from "@/components/ward/AdmissionDietCard";
import { api } from "@/lib/api";
import { messageOf } from "@/lib/clinical";
import { formatDateTime, formatShortDateTime } from "@/lib/format";
import type { Hospital, KitchenList } from "@/lib/types";

/** The kitchen's diet list, one ward or all ("all"), each diet in English and Marathi so the kitchen staff can read it. */
export default function DietListPrint() {
  const { wardId } = useParams<{ wardId: string }>();
  const [list, setList] = useState<KitchenList | null>(null);
  const [hospital, setHospital] = useState<Hospital | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    api<KitchenList>(wardId === "all" ? "/diet/kitchen" : `/diet/kitchen/${wardId}`).then(setList)
      .catch((err) => setError(messageOf(err, "Could not load the diet list")));
    api<Hospital>("/hospital").then(setHospital).catch(() => undefined);
  }, [wardId]);
  if (!list) return error ? <ErrorBanner message={error} /> : <Loading />;

  return (
    <div className="mx-auto max-w-4xl bg-white p-8 text-[14px] text-slate-900 print:p-0">
      <PrintActions backHref="/ward/diet" backLabel="Back to diet list" />
      <PrintHeader hospital={hospital} title="Diet list / आहार यादी" />
      <p className="mb-3">Printed {formatDateTime(list.generatedAt)}. {list.wards.length === 1 ? list.wards[0].wardName : "All wards"}.</p>
      <table className="mb-5 w-full border-collapse text-[13px]">
        <tbody>
          <tr>
            {Object.entries(list.totals).map(([k, n]) => (
              <td key={k} className="border border-slate-400 px-2 py-1 text-center"><b className="text-base">{n}</b><br />{list.names[k].en}<br />{list.names[k].mr}</td>
            ))}
            {list.withoutOrder > 0 && <td className="border border-slate-400 px-2 py-1 text-center"><b className="text-base">{list.withoutOrder}</b><br />No order<br />आदेश नाही</td>}
          </tr>
        </tbody>
      </table>
      {list.wards.map((w) => (
        <div key={w.wardId} className="mb-5 break-inside-avoid">
          <p className="mb-1 text-base font-bold">{w.wardName}</p>
          <table className="w-full border-collapse">
            <thead>
              <tr className="border-b-2 border-slate-800 text-left">
                <th className="w-20 py-1 pr-2">Bed</th><th className="py-1 pr-2">Patient</th><th className="py-1 pr-2">Diet / आहार</th><th className="py-1">Notes</th>
              </tr>
            </thead>
            <tbody>
              {w.patients.map((p) => (
                <tr key={p.admissionId} className="border-b border-slate-300 align-top">
                  <td className="py-1.5 pr-2 text-base font-bold">{p.bedCode}</td>
                  <td className="py-1.5 pr-2">{p.patientName}, {p.age} y</td>
                  <td className={`py-1.5 pr-2 ${p.diet?.diet === "NIL_BY_MOUTH" ? "font-bold" : ""}`}>
                    {p.diet ? <>{dietText(p.diet)} / {p.diet.nameMr}{p.diet.nbmFrom && <><br />from {formatShortDateTime(p.diet.nbmFrom)}</>}</> : "No diet order / आहाराचा आदेश नाही"}
                  </td>
                  <td className="py-1.5">{p.diet?.notes}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ))}
    </div>
  );
}
