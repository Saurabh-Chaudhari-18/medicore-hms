# MediCore design direction: "Ward board"

For Patil Hospital, Chopda: a 62-bed hospital whose staff work 8–12 hour shifts, speak Marathi and English,
and are mostly not computer people. The old look was a stock SaaS kit (navy sidebar, white cards, IBM Plex).
The new look takes its cues from the hospital itself: the theatre-green walls and gowns that are used
because they rest the eyes, the printed OPD token slip, and the painted bilingual boards over every
counter ("स्वागत कक्ष / Reception").

## Palette

| Name | Hex | Role |
| --- | --- | --- |
| Limewash | `#EEF2F1` | App background: the ward wall. Cool, very low saturation, never cream. |
| Sheet | `#FFFFFF` | Working surfaces: tables, forms, case papers. |
| Ink | `#16252A` | Text and headings. Teal-tinted so it sits with the brand, AA 15:1 on white. |
| Theatre teal | `#1F6F7A` (600), `#155560` (700), `#0F3E46` (800), `#E9F3F3` (50) | Actions, links, "you are here", the counter board. White on 600 is 5.8:1. |
| Haldi | `#F6C343` (400), `#FCE6A6` (200), `#FFF6DA` (50), `#7A5300` (700 text) | The OPD token and anything happening now. Ink on haldi is 9.7:1. |
| Sindoor | `#B42318` on `#FEF0EE` | Alerts only: abnormal results, out of stock, overdue, allergies. 6.6:1. |

Rules: haldi never means "warning"; sindoor red and amber are reserved for alerts so they stay
unmistakable. Green (emerald) is reserved for "paid / normal / done", which is why the brand is a blue-teal,
not a green. Tailwind `slate-400/500` are nudged darker so muted text passes AA on the limewash wall.

## Type

- **Mukta** (Ek Type, Mumbai): all running text, tables, forms. One family drawn for Devanagari and Latin
  together, so Marathi and English sit on the same line at the same weight; it is the face many Marathi
  readers already know from news sites. Has tabular figures for money columns. Its Latin is small on the
  body, so the Tailwind size scale is lifted by about one step (`text-sm` = 15px, `text-xs` = 13px).
- **Anek** (Ek Type), variable width: the signboard voice. Condensed (≈78% width, bold) for token numbers,
  bed codes and big figures, the way numbers are painted on boards and token slips; semi-condensed
  semibold for page titles; expanded for the MediCore wordmark. Anek Devanagari covers the Marathi.
- Scale (px): 13 meta, 15 UI/body, 16.5 reading, 19 section, 30 page title, 40–56 figures, 96+ TV tokens.
  Sentence case everywhere, no letter-spaced capitals.

## Layout

```
+--------------------+----------------------------------------------------------+
| ███ counter board  |  [ Find a patient: UHID, mobile or name   / ]   10:42    |
| Patil Hospital …   |                                    Friday, 25 December  |
| Reception desk     |                                    शुक्रवार, २५ डिसेंबर   |
| स्वागत कक्ष          +----------------------------------------------------------+
+--------------------+                                                          |
| ▣ Dashboard        |   Page title (Anek)                       [actions]     |
|   आजचा आढावा        |                                                          |
| ▢ Patients         |   white sheets on the limewash wall, hairline rules,    |
|   रुग्ण              |   no shadows; tables stay dense                          |
| Hospital  रुग्णालय  |                                                          |
| ...                |                                                          |
| Setup ▸ (folds)    |                                                          |
+--------------------+                                                          |
| (AK) Asha Kulkarni |                                                          |
|  My account · ⏻    |                                                          |
+--------------------+----------------------------------------------------------+
```

- Light shell. The sidebar is the wall, not a dark slab; only its top is a solid theatre-teal **counter
  board** naming the hospital and the desk this person works at, in English and Marathi.
- Every menu item carries its Marathi name under the English one. Admin-only setup screens fold away so
  the menu fits a 1366×768 screen without scrolling.
- Content is left-aligned on a 1280px measure. Sheets have a 6px radius; tokens and status pills have their
  own shapes, so radius tells you what a thing is.
- Owner dashboard opens with the whole hospital on one board: every one of the 62 beds as a cell grouped
  by ward, beside today's figures. Then the trend charts.

## The one bold thing

**Bilingual signage.** The shell reads like the painted boards over the hospital's counters: the desk name
and every menu item in Marathi and English, set in one type family built for both scripts, with the
condensed Anek numerals carrying tokens, beds and figures the way they are painted on a board. Everything
else (sheets, tables, forms) stays quiet.

Small details that support it: the token is a little haldi slip with notched edges, the same on the
reception queue, the doctor's screen, the TV and the patient's booking page; the header shows the date in
Marathi too; the TV says "आता तपासणी / Now serving".

## Why it fits this client

The owner asked for something staff are happy to use and that does not look like every other software.
Marathi on the menu helps the receptionist and the ward staff who read Marathi faster than English, without
taking English away from the doctors. Theatre teal and a limewash wall are colours hospital staff already
live with for twelve hours, chosen in their world for resting the eyes. The token slip and bed board are the
hospital's own vocabulary, not decoration.

## Review against the generic defaults (and what changed)

First draft, then checked against the usual tells:

1. *First palette was "OT green" (`#1F6656`) for the brand.* Too close to emerald, which this app uses for
   "paid" and "normal": a cashier would see green buttons and green "Paid" badges as the same thing.
   **Changed** to a blue-teal (`#1F6F7A`) and kept emerald for outcomes only.
2. *First background was a warm cotton white.* That is the cream (#F4F1EA) default. **Changed** to a cool
   limewash (`#EEF2F1`) that sits with the teal and with the slate greys the other screens already use.
3. *Dark sidebar in the new colour* would only be the old navy recoloured. **Changed** to a light wall with
   one solid board at the top.
4. *Serif display headline (Eczar was tried).* Reads as the "high-contrast serif" default and adds a third
   family. **Dropped**; headings use Anek semi-condensed, which is the signage voice and covers Devanagari.
5. *Card kit*: no shadows, no gradient washes, no identical cards. Figures sit in ruled strips like a
   register's totals row; quick actions are a single ruled strip, not three floating cards.
6. *Template chrome*: no all-caps eyebrows, no monospace data labels, no arrows appended to links, numbered
   markers only where something is a real sequence (the booking steps). Middle-dot meta strings are cut back
   on the screens touched here, using commas or separate lines.
7. *"Indian theme" cliché*: no motifs, paisley, mandalas or saffron. The local feeling comes only from
   language, type, the token slip and colours from the hospital's own rooms.
