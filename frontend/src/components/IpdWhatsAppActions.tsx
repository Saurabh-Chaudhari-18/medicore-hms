"use client";

import { WhatsAppButton } from "@/components/WhatsAppButton";
import type { AdmissionDetail } from "@/lib/types";

/** On an admission: the bill amount for the billing desk, and the discharge advice once the patient has gone home. */
export function IpdWhatsAppActions({ admission }: { admission: AdmissionDetail }) {
  const s = admission.admission;
  return (
    <>
      {admission.canSeeBill && <WhatsAppButton type="IPD_BILL" refId={s.id} patientId={s.patientId} label="Send bill amount" />}
      {admission.discharge && <WhatsAppButton type="DISCHARGE" refId={s.id} patientId={s.patientId} label="Send discharge advice" />}
    </>
  );
}
