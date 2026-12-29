"use client";

import { useParams } from "next/navigation";
import { useEffect, useState } from "react";
import { PrintActions, PrintHeader } from "@/components/PrintHeader";
import { ErrorBanner, Loading } from "@/components/ui";
import { api } from "@/lib/api";
import { messageOf } from "@/lib/clinical";
import { formatDateTime } from "@/lib/format";
import { addressLine, broughtByLabel, broughtByMarathi, mlcOutcomeLabel, mlcOutcomeMarathi, mlcTypeLabel, mlcTypeMarathi } from "@/lib/legal";
import type { Hospital, MlcDetail } from "@/lib/types";

type Lang = "en" | "mr" | "both";

/**
 * The letter informing the police of a medico-legal case, in English, Marathi or both. It gives the facts of arrival
 * only: no examination findings. The Marathi wording is a draft for the hospital to check.
 */
export default function PoliceLetterPrint() {
  const { id } = useParams<{ id: string }>();
  const [m, setM] = useState<MlcDetail | null>(null);
  const [hospital, setHospital] = useState<Hospital | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [lang, setLang] = useState<Lang>("both");
  useEffect(() => {
    api<MlcDetail>(`/mlc/${id}/print?document=POLICE_LETTER`).then(setM).catch((err) => setError(messageOf(err, "Could not load the MLC")));
    api<Hospital>("/hospital").then(setHospital).catch(() => undefined);
  }, [id]);
  if (!m) return error ? <ErrorBanner message={error} /> : <Loading />;

  const [date, time] = formatDateTime(m.arrivedAt).split(", ");
  const address = addressLine(m.patientAddress, m.patientCity);
  const typeEn = m.caseType === "OTHER" && m.caseTypeOther ? m.caseTypeOther : mlcTypeLabel[m.caseType].toLowerCase();
  const typeMr = m.caseType === "OTHER" && m.caseTypeOther ? m.caseTypeOther : mlcTypeMarathi[m.caseType];
  const byEn = m.broughtBy === "SELF" ? "the patient himself or herself" : `${m.broughtByName ?? broughtByLabel[m.broughtBy]}`;
  const byMr = m.broughtBy === "SELF" ? "रुग्ण स्वतः" : `${m.broughtByName ?? broughtByMarathi[m.broughtBy]}`;
  const sexEn = m.gender === "MALE" ? "male" : m.gender === "FEMALE" ? "female" : "other";
  const sexMr = m.gender === "MALE" ? "पुरुष" : m.gender === "FEMALE" ? "स्त्री" : "इतर";
  const doctor = m.examiningDoctorName ?? "Casualty medical officer";

  return (
    <div className="mx-auto max-w-3xl bg-white p-8 text-[15px] text-slate-900 print:p-0">
      <PrintActions backHref={`/mlc/${m.id}`} backLabel="Back to the MLC" />
      <div className="mb-6 flex flex-wrap items-center gap-2 print:hidden">
        <span className="text-sm text-slate-600">Print in</span>
        <div role="radiogroup" aria-label="Letter language" className="flex gap-1 rounded-md border border-rule p-0.5">
          {([["en", "English"], ["mr", "मराठी"], ["both", "Both"]] as [Lang, string][]).map(([v, l]) => (
            <button key={v} type="button" role="radio" aria-checked={lang === v} onClick={() => setLang(v)}
                    className={`rounded px-3 py-1 text-sm ${lang === v ? "bg-ink text-white" : "text-slate-600 hover:bg-paper"}`}>{l}</button>
          ))}
        </div>
        {lang !== "en" && <span className="text-xs text-amber-800">The Marathi wording is a draft: have the hospital check it before use.</span>}
      </div>

      {lang !== "mr" && (
        <section className={lang === "both" ? "mb-10 break-after-page" : ""}>
          <PrintHeader hospital={hospital} title="Police intimation" />
          <p className="mb-4 text-right">Date: {formatDateTime(new Date().toISOString())}</p>
          <p>To,<br />The Station House Officer,<br />{m.policeStation ?? "____________________ Police Station"}</p>
          <p className="my-4"><b>Subject: Intimation of a medico-legal case (MLC no. {m.mlcNumber})</b></p>
          <p className="mb-3">Sir / Madam,</p>
          <p className="mb-3 leading-relaxed">
            This is to inform you that <b>{m.patientName}</b>, aged {m.age} years, {sexEn}{address ? `, resident of ${address}` : ""} (UHID {m.uhid}),
            was brought to this hospital on <b>{date}</b> at <b>{time}</b> by {byEn}, with an alleged history of <b>{typeEn}</b>
            {m.incidentPlace ? ` at ${m.incidentPlace}` : ""}{m.incidentAt ? ` on ${formatDateTime(m.incidentAt)}` : ""}.
          </p>
          <p className="mb-3 leading-relaxed">
            The case has been registered as medico-legal case no. <b>{m.mlcNumber}</b>.
            {m.outcome ? ` Present status: ${mlcOutcomeLabel[m.outcome].toLowerCase()}${m.outcomeNote ? ` (${m.outcomeNote})` : ""}.` : " The patient is under treatment in casualty."}
          </p>
          <p className="mb-3">Kindly take the necessary further action.</p>
          <Signature doctor={doctor} hospital={hospital?.name} label="Casualty medical officer" />
        </section>
      )}

      {lang !== "en" && (
        <section lang="mr">
          <PrintHeader hospital={hospital} title="पोलीस सूचना" />
          <p className="mb-4 text-right">दिनांक: {formatDateTime(new Date().toISOString())}</p>
          <p>प्रति,<br />मा. ठाणे अंमलदार / प्रभारी अधिकारी,<br />{m.policeStation ?? "____________________ पोलीस ठाणे"}</p>
          <p className="my-4"><b>विषय: वैद्यकीय-कायदेशीर प्रकरणाची (एमएलसी) सूचना (एमएलसी क्र. {m.mlcNumber})</b></p>
          <p className="mb-3">महोदय / महोदया,</p>
          <p className="mb-3 leading-relaxed">
            आपणास कळविण्यात येते की <b>{m.patientName}</b>, वय {m.age} वर्षे, {sexMr}{address ? `, राहणार ${address}` : ""} (UHID {m.uhid}),
            यांना दिनांक <b>{date}</b> रोजी <b>{time}</b> वाजता {byMr} यांनी <b>{typeMr}</b> झाल्याचे सांगून
            {m.incidentPlace ? ` (${m.incidentPlace})` : ""} या रुग्णालयात आणले.
          </p>
          <p className="mb-3 leading-relaxed">
            या रुग्णाची नोंद वैद्यकीय-कायदेशीर प्रकरण क्र. <b>{m.mlcNumber}</b> म्हणून करण्यात आली आहे.
            {m.outcome ? ` सध्याची स्थिती: ${mlcOutcomeMarathi[m.outcome]}${m.outcomeNote ? ` (${m.outcomeNote})` : ""}.` : " रुग्णावर अपघात विभागात उपचार सुरू आहेत."}
          </p>
          <p className="mb-3">कृपया पुढील आवश्यक कार्यवाही करावी.</p>
          <Signature doctor={doctor} hospital={hospital?.name} label="अपघात विभाग वैद्यकीय अधिकारी" />
        </section>
      )}
      <p className="mt-8 text-center text-xs text-slate-500">Demo document generated by MediCore HMS from synthetic data.</p>
    </div>
  );
}

function Signature({ doctor, hospital, label }: { doctor: string; hospital?: string; label: string }) {
  return (
    <div className="mt-14 flex justify-end">
      <div className="text-right">
        <p className="border-t border-slate-500 pt-1 font-semibold">{doctor}</p>
        <p className="text-sm">{label}</p>
        {hospital && <p className="text-sm">{hospital}</p>}
      </div>
    </div>
  );
}
