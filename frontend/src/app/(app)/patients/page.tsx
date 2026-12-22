"use client";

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
    <div className="max-w-5xl">
      <PageHeader title="Patients" subtitle="Search by UHID, mobile number or name"
                  actions={canRegister && <LinkButton href="/patients/new" primary>Register new patient</LinkButton>} />
      <input className="input mb-4 max-w-md" autoFocus placeholder="e.g. DHA-000012, 98xxxxxxxx or Sunita"
             value={query} onChange={(e) => setQuery(e.target.value)} />
      <ErrorBanner message={error} />
      <div className="card overflow-x-auto p-0">
        {results === null ? <Loading /> : results.length === 0 ? (
          <Empty>
            No patients found.{" "}
            {canRegister && <Link href="/patients/new" className="text-brand-600 hover:underline">Register a new patient</Link>}
          </Empty>
        ) : (
          <table className="w-full text-left text-sm">
            <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase text-slate-500">
              <tr>
                <th className="px-4 py-2">UHID</th>
                <th className="px-4 py-2">Name</th>
                <th className="px-4 py-2">Age, gender</th>
                <th className="px-4 py-2">Date of birth</th>
                <th className="px-4 py-2">Mobile</th>
                <th className="px-4 py-2">City</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {results.map((p) => (
                <tr key={p.id} className="hover:bg-slate-50">
                  <td className="whitespace-nowrap px-4 py-2 font-mono text-xs">{p.uhid}</td>
                  <td className="px-4 py-2">
                    <Link href={`/patients/${p.id}`} className="font-medium text-brand-600 hover:underline">{p.fullName}</Link>
                  </td>
                  <td className="px-4 py-2">{ageGender(p.age, p.gender)}</td>
                  <td className="px-4 py-2">{formatDate(p.dateOfBirth)}</td>
                  <td className="px-4 py-2">{p.phone}</td>
                  <td className="px-4 py-2">{p.city ?? "—"}</td>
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
