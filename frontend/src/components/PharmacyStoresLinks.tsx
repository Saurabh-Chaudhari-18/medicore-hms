import { ShieldAlert, ShoppingBag } from "lucide-react";
import Link from "next/link";

/** Links from the pharmacy screen to the counter sale and the controlled-drug registers (stores module). */
export function PharmacyStoresLinks({ pharmacist }: { pharmacist: boolean }) {
  return (
    <>
      {pharmacist && <Link href="/pharmacy/counter" className="btn-secondary"><ShoppingBag className="h-4 w-4" aria-hidden />Counter sale</Link>}
      <Link href="/pharmacy/controlled" className="btn-secondary"><ShieldAlert className="h-4 w-4" aria-hidden />Controlled drugs</Link>
    </>
  );
}
