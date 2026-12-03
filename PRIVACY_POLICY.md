# Privacy Policy — FacultyConnect AI

**Effective Date:** December 2, 2026  
**Developer:** FacultyConnect AI Project Team  
**Package ID:** `com.facultyconnect.ai`  
**Privacy & Deletion Contact:** `SUPPORT_EMAIL` *(Replace with your active Google Play support email before submission, e.g., `privacy@yourdomain.edu`)*

---

## 1. Overview
**FacultyConnect AI** is an academic Q&A, course material workspace, and AI study assistant application designed for higher-education students and faculty. We minimize data collection, avoid third-party advertising/tracking SDKs, and keep academic data under user and institutional control.

---

## 2. Information We Process

### A. Account & Profile Information
- When you register an account in **FacultyConnect AI**, we process your **full name**, **email address**, **verified role** (`STUDENT` or `FACULTY`), and **course/department code**.
- **Local Storage:** Offline fallback credentials use salted **PBKDF2-HMAC-SHA256** hashes (`120,000` iterations) inside Room SQLite (`faculty_connect_ai.db`). Supabase Auth JWT access and refresh tokens are encrypted using hardware-backed **Android Keystore AES-256-GCM** before storage in DataStore. Cloud/device backup (`android:allowBackup="false"`) is disabled for databases and DataStore files.
- **Supabase Cloud Sync (When Configured):** Profile metadata (`id`, `full_name`, `email`, `role`, `department_or_course`) is synced over HTTPS TLS to Supabase Auth (`auth.users`) and Postgres (`public.users`) under Row-Level Security.

### B. Academic Content, Attachments & Usage Logs
- Questions, answers, study material metadata/text, folder comments (including optional user-picked photos), announcements, announcement replies, and AI unit quiz miss / RAG analytics (`student_query_logs`) are stored locally in Room and, when Supabase Cloud Sync is enabled, synced over HTTPS TLS to your configured Supabase Postgres and private `study-materials` storage bucket.
- Only minimal non-sensitive workspace files are cached locally; logging out clears active tokens, local session caches, Room workspace tables, and temporary comment images.

### C. AI Queries & Prompts (Supabase Edge Proxy -> Google Gemini API)
- When AI assistance is triggered (Q&A first draft, floating chatbot, faculty reply refinement, unit quiz generation, or faculty struggle analytics) with Supabase configured, prompts and relevant lecture excerpts are transmitted over HTTPS TLS with your **authenticated Supabase JWT** to the `gemini-proxy` **Supabase Edge Function** before forwarding server-side to Google's Generative Language API (`gemini-2.5-flash` / `gemini-1.5-flash` / `text-embedding-004`).
- Production Play Store release builds do not bundle client-side `GEMINI_API_KEY` secrets.
- When offline or unconfigured, vector retrieval and study fallbacks run locally on-device with zero external network calls.

---

## 3. Device Permissions
- `INTERNET`: Required solely for Supabase Auth/Sync and server-proxied Gemini AI requests.
- `POST_NOTIFICATIONS` (runtime permission): Used solely to notify you when a study material finishes downloading to `Downloads/FacultyConnectAI` via `MediaStore`.
- File and photo selections use Android scoped pickers (`OpenDocument` / Photo Picker); the app never requests broad storage permissions (`READ_EXTERNAL_STORAGE` or `MANAGE_EXTERNAL_STORAGE`).

---

## 4. Data Sharing & Retention
We do not sell personal data or integrate third-party ads or analytics SDKs. Data is processed only by:
1. **Supabase** (authentication, Postgres workspace sync, private storage, and authenticated Edge Functions when configured).
2. **Google Gemini API** (ephemeral academic AI generation/embedding via the `gemini-proxy` Edge Function).

---

## 5. Account & Data Deletion (In-App & Web)

### Option 1: In-App Permanent Account Deletion (Immediate)
1. Sign in to **FacultyConnect AI**.
2. Tap your **Profile / Account badge** in the top-right bar and select **Account & Privacy**.
3. Tap **Delete My Account** and confirm **Delete Forever**.
4. This invokes the authenticated `delete-account` Supabase Edge Function to permanently delete your Supabase Auth identity, `public.users` profile, and user-authored records, and wipes all local Room databases, encrypted tokens, DataStore preferences, and cached comment images on your device.

### Option 2: External Web / Email Deletion Request
If you have uninstalled the app or cannot sign in, you may request permanent deletion of your cloud account and associated `public.users` / authored Q&A records by emailing **`SUPPORT_EMAIL`** from your registered email address with the subject line `"FacultyConnect AI Account Deletion Request"`, or by submitting a deletion request at `https://github.com/ShyamCharanReddy/FacultyConnectAi/issues`. Verified requests are processed within 7 days.

---

## 6. Children's Privacy
**FacultyConnect AI** is intended for university students and faculty (ages 13+) and is not directed to children under 13.
