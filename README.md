# FacultyConnect AI

**FacultyConnect AI** is a native Android application (Kotlin 2.x, 100% Jetpack Compose Material 3) connecting university students and faculty through **on-device vector RAG**, **real-time duplicate question detection**, **multi-subject study material workspaces**, **course announcements**, **interactive AI unit quizzes**, and **one-click struggle analytics**, backed by an offline-first **Room Single Source of Truth** with optional **Supabase (Postgres + Storage)** cloud sync.

---

## Key Features

### Student Experience
- **Role-Based Auth (`STUDENT` / `FACULTY`)**: Salted SHA-256 local authentication backed by Room + DataStore session persistence (with `DEBUG`-only quick demo accounts).
- **Ask AI & Q&A with 500ms Debounced Duplicate Detection**: Compares draft question embeddings against prior answered course questions using normalized Cosine Similarity (`>= 0.82`) and previews existing resolved threads before submission.
- **Instant Lecture-Grounded First Draft**: Embeds student queries with Google `text-embedding-004` (and deterministic local vector fallback offline), retrieves Top-K matching lecture chunks from Room, and synthesizes cited first-draft answers via Gemini Flash (`gemini-2.5-flash` -> `gemini-1.5-flash`).
- **Multi-Subject Study Material Browser & Downloads**: Browse subjects and unit folders (`Unit 1`–`Unit 5`, `Miscellaneous`), preview notes, download real standards-compliant `.pptx` / `.pdf` / `.docx` / `.txt` files via `MediaStore.Downloads` with Android 13+ notification support and `"Open / Locate"` actions, and collaborate via folder comment threads (with emojis and photo attachments).
- **AI Unit Practice Quiz**: Launch a 5-question lecture-grounded MCQ quiz inside any Unit folder (`Unit 1`–`Unit 5`) with instant explanations and automatic missed-concept logging into Struggle Analytics.
- **Persistent Floating AI Chatbot**: Cross-subject RAG study assistant accessible from any authenticated screen and directly from Course Announcements (*"Ask AI Chatbot about this"*).

### Faculty Experience
- **Q&A Triage Inbox & Reply Review**: Filter student questions (`All`, `Needs Review`, `AI Draft Ready`, `Resolved`), inspect cited lecture excerpts, refine AI drafts using Gemini Flash prompts, and approve official faculty answers in one click.
- **Subject & Study Material CRUD**: Dynamically create/delete subjects, upload device documents (`OpenDocument`) or generate notes-backed `.pptx`/`.pdf`/`.docx`/`.txt` materials that automatically re-chunk and re-index into Room RAG vectors.
- **Course Announcements Broadcast**: Publish pinned `Urgent`, `Assignment`, or `General` notices with file attachments and toggle between one-way faculty broadcasts and interactive class reply threads.
- **One-Click AI Struggle Report**: Aggregates student questions, AI chatbot query logs, and missed unit-quiz concepts into prioritized high-friction topics, misconceptions, and recommended actions via Gemini Flash (with statistical offline fallback) + system share export.

### Hybrid Offline-First + Supabase Sync Architecture
- **Zero-Breakage Local Mode**: Works 100% offline via Room when Supabase keys are blank (top-bar indicator shows `Local Offline Mode`).
- **Bidirectional Cloud Sync**: When `SUPABASE_URL` (`https://`) and `SUPABASE_ANON_KEY` are configured, syncs subjects, generated binary study materials (`study-materials` bucket), Q&A threads, folder comments, and announcements with Supabase Postgres & Storage.

---

## Architecture & Tech Stack

- **Language & UI**: Kotlin `2.2.10`, Jetpack Compose (BOM `2026.02.01`), Material 3, Edge-to-Edge + Predictive Back (`minSdk = 34`, `targetSdk = 36`, `compileSdk = 37`).
- **Architecture**: Clean Architecture + MVVM + Single Source of Truth (`StateFlow` / `SharedFlow`).
- **DI & Persistence**: Dagger-Hilt (`2.57.2`), Room (`2.8.5` with `Float` embedding TypeConverters), Jetpack DataStore Preferences.
- **Networking & Serialization**: Retrofit2 (`2.11.0`), OkHttp3 (`4.12.0`, `Level.NONE` in release), Kotlinx Serialization (`1.7.3`).
- **AI & Vector Search**: Google Generative AI SDK (`generativeai:0.9.0`, Gemini Flash), `text-embedding-004`, on-device normalized Cosine Similarity search, and overlapping text chunking (`ChunkingUtils`).
- **Document Export**: Custom OOXML `.pptx` / `.docx` & `%PDF-1.4` binary generator (`DocumentBinaryGenerator`) saved via scoped `MediaStore.Downloads`.

---

## Project Setup

### 1. Local Configuration (`local.properties`)
Add optional keys to the root `local.properties` file (never commit `local.properties` or signing keystores):

```properties
sdk.dir=/path/to/Android/Sdk

# Optional: Enables live Gemini Flash synthesis & text-embedding-004 vectors
GEMINI_API_KEY=

# Optional: Enables Supabase Postgres + Storage sync (requires https:// URL)
SUPABASE_URL=
SUPABASE_ANON_KEY=

# Optional: Release signing (can also be supplied as environment variables)
RELEASE_STORE_FILE=
RELEASE_STORE_PASSWORD=
RELEASE_KEY_ALIAS=
RELEASE_KEY_PASSWORD=
```

Leave `GEMINI_API_KEY`, `SUPABASE_URL`, and `SUPABASE_ANON_KEY` blank to run fully offline using on-device embeddings and Room persistence.

### 2. Supabase Database, Auth & Storage Setup (Optional)
1. Create a free Supabase project.
2. Open **SQL Editor** in the Supabase Dashboard, paste [supabase_schema.sql](supabase_schema.sql), and run it.
   - Option B RLS policies are active by default (`public.users` scoped to `auth.uid()::text = id`; faculty writes enforced via JWT role claims; `verify_faculty_invite` RPC validates faculty sign-up codes).
   - Under **Authentication -> Providers -> Email**, disable **Confirm email** during demos if you want instant sign-up without inbox confirmation.
3. Copy your `https://<project>.supabase.co` URL and Publishable/Anon key into `local.properties`.

### 3. Deploy the Server-Side Gemini Edge Proxy (Recommended for Production)
Keep `GEMINI_API_KEY` strictly on Supabase servers instead of bundling it inside the Android APK:

```bash
# 1. Link your Supabase project (one-time)
supabase link --project-ref <your-project-ref>

# 2. Store GEMINI_API_KEY securely as a Supabase Edge secret
supabase secrets set GEMINI_API_KEY=<your-gemini-api-key>

# 3. Deploy the authenticated + rate-limited proxy function
supabase functions deploy gemini-proxy
```

Once deployed, authenticated clients automatically route `generateContent` and `embedContent` requests through `${SUPABASE_URL}/functions/v1/gemini-proxy` using the user's Supabase JWT (with direct `GEMINI_API_KEY` fallback only if the Edge Function is not deployed yet).

### 3. Build & Verification Commands

```bash
# Run all JVM unit tests
./gradlew testDebugUnitTest

# Build Debug APK (with debug-only sample seeding)
./gradlew assembleDebug

# Build R8-minified & resource-shrunk Release APK / Play Store AAB
./gradlew assembleRelease
./gradlew bundleRelease
```

---

## Production Security Notes
- **Release Builds Start Empty**: Pre-seeded demo users and sample `CS101`/`CSE226`/`AI301` data in `DatabaseSeeder` and quick-fill demo chips in `AuthScreen` are gated behind `BuildConfig.DEBUG`.
- **Backups Disabled for Secrets**: `android:allowBackup="false"` and explicit exclusion rules prevent local Room databases and DataStore session files from being exported via cloud backup.
- **API Key Hygiene**: For large-scale public distribution on Google Play, proxy Gemini API requests through a backend endpoint (e.g., Supabase Edge Functions) instead of embedding client-side API keys directly in `BuildConfig`.
