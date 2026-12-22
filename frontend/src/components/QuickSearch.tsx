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
    <div className="relative w-full max-w-md">
      <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" aria-hidden />
      <input
        ref={inputRef}
        className="input pl-9 pr-10"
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
      <kbd className="pointer-events-none absolute right-3 top-1/2 -translate-y-1/2 rounded border border-rule px-1.5 text-[11px] text-slate-400">/</kbd>
      {open && q.trim().length >= 2 && (
        <ul className="absolute z-30 mt-1 w-full overflow-hidden rounded-lg border border-rule bg-white text-sm shadow-lg">
          {results.length === 0 && <li className="px-3 py-3 text-slate-500">No patient matches “{q.trim()}”.</li>}
          {results.map((p, i) => (
            <li key={p.id}>
              <button type="button" onMouseDown={() => go(p)}
                      className={`flex w-full items-center justify-between gap-3 px-3 py-2 text-left ${i === active ? "bg-brand-50" : "hover:bg-paper"}`}>
                <span>
                  <span className="font-medium">{p.fullName}</span>
                  <span className="ml-2 text-slate-500">{ageGender(p.age, p.gender)}</span>
                </span>
                <span className="text-xs text-slate-500">{p.uhid} · {p.phone}</span>
              </button>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
