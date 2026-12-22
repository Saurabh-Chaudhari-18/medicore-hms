package com.medicore.hms.demo;

import java.util.List;

/** A starter catalogue of common generic medicines for the demo: name | form | strength. */
final class DemoMedicines {

    private DemoMedicines() {
    }

    static final List<String> LIST = List.of(
            // Pain and fever
            "Paracetamol|TABLET|500 mg", "Paracetamol|TABLET|650 mg", "Paracetamol|SYRUP|120 mg/5 ml",
            "Paracetamol|DROPS|100 mg/ml", "Ibuprofen|TABLET|400 mg", "Ibuprofen|SYRUP|100 mg/5 ml",
            "Diclofenac|TABLET|50 mg", "Diclofenac|GEL|1%", "Aceclofenac|TABLET|100 mg",
            "Aceclofenac + Paracetamol|TABLET|100/325 mg", "Etoricoxib|TABLET|90 mg", "Mefenamic acid|TABLET|250 mg",
            "Tramadol|CAPSULE|50 mg", "Thiocolchicoside|CAPSULE|4 mg",
            // Antibiotics, antifungals, antivirals, antiparasitics
            "Amoxicillin|CAPSULE|500 mg", "Amoxicillin|SYRUP|250 mg/5 ml", "Amoxicillin + Clavulanic acid|TABLET|625 mg",
            "Azithromycin|TABLET|500 mg", "Azithromycin|SYRUP|200 mg/5 ml", "Cefixime|TABLET|200 mg",
            "Cefpodoxime|SYRUP|50 mg/5 ml", "Cefuroxime|TABLET|500 mg", "Ciprofloxacin|TABLET|500 mg",
            "Ofloxacin|TABLET|200 mg", "Levofloxacin|TABLET|500 mg", "Doxycycline|CAPSULE|100 mg",
            "Metronidazole|TABLET|400 mg", "Nitrofurantoin|CAPSULE|100 mg", "Cotrimoxazole|TABLET|960 mg",
            "Fluconazole|TABLET|150 mg", "Terbinafine|TABLET|250 mg", "Acyclovir|TABLET|400 mg",
            "Albendazole|TABLET|400 mg", "Ivermectin|TABLET|12 mg",
            // Stomach and gut
            "Pantoprazole|TABLET|40 mg", "Omeprazole|CAPSULE|20 mg", "Rabeprazole|TABLET|20 mg",
            "Famotidine|TABLET|40 mg", "Domperidone|TABLET|10 mg", "Ondansetron|TABLET|4 mg",
            "Ondansetron|SYRUP|2 mg/5 ml", "Antacid gel|SYRUP|10 ml", "Oral rehydration salts|POWDER|21 g",
            "Loperamide|CAPSULE|2 mg", "Lactulose|SYRUP|10 g/15 ml", "Bisacodyl|TABLET|5 mg",
            "Dicyclomine|TABLET|20 mg", "Drotaverine|TABLET|40 mg", "Probiotic|CAPSULE|",
            // Allergy, cough and breathing
            "Cetirizine|TABLET|10 mg", "Levocetirizine|TABLET|5 mg", "Fexofenadine|TABLET|120 mg",
            "Chlorpheniramine|TABLET|4 mg", "Montelukast|TABLET|10 mg", "Montelukast + Levocetirizine|TABLET|10/5 mg",
            "Salbutamol|INHALER|100 mcg", "Salbutamol|SYRUP|2 mg/5 ml", "Budesonide|INHALER|200 mcg",
            "Ambroxol|SYRUP|30 mg/5 ml", "Dextromethorphan|SYRUP|10 mg/5 ml",
            // Heart and blood pressure
            "Amlodipine|TABLET|5 mg", "Telmisartan|TABLET|40 mg", "Losartan|TABLET|50 mg", "Atenolol|TABLET|50 mg",
            "Metoprolol|TABLET|50 mg", "Enalapril|TABLET|5 mg", "Hydrochlorothiazide|TABLET|12.5 mg",
            "Atorvastatin|TABLET|10 mg", "Rosuvastatin|TABLET|10 mg", "Aspirin|TABLET|75 mg",
            "Clopidogrel|TABLET|75 mg",
            // Diabetes and thyroid
            "Metformin|TABLET|500 mg", "Glimepiride|TABLET|1 mg", "Gliclazide|TABLET|80 mg",
            "Sitagliptin|TABLET|100 mg", "Vildagliptin|TABLET|50 mg", "Insulin glargine|INJECTION|100 IU/ml",
            "Levothyroxine|TABLET|50 mcg",
            // Steroids and skin
            "Prednisolone|TABLET|10 mg", "Methylprednisolone|TABLET|8 mg", "Hydrocortisone|OINTMENT|1%",
            "Betamethasone|OINTMENT|0.1%", "Clotrimazole|CREAM|1%", "Mupirocin|OINTMENT|2%",
            "Fusidic acid|CREAM|2%", "Permethrin|CREAM|5%",
            // Vitamins and supplements
            "Iron + Folic acid|TABLET|100 mg/0.5 mg", "Folic acid|TABLET|5 mg",
            "Calcium + Vitamin D3|TABLET|500 mg/250 IU", "Vitamin D3|CAPSULE|60000 IU", "Vitamin B complex|TABLET|",
            "Methylcobalamin|TABLET|1500 mcg", "Multivitamin|SYRUP|", "Zinc|TABLET|20 mg", "Zinc|SYRUP|20 mg/5 ml",
            // Eye, ear, nose
            "Moxifloxacin eye drops|DROPS|0.5%", "Ciprofloxacin eye/ear drops|DROPS|0.3%",
            "Carboxymethylcellulose eye drops|DROPS|0.5%", "Xylometazoline nasal drops|DROPS|0.1%",
            "Fluticasone nasal spray|SPRAY|50 mcg", "Ear wax softener|DROPS|",
            // Nerves and women's health
            "Pregabalin|CAPSULE|75 mg", "Amitriptyline|TABLET|10 mg", "Tranexamic acid|TABLET|500 mg",
            "Norethisterone|TABLET|5 mg", "Progesterone|CAPSULE|200 mg");
}
