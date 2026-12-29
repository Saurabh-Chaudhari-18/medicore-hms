"use client";

import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import { MlcForm } from "@/components/legal/MlcForm";
import { PageHeader } from "@/components/ui";
import { api } from "@/lib/api";
import { useSession } from "@/lib/session";
import type { PatientDetail, PatientSummary } from "@/lib/types";

/** Register a medico-legal case. Opened from the menu, or from a patient or an admission (ids only in the address). */
export default function NewMlcPage() {
  const router = useRouter();
  const me = useSession();
  const [patient, setPatient] = useState<PatientSummary | null>(null);
  const [admissionId, setAdmissionId] = useState<string | null>(null);
  const [ready, setReady] = useState(false);

  useEffect(() => {
    const q = new URLSearchParams(window.location.search);
    const pid = q.get("patientId");
    setAdmissionId(q.get("admissionId"));
    if (!pid) { setReady(true); return; }
    api<PatientDetail>(`/patients/${pid}`).then((p) => setPatient({
      id: p.id, uhid: p.uhid, fullName: p.fullName, gender: p.gender, dateOfBirth: p.dateOfBirth, age: p.age, phone: p.phone, city: p.city,
    })).catch(() => undefined).finally(() => setReady(true));
  }, []);

  return (
    <div className="max-w-5xl">
      <PageHeader title="Register a medico-legal case"
                  subtitle="The MLC number is given when you save. Inform the police and write the time; the examining doctor signs the record." />
      {ready && <MlcForm existing={null} canWriteFindings={me.role === "DOCTOR"} startPatient={patient} startAdmissionId={admissionId}
                         onSaved={(m) => router.push(`/mlc/${m.id}?created=1`)} />}
    </div>
  );
}
