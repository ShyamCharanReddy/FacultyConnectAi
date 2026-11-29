# Privacy Policy — FacultyConnect AI

**Effective Date:** November 29, 2026  
**Developer:** FacultyConnect AI Project Team  
**Package ID:** `com.facultyconnect.ai`

---

## 1. Overview
**FacultyConnect AI** is an academic Q&A, course material workspace, and AI study assistant application designed for students and faculty. We are committed to minimizing data collection and keeping academic data transparent and under institutional/user control.

---

## 2. Information We Process

### A. Account & Profile Information (Stored Locally)
- When you register an account in **FacultyConnect AI**, we store your **full name**, **email address**, **assigned role** (`STUDENT` or `FACULTY`), **course/department code**, and a **salted SHA-256 password hash** inside your device's local Room SQLite database.
- Raw plaintext passwords are never stored.
- Active session identifiers are stored locally in Android DataStore Preferences and are cleared immediately upon logout.
- Cloud/device auto-backup (`android:allowBackup="false"`) is disabled for the local database and DataStore files.

### B. Academic Content & Usage Logs
- Questions, answers, uploaded study material metadata/text, folder comments, announcements, and AI unit quiz miss analytics (`student_query_logs`) are stored locally in Room.
- When optional **Supabase Cloud Sync** is configured by your institution/deployment (`SUPABASE_URL` & `SUPABASE_ANON_KEY`), synced workspace records (subjects, materials, Q&A, folder comments, announcements) are transmitted exclusively over HTTPS to the configured Supabase Postgres & Storage instance.

### C. AI Queries & Prompts (Google Gemini API)
- When a `GEMINI_API_KEY` is configured and you submit a question, chat prompt, quiz request, reply refinement, or faculty struggle report, the relevant question text and retrieved lecture excerpts are sent securely over HTTPS to Google's Generative Language API (`gemini-2.5-flash` / `gemini-1.5-flash` / `text-embedding-004`) to generate academic responses.
- When no API key is configured or the device is offline, all vector search and fallback assistance executes locally on-device with zero external transmission.

---

## 3. Device Permissions
**FacultyConnect AI** requests only minimal Android permissions:
- `INTERNET`: Required only when optional Gemini AI or Supabase Cloud Sync endpoints are configured.
- `POST_NOTIFICATIONS` (runtime permission, Android 13+): Used solely to notify you when a study material finishes downloading to your device's `Downloads/FacultyConnectAI` folder via `MediaStore`.
- Document and photo selections use Android's scoped system pickers (`OpenDocument` / Photo Picker); the app never requests broad `READ_EXTERNAL_STORAGE` or `MANAGE_EXTERNAL_STORAGE` access.

---

## 4. Data Sharing & Third-Party Services
We do not sell personal data or integrate third-party advertising SDKs or analytics trackers. Data is transmitted only to:
1. **Google Gemini API** (solely to fulfill user-initiated AI Q&A, quiz, and summary requests when configured).
2. **Supabase** (solely to sync workspace content when configured by the app deployer).

---

## 5. Data Retention & Deletion
- **Local Data:** Logging out clears your active session. Uninstalling the app or clearing app storage in Android Settings permanently deletes all local Room databases, cached embeddings, and DataStore preferences. Downloaded files remain in your user `Downloads/FacultyConnectAI` folder until deleted by you.
- **Cloud Data:** If connected to an institutional Supabase instance, faculty or administrators can delete subjects, study materials, and announcements directly from the app or request deletion of synced records from the Supabase project administrator.

---

## 6. Children's Privacy
FacultyConnect AI is intended for higher-education students and university faculty and is not directed to children under 13.

---

## 7. Contact
For privacy questions or data deletion requests regarding a deployment of FacultyConnect AI, please contact your institution's course administrator or open an issue on the project's repository.
