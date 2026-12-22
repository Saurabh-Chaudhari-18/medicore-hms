// Shapes of the backend's JSON answers. Money arrives as numbers with two decimals.

export type Gender = "MALE" | "FEMALE" | "OTHER";
export type AppointmentStatus = "BOOKED" | "WAITING" | "IN_CONSULTATION" | "COMPLETED" | "CANCELLED";
export type VisitType = "NEW" | "FOLLOW_UP";
export type InvoiceStatus = "UNPAID" | "PARTIALLY_PAID" | "PAID";
export type DiscountStatus = "NONE" | "PENDING" | "APPROVED" | "REJECTED";
export type PaymentMode = "CASH" | "UPI" | "CARD";

export interface Hospital {
  id: string;
  code: string;
  name: string;
  city: string | null;
  address: string | null;
  phone: string | null;
}

export interface PatientSummary {
  id: string;
  uhid: string;
  fullName: string;
  gender: Gender;
  dateOfBirth: string;
  age: number;
  phone: string;
  city: string | null;
}

export interface PatientDetail {
  id: string;
  uhid: string;
  firstName: string;
  lastName: string;
  fullName: string;
  gender: Gender;
  dateOfBirth: string;
  age: number;
  phone: string;
  email: string | null;
  address: string | null;
  city: string | null;
  bloodGroup: string | null;
  emergencyContactName: string | null;
  emergencyContactPhone: string | null;
  allergies: string | null;
  medicalHistory: string | null;
  createdAt: string;
}

export interface PatientForm {
  firstName: string;
  lastName: string;
  gender: Gender | "";
  dateOfBirth: string;
  phone: string;
  email: string;
  address: string;
  city: string;
  bloodGroup: string;
  emergencyContactName: string;
  emergencyContactPhone: string;
  allergies: string;
  medicalHistory: string;
}

export interface Department {
  id: string;
  name: string;
}

export interface Doctor {
  id: string;
  userId: string;
  fullName: string;
  departmentId: string;
  departmentName: string;
  qualification: string | null;
  registrationNumber: string | null;
  feeNew: number;
  feeFollowUp: number;
  opdDays: string | null;
  opdTimings: string | null;
  active: boolean;
}

export interface ServiceItem {
  id: string;
  name: string;
  price: number;
  active: boolean;
}

export interface Staff {
  id: string;
  fullName: string;
  email: string;
  role: "ADMIN" | "RECEPTIONIST" | "DOCTOR" | "CASHIER";
  active: boolean;
  createdAt: string;
}

export interface Appointment {
  id: string;
  patientId: string;
  patientName: string;
  uhid: string;
  patientPhone: string;
  patientAge: number;
  patientGender: Gender | null;
  doctorId: string;
  doctorName: string;
  departmentName: string;
  date: string;
  time: string | null;
  walkIn: boolean;
  visitType: VisitType;
  status: AppointmentStatus;
  tokenNumber: number | null;
  checkedInAt: string | null;
  cancelReason: string | null;
  notes: string | null;
  consultationId: string | null;
  consultationStatus: "DRAFT" | "FINALIZED" | null;
  invoiceId: string | null;
  invoiceNumber: string | null;
  invoiceStatus: InvoiceStatus | null;
}

export interface Medicine {
  id: string;
  name: string;
  form: string;
  strength: string | null;
  displayName: string;
}

export interface PrescriptionItem {
  medicineId: string | null;
  medicineName: string;
  dose: string | null;
  frequency: string | null;
  duration: string | null;
  instructions: string | null;
}

export interface Consultation {
  id: string;
  appointmentId: string;
  status: "DRAFT" | "FINALIZED";
  visitDate: string;
  tokenNumber: number | null;
  patient: {
    id: string;
    uhid: string;
    fullName: string;
    age: number;
    gender: Gender;
    phone: string;
    bloodGroup: string | null;
    allergies: string | null;
    medicalHistory: string | null;
  };
  doctor: {
    id: string;
    fullName: string;
    qualification: string | null;
    registrationNumber: string | null;
    departmentName: string;
  };
  symptoms: string | null;
  temperatureC: number | null;
  pulse: number | null;
  bpSystolic: number | null;
  bpDiastolic: number | null;
  respiratoryRate: number | null;
  spo2: number | null;
  weightKg: number | null;
  heightCm: number | null;
  clinicalNotes: string | null;
  diagnosis: string | null;
  treatmentPlan: string | null;
  followUpDate: string | null;
  labTests: string[];
  prescription: PrescriptionItem[];
  amendmentCount: number;
  finalizedAt: string | null;
  updatedAt: string | null;
  canEdit: boolean;
}

export interface Amendment {
  id: string;
  amendedByName: string;
  reason: string;
  createdAt: string;
  previous: Partial<Consultation>;
}

export interface ConsultationSummary {
  id: string;
  visitDate: string | null;
  doctorName: string;
  diagnosis: string | null;
  finalizedAt: string | null;
}

export interface InvoiceLine {
  id: string;
  lineType: "CONSULTATION" | "SERVICE";
  description: string;
  quantity: number;
  unitPrice: number;
  amount: number;
}

export interface Payment {
  id: string;
  receiptNumber: string;
  amount: number;
  mode: PaymentMode;
  reference: string | null;
  receivedAt: string;
  receivedByName: string;
}

export interface Invoice {
  id: string;
  invoiceNumber: string;
  status: InvoiceStatus;
  createdAt: string;
  appointmentId: string;
  visitDate: string;
  visitType: VisitType;
  doctorName: string;
  patientId: string;
  patientName: string;
  uhid: string;
  patientPhone: string;
  lines: InvoiceLine[];
  subtotal: number;
  discountAmount: number;
  discountStatus: DiscountStatus;
  discountReason: string | null;
  total: number;
  paid: number;
  balance: number;
  payments: Payment[];
}

export interface InvoiceSummary {
  id: string;
  invoiceNumber: string;
  patientName: string;
  uhid: string;
  total: number;
  paid: number;
  balance: number;
  status: InvoiceStatus;
  discountStatus: DiscountStatus;
  discountAmount: number;
  discountReason: string | null;
  createdAt: string;
}

export interface TodaySummary {
  date: string;
  registrations: number;
  appointments: number;
  waiting: number;
  inConsultation: number;
  completed: number;
  cancelled: number;
  consultationsFinalized: number;
  invoicesRaised: number;
  collections: number;
  collectionsByMode: Record<PaymentMode, number>;
  outstanding: number;
  pendingDiscounts: number;
}
