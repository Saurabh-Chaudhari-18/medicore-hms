"use client";

import { createContext, useContext } from "react";
import type { Me } from "./api";

export const SessionContext = createContext<Me | null>(null);

export function useSession(): Me {
  const me = useContext(SessionContext);
  if (!me) {
    throw new Error("useSession must be used inside the signed-in app layout");
  }
  return me;
}
