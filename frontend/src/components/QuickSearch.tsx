"use client";

import { Search } from "lucide-react";
import { useRouter } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { api } from "@/lib/api";
import { ageGender } from "@/lib/format";
import type { PatientSummary } from "@/lib/types";

/** Find any patient from anywhere: UHID, mobile number or name. Press / to focus. */
export function QuickSearch() {
  const router = useRouter();
  const [q, setQ] = useState("");
  const [results, setResults] = useState<PatientSummary[]>([]);
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(0);
  const inputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    function onKey(e: KeyboardEvent) {
      const target = e.target as HTMLElement;
      const typing = ["INPUT", "TEXTAREA", "SELECT"].includes(target.tagName);
      if (e.key === "/" && !typing) {
        e.preventDefault();
        inputRef.current?.focus();
      }
    }
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, []);

  useEffect(() => {
    if (q.trim().length < 2) {
      setResults([]);
      return;
    }
    const timer = setTimeout(() => {
      api<PatientSummary[]>(`/patients?q=${encodeURIComponent(q.trim())}`)
        .then((r) => { setResults(r.slice(0, 8)); setActive(0); })
        .catch(() => setResults([]));
    }, 200);
    return () => clearTimeout(timer);
  }, [q]);

  function go(p: PatientSummary) {
    setQ("");
    setResults([]);
    setOpen(false);
    inputRef.current?.blur();
    router.push(`/patients/${p.id}`);
  }

  return (
    <div className="relative w-full max-w-[520px]">
      <Search className="pointer-events-none absolute left-3.5 top-1/2 h-[18px] w-[18px] -translate-y-1/2 text-brand-700" aria-hidden />
      <input
        ref={inputRef}
        className="input h-11 pl-10 pr-10 text-[15.5px] shadow-[0_1px_0_rgba(15,62,70,0.04)]"
        placeholder="Find a patient by UHID, mobile or name"
        aria-label="Find a patient"
        value={q}
        onChange={(e) => { setQ(e.target.value); setOpen(true); }}
        onFocus={() => setOpen(true)}
        onBlur={() => setTimeout(() => setOpen(false), 150)}
        onKeyDown={(e) => {
          if (e.key === "ArrowDown") { e.preventDefault(); setActive((a) => Math.min(a + 1, results.length - 1)); }
          if (e.key === "ArrowUp") { e.preventDefault(); setActive((a) => Math.max(a - 1, 0)); }
          if (e.key === "Enter" && results[active]) go(results[active]);
          if (e.key === "Escape") { setOpen(false); inputRef.current?.blur(); }
        }}
      />
      <kbd className="pointer-events-none absolute right-3 top-1/2 -translate-y-1/2 rounded border border-[#B9C9CA] bg-paper px-1.5 text-xs text-slate-600" title="Press / to search from anywhere">/</kbd>
      {open && q.trim().length >= 2 && (
        <ul className="absolute z-30 mt-1.5 w-full overflow-hidden rounded-md border border-[#B9C9CA] bg-white text-sm shadow-[0_12px_28px_-12px_rgba(11,45,51,0.35)]">
          {results.length === 0 && <li className="px-3 py-3 text-slate-500">No patient matches “{q.trim()}”.</li>}
          {results.map((p, i) => (
            <li key={p.id}>
              <button type="button" onMouseDown={() => go(p)}
                      className={`flex w-full items-center justify-between gap-3 border-l-4 px-3 py-2.5 text-left ${i === active ? "border-l-brand-600 bg-brand-50" : "border-l-transparent hover:bg-paper"}`}>
                <span>
                  <span className="font-medium">{p.fullName}</span>
                  <span className="ml-2 text-slate-500">{ageGender(p.age, p.gender)}</span>
                </span>
                <span className="text-right text-xs leading-tight text-slate-600"><span className="block font-medium text-ink">{p.uhid}</span>{p.phone}</span>
              </button>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
