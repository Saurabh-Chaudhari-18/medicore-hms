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
  gstin?: string | null;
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
  /** Every counter together (OPD, inpatient, pharmacy); scheme and insurer money is not included. */
  ipdCollections: number;
  pharmacyCollections: number;
  allCollections: number;
  allCollectionsByMode: Record<PaymentMode, number>;
}

export interface ReportTotals {
  visits: number;
  newPatients: number;
  revenue: number;
  averageBill: number;
  consultations: number;
  averageWaitMinutes: number | null;
}

export interface ReportOverview {
  from: string;
  to: string;
  days: number;
  totals: ReportTotals;
  previous: ReportTotals;
  daily: { date: string; visits: number; newPatients: number; revenue: number }[];
  paymentModes: { mode: PaymentMode; amount: number }[];
  doctors: { doctorId: string; doctorName: string; departmentName: string; visits: number; revenue: number }[];
  topDiagnoses: { diagnosis: string; count: number }[];
  streams: { stream: "OPD" | "IPD" | "PHARMACY"; amount: number }[];
}

export interface TimelineEntry {
  appointmentId: string;
  date: string;
  time: string | null;
  walkIn: boolean;
  visitType: VisitType;
  status: AppointmentStatus;
  tokenNumber: number | null;
  doctorName: string;
  departmentName: string;
  cancelReason: string | null;
  clinical: {
    consultationId: string;
    status: "DRAFT" | "FINALIZED";
    symptoms: string | null;
    diagnosis: string | null;
    treatmentPlan: string | null;
    temperatureC: number | null;
    pulse: number | null;
    bpSystolic: number | null;
    bpDiastolic: number | null;
    spo2: number | null;
    weightKg: number | null;
    labTests: string[];
    prescription: { medicineName: string; dose: string | null; frequency: string | null; duration: string | null; instructions: string | null }[];
    followUpDate: string | null;
    amendmentCount: number;
    finalizedAt: string | null;
  } | null;
  billing: {
    invoiceId: string;
    invoiceNumber: string;
    total: number;
    paid: number;
    balance: number;
    status: InvoiceStatus;
  } | null;
}

export interface QueueBoard {
  hospitalName: string;
  date: string;
  doctors: {
    doctorId: string;
    doctorName: string;
    departmentName: string;
    nowServing: number | null;
    next: number[];
    waiting: number;
    seen: number;
  }[];
}

// ---------------------------------------------------------------- IPD

export type BedStatus = "FREE" | "OCCUPIED" | "CLEANING" | "BLOCKED";
export type WardType = "GENERAL" | "SEMI_PRIVATE" | "PRIVATE" | "ICU";

export interface BedTile {
  bedId: string;
  code: string;
  status: BedStatus;
  admissionId: string | null;
  admissionNumber: string | null;
  patientId: string | null;
  patientName: string | null;
  uhid: string | null;
  age: number | null;
  gender: Gender | null;
  doctorName: string | null;
  admittedAt: string | null;
  daysAdmitted: number | null;
}

export interface WardBoard {
  wardId: string;
  name: string;
  wardType: WardType;
  dailyRate: number;
  floor: string | null;
  beds: BedTile[];
}

export interface BedBoard {
  totalBeds: number;
  occupied: number;
  free: number;
  cleaning: number;
  blocked: number;
  admittedToday: number;
  dischargedToday: number;
  wards: WardBoard[];
}

export interface AdmissionSummary {
  id: string;
  admissionNumber: string;
  status: "ADMITTED" | "DISCHARGED";
  patientId: string;
  patientName: string;
  uhid: string;
  age: number;
  gender: Gender;
  doctorName: string;
  departmentName: string;
  bedCode: string;
  wardName: string;
  admittedAt: string;
  dischargedAt: string | null;
  reason: string;
  days: number;
}

export interface IpdStay { bedCode: string; wardName: string; dailyRate: number; fromAt: string; toAt: string | null; days: number; amount: number }
export interface IpdNote {
  id: string; kind: "DOCTOR_ROUND" | "NURSING"; authorName: string; note: string | null;
  temperatureC: number | null; pulse: number | null; bpSystolic: number | null; bpDiastolic: number | null; spo2: number | null;
  createdAt: string;
}
export interface IpdCharge { id: string; category: string; description: string; quantity: number; unitPrice: number; amount: number; createdAt: string }
export interface IpdPayment { id: string; receiptNumber: string; kind: "DEPOSIT" | "PAYMENT" | "REFUND" | "INSURER"; amount: number; mode: PaymentMode | "BANK"; reference: string | null; receivedByName: string; receivedAt: string }
export interface IpdBill {
  stays: IpdStay[]; charges: IpdCharge[]; payments: IpdPayment[]; bedTotal: number;
  byCategory: Record<string, number>; total: number; paid: number; balance: number;
  /** How the total splits between the scheme or insurer and the patient. paid and balance are the patient's. */
  payer?: PayerShare;
}

export interface AdmissionDetail {
  admission: AdmissionSummary;
  bedId: string;
  doctorId: string;
  doctorQualification: string | null;
  doctorRegistration: string | null;
  provisionalDiagnosis: string | null;
  attendantName: string | null;
  attendantPhone: string | null;
  patientPhone: string;
  allergies: string | null;
  bloodGroup: string | null;
  stays: IpdStay[];
  notes: IpdNote[];
  bill: IpdBill | null;
  discharge: {
    finalDiagnosis: string; courseInHospital: string; dischargeAdvice: string; conditionAtDischarge: string;
    followUpDate: string | null; dischargedByName: string | null;
  } | null;
  canSeeNotes: boolean;
  canSeeBill: boolean;
}

// ---------------------------------------------------------------- Lab

export interface LabParameter { id: string; name: string; unit: string | null; refLow: number | null; refHigh: number | null; refText: string | null; refRange: string | null }
export interface LabTest { id: string; code: string; name: string; sampleType: string; price: number; turnaroundHours: number; parameters: LabParameter[] }
export type LabStatus = "ORDERED" | "COLLECTED" | "COMPLETED" | "CANCELLED";
export type LabFlag = "LOW" | "HIGH" | "NORMAL" | "ABNORMAL";

export interface LabOrderSummary {
  id: string; orderNumber: string; status: LabStatus; priority: "ROUTINE" | "URGENT";
  patientId: string; patientName: string; uhid: string; age: number; gender: Gender;
  doctorName: string | null; source: "OPD" | "IPD"; bedCode: string | null;
  orderedAt: string; collectedAt: string | null; completedAt: string | null; tests: string[]; abnormalCount: number;
}

export interface LabResult { parameterId: string | null; name: string; value: string; unit: string | null; refRange: string | null; flag: LabFlag }
export interface LabItem { id: string; testId: string | null; testName: string; price: number; remarks: string | null; parameters: LabParameter[]; results: LabResult[] }
export interface LabOrderDetail {
  order: LabOrderSummary; consultationId: string | null; admissionId: string | null;
  collectedByName: string | null; completedByName: string | null; items: LabItem[];
}

// ---------------------------------------------------------------- Pharmacy

export interface StockBatch { id: string; batchNumber: string; expiryDate: string; quantity: number; mrp: number; supplier: string | null; expiringSoon: boolean; expired: boolean }
export interface StockItem {
  medicineId: string; name: string; form: string; mrp: number; reorderLevel: number; onHand: number;
  nearestExpiry: string | null; low: boolean; out: boolean; expiringSoon: boolean; batches: StockBatch[];
}
export interface PharmacyAlerts {
  lowStock: number; outOfStock: number; expiringSoon: number; prescriptionsWaiting: number;
  lowItems: StockItem[]; expiring: { medicineId: string; name: string; batchNumber: string; expiryDate: string; quantity: number }[];
}
export interface PrescriptionQueueEntry {
  consultationId: string; patientId: string; patientName: string; uhid: string; age: number; gender: Gender;
  doctorName: string; finalizedAt: string; itemCount: number; saleId: string | null; saleNumber: string | null;
}
export interface DispenseProposal {
  consultationId: string; patientId: string; patientName: string; uhid: string; doctorName: string; allergies: string | null;
  existingSaleId: string | null;
  lines: { prescribed: string; dose: string | null; frequency: string | null; duration: string | null; instructions: string | null;
    medicineId: string | null; medicineName: string | null; suggestedQuantity: number | null; available: number; unitPrice: number | null }[];
}
export interface PharmacySale {
  id: string; saleNumber: string; createdAt: string; patientId: string | null; patientName: string | null; uhid: string | null;
  doctorName: string | null; consultationId: string | null; admissionId: string | null; chargedToAdmission: boolean;
  paymentMode: PaymentMode | null; paymentReference: string | null; total: number; createdByName: string | null;
  lines: { medicineName: string; batchNumber: string; expiryDate: string; quantity: number; unitPrice: number; amount: number;
    hsnCode?: string | null; gstRate?: number | null; taxableValue?: number | null; cgst?: number | null; sgst?: number | null }[];
  taxableValue?: number | null; cgst?: number | null; sgst?: number | null;
}

// ---------------------------------------------------------------- Money (claims, GST, day-end cash, exports)

export type PayerType = "SELF" | "PMJAY" | "MJPJAY" | "INSURANCE" | "CORPORATE";
export type ClaimStatus = "DRAFT" | "PREAUTH_SUBMITTED" | "PREAUTH_APPROVED" | "PREAUTH_REJECTED" | "CLAIM_SUBMITTED" | "APPROVED" | "PAID" | "REJECTED";
export type ClaimAction = "SUBMIT_PREAUTH" | "APPROVE_PREAUTH" | "REJECT_PREAUTH" | "RESUBMIT_PREAUTH" | "SUBMIT_CLAIM" | "APPROVE_CLAIM" | "REJECT_CLAIM" | "RECORD_PAYMENT";

export interface PayerShare {
  payerType: PayerType; payerLabel: string; payerName: string | null; claimId: string | null; claimNumber: string | null;
  claimStatus: ClaimStatus | null; basis: "NONE" | "ESTIMATE" | "PREAUTH" | "APPROVED" | "PAID"; amountFinal: boolean;
  expected: number; covered: number; notRecoverable: number; patientShare: number; payerPaid: number; payerBalance: number; shortPaid: number;
}

export interface AdmissionPayer {
  admissionId: string; payerType: PayerType; payerLabel: string; cardNumber: string | null; insurerName: string | null;
  tpaName: string | null; contactName: string | null; contactPhone: string | null; notes: string | null;
  updatedByName: string | null; updatedAt: string | null;
  claim: { id: string; claimNumber: string; status: ClaimStatus } | null; canEdit: boolean;
}

export interface SchemePackage {
  id: string; scheme: Exclude<PayerType, "SELF">; schemeLabel: string; code: string; name: string; speciality: string | null;
  amount: number; sample: boolean; active: boolean;
}

export interface ClaimRow {
  id: string; claimNumber: string; admissionId: string; admissionNumber: string; admissionStatus: "ADMITTED" | "DISCHARGED";
  patientId: string; patientName: string; uhid: string; payerType: PayerType; payerLabel: string; payerName: string | null;
  cardNumber: string | null; status: ClaimStatus; claimedAmount: number; preauthAmount: number | null; approvedAmount: number | null;
  paidAmount: number | null; expectedAmount: number; admittedAt: string; dischargedAt: string | null; submittedAt: string | null;
  ageDays: number | null; documentsReceived: number; documentsTotal: number; packages: string | null; updatedAt: string;
}

export interface ClaimBoard {
  totals: { count: number; draft: number; pendingCount: number; pendingAmount: number; approvedCount: number; approvedAmount: number;
    paidCount: number; paidAmount: number; rejectedCount: number; over30: number };
  claims: ClaimRow[];
}

export interface ClaimDetail {
  claim: ClaimRow; preauthReference: string | null; deductionAmount: number | null; deductionReason: string | null;
  paidOn: string | null; paymentReference: string | null; paymentReceipt: string | null; rejectionReason: string | null;
  preauthSubmittedAt: string | null; claimSubmittedAt: string | null; doctorName: string; diagnosis: string | null;
  payer: AdmissionPayer; packages: { id: string; packageId: string | null; code: string; name: string; amount: number }[];
  packageTotal: number;
  events: { id: string; fromStatus: ClaimStatus | null; toStatus: ClaimStatus; amount: number | null; note: string | null; byName: string | null; at: string }[];
  documents: { key: string; label: string; received: boolean; updatedByName: string | null; updatedAt: string | null }[];
  billTotal: number; share: PayerShare | null; actions: ClaimAction[]; packagesEditable: boolean; amountEditable: boolean;
}

export interface ClaimsSummary {
  draft: number; pendingCount: number; pendingAmount: number; approvedCount: number; approvedAmount: number;
  paidThisMonthCount: number; paidThisMonth: number; over30: number; oldestDays: number | null;
  byPayer: { payerType: PayerType; label: string; open: number; outstanding: number }[];
}

export interface MedicineTaxRate { medicineId: string; name: string; form: string; hsnCode: string | null; gstRate: number; sample: boolean }

export interface CashEntry {
  stream: "OPD" | "IPD" | "PHARMACY"; kind: string; number: string; patientName: string | null; uhid: string | null;
  mode: "CASH" | "UPI" | "CARD"; reference: string | null; amount: number; at: string;
}
export interface CashClose {
  id: string; status: "CLOSED" | "REOPENED"; openingFloat: number; cashIn: number; cashOut: number; upiTotal: number; cardTotal: number;
  expectedCash: number; countedCash: number; difference: number; differenceReason: string | null; entries: number;
  closedByName: string | null; closedAt: string; reopenedByName: string | null; reopenedAt: string | null; reopenReason: string | null;
}
export interface CashDayReport {
  date: string; userId: string; userName: string; role: string;
  streams: { stream: "OPD" | "IPD" | "PHARMACY"; cash: number; upi: number; card: number; total: number }[];
  cashIn: number; cashOut: number; netCash: number; upiTotal: number; cardTotal: number; netTotal: number;
  entries: CashEntry[]; closed: CashClose | null; history: CashClose[]; canClose: boolean; canReopen: boolean;
}
export interface CashStaffDay {
  userId: string; name: string; role: string; entries: number; cash: number; upi: number; card: number; total: number;
  status: "OPEN" | "CLOSED" | "REOPENED"; difference: number | null; closeId: string | null;
}

// ---------------------------------------------------------------- Patients: language, WhatsApp, follow-ups (patients agent)

export type PatientLanguage = "mr" | "en";

// Declaration merging: these add the patient's language and WhatsApp agreement to the interfaces above.
export interface PatientDetail {
  preferredLanguage: PatientLanguage;
  whatsappConsent: boolean;
  whatsappConsentAt: string | null;
}
export interface PatientForm {
  preferredLanguage: PatientLanguage;
  whatsappConsent: boolean;
}

export type MessageType =
  | "APPOINTMENT_CONFIRMATION" | "APPOINTMENT_REMINDER" | "PRESCRIPTION" | "LAB_REPORT_READY" | "OPD_RECEIPT"
  | "IPD_BILL" | "DISCHARGE" | "FOLLOW_UP_REMINDER" | "DAILY_SUMMARY";

export interface PatientCommunication {
  patientId: string; preferredLanguage: PatientLanguage; whatsappConsent: boolean;
  whatsappConsentAt: string | null; whatsappConsentByName: string | null;
}
export interface WhatsAppConsent { patientId: string; allowed: boolean; reason: string | null; language: PatientLanguage }
export interface WhatsAppPreview {
  type: MessageType; label: string; refId: string; patientId: string | null; patientName: string; phone: string;
  language: PatientLanguage; text: string | null; allowed: boolean; reason: string | null; lastSentAt: string | null;
}
export interface WhatsAppSendResult { messageId: string; url: string; phone: string; language: PatientLanguage; text: string }
export interface WhatsAppLogEntry {
  id: string; type: MessageType; label: string; referenceId: string | null; patientId: string | null; patientName: string | null;
  phone: string; language: PatientLanguage;
  sentByName: string | null; sentAt: string; body: string | null;
}
export interface MessageTemplate {
  type: MessageType; label: string; language: PatientLanguage; body: string; defaultBody: string; customised: boolean;
  placeholders: string[]; updatedByName: string | null; updatedAt: string | null;
}
export interface MessagingSettings { hospitalNameMr: string | null; ownerName: string | null; ownerPhone: string | null; ownerLanguage: PatientLanguage }

export interface PrescriptionDirection {
  medicineName: string; dose: string | null; frequency: string | null; duration: string | null; instructions: string | null;
  english: string; marathi: string; complete: boolean;
}
export interface PrescriptionDirections {
  consultationId: string; preferredLanguage: PatientLanguage; items: PrescriptionDirection[];
  followUpDate: string | null; followUpMarathi: string | null;
}

export type DeskOutcome = "CONTACTED" | "BOOKED" | "NOT_REACHABLE" | "COLLECTED";
export type DeskItemType = "FOLLOW_UP" | "APPOINTMENT" | "ONLINE_BOOKING" | "LAB_REPORT";
export interface DeskItem {
  itemType: DeskItemType; refId: string; patientId: string | null; patientName: string; uhid: string | null; phone: string;
  language: PatientLanguage; date: string; time: string | null; doctorName: string | null; detail: string | null;
  source: string; overdueDays: number; messageType: MessageType; whatsappAllowed: boolean; whatsappReason: string | null;
  lastMessageAt: string | null; outcome: DeskOutcome | null; outcomeNote: string | null; outcomeByName: string | null;
  outcomeAt: string | null;
}
export interface FollowUpDesk {
  today: string; tomorrow: string; followUps: DeskItem[]; appointments: DeskItem[]; onlineBookings: DeskItem[]; labReports: DeskItem[];
}

export interface DailySummary {
  date: string; hospitalName: string;
  opdVisits: number; opdCompleted: number; opdWaiting: number; newPatients: number;
  admissions: number; discharges: number; inpatients: number;
  collections: { desk: string; amount: number }[]; collectionsTotal: number;
  opdOutstanding: number; opdUnpaidBills: number; ipdRunningBalance: number; ipdUnsettledCount: number; ipdUnsettledAmount: number;
  bedsTotal: number; bedsOccupied: number; occupancyPercent: number;
  labPending: number; labUrgentPending: number; lowStock: number; outOfStock: number; expiringSoon: number;
  ownerConfigured: boolean; ownerName: string | null; ownerPhoneMasked: string | null; ownerLanguage: PatientLanguage;
  message: string; lastSentAt: string | null;
}

// ---------------------------------------------------------------- Clinical: operation theatre

export type SurgeryStatus = "SCHEDULED" | "IN_THEATRE" | "COMPLETED" | "CANCELLED";
export interface OtRoom { id: string; name: string; description: string | null; active: boolean }
export interface OtProcedure { id: string; name: string; speciality: string; typicalMinutes: number; defaultCharge: number; active: boolean }
export interface SurgerySummary {
  id: string; surgeryNumber: string; status: SurgeryStatus; priority: "ELECTIVE" | "EMERGENCY";
  scheduledDate: string; startTime: string; endTime: string; expectedMinutes: number; otRoomId: string; otRoomName: string;
  patientId: string; patientName: string; uhid: string; age: number; gender: Gender; admissionId: string | null; bedCode: string | null;
  procedureId: string; procedureName: string; plannedProcedure: string; surgeonId: string; surgeonName: string;
  assistantName: string | null; anaesthetistName: string | null; anaesthesiaType: string; consentRecorded: boolean;
  checklistDone: number; chargeAmount: number; startedAt: string | null; completedAt: string | null; cancelReason: string | null;
}
export interface OtSchedule {
  date: string; scheduled: number; inTheatre: number; completed: number; cancelled: number;
  rooms: { room: OtRoom; surgeries: SurgerySummary[] }[];
}
export interface ChecklistItem { key: string; label: string; options: string[] }
export interface ChecklistPhase {
  phase: "SIGN_IN" | "TIME_OUT" | "SIGN_OUT"; title: string; items: ChecklistItem[]; answers: Record<string, string>;
  remarks: string | null; completedByName: string | null; completedAt: string | null;
}
export interface OperationNote {
  status: "DRAFT" | "SIGNED"; procedureDone: string | null; incision: string | null; findings: string | null; steps: string | null;
  implants: string | null; bloodLossMl: number | null; drains: string | null; specimens: string | null; complications: string | null;
  postOpInstructions: string | null; writtenByName: string | null; signedByName: string | null; signedAt: string | null;
  amendmentCount: number; updatedAt: string;
}
export interface SurgeryDetail {
  surgery: SurgerySummary; preOpDiagnosis: string | null; allergies: string | null; bloodGroup: string | null;
  surgeonQualification: string | null; surgeonRegistration: string | null;
  consent: { givenBy: string; relationship: string; consentAt: string; witness: string; recordedByName: string | null } | null;
  checklist: ChecklistPhase[]; note: OperationNote | null; chargePosted: boolean; chargePostedAt: string | null;
  completedByName: string | null; cancelledByName: string | null; canWriteNote: boolean;
}
export interface ClinicalAmendment { id: string; amendedByName: string; reason: string; createdAt: string; previous: Record<string, unknown> }

// ---------------------------------------------------------------- Clinical: maternity

export interface AncFlag { code: string; label: string; severe: boolean }
export interface AntenatalVisit {
  id: string; visitDate: string; gaDays: number; gaLabel: string; weightKg: number | null; bpSystolic: number | null;
  bpDiastolic: number | null; fundalHeightCm: number | null; fetalHeartRate: number | null; haemoglobin: number | null;
  urineAlbumin: string | null; urineSugar: string | null; oedema: boolean | null; presentation: string | null; notes: string | null;
  nextVisitDate: string | null; recordedByName: string | null; createdAt: string; amendmentCount: number; flags: AncFlag[];
}
export interface PregnancySummary {
  id: string; status: "ONGOING" | "DELIVERED" | "ENDED"; patientId: string; patientName: string; uhid: string; age: number;
  phone: string; lmp: string; eddByLmp: string; eddByUsg: string | null; edd: string; gaDays: number; gaLabel: string;
  obstetricScore: string; doctorName: string | null; highRisk: boolean; riskReasons: string[]; lastVisitDate: string | null;
  nextVisitDate: string | null; visitCount: number; deliveryId: string | null;
}
export interface PregnancyDetail {
  pregnancy: PregnancySummary; doctorId: string | null; gravida: number; para: number; abortions: number; living: number;
  bloodGroup: string | null; riskFactors: string | null; usgDate: string | null; endReason: string | null; allergies: string | null;
  visits: AntenatalVisit[];
}
export interface Newborn {
  id: string; birthOrder: number; registerNumber: string; sex: "MALE" | "FEMALE" | "AMBIGUOUS"; weightGrams: number;
  apgar1: number | null; apgar5: number | null; birthStatus: "LIVE" | "STILLBIRTH"; resuscitation: string; notes: string | null;
  babyPatientId: string | null; babyUhid: string | null;
}
export interface Delivery {
  id: string; admissionId: string; admissionNumber: string; patientId: string; motherName: string; uhid: string; motherAge: number;
  pregnancyId: string | null; surgeryId: string | null; surgeryNumber: string | null; labourOnset: string; labourOnsetAt: string | null;
  deliveredAt: string; mode: string; lscsIndication: string | null; gaWeeks: number | null; perineum: string | null; placenta: string | null;
  bloodLossMl: number | null; pph: boolean; complications: string | null; motherCondition: string | null; attendantDoctorId: string | null;
  attendantName: string; attendantType: string; fatherName: string | null; permanentAddress: string | null; religion: string | null;
  fatherEducation: string | null; motherEducation: string | null; fatherOccupation: string | null; motherOccupation: string | null;
  motherAgeAtMarriage: number | null; informantName: string | null; recordedByName: string | null; createdAt: string;
  amendmentCount: number; babies: Newborn[];
}
export interface BirthRow {
  newbornId: string; registerNumber: string; deliveredAt: string; sex: string; weightGrams: number; birthStatus: string; mode: string;
  motherName: string; motherUhid: string; fatherName: string | null; attendantName: string; deliveryId: string;
  babyPatientId: string | null; babyUhid: string | null;
}
export interface BirthReport {
  baby: Newborn; delivery: Delivery; hospitalName: string; hospitalAddress: string | null; motherAddress: string | null;
  motherCity: string | null; liveChildrenIncludingThis: number; gaWeeks: number | null;
}

// ---------------------------------------------------------------- Clinical: ICU chart

export interface IcuHour {
  hour: string; label: string; heartRate: number | null; bpSystolic: number | null; bpDiastolic: number | null; map: number | null;
  spo2: number | null; respRate: number | null; temperatureC: number | null; gcs: number | null; painScore: number | null;
  ventMode: string | null; fio2: number | null; peep: number | null; tidalVolume: number | null; setRate: number | null;
  note: string | null; recordedByName: string | null; amendmentCount: number; flags: Record<string, "HIGH" | "LOW">;
  intake: Record<string, number>; output: Record<string, number>; inTotal: number; outTotal: number; runningBalance: number; lowUrine: boolean;
}
export interface IcuInfusion {
  id: string; drug: string; concentration: string | null; unit: string; startedAt: string; stoppedAt: string | null;
  rates: { rate: number; fromAt: string; recordedByName: string | null }[]; rateByHour: (number | null)[];
}
export interface IcuFluid { id: string; at: string; direction: "IN" | "OUT"; kind: string; volumeMl: number; note: string | null; recordedByName: string | null; voided: boolean; voidReason: string | null }
export interface IcuChart {
  admissionId: string; patientName: string; uhid: string; age: number; gender: Gender; bedCode: string; wardName: string;
  inIcu: boolean; canRecord: boolean; chartDate: string; dayStart: string; dayEnd: string; hours: IcuHour[];
  infusions: IcuInfusion[]; fluids: IcuFluid[]; totalIn: number; totalOut: number; balance: number;
  inByKind: Record<string, number>; outByKind: Record<string, number>;
}
export interface IcuPatient {
  admissionId: string; patientName: string; uhid: string; age: number; gender: Gender; bedCode: string; wardName: string;
  doctorName: string; diagnosis: string | null; lastObservedAt: string | null; heartRate: number | null; bpSystolic: number | null;
  bpDiastolic: number | null; spo2: number | null; respRate: number | null; temperatureC: number | null; ventMode: string | null;
  flagCount: number; balance24h: number; runningInfusions: number;
}

// ---------------------------------------------------------------- Clinical: medication chart (MAR)

export type DoseState = "GIVEN" | "HELD" | "REFUSED" | "DUE" | "OVERDUE" | "UPCOMING" | "NOT_CHARTED";
export interface MarDose { scheduledAt: string | null; state: DoseState | null; administrationId: string | null; status: "GIVEN" | "HELD" | "REFUSED" | null; givenAt: string | null; note: string | null; recordedByName: string | null }
export interface MarOrder {
  id: string; medicineId: string | null; medicineName: string; dose: string; route: string; frequency: string; instructions: string | null;
  startAt: string; stopAt: string | null; active: boolean; orderedByName: string | null; createdAt: string; stoppedAt: string | null;
  stoppedByName: string | null; stopReason: string | null; doses: MarDose[]; asNeeded: MarDose[];
}
export interface Mar { admissionId: string; date: string; open: boolean; dueNow: number; overdue: number; orders: MarOrder[] }
export interface DueDose {
  admissionId: string; bedCode: string; wardName: string; patientName: string; uhid: string; orderId: string; medicineName: string;
  dose: string; route: string; scheduledAt: string; state: "DUE" | "OVERDUE";
}

// ---------------------------------------------------------------- Radiology and PC&PNDT Form F

export type Modality = "XRAY" | "USG" | "OTHER";
export type ImagingStatus = "ORDERED" | "PERFORMED" | "REPORTED";
export interface ImagingStudy {
  id: string; name: string; modality: Modality; price: number; obstetric: boolean; templateFindings: string | null;
  templateImpression: string | null; active: boolean; sortOrder: number;
}
export interface RadiologySettings { hospitalName: string; hospitalAddress: string | null; pcpndtRegistrationNumber: string | null; appropriateAuthority: string | null }
export interface ImagingOrderSummary {
  id: string; orderNumber: string; status: ImagingStatus; modality: Modality; obstetric: boolean; studyName: string; price: number;
  patientId: string; patientName: string; uhid: string; age: number; gender: Gender; source: "OPD" | "IPD" | "WALK_IN";
  bedCode: string | null; orderingDoctorName: string | null; referredBy: string | null; urgent: boolean; orderedAt: string;
  performedAt: string | null; performedByName: string | null; signedAt: string | null; reportedByName: string | null;
  formFId: string | null; formFStatus: "DRAFT" | "FINISHED" | null; formFSerial: string | null; formFDeclarationRecorded: boolean;
  billed: boolean; invoiceNumber: string | null; amendmentCount: number;
}
export interface ImagingOrderResult { orders: ImagingOrderSummary[]; billedTo: string; invoiceNumber: string | null; billTotal: number; message: string }
export interface ClinicalAmendment { id: string; amendedByName: string; reason: string; createdAt: string; previous: Record<string, unknown> }
export interface ImagingOrderDetail {
  order: ImagingOrderSummary; consultationId: string | null; admissionId: string | null; clinicalNote: string | null;
  referringDoctorName: string | null; referringDoctorAddress: string | null; selfReferred: boolean; findings: string | null;
  impression: string | null; reportSavedAt: string | null; templateFindings: string | null; templateImpression: string | null;
  reportingDoctorName: string | null; reportingDoctorQualification: string | null; reportingDoctorRegistration: string | null;
  performingDoctorName: string | null; canPerform: boolean; canReport: boolean; canAmend: boolean; sexNotice: string | null;
  amendments: ClinicalAmendment[];
}
export interface FormFChild { sex: "SON" | "DAUGHTER"; ageYears: number; ageMonths: number | null }
export interface FormF {
  id: string; orderId: string; orderNumber: string; orderStatus: ImagingStatus; studyName: string; patientId: string; uhid: string;
  serialNumber: string | null; status: "DRAFT" | "FINISHED"; hospitalName: string | null; hospitalAddress: string | null;
  pcpndtRegistrationNumber: string | null; patientName: string | null; patientAge: number | null;
  relativeRelation: "HUSBAND" | "FATHER" | null; relativeName: string | null; address: string | null; phone: string | null;
  livingSons: number | null; livingDaughters: number | null; children: FormFChild[]; selfReferred: boolean;
  referringDoctorName: string | null; referringDoctorAddress: string | null; lmp: string | null; weeksOfPregnancy: number | null;
  daysOfPregnancy: number | null; declarationSigned: boolean; declarationAt: string | null; declarationWitness: string | null;
  declarationLanguage: "en" | "mr" | null; declarationRecordedByName: string | null; performingDoctorId: string | null;
  performingDoctorName: string | null; performingDoctorRegistration: string | null; indications: number[];
  procedureDone: string | null; performedOn: string | null; result: string | null; mtpAdvised: boolean | null;
  doctorDeclaration: boolean; doctorDeclarationAt: string | null; createdAt: string; finishedAt: string | null;
  finishedByName: string | null; amendmentCount: number; missingBeforeScan: string[]; missingBeforeFinish: string[];
  warnings: string[]; emergencyContactName: string | null; pregnancyLiving: number | null; linkedToPregnancy: boolean;
  canEditSectionA: boolean; canRecordConsent: boolean; canEditSectionB: boolean; canFinish: boolean; canAmend: boolean;
  sexNotice: string; amendments: ClinicalAmendment[];
}
export interface PcpndtIndication { code: number; text: string }
export interface FormFMonthlyRow {
  formId: string; serialNumber: string; status: "DRAFT" | "FINISHED"; declarationDate: string | null; performedOn: string | null;
  patientName: string | null; patientAge: number | null; relative: string | null; address: string | null; phone: string | null;
  livingSons: number | null; livingDaughters: number | null; children: string; referredBy: string | null; lmp: string | null;
  weeksOfPregnancy: string | null; indications: number[]; procedureDone: string | null; result: string | null;
  mtpAdvised: boolean | null; doctorName: string | null; doctorRegistration: string | null; uhid: string;
}
export interface FormFSent { sentOn: string; reference: string | null; recordedByName: string | null; recordedAt: string; formCount: number }
export interface FormFMonthlyReport {
  month: string; from: string; to: string; dueBy: string; hospitalName: string; hospitalAddress: string | null;
  pcpndtRegistrationNumber: string | null; appropriateAuthority: string | null; rows: FormFMonthlyRow[]; unfinished: number;
  sent: FormFSent | null; sexNotice: string;
}
export interface FormFMonthlyStatus { month: string; dueBy: string; formCount: number; unfinished: number; daysLeft: number; overdue: boolean; sent: FormFSent | null }
// ---------------------------------------------------------------- Legal: ABHA, MLC register, consent forms

// ABHA (Ayushman Bharat Health Account): typed from the card, shown as XX-XXXX-XXXX-XXXX. Not verified with ABDM.
export interface PatientSummary { abhaNumber?: string | null }
export interface PatientDetail { abhaNumber: string | null; abhaAddress: string | null }
export interface PatientForm { abhaNumber: string; abhaAddress: string }
export interface Invoice { abhaNumber?: string | null }

export interface MlcInjury { site: string; size: string | null; nature: string; notes: string | null }
export interface MlcSummary {
  id: string; mlcNumber: string; status: "DRAFT" | "SIGNED"; arrivedAt: string; patientId: string; patientName: string;
  uhid: string; age: number; gender: Gender; unknownPatient: boolean; caseType: string; caseTypeLabel: string;
  broughtBy: string; broughtByName: string | null; policeStation: string | null; intimatedAt: string | null;
  outcome: string | null; examiningDoctorName: string | null; admissionId: string | null; amendmentCount: number;
}
export interface MlcDetail {
  id: string; mlcNumber: string; status: "DRAFT" | "SIGNED"; patientId: string; patientName: string; uhid: string; age: number;
  gender: Gender; patientAddress: string | null; patientCity: string | null; patientPhone: string; unknownPatient: boolean;
  appointmentId: string | null; visitDate: string | null; tokenNumber: number | null; admissionId: string | null;
  admissionNumber: string | null; arrivedAt: string; broughtBy: string; broughtByName: string | null; broughtByPhone: string | null;
  caseType: string; caseTypeLabel: string; caseTypeOther: string | null; incidentAt: string | null; incidentPlace: string | null;
  history: string | null; findings: string | null; injuries: MlcInjury[]; clinicalHidden: boolean; examiningDoctorId: string | null;
  examiningDoctorName: string | null; examiningDoctorQualification: string | null; examiningDoctorRegistration: string | null;
  policeStation: string | null; intimationMode: string | null; intimatedAt: string | null; policeOfficerName: string | null;
  policeBuckleNumber: string | null; outcome: string | null; outcomeAt: string | null; outcomeNote: string | null;
  signedByName: string | null; signedAt: string | null; amendmentCount: number; createdByName: string | null; createdAt: string;
  canSign: boolean; canWriteFindings: boolean;
}
export interface MlcFlag { id: string; mlcNumber: string; caseTypeLabel: string; status: "DRAFT" | "SIGNED"; arrivedAt: string; policeInformed: boolean }

export type ConsentKind = "GENERAL" | "SURGERY" | "ANAESTHESIA" | "HIGH_RISK" | "BLOOD_TRANSFUSION" | "DAMA" | "REFUSAL";
export type ConsentStatus = "PREPARED" | "SIGNED" | "WITHDRAWN";
export interface ConsentTemplate {
  id: string; kind: ConsentKind; kindLabel: string; version: number; titleEn: string; titleMr: string; bodyEn: string; bodyMr: string;
  blanks: string[]; changeNote: string | null; createdByName: string | null; createdAt: string; consentsMade: number;
}
export interface ConsentBlank { key: string; label: string }
export interface ConsentSummary {
  id: string; consentNumber: string; kind: ConsentKind; kindLabel: string; title: string; language: "en" | "mr"; status: ConsentStatus;
  patientId: string; patientName: string; uhid: string; admissionId: string | null; admissionNumber: string | null;
  surgeryId: string | null; surgeryNumber: string | null; templateVersion: number; createdAt: string; createdByName: string | null;
  signedAt: string | null; signerName: string | null; signerRelationship: string | null; withdrawnAt: string | null;
  withdrawnReason: string | null; printCount: number;
}
export interface ConsentDetail {
  consent: ConsentSummary; body: string; fields: Record<string, string>; age: number; gender: Gender; patientLanguage: "en" | "mr";
  interpreterNeeded: boolean; witnessName: string | null; interpreterName: string | null; signedRecordedByName: string | null;
  signedRecordedAt: string | null; withdrawnByName: string | null; firstPrintedAt: string | null; canRecord: boolean; canWithdraw: boolean;
  blanks: string[];
}
export interface ConsentWitness { id: string; fullName: string; role: string }
export interface ConsentBrief { id: string; consentNumber: string; status: ConsentStatus; signerName: string | null; signedAt: string | null }
export interface SurgeryConsentGate { surgeryConsent: ConsentBrief | null; anaesthesiaConsent: ConsentBrief | null; ready: boolean }
export interface SurgeryDetail {
  consentForms: SurgeryConsentGate; consentOverride: { reason: string; byName: string | null; at: string } | null; canOverrideConsent: boolean;
}

// ---------------------------------------------------------------- Ward: vitals chart, NEWS2, handover, diet, favourites

export type News2Risk = "LOW" | "LOW_MEDIUM" | "MEDIUM" | "HIGH";
export type Consciousness = "ALERT" | "CONFUSION" | "VOICE" | "PAIN" | "UNRESPONSIVE";
export type ShiftName = "MORNING" | "EVENING" | "NIGHT";
export interface News2 { score: number; complete: boolean; risk: News2Risk | null; anySingleThree: boolean; parts: Record<string, number>; missing: string[] }
export interface ShiftSlot { date: string; shift: ShiftName; start: string; end: string }
export interface ShiftSettings { morningStart: string; eveningStart: string; nightStart: string; current: ShiftSlot }
export interface VitalsEntry {
  id: string; takenAt: string; temperatureC: number | null; pulse: number | null; bpSystolic: number | null; bpDiastolic: number | null;
  respRate: number | null; spo2: number | null; onOxygen: boolean | null; oxygenLpm: number | null; consciousness: Consciousness | null;
  painScore: number | null; bloodSugar: number | null; weightKg: number | null; note: string | null; spo2Scale: number; news2: News2;
  enteredInError: boolean; recordedByName: string | null; recordedByRole: string | null; createdAt: string; amendmentCount: number;
}
export interface FluidEntry {
  id: string; oralMl: number | null; ivMl: number | null; otherInMl: number | null; urineMl: number | null; drainMl: number | null;
  vomitMl: number | null; otherOutMl: number | null; totalIn: number; totalOut: number; note: string | null; recordedByName: string | null;
  createdAt: string; amendmentCount: number;
}
export interface FluidShift { shift: ShiftName; start: string; end: string; entry: FluidEntry | null }
export interface FluidDay { date: string; shifts: FluidShift[]; totalIn: number; totalOut: number; balance: number; allShifts: boolean }
export interface VitalsChart {
  admissionId: string; patientName: string; uhid: string; age: number; gender: Gender; bedCode: string; wardName: string; open: boolean;
  inIcu: boolean; canRecord: boolean; canSetScale: boolean; spo2Scale: number;
  scaleHistory: { scale: number; reason: string; setByName: string | null; setAt: string }[];
  news2Applies: boolean; news2Note: string | null; latestFullSet: VitalsEntry | null; nextDueAt: string | null; overdue: boolean;
  currentShift: ShiftSlot; entries: VitalsEntry[]; fluidDays: FluidDay[];
}
export interface ClinicalAmendment { id: string; amendedByName: string; reason: string; createdAt: string; previous: Record<string, unknown> }
export interface DietView {
  id: string; diet: string; nameEn: string; nameMr: string; nbmFrom: string | null; otherDiet: string | null; notes: string | null;
  orderedByName: string | null; orderedAt: string;
}
export interface AdmissionDiet { admissionId: string; canOrder: boolean; current: DietView | null; history: DietView[] }
export interface KitchenList {
  generatedAt: string; totals: Record<string, number>; names: Record<string, { en: string; mr: string }>; withoutOrder: number;
  wards: { wardId: string; wardName: string; patients: { admissionId: string; bedCode: string; patientName: string; uhid: string; age: number; gender: Gender; diet: DietView | null }[] }[];
}
export interface WardInfo { id: string; name: string; wardType: string; patients: number }
export interface HandoverNote {
  id: string; admissionId: string; shiftDate: string; shift: ShiftName; bedCode: string; wardName: string; situation: string;
  background: string | null; assessment: string | null; recommendation: string | null; writtenByName: string | null; writtenAt: string;
  receivedByName: string | null; receivedAt: string | null; amendmentCount: number; canReceive: boolean;
}
export interface LatestVitals {
  source: "WARD" | "ICU"; takenAt: string; temperatureC: number | null; pulse: number | null; bpSystolic: number | null; bpDiastolic: number | null;
  respRate: number | null; spo2: number | null; onOxygen: boolean | null; consciousness: Consciousness | null; bloodSugar: number | null; news2: News2 | null;
}
export interface HandoverDose { orderId: string; medicineName: string; dose: string; route: string; scheduledAt: string; state: string; note: string | null }
export interface WardTask { id: string; description: string; dueAt: string | null; overdue: boolean; createdByName: string | null; createdAt: string; doneByName: string | null; doneAt: string | null }
export interface HandoverPatient {
  admissionId: string; bedCode: string; patientName: string; uhid: string; age: number; gender: Gender; diagnosis: string | null;
  doctorName: string; allergies: string | null; admittedAt: string; inIcu: boolean; latest: LatestVitals | null; lastFullNews2: News2 | null;
  news2Note: string | null; nextVitalsDueAt: string | null; vitalsOverdue: boolean; medicines: HandoverDose[]; dosesNextShift: number;
  diet: DietView | null; tasks: WardTask[]; pending: string[]; fluids: FluidEntry | null; note: HandoverNote | null; previousNote: HandoverNote | null;
}
export interface HandoverBoard {
  wardId: string; wardName: string; wardType: string; shift: ShiftSlot; nextShift: ShiftSlot; currentShift: ShiftSlot; canWrite: boolean;
  canReceive: boolean; written: number; received: number; patients: HandoverPatient[];
}
export interface WatchItem {
  admissionId: string; bedCode: string; wardName: string; patientName: string; uhid: string; news2Score: number | null; risk: News2Risk | null;
  takenAt: string | null; nextDueAt: string; overdue: boolean;
}
export interface RxFavouriteItem { medicineId: string | null; medicineName: string; dose: string | null; frequency: string | null; duration: string | null; instructions: string | null }
export interface RxFavourite {
  id: string; name: string; diagnosis: string | null; advice: string | null; shared: boolean; mine: boolean; ownerName: string;
  items: RxFavouriteItem[]; labTests: { id: string; code: string; name: string }[]; useCount: number; updatedAt: string;
}

// ---------------------------------------------------------------- Stores: controlled drugs, consumables store, biomedical waste

export type DrugSchedule = "NONE" | "H" | "H1" | "X" | "NARCOTIC";
export interface MedicineSchedule {
  medicineId: string; name: string; form: string; schedule: DrugSchedule; confirmed: boolean; setByName: string | null;
  setAt: string | null; onHand: number;
}
export interface H1Row {
  serial: number; soldAt: string; saleNumber: string; saleId: string; patientName: string | null; uhid: string | null;
  patientAddress: string | null; prescriberName: string | null; prescriberAddress: string | null; prescriberRegNo: string | null;
  prescriptionSource: "CONSULTATION" | "ADMISSION" | "OUTSIDE"; medicineName: string; batchNumber: string; expiryDate: string;
  quantity: number; soldByName: string | null;
}
export interface H1Register { month: string; hospitalName: string; hospitalAddress: string; rows: H1Row[]; totalQuantity: number }
export type LedgerKind = "RECEIVED" | "SOLD" | "WARD_ISSUE" | "DESTROYED" | "ADJUSTED" | "COUNT";
export interface NarcoticEntry {
  at: string; kind: LedgerKind; particulars: string; reference: string | null; batchNumber: string | null; received: number;
  issued: number; destroyed: number; adjusted: number; balance: number; byName: string | null; countedQuantity: number | null;
  difference: number | null;
}
export interface NarcoticDay { date: string; opening: number; received: number; issued: number; destroyed: number; adjusted: number; closing: number }
export interface NarcoticBatch { batchId: string; batchNumber: string; expiryDate: string; quantity: number; expired: boolean }
export interface NarcoticLedger {
  medicineId: string; medicineName: string; schedule: DrugSchedule; month: string; opening: number; received: number;
  issuedSales: number; issuedWard: number; destroyed: number; adjusted: number; closing: number; bookBalanceNow: number;
  days: NarcoticDay[]; entries: NarcoticEntry[]; batches: NarcoticBatch[]; hospitalName: string; hospitalAddress: string;
}
export interface NarcoticCount {
  id: string; medicineId: string; countedAt: string; bookBalance: number; countedQuantity: number; difference: number;
  note: string | null; witnessName: string | null; countedByName: string | null;
}

export type StoreCategory = "GLOVES" | "SYRINGES" | "IV" | "SUTURES" | "CATHETERS" | "DRESSINGS" | "MASKS_GOWNS" | "DRAPES" | "OTHER";
export type StoreLocation = "MAIN" | "OT" | "WARD";
export interface StorePlaceStock { location: StoreLocation; wardId: string | null; placeName: string; quantity: number }
export interface StoreItem {
  id: string; name: string; category: StoreCategory; unit: string; reorderLevel: number; billable: boolean;
  patientPrice: number | null; active: boolean; onHand: number; mainStore: number; nearestExpiry: string | null; low: boolean;
  out: boolean; expiringSoon: boolean; places: StorePlaceStock[];
}
export interface StoreBatch {
  batchId: string; batchNumber: string; expiryDate: string | null; unitCost: number; supplier: string; invoiceNumber: string;
  location: StoreLocation; wardId: string | null; placeName: string; quantity: number; expiringSoon: boolean; expired: boolean;
}
export type StoreIssueKind = "TO_WARD" | "TO_OT" | "PATIENT" | "SURGERY" | "USE";
export interface StoreIssueLine {
  id: string; itemId: string; itemName: string; unit: string; quantity: number; returnedQuantity: number; billable: boolean;
  unitPrice: number; amount: number; billed: boolean; batches: string[];
}
export interface StoreReturn { id: string; lineId: string; itemName: string; quantity: number; reason: string; creditedAmount: number; returnedByName: string | null; returnedAt: string }
export interface StoreIssue {
  id: string; issueNumber: string; kind: StoreIssueKind; from: StoreLocation; fromWardId: string | null; fromName: string;
  toWardId: string | null; toName: string | null; admissionId: string | null; admissionNumber: string | null; surgeryId: string | null;
  surgeryNumber: string | null; patientName: string | null; uhid: string | null; note: string | null; issuedByName: string | null;
  issuedAt: string; billedTotal: number; lines: StoreIssueLine[]; returns: StoreReturn[];
}
export interface StoreLedgerRow { at: string; kind: string; particulars: string | null; reference: string | null; batchNumber: string; placeName: string; quantityIn: number; quantityOut: number; balance: number; byName: string | null }
export interface StoreLedger { itemId: string; itemName: string; unit: string; scope: string; from: string; to: string; opening: number; totalIn: number; totalOut: number; closing: number; rows: StoreLedgerRow[] }
export interface StoreAlerts {
  lowStock: number; outOfStock: number; expiringSoon: number; expired: number;
  lowItems: { itemId: string; name: string; unit: string; onHand: number; reorderLevel: number; out: boolean }[];
  expiring: { itemId: string; name: string; batchNumber: string; expiryDate: string; placeName: string; quantity: number; expired: boolean }[];
}
export interface StoreWard { id: string; name: string }
export interface StoreAdmission { id: string; admissionNumber: string; patientName: string; uhid: string; bedCode: string; wardId: string; wardName: string }
export interface StoreSurgery { id: string; surgeryNumber: string; procedure: string; patientName: string; uhid: string; status: string; scheduledDate: string; admissionId: string | null; billable: boolean }

export type BmwLocation = "HOSPITAL" | "WARD" | "OT";
export interface BmwSettings { authorisationNumber: string | null; authorisationValidUntil: string | null; cbwtfName: string | null; cbwtfAddress: string | null; updatedByName: string | null; updatedAt: string | null; authorisationExpired: boolean }
export interface BmwEntry {
  id: string; entryDate: string; location: BmwLocation; wardId: string | null; placeName: string; yellowKg: number; redKg: number;
  whiteKg: number; blueKg: number; totalKg: number; note: string | null; recordedByName: string | null; recordedAt: string; amendmentCount: number;
}
export interface BmwHandover {
  id: string; handedOverAt: string; operatorName: string; vehicleNumber: string; manifestNumber: string; yellowBags: number; yellowKg: number;
  redBags: number; redKg: number; whiteBags: number; whiteKg: number; blueBags: number; blueKg: number; totalKg: number; totalBags: number;
  receivedBy: string; note: string | null; recordedByName: string | null; recordedAt: string; amendmentCount: number;
}
export interface BmwKg { yellow: number; red: number; white: number; blue: number; total: number }
export interface BmwBags { yellow: number; red: number; white: number; blue: number; total: number }
export interface BmwMonth {
  month: string; hospitalName: string; hospitalAddress: string | null; settings: BmwSettings;
  days: { date: string; generated: BmwKg; handedOver: BmwKg; manifests: string[]; recorded: boolean }[];
  generated: BmwKg; handedOver: BmwKg; bagsHandedOver: BmwBags; handovers: number; daysRecorded: number; daysMissing: number; averagePerDay: BmwKg; waitingKg: number;
}
export interface BmwYear {
  year: number; hospitalName: string; hospitalAddress: string | null; beds: number; settings: BmwSettings;
  months: { month: string; generated: BmwKg; handedOver: BmwKg; bags: BmwBags; handovers: number; daysRecorded: number }[];
  generated: BmwKg; handedOver: BmwKg; bagsHandedOver: BmwBags; handovers: number; monthsCounted: number; monthlyAverage: BmwKg;
  dailyAverage: BmwKg; daysRecorded: number;
}
