// Labels and small helpers for claims, payers, GST and the cash desk.
import type { ClaimAction, ClaimStatus, PayerType } from "./types";

export const payerLabel: Record<PayerType, string> = {
  SELF: "Self pay",
  PMJAY: "Ayushman Bharat (PM-JAY)",
  MJPJAY: "MJPJAY (Maharashtra)",
  INSURANCE: "Private insurance / TPA",
  CORPORATE: "Corporate",
};

/** Short names for tables and badges. */
export const payerShort: Record<PayerType, string> = {
  SELF: "Self pay", PMJAY: "PM-JAY", MJPJAY: "MJPJAY", INSURANCE: "Insurance", CORPORATE: "Corporate",
};

export const payerTypes: PayerType[] = ["SELF", "PMJAY", "MJPJAY", "INSURANCE", "CORPORATE"];

export function isScheme(t: PayerType | null | undefined): boolean {
  return t === "PMJAY" || t === "MJPJAY";
}

export const claimStatusLabel: Record<ClaimStatus, string> = {
  DRAFT: "Draft",
  PREAUTH_SUBMITTED: "Pre-auth submitted",
  PREAUTH_APPROVED: "Pre-auth approved",
  PREAUTH_REJECTED: "Pre-auth rejected",
  CLAIM_SUBMITTED: "Claim submitted",
  APPROVED: "Approved",
  PAID: "Paid",
  REJECTED: "Rejected",
};

/** Badge colour keys that ui.tsx's Badge already knows. */
export const claimBadge: Record<ClaimStatus, string> = {
  DRAFT: "BOOKED",
  PREAUTH_SUBMITTED: "WAITING",
  PREAUTH_APPROVED: "IN_CONSULTATION",
  PREAUTH_REJECTED: "REJECTED",
  CLAIM_SUBMITTED: "WAITING",
  APPROVED: "IN_CONSULTATION",
  PAID: "PAID",
  REJECTED: "REJECTED",
};

export const claimActionLabel: Record<ClaimAction, string> = {
  SUBMIT_PREAUTH: "Record pre-auth sent",
  APPROVE_PREAUTH: "Record pre-auth approved",
  REJECT_PREAUTH: "Record pre-auth rejected",
  RESUBMIT_PREAUTH: "Record pre-auth sent again",
  SUBMIT_CLAIM: "Record claim submitted",
  APPROVE_CLAIM: "Record claim approved",
  REJECT_CLAIM: "Record claim rejected",
  RECORD_PAYMENT: "Record payment received",
};

export const ipdPaymentKindLabel: Record<string, string> = {
  DEPOSIT: "Deposit", PAYMENT: "Payment", REFUND: "Refund", INSURER: "From payer",
};

export const cashKindLabel: Record<string, string> = {
  OPD_PAYMENT: "OPD bill",
  IPD_DEPOSIT: "IPD deposit",
  IPD_PAYMENT: "IPD payment",
  IPD_REFUND: "IPD refund",
  PHARMACY_SALE: "Pharmacy sale",
};

export const streamLabel: Record<string, string> = { OPD: "OPD bills", IPD: "Inpatients", PHARMACY: "Pharmacy counter" };

/** "₹12,450.50" with Indian grouping, or a dash. */
export function money(value: number | string | null | undefined): string {
  if (value === null || value === undefined || value === "") return "—";
  return new Intl.NumberFormat("en-IN", { style: "currency", currency: "INR", minimumFractionDigits: 2 }).format(Number(value));
}

/** An instant as DD-MM-YYYY in India time. */
export function dateIST(instant: string | null | undefined): string {
  if (!instant) return "—";
  const [y, m, d] = new Date(instant).toLocaleDateString("en-CA", { timeZone: "Asia/Kolkata" }).split("-");
  return `${d}-${m}-${y}`;
}
