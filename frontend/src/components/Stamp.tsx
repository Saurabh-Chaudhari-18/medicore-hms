"use client";

import type { ReactNode } from "react";
import { Seal } from "@/components/ui";
import { useTheme } from "@/lib/theme";

/** In "Register and seal", a signed or received record carries the signer's seal beside its note.
 *  In the classic design it shows `classic` instead (usually the existing status chip), so that design is unchanged. */
export function Stamp({ name, note, classic = null, title }: { name: string | null | undefined; note?: ReactNode; classic?: ReactNode; title?: string }) {
  const theme = useTheme();
  if (theme !== "register") return <>{classic}</>;
  return (
    <span className="inline-flex items-center gap-2 align-middle">
      <Seal name={name} title={title} size={32} />
      {note && <span className="text-xs leading-tight text-slate-600">{note}</span>}
    </span>
  );
}
