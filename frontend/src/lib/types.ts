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
export interface IpdPayment { id: string; receiptNumber: string; kind: "DEPOSIT" | "PAYMENT" | "REFUND"; amount: number; mode: PaymentMode; reference: string | null; receivedByName: string; receivedAt: string }
export interface IpdBill {
  stays: IpdStay[]; charges: IpdCharge[]; payments: IpdPayment[]; bedTotal: number;
  byCategory: Record<string, number>; total: number; paid: number; balance: number;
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
  lines: { medicineName: string; batchNumber: string; expiryDate: string; quantity: number; unitPrice: number; amount: number }[];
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
