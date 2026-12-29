import { TriangleAlert } from "lucide-react";
import { sexNotice } from "@/lib/radiology";

/** The PC&PNDT notice on every obstetric ultrasound screen: the sex of the foetus is never told. */
export function SexNotice({ className = "" }: { className?: string }) {
  return (
    <div role="note" className={`notice-strip ${className}`}>
      <TriangleAlert className="mt-0.5 h-4 w-4 shrink-0 text-amber-700" aria-hidden />
      <span>
        <span className="font-semibold">{sexNotice.en}</span>
        <span className="mt-0.5 block" lang="mr">{sexNotice.mr}</span>
      </span>
    </div>
  );
}
