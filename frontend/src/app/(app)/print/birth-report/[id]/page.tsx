"use client";

import { useParams } from "next/navigation";
import { useEffect, useState } from "react";
import { PrintActions, PrintHeader } from "@/components/PrintHeader";
import { ErrorBanner, Loading } from "@/components/ui";
import { api } from "@/lib/api";
import { kg, messageOf, reportMethodLabel } from "@/lib/clinical";
import { formatDate, formatDateTime } from "@/lib/format";
import type { BirthReport, Hospital } from "@/lib/types";

/**
 * Birth details for the civil registrar, laid out like the birth report (Form 1 under the Registration of Births and
 * Deaths Act, 1969): the legal part, then the statistical part. Bilingual headings, English and Marathi.
 */
export default function BirthReportPrint() {
  const { id } = useParams<{ id: string }>();
  const [r, setR] = useState<BirthReport | null>(null);
  const [hospital, setHospital] = useState<Hospital | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    api<BirthReport>(`/maternity/newborns/${id}/birth-report`).then(setR).catch((err) => setError(messageOf(err, "Could not load the birth details")));
    api<Hospital>("/hospital").then(setHospital).catch(() => undefined);
  }, [id]);
  if (!r) return error ? <ErrorBanner message={error} /> : <Loading />;
  const d = r.delivery;
  const b = r.baby;
  const date = formatDateTime(d.deliveredAt);
  const address = d.permanentAddress ?? [r.motherAddress, r.motherCity].filter(Boolean).join(", ");
  const sex = b.sex === "MALE" ? "Male / पुरुष" : b.sex === "FEMALE" ? "Female / स्त्री" : "Ambiguous / अनिश्चित";
  const attention = d.attendantType === "DOCTOR" ? "Institutional, private: doctor" : "Institutional, private: nurse / midwife";

  return (
    <div className="mx-auto max-w-3xl bg-white p-8 text-[14px] text-slate-900 print:p-0">
      <PrintActions backHref={`/ipd/${d.admissionId}`} backLabel="Back to admission" />
      <PrintHeader hospital={hospital} title="Birth details" />
      <p className="mb-4 text-sm">For the birth report to the Registrar of Births and Deaths (Form 1). Hospital birth register no. <b>{b.registerNumber}</b>.</p>
      {b.birthStatus === "STILLBIRTH" && <p className="mb-4 rounded border border-slate-500 px-3 py-2 font-semibold">Stillbirth: report on the stillbirth form (Form 3).</p>}

      <Section title="Legal information / कायदेशीर माहिती">
        <Row label="Date and time of birth / जन्म दिनांक व वेळ" value={date} />
        <Row label="Sex of the child / बाळाचे लिंग" value={sex} />
        <Row label="Name of the child / बाळाचे नाव" value={b.babyUhid ? "Not yet named (registered as patient " + b.babyUhid + ")" : "Not yet named"} />
        <Row label="Mother's full name / आईचे पूर्ण नाव" value={d.motherName} />
        <Row label="Father's full name / वडिलांचे पूर्ण नाव" value={d.fatherName} />
        <Row label="Address of parents at the time of birth / जन्माच्या वेळी पालकांचा पत्ता" value={[r.motherAddress, r.motherCity].filter(Boolean).join(", ")} />
        <Row label="Permanent address / कायमचा पत्ता" value={address} />
        <Row label="Place of birth / जन्म ठिकाण" value={`Hospital: ${r.hospitalName}${r.hospitalAddress ? ", " + r.hospitalAddress : ""}`} />
        <Row label="Informant / माहिती देणारा" value={d.informantName ?? `${r.hospitalName} (in-charge, medical records)`} />
      </Section>

      <Section title="Statistical information / सांख्यिकीय माहिती">
        <Row label="Religion of the family / धर्म" value={d.religion} />
        <Row label="Father's education / वडिलांचे शिक्षण" value={d.fatherEducation} />
        <Row label="Mother's education / आईचे शिक्षण" value={d.motherEducation} />
        <Row label="Father's occupation / वडिलांचा व्यवसाय" value={d.fatherOccupation} />
        <Row label="Mother's occupation / आईचा व्यवसाय" value={d.motherOccupation} />
        <Row label="Mother's age at marriage / लग्नाच्या वेळी आईचे वय" value={d.motherAgeAtMarriage ? `${d.motherAgeAtMarriage} years` : null} />
        <Row label="Mother's age at this delivery / प्रसूतीच्या वेळी आईचे वय" value={`${d.motherAge} years`} />
        <Row label="Children born alive to the mother, including this one / जिवंत जन्मलेली मुले (हे धरून)" value={r.liveChildrenIncludingThis ? String(r.liveChildrenIncludingThis) : null} />
        <Row label="Type of attention at delivery / प्रसूतीच्या वेळी उपस्थिती" value={attention} />
        <Row label="Delivery attended by / प्रसूती करणारे" value={d.attendantName} />
        <Row label="Method of delivery / प्रसूतीची पद्धत" value={reportMethodLabel[d.mode]} />
        <Row label="Birth weight / जन्माचे वजन" value={kg(b.weightGrams)} />
        <Row label="Duration of pregnancy / गर्भधारणेचा कालावधी" value={r.gaWeeks ? `${r.gaWeeks} weeks` : null} />
      </Section>

      <p className="mt-6 text-sm">Certified that the above particulars are correct as per the hospital records of admission {d.admissionNumber}, mother&apos;s UHID {d.uhid}.</p>
      <div className="mt-14 grid grid-cols-2 gap-10">
        <p className="border-t border-slate-500 pt-1 text-sm">Signature of the informant</p>
        <p className="border-t border-slate-500 pt-1 text-right text-sm">Medical officer / in-charge, with hospital seal<br />Date: {formatDate(new Date().toISOString().slice(0, 10))}</p>
      </div>
      <p className="mt-10 text-center text-xs text-slate-500">Demo document generated by MediCore HMS from synthetic data. Register the birth within 21 days.</p>
    </div>
  );
}

function Section({ title, children }: { title: string; children: React.ReactNode }) {
  return (
    <section className="mb-5">
      <h2 className="mb-1 border-b border-slate-300 pb-0.5 text-[13px] font-semibold uppercase tracking-wide text-slate-600">{title}</h2>
      <table className="w-full"><tbody>{children}</tbody></table>
    </section>
  );
}

function Row({ label, value }: { label: string; value: string | null | undefined }) {
  return (
    <tr className="border-b border-slate-200 align-top">
      <td className="w-1/2 py-1.5 pr-4 text-[13px] text-slate-600">{label}</td>
      <td className="py-1.5 font-medium">{value || "—"}</td>
    </tr>
  );
}
