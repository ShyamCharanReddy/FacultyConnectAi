-- =============================================================================
-- FacultyConnect AI — Supabase Free-Tier Cloud Schema (Postgres + Storage + Auth)
-- Run this SQL inside the Supabase Dashboard -> SQL Editor for your project.
--
-- TIP (Development & Demos):
-- In Supabase Dashboard -> Authentication -> Providers -> Email, disable
-- "Confirm email" during development/demos if you want instant sign-up without
-- email verification. When "Confirm email" is enabled, the app displays a
-- confirmation banner asking the user to verify their inbox before signing in.
-- =============================================================================

-- 1. Users (matches UserEntity)
create table if not exists public.users (
    id text primary key,
    full_name text not null,
    email text not null unique,
    password_hash text not null,
    role text not null check (role in ('STUDENT', 'FACULTY')),
    department_or_course text not null default 'CS101',
    created_at bigint not null
);

-- 2. Subjects (matches SubjectEntity)
create table if not exists public.subjects (
    code text primary key,
    name text not null,
    description text not null default '',
    created_by text not null,
    created_at bigint not null
);

-- 3. Study Materials (matches StudyMaterialEntity + cloud storage_url)
create table if not exists public.study_materials (
    id text primary key,
    subject_code text not null references public.subjects(code) on delete cascade,
    subject_name text not null,
    folder_category text not null,
    title text not null,
    file_name text not null,
    file_extension text not null,
    mime_type text not null,
    content_body text not null,
    local_uri text,
    storage_url text,
    file_size_label text not null default '1 KB',
    uploaded_by text not null,
    updated_at bigint not null
);

-- 4. Lecture Chunks for RAG (matches LectureChunkEntity)
create table if not exists public.lecture_chunks (
    id text primary key,
    course_code text not null,
    lecture_title text not null,
    content text not null,
    embedding jsonb not null
);

-- 5. Questions (matches QuestionEntity)
create table if not exists public.questions (
    id text primary key,
    course_code text not null,
    title text not null,
    body text not null,
    author_name text not null,
    created_at bigint not null,
    status text not null,
    embedding jsonb not null
);

-- 6. Answers (matches AnswerEntity)
create table if not exists public.answers (
    id text primary key,
    question_id text not null references public.questions(id) on delete cascade,
    author_name text not null,
    content text not null,
    created_at bigint not null,
    is_ai_draft boolean not null default false,
    is_approved boolean not null default false,
    cited_sources jsonb not null default '[]'::jsonb
);

-- 7. Folder Comments (matches FolderCommentEntity)
create table if not exists public.folder_comments (
    id text primary key,
    subject_code text not null,
    folder_category text not null,
    author_name text not null,
    author_role text not null,
    message_text text not null,
    image_uri text,
    created_at bigint not null
);

-- 8. Announcements (matches AnnouncementEntity)
create table if not exists public.announcements (
    id text primary key,
    subject_code text not null default 'ALL',
    title text not null,
    body text not null,
    priority text not null check (priority in ('URGENT', 'ASSIGNMENT', 'GENERAL')),
    is_pinned boolean not null default false,
    allow_student_comments boolean not null default true,
    attachment_name text,
    attachment_uri text,
    author_name text not null,
    created_at bigint not null
);

-- 9. Announcement Replies (matches AnnouncementCommentEntity)
create table if not exists public.announcement_comments (
    id text primary key,
    announcement_id text not null references public.announcements(id) on delete cascade,
    author_name text not null,
    author_role text not null,
    comment_text text not null,
    created_at bigint not null
);

-- 10. Student Query & Quiz Miss Logs (matches StudentQueryLogEntity)
create table if not exists public.student_query_logs (
    id text primary key,
    subject_code text not null,
    student_name text not null,
    query_text text not null,
    matched_lecture_title text,
    similarity_score real not null default 0.0,
    is_question_submission boolean not null default false,
    timestamp bigint not null
);

-- 11. Faculty Invite Guardrail Table + RPC Validator
create table if not exists public.faculty_invites (
    code text primary key,
    department text not null default 'ALL',
    is_active boolean not null default true,
    created_at bigint not null
);

alter table public.faculty_invites enable row level security;

-- Never allow clients to list invite codes directly; validate individually via SECURITY DEFINER RPC.
create policy "Deny direct listing of faculty_invites"
on public.faculty_invites for all
using (false)
with check (false);

create or replace function public.verify_faculty_invite(invite_code text)
returns boolean
language sql
security definer
set search_path = public
as $$
    select exists (
        select 1
        from public.faculty_invites
        where code = trim(invite_code)
          and is_active = true
    );
$$;

grant execute on function public.verify_faculty_invite(text) to anon, authenticated;

-- Example seed invite (replace/rotate before production launch):
insert into public.faculty_invites (code, department, is_active, created_at)
values ('FACULTY-2026', 'ALL', true, extract(epoch from now())::bigint * 1000)
on conflict (code) do nothing;

-- Indexes for fast subject/course filtering
create index if not exists idx_study_materials_subject on public.study_materials(subject_code, folder_category);
create index if not exists idx_questions_course on public.questions(course_code, created_at desc);
create index if not exists idx_announcements_pinned on public.announcements(is_pinned desc, created_at desc);
create index if not exists idx_folder_comments_folder on public.folder_comments(subject_code, folder_category);

-- =============================================================================
-- Supabase Storage Bucket for PPT/PDF Study Materials
-- =============================================================================
insert into storage.buckets (id, name, public)
values ('study-materials', 'study-materials', true)
on conflict (id) do nothing;

-- =============================================================================
-- Row Level Security (RLS) Policies — Real Supabase Auth JWT Enforcement
-- Role checks inspect `coalesce(auth.jwt() -> 'user_metadata' ->> 'role', auth.jwt() -> 'app_metadata' ->> 'role')`
-- so roles assigned during `/auth/v1/signup` work cleanly out-of-the-box.
-- =============================================================================
alter table public.users enable row level security;
alter table public.subjects enable row level security;
alter table public.study_materials enable row level security;
alter table public.lecture_chunks enable row level security;
alter table public.questions enable row level security;
alter table public.answers enable row level security;
alter table public.folder_comments enable row level security;
alter table public.announcements enable row level security;
alter table public.announcement_comments enable row level security;
alter table public.student_query_logs enable row level security;

-- Authenticated users can read/insert/update ONLY their own `public.users` row;
-- anonymous callers never have access to user profiles or password_hash columns.
create policy "Users select own profile"
on public.users for select
using (auth.uid()::text = id);

create policy "Users insert own profile"
on public.users for insert
with check (auth.uid()::text = id);

create policy "Users update own profile"
on public.users for update
using (auth.uid()::text = id)
with check (auth.uid()::text = id);

-- Subjects: all authenticated users read; Faculty manage
create policy "Authenticated read subjects"
on public.subjects for select
using (auth.role() = 'authenticated');

create policy "Faculty manage subjects"
on public.subjects for all
using (coalesce(auth.jwt() -> 'user_metadata' ->> 'role', auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY')
with check (coalesce(auth.jwt() -> 'user_metadata' ->> 'role', auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY');

-- Study Materials: all authenticated users read; Faculty manage
create policy "Authenticated read study_materials"
on public.study_materials for select
using (auth.role() = 'authenticated');

create policy "Faculty manage study_materials"
on public.study_materials for all
using (coalesce(auth.jwt() -> 'user_metadata' ->> 'role', auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY')
with check (coalesce(auth.jwt() -> 'user_metadata' ->> 'role', auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY');

-- Lecture Chunks (RAG): all authenticated users read; Faculty manage
create policy "Authenticated read lecture_chunks"
on public.lecture_chunks for select
using (auth.role() = 'authenticated');

create policy "Faculty manage lecture_chunks"
on public.lecture_chunks for all
using (coalesce(auth.jwt() -> 'user_metadata' ->> 'role', auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY')
with check (coalesce(auth.jwt() -> 'user_metadata' ->> 'role', auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY');

-- Questions & Answers
create policy "Authenticated read questions"
on public.questions for select
using (auth.role() = 'authenticated');

create policy "Authenticated create questions"
on public.questions for insert
with check (auth.role() = 'authenticated');

create policy "Authenticated update questions"
on public.questions for update
using (auth.role() = 'authenticated');

create policy "Authenticated read answers"
on public.answers for select
using (auth.role() = 'authenticated');

create policy "Authenticated insert answers"
on public.answers for insert
with check (auth.role() = 'authenticated');

create policy "Faculty update/delete answers"
on public.answers for update
using (coalesce(auth.jwt() -> 'user_metadata' ->> 'role', auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY');

-- Folder Comments
create policy "Authenticated read folder_comments"
on public.folder_comments for select
using (auth.role() = 'authenticated');

create policy "Authenticated insert folder_comments"
on public.folder_comments for insert
with check (auth.role() = 'authenticated');

-- Announcements & Replies
create policy "Authenticated read announcements"
on public.announcements for select
using (auth.role() = 'authenticated');

create policy "Faculty manage announcements"
on public.announcements for all
using (coalesce(auth.jwt() -> 'user_metadata' ->> 'role', auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY')
with check (coalesce(auth.jwt() -> 'user_metadata' ->> 'role', auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY');

create policy "Authenticated read announcement_comments"
on public.announcement_comments for select
using (auth.role() = 'authenticated');

create policy "Allowed announcement replies"
on public.announcement_comments for insert
with check (
    auth.role() = 'authenticated'
    and exists (
        select 1 from public.announcements a
        where a.id = announcement_id
          and (
              a.allow_student_comments = true
              or coalesce(auth.jwt() -> 'user_metadata' ->> 'role', auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY'
          )
    )
);

-- Student Query & Quiz Miss Logs
create policy "Authenticated insert query logs"
on public.student_query_logs for insert
with check (auth.role() = 'authenticated');

create policy "Faculty read query logs"
on public.student_query_logs for select
using (coalesce(auth.jwt() -> 'user_metadata' ->> 'role', auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY');

-- Storage bucket (`study-materials`)
create policy "Authenticated read study-materials bucket"
on storage.objects for select
using (bucket_id = 'study-materials' and auth.role() = 'authenticated');

create policy "Faculty upload study-materials bucket"
on storage.objects for insert
with check (
    bucket_id = 'study-materials'
    and coalesce(auth.jwt() -> 'user_metadata' ->> 'role', auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY'
);

create policy "Faculty update study-materials bucket"
on storage.objects for update
using (
    bucket_id = 'study-materials'
    and coalesce(auth.jwt() -> 'user_metadata' ->> 'role', auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY'
);

create policy "Faculty delete study-materials bucket"
on storage.objects for delete
using (
    bucket_id = 'study-materials'
    and coalesce(auth.jwt() -> 'user_metadata' ->> 'role', auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY'
);

-- =============================================================================
-- OPTIONAL Classroom Sync Fallback (Local-Only Auth without Supabase GoTrue)
-- Only if running local Room auth without Supabase Auth tokens, drop the strict
-- policies above and uncomment:
--   create policy "Allow anon workspace sync subjects" on public.subjects for all using (true) with check (true);
--   create policy "Allow anon workspace sync study_materials" on public.study_materials for all using (true) with check (true);
--   create policy "Allow anon workspace sync questions" on public.questions for all using (true) with check (true);
--   create policy "Allow anon workspace sync answers" on public.answers for all using (true) with check (true);
--   create policy "Allow anon workspace sync folder_comments" on public.folder_comments for all using (true) with check (true);
--   create policy "Allow anon workspace sync announcements" on public.announcements for all using (true) with check (true);
--   create policy "Allow anon workspace sync announcement_comments" on public.announcement_comments for all using (true) with check (true);
-- =============================================================================
