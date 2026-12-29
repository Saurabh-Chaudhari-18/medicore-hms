"use client";

import { formatINR } from "@/lib/format";
import { modalityLabel } from "@/lib/radiology";
import type { ImagingStudy, Modality } from "@/lib/types";

/** Studies from the catalogue as chips, grouped by X-ray and ultrasound, with the price on each. */
export function StudyPicker({ studies, picked, onChange, disabled = false, allowObstetric = true }: {
  studies: ImagingStudy[];
  picked: string[];
  onChange: (ids: string[]) => void;
  disabled?: boolean;
  allowObstetric?: boolean;
}) {
  const groups: Modality[] = ["XRAY", "USG", "OTHER"];
  return (
    <div className="space-y-3">
      {groups.map((m) => {
        const list = studies.filter((s) => s.modality === m && (allowObstetric || !s.obstetric));
        if (list.length === 0) return null;
        return (
          <div key={m}>
            <p className="mb-1.5 text-[13px] font-medium text-slate-500">{modalityLabel[m]}</p>
            <div className="flex flex-wrap gap-1.5">
              {list.map((s) => {
                const on = picked.includes(s.id);
                return (
                  <button key={s.id} type="button" disabled={disabled} aria-pressed={on}
                          onClick={() => onChange(on ? picked.filter((x) => x !== s.id) : [...picked, s.id])}
                          className={`rounded-full border px-3 py-1 text-xs font-medium ${on ? "border-brand-600 bg-brand-600 text-white" : "border-slate-300 bg-white hover:border-brand-500 hover:bg-brand-50"} disabled:opacity-60`}>
                    {s.name} <span className={on ? "text-white/80" : "text-slate-500"}>{formatINR(s.price).replace(".00", "")}</span>
                    {s.obstetric && <span className={`ml-1 ${on ? "text-white" : "text-amber-800"}`}>· Form F</span>}
                  </button>
                );
              })}
            </div>
          </div>
        );
      })}
    </div>
  );
}
