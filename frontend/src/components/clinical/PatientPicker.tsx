"use client";

import { useEffect, useState } from "react";
import { api } from "@/lib/api";
import { ageGender } from "@/lib/format";
import type { PatientSummary } from "@/lib/types";

/** Find a registered patient by UHID, mobile or name; shows the chosen one with a way to change it. */
export function PatientPicker({ value, onChange, hint, filter }: {
  value: PatientSummary | null;
  onChange: (p: PatientSummary | null) => void;
  hint?: string;
  filter?: (p: PatientSummary) => boolean;
}) {
  const [q, setQ] = useState("");
  const [matches, setMatches] = useState<PatientSummary[]>([]);
  useEffect(() => {
    if (q.trim().length < 2) { setMatches([]); return; }
    const t = setTimeout(() => api<PatientSummary[]>(`/patients?q=${encodeURIComponent(q.trim())}`)
      .then((r) => setMatches(r.filter((p) => !filter || filter(p)).slice(0, 6))).catch(() => setMatches([])), 200);
    return () => clearTimeout(t);
  }, [q, filter]);

  if (value) {
    return (
      <div className="flex items-center justify-between rounded-md border border-rule bg-paper px-4 py-3">
        <div>
          <p className="font-medium">{value.fullName}</p>
          <p className="text-sm text-slate-500">{value.uhid} · {ageGender(value.age, value.gender)}{value.phone ? ` · ${value.phone}` : ""}</p>
        </div>
        <button type="button" className="text-sm text-brand-600 hover:underline" onClick={() => onChange(null)}>Change</button>
      </div>
    );
  }
  return (
    <div>
      <input className="input" placeholder="Search by UHID, mobile or name" value={q} onChange={(e) => setQ(e.target.value)} />
      {matches.length > 0 && (
        <ul className="mt-2 divide-y divide-rule rounded-md border border-rule">
          {matches.map((m) => (
            <li key={m.id}>
              <button type="button" onClick={() => { onChange(m); setQ(""); setMatches([]); }}
                      className="flex w-full items-center justify-between px-3 py-2 text-left text-sm hover:bg-paper">
                <span className="font-medium">{m.fullName} <span className="font-normal text-slate-500">{ageGender(m.age, m.gender)}</span></span>
                <span className="text-xs text-slate-500">{m.uhid} · {m.phone}</span>
              </button>
            </li>
          ))}
        </ul>
      )}
      {hint && <p className="mt-2 text-xs text-slate-500">{hint}</p>}
    </div>
  );
}
