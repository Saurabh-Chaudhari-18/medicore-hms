export type Role = "ADMIN" | "RECEPTIONIST" | "DOCTOR" | "CASHIER" | "NURSE" | "LAB_TECH" | "PHARMACIST";

export interface Me {
  userId: string;
  fullName: string;
  email: string;
  role: Role;
  hospitalId: string;
  hospitalCode: string;
  hospitalName: string;
  /** Set after the admin resets the password: the app only opens My account until a new one is chosen. */
  mustChangePassword?: boolean;
}

export class ApiError extends Error {
  constructor(
    public status: number,
    message: string,
    public fields?: Record<string, string>,
    public body?: Record<string, unknown>,
  ) {
    super(message);
  }
}

/**
 * Calls the backend through the web app's own /api route. The session lives in an
 * HttpOnly cookie that the browser sends automatically; this code never sees the token.
 */
export async function api<T>(path: string, init: RequestInit = {}): Promise<T> {
  const res = await fetch(`/api${path}`, {
    ...init,
    credentials: "same-origin",
    headers: { "Content-Type": "application/json", ...(init.headers || {}) },
  });
  if (res.status === 204) {
    return undefined as T;
  }
  const body = await res.json().catch(() => ({}));
  if (!res.ok) {
    const fallback = res.status === 403 ? "You don't have permission to do this" : "Something went wrong";
    throw new ApiError(res.status, body.message || fallback, body.fields, body);
  }
  return body as T;
}

export const roleLabel: Record<Role, string> = {
  ADMIN: "Hospital admin",
  RECEPTIONIST: "Receptionist",
  DOCTOR: "Doctor",
  CASHIER: "Cashier",
  NURSE: "Nurse",
  LAB_TECH: "Lab technician",
  PHARMACIST: "Pharmacist",
};
