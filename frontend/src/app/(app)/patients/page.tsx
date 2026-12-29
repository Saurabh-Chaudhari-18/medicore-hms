"use client";

import { Search } from "lucide-react";
import Link from "next/link";
import { useEffect, useState } from "react";
import { Empty, ErrorBanner, LinkButton, Loading, PageHeader } from "@/components/ui";
import { api } from "@/lib/api";
import { ageGender, formatDate } from "@/lib/format";
import { useSession } from "@/lib/session";
import type { PatientSummary } from "@/lib/types";

export default function PatientsPage() {
  const me = useSession();
  const [query, setQuery] = useState("");
  const [results, setResults] = useState<PatientSummary[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    const timer = setTimeout(() => {
      api<PatientSummary[]>(`/patients?q=${encodeURIComponent(query.trim())}`)
        .then((r) => { setResults(r); setError(null); })
        .catch(() => setError("Could not search patients"));
    }, 250);
    return () => clearTimeout(timer);
  }, [query]);

  const canRegister = me.role === "ADMIN" || me.role === "RECEPTIONIST";

  return (
    <div>
      <PageHeader title="Patients" subtitle="Search by UHID, mobile number, name or ABHA number"
                  actions={canRegister && <LinkButton href="/patients/new" primary>Register new patient</LinkButton>} />
      <div className="relative mb-4 max-w-xl">
        <Search className="pointer-events-none absolute left-3.5 top-1/2 h-[18px] w-[18px] -translate-y-1/2 text-brand-700" aria-hidden />
        <input className="input h-12 pl-11 text-base" autoFocus placeholder="e.g. PHC-000012, 98xxxxxxxx or Sunita" aria-label="Search patients"
               value={query} onChange={(e) => setQuery(e.target.value)} />
      </div>
      <ErrorBanner message={error} />
      <div className="card overflow-x-auto p-0">
        {results === null ? <Loading /> : results.length === 0 ? (
          <Empty>
            No patients found.{" "}
            {canRegister && <Link href="/patients/new" className="text-brand-600 hover:underline">Register a new patient</Link>}
          </Empty>
        ) : (
          <table className="w-full text-left text-sm">
            <thead className="register-head">
              <tr>
                <th className="px-4 py-2">UHID</th>
                <th className="px-4 py-2">Name</th>
                <th className="px-4 py-2">Age, gender</th>
                <th className="px-4 py-2">Date of birth</th>
                <th className="px-4 py-2">Mobile</th>
                <th className="px-4 py-2">City</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-rule">
              {results.map((p) => (
                <tr key={p.id}>
                  <td className="whitespace-nowrap px-4 py-2.5 font-medium tabular-nums text-ink-700">{p.uhid}</td>
                  <td className="px-4 py-2.5">
                    <Link href={`/patients/${p.id}`} className="link text-[15.5px]">{p.fullName}</Link>
                  </td>
                  <td className="px-4 py-2.5">{ageGender(p.age, p.gender)}</td>
                  <td className="px-4 py-2.5 tabular-nums text-slate-600">{formatDate(p.dateOfBirth)}</td>
                  <td className="px-4 py-2.5 tabular-nums">{p.phone}</td>
                  <td className="px-4 py-2.5">{p.city ?? "—"}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>
      {query.trim() === "" && results && results.length > 0 && (
        <p className="mt-2 text-xs text-slate-500">Showing the 20 most recent registrations.</p>
      )}
    </div>
  );
}
