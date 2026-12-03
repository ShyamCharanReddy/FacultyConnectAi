-- =============================================================================
-- FacultyConnect AI — Supabase Free-Tier Cloud Schema (Postgres + Storage + Auth)
-- Hardened Play Store Release Schema:
--   - Faculty roles verified server-side in `auth-register` Edge Function & stamped in app_metadata
--   - All faculty RLS policies check app_metadata ONLY (never client-editable user_metadata)
--   - Private study-materials bucket with MIME & size caps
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
    embedding jsonb not null,
    material_id text
);
alter table public.lecture_chunks add column if not exists material_id text;

-- 5. Questions (matches QuestionEntity)
create table if not exists public.questions (
    id text primary key,
    course_code text not null,
    title text not null,
    body text not null,
    author_name text not null,
    author_id text default auth.uid()::text,
    created_at bigint not null,
    status text not null,
    embedding jsonb not null
);
alter table public.questions add column if not exists author_id text default auth.uid()::text;

-- 6. Answers (matches AnswerEntity)
create table if not exists public.answers (
    id text primary key,
    question_id text not null references public.questions(id) on delete cascade,
    author_name text not null,
    author_id text default auth.uid()::text,
    content text not null,
    created_at bigint not null,
    is_ai_draft boolean not null default false,
    is_approved boolean not null default false,
    cited_sources jsonb not null default '[]'::jsonb
);
alter table public.answers add column if not exists author_id text default auth.uid()::text;

-- 7. Folder Comments (matches FolderCommentEntity)
create table if not exists public.folder_comments (
    id text primary key,
    subject_code text not null,
    folder_category text not null,
    author_name text not null,
    author_id text default auth.uid()::text,
    author_role text not null,
    message_text text not null,
    image_uri text,
    created_at bigint not null
);
alter table public.folder_comments add column if not exists author_id text default auth.uid()::text;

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
    author_id text default auth.uid()::text,
    author_role text not null,
    comment_text text not null,
    created_at bigint not null
);
alter table public.announcement_comments add column if not exists author_id text default auth.uid()::text;

-- 10. Student Query & Quiz Miss Logs (matches StudentQueryLogEntity)
create table if not exists public.student_query_logs (
    id text primary key,
    subject_code text not null,
    student_name text not null,
    author_id text default auth.uid()::text,
    query_text text not null,
    matched_lecture_title text,
    similarity_score real not null default 0.0,
    is_question_submission boolean not null default false,
    timestamp bigint not null
);
alter table public.student_query_logs add column if not exists author_id text default auth.uid()::text;

-- 11. Faculty Invite Guardrail Table + Server-Side Role Assignment Trigger
create table if not exists public.faculty_invites (
    code text primary key,
    department text not null default 'ALL',
    is_active boolean not null default true,
    created_at bigint not null
);

alter table public.faculty_invites enable row level security;

drop policy if exists "Deny direct listing of faculty_invites" on public.faculty_invites;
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

revoke execute on function public.verify_faculty_invite(text) from public, anon, authenticated;
grant execute on function public.verify_faculty_invite(text) to service_role;

-- Server-side FACULTY invite verification & app_metadata.role assignment are handled
-- by the `auth-register` Edge Function (using service_role + auth.admin.createUser),
-- avoiding restricted DDL triggers on Supabase-managed `auth.users`.
drop function if exists public.assign_verified_app_role() cascade;

-- Prevents authenticated clients from changing role/email/id on public.users via UPDATE.
create or replace function public.prevent_user_privilege_escalation()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
    if current_user not in ('postgres', 'service_role', 'supabase_admin') then
        new.role := old.role;
        new.email := old.email;
    end if;
    return new;
end;
$$;

drop trigger if exists trg_prevent_user_privilege_escalation on public.users;
create trigger trg_prevent_user_privilege_escalation
before update on public.users
for each row execute function public.prevent_user_privilege_escalation();

-- Example seed invite (replace/rotate before production launch):
insert into public.faculty_invites (code, department, is_active, created_at)
values ('FACULTY-2026', 'ALL', true, extract(epoch from now())::bigint * 1000)
on conflict (code) do nothing;

-- Indexes for fast subject/course filtering
create index if not exists idx_study_materials_subject on public.study_materials(subject_code, folder_category);
create index if not exists idx_lecture_chunks_material on public.lecture_chunks(material_id);
create index if not exists idx_questions_course on public.questions(course_code, created_at desc);
create index if not exists idx_announcements_pinned on public.announcements(is_pinned desc, created_at desc);
create index if not exists idx_folder_comments_folder on public.folder_comments(subject_code, folder_category);

-- =============================================================================
-- Private Supabase Storage Bucket for PPT/PDF Study Materials
-- =============================================================================
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values (
    'study-materials',
    'study-materials',
    false,
    26214400,
    array[
        'application/pdf',
        'application/vnd.openxmlformats-officedocument.presentationml.presentation',
        'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
        'text/plain',
        'text/markdown',
        'image/jpeg',
        'image/png'
    ]
)
on conflict (id) do update
set public = false,
    file_size_limit = excluded.file_size_limit,
    allowed_mime_types = excluded.allowed_mime_types;

-- =============================================================================
-- Row Level Security (RLS) Policies — app_metadata Only (Tamper-Resistant JWT)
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

-- public.users: Users manage only their own non-privileged profile fields (role must match app_metadata)
drop policy if exists "Users select own profile" on public.users;
create policy "Users select own profile"
on public.users for select
using (auth.uid()::text = id);

drop policy if exists "Users insert own profile" on public.users;
create policy "Users insert own profile"
on public.users for insert
with check (
    auth.uid()::text = id
    and role = coalesce(auth.jwt() -> 'app_metadata' ->> 'role', 'STUDENT')
);

drop policy if exists "Users update own profile" on public.users;
create policy "Users update own profile"
on public.users for update
using (auth.uid()::text = id)
with check (
    auth.uid()::text = id
    and role = coalesce(auth.jwt() -> 'app_metadata' ->> 'role', 'STUDENT')
);

-- Subjects: all authenticated users read; verified Faculty manage
drop policy if exists "Authenticated read subjects" on public.subjects;
create policy "Authenticated read subjects"
on public.subjects for select
using (auth.role() = 'authenticated');

drop policy if exists "Faculty manage subjects" on public.subjects;
create policy "Faculty manage subjects"
on public.subjects for all
using ((auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY')
with check ((auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY');

-- Study Materials: all authenticated users read; verified Faculty manage
drop policy if exists "Authenticated read study_materials" on public.study_materials;
create policy "Authenticated read study_materials"
on public.study_materials for select
using (auth.role() = 'authenticated');

drop policy if exists "Faculty manage study_materials" on public.study_materials;
create policy "Faculty manage study_materials"
on public.study_materials for all
using ((auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY')
with check ((auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY');

-- Lecture Chunks (RAG): all authenticated users read; verified Faculty manage
drop policy if exists "Authenticated read lecture_chunks" on public.lecture_chunks;
create policy "Authenticated read lecture_chunks"
on public.lecture_chunks for select
using (auth.role() = 'authenticated');

drop policy if exists "Faculty manage lecture_chunks" on public.lecture_chunks;
create policy "Faculty manage lecture_chunks"
on public.lecture_chunks for all
using ((auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY')
with check ((auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY');

-- Questions: authenticated users read/insert own; only author or Faculty update/delete
drop policy if exists "Authenticated read questions" on public.questions;
create policy "Authenticated read questions"
on public.questions for select
using (auth.role() = 'authenticated');

drop policy if exists "Authenticated create questions" on public.questions;
create policy "Authenticated create questions"
on public.questions for insert
with check (
    auth.role() = 'authenticated'
    and (
        author_id = auth.uid()::text
        or (auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY'
    )
);

drop policy if exists "Authenticated update questions" on public.questions;
create policy "Owner or Faculty update questions"
on public.questions for update
using (
    auth.uid()::text = author_id
    or (auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY'
)
with check (
    auth.uid()::text = author_id
    or (auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY'
);

drop policy if exists "Owner or Faculty delete questions" on public.questions;
create policy "Owner or Faculty delete questions"
on public.questions for delete
using (
    auth.uid()::text = author_id
    or (auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY'
);

-- Answers: students/AI drafts can insert unapproved drafts only; only Faculty approve/update/delete
drop policy if exists "Authenticated read answers" on public.answers;
create policy "Authenticated read answers"
on public.answers for select
using (auth.role() = 'authenticated');

drop policy if exists "Authenticated insert answers" on public.answers;
create policy "Authenticated insert answers"
on public.answers for insert
with check (
    auth.role() = 'authenticated'
    and author_id = auth.uid()::text
    and (
        is_approved = false
        or (auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY'
    )
);

drop policy if exists "Faculty update/delete answers" on public.answers;
drop policy if exists "Faculty update answers" on public.answers;
create policy "Faculty update answers"
on public.answers for update
using ((auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY')
with check ((auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY');

drop policy if exists "Faculty delete answers" on public.answers;
create policy "Faculty delete answers"
on public.answers for delete
using ((auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY');

-- Folder Comments: author cannot spoof FACULTY role; author or Faculty can delete
drop policy if exists "Authenticated read folder_comments" on public.folder_comments;
create policy "Authenticated read folder_comments"
on public.folder_comments for select
using (auth.role() = 'authenticated');

drop policy if exists "Authenticated insert folder_comments" on public.folder_comments;
create policy "Authenticated insert folder_comments"
on public.folder_comments for insert
with check (
    auth.role() = 'authenticated'
    and author_id = auth.uid()::text
    and (
        upper(author_role) <> 'FACULTY'
        or (auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY'
    )
);

drop policy if exists "Owner or Faculty delete folder_comments" on public.folder_comments;
create policy "Owner or Faculty delete folder_comments"
on public.folder_comments for delete
using (
    auth.uid()::text = author_id
    or (auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY'
);

-- Announcements & Replies
drop policy if exists "Authenticated read announcements" on public.announcements;
create policy "Authenticated read announcements"
on public.announcements for select
using (auth.role() = 'authenticated');

drop policy if exists "Faculty manage announcements" on public.announcements;
create policy "Faculty manage announcements"
on public.announcements for all
using ((auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY')
with check ((auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY');

drop policy if exists "Authenticated read announcement_comments" on public.announcement_comments;
create policy "Authenticated read announcement_comments"
on public.announcement_comments for select
using (auth.role() = 'authenticated');

drop policy if exists "Allowed announcement replies" on public.announcement_comments;
create policy "Allowed announcement replies"
on public.announcement_comments for insert
with check (
    auth.role() = 'authenticated'
    and author_id = auth.uid()::text
    and (
        upper(author_role) <> 'FACULTY'
        or (auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY'
    )
    and exists (
        select 1 from public.announcements a
        where a.id = announcement_id
          and (
              a.allow_student_comments = true
              or (auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY'
          )
    )
);

drop policy if exists "Owner or Faculty delete announcement_comments" on public.announcement_comments;
create policy "Owner or Faculty delete announcement_comments"
on public.announcement_comments for delete
using (
    auth.uid()::text = author_id
    or (auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY'
);

-- Student Query & Quiz Miss Logs
drop policy if exists "Authenticated insert query logs" on public.student_query_logs;
create policy "Authenticated insert query logs"
on public.student_query_logs for insert
with check (
    auth.role() = 'authenticated'
    and author_id = auth.uid()::text
);

drop policy if exists "Faculty read query logs" on public.student_query_logs;
create policy "Faculty read query logs"
on public.student_query_logs for select
using ((auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY');

drop policy if exists "Owner or Faculty delete query logs" on public.student_query_logs;
create policy "Owner or Faculty delete query logs"
on public.student_query_logs for delete
using (
    auth.uid()::text = author_id
    or (auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY'
);

-- Storage bucket (`study-materials`)
drop policy if exists "Authenticated read study-materials bucket" on storage.objects;
create policy "Authenticated read study-materials bucket"
on storage.objects for select
using (bucket_id = 'study-materials' and auth.role() = 'authenticated');

drop policy if exists "Faculty upload study-materials bucket" on storage.objects;
create policy "Faculty upload study-materials bucket"
on storage.objects for insert
with check (
    bucket_id = 'study-materials'
    and (auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY'
);

drop policy if exists "Faculty update study-materials bucket" on storage.objects;
create policy "Faculty update study-materials bucket"
on storage.objects for update
using (
    bucket_id = 'study-materials'
    and (auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY'
);

drop policy if exists "Faculty delete study-materials bucket" on storage.objects;
create policy "Faculty delete study-materials bucket"
on storage.objects for delete
using (
    bucket_id = 'study-materials'
    and (auth.jwt() -> 'app_metadata' ->> 'role') = 'FACULTY'
);
