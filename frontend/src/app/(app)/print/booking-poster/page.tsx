"use client";

import { useEffect, useState } from "react";
import { BookingQr, bookingUrl } from "@/components/BookingQr";
import { PrintActions } from "@/components/PrintHeader";
import { api } from "@/lib/api";
import { useSession } from "@/lib/session";
import type { Hospital } from "@/lib/types";

/** An A4 poster for the reception counter and the waiting area: scan, pick a doctor, come at your time. */
export default function BookingPoster() {
  const me = useSession();
  const [hospital, setHospital] = useState<Hospital | null>(null);
  const [url, setUrl] = useState("");
  useEffect(() => {
    setUrl(bookingUrl(me.hospitalCode));
    api<Hospital>("/hospital").then(setHospital).catch(() => undefined);
  }, [me.hospitalCode]);

  const steps = [
    { en: "Scan the code with your phone camera", mr: "फोनच्या कॅमेऱ्याने कोड स्कॅन करा" },
    { en: "Choose the doctor, day and time", mr: "डॉक्टर, दिवस आणि वेळ निवडा" },
    { en: "Show your booking number at reception", mr: "रिसेप्शनवर बुकिंग क्रमांक दाखवा" },
  ];

  return (
    <div className="mx-auto max-w-[210mm] bg-white p-8 print:p-0">
      <PrintActions backHref="/settings/online-booking" backLabel="Back" />
      <div className="flex min-h-[260mm] flex-col border-[3px] border-ink p-10 text-center text-ink print:min-h-[277mm]">
        <p className="text-2xl font-bold">{hospital?.name ?? me.hospitalName}</p>
        {hospital?.address && <p className="mt-1 text-base">{hospital.address}</p>}

        <h1 className="mt-10 text-[44px] font-bold leading-tight">ओपीडी अपॉइंटमेंट मोबाईलवरून बुक करा</h1>
        <p className="mt-2 text-2xl">Book your OPD appointment on your phone</p>

        <div className="mx-auto mt-10 w-[95mm] rounded-xl border-2 border-rule p-3">
          <BookingQr url={url} className="w-full" />
        </div>
        <p className="mt-3 break-all text-lg font-medium">{url}</p>

        <ol className="mx-auto mt-10 grid max-w-[170mm] grid-cols-3 gap-6 text-left">
          {steps.map((s, i) => (
            <li key={s.en}>
              <span className="flex h-10 w-10 items-center justify-center rounded-full bg-marigold-400 text-xl font-bold">{i + 1}</span>
              <p className="mt-2 text-lg font-semibold leading-snug">{s.mr}</p>
              <p className="mt-1 text-base leading-snug text-slate-600">{s.en}</p>
            </li>
          ))}
        </ol>

        <p className="mt-auto pt-10 text-lg">
          फी हॉस्पिटलमध्ये भरावी · Pay the fee at the hospital
          {hospital?.phone && <><br />आपत्कालीन / Emergency: <span className="font-bold">{hospital.phone}</span></>}
        </p>
      </div>
    </div>
  );
}
