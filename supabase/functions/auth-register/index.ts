import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

const EMAIL_REGEX = /^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$/;
const REGISTER_WINDOW_MS = 60_000;
const REGISTER_MAX_PER_WINDOW = 8;
const registerAttempts = new Map<string, number[]>();

function allowRegisterAttempt(key: string): boolean {
  const now = Date.now();
  const windowStart = now - REGISTER_WINDOW_MS;
  if (registerAttempts.size > 500) {
    for (const [k, hits] of registerAttempts.entries()) {
      const fresh = hits.filter((ts) => ts > windowStart);
      if (fresh.length === 0) registerAttempts.delete(k);
      else registerAttempts.set(k, fresh);
    }
  }
  const recent = (registerAttempts.get(key) ?? []).filter((ts) => ts > windowStart);
  if (recent.length >= REGISTER_MAX_PER_WINDOW) {
    registerAttempts.set(key, recent);
    return false;
  }
  recent.push(now);
  registerAttempts.set(key, recent);
  return true;
}

interface RegisterBody {
  email?: string;
  password?: string;
  fullName?: string;
  role?: string;
  departmentOrCourse?: string;
  facultyInviteCode?: string;
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }
  if (req.method !== "POST") {
    return Response.json({ error: "Method not allowed" }, { status: 405, headers: corsHeaders });
  }

  try {
    const supabaseUrl = (Deno.env.get("SUPABASE_URL") ?? "").trim();
    const supabaseAnonKey = (Deno.env.get("SUPABASE_ANON_KEY") ?? "").trim();
    const serviceRoleKey = (Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "").trim();

    if (!supabaseUrl || !supabaseAnonKey || !serviceRoleKey) {
      return Response.json({ error: "Server configuration incomplete" }, { status: 500, headers: corsHeaders });
    }

    let body: RegisterBody;
    try {
      body = (await req.json()) as RegisterBody;
    } catch {
      return Response.json({ error: "Invalid JSON request body" }, { status: 400, headers: corsHeaders });
    }

    const email = (body.email ?? "").trim().toLowerCase();
    const password = body.password ?? "";
    const fullName = (body.fullName ?? "").trim();
    const requestedRole = (body.role ?? "STUDENT").trim().toUpperCase();
    const departmentOrCourse = (body.departmentOrCourse ?? "GENERAL").trim().toUpperCase() || "GENERAL";
    const facultyInviteCode = (body.facultyInviteCode ?? "").trim();

    const clientIp = req.headers.get("x-forwarded-for")?.split(",")[0]?.trim() || "unknown";
    if (!allowRegisterAttempt(clientIp) || (email && !allowRegisterAttempt(`email:${email}`))) {
      return Response.json(
        { error: "Too many registration attempts. Please wait a minute and try again." },
        { status: 429, headers: corsHeaders }
      );
    }

    if (!fullName) {
      return Response.json({ error: "Full name is required." }, { status: 400, headers: corsHeaders });
    }
    if (!EMAIL_REGEX.test(email)) {
      return Response.json({ error: "Enter a valid institutional email address." }, { status: 400, headers: corsHeaders });
    }
    if (password.length < 8) {
      return Response.json({ error: "Password must be at least 8 characters." }, { status: 400, headers: corsHeaders });
    }

    const adminClient = createClient(supabaseUrl, serviceRoleKey, {
      auth: { autoRefreshToken: false, persistSession: false },
    });

    let verifiedRole: "STUDENT" | "FACULTY" = "STUDENT";
    if (requestedRole === "FACULTY") {
      if (!facultyInviteCode) {
        return Response.json(
          { error: "Valid institutional Faculty Invite Code required for Faculty registration." },
          { status: 403, headers: corsHeaders }
        );
      }

      const { data: inviteRow, error: inviteErr } = await adminClient
        .from("faculty_invites")
        .select("code")
        .eq("code", facultyInviteCode)
        .eq("is_active", true)
        .maybeSingle();

      if (inviteErr || !inviteRow) {
        return Response.json(
          { error: "Valid institutional Faculty Invite Code required for Faculty registration." },
          { status: 403, headers: corsHeaders }
        );
      }
      verifiedRole = "FACULTY";
    }

    const { data: created, error: createErr } = await adminClient.auth.admin.createUser({
      email,
      password,
      email_confirm: true,
      app_metadata: { role: verifiedRole },
      user_metadata: {
        full_name: fullName,
        role: verifiedRole,
        department_or_course: departmentOrCourse,
      },
    });

    if (createErr || !created?.user) {
      const msg = createErr?.message ?? "Unable to create user account.";
      const status = msg.toLowerCase().includes("already") ? 409 : 400;
      return Response.json({ error: msg, message: msg }, { status, headers: corsHeaders });
    }

    const authClient = createClient(supabaseUrl, supabaseAnonKey, {
      auth: { autoRefreshToken: false, persistSession: false },
    });
    const { data: signInData, error: signInErr } = await authClient.auth.signInWithPassword({ email, password });

    if (signInErr || !signInData?.session?.access_token) {
      return Response.json(
        { error: signInErr?.message ?? "Account created, but automatic sign-in failed. Please sign in manually." },
        { status: 500, headers: corsHeaders }
      );
    }

    return Response.json(
      {
        access_token: signInData.session.access_token,
        refresh_token: signInData.session.refresh_token,
        expires_in: signInData.session.expires_in,
        user: signInData.user ?? created.user,
      },
      { status: 200, headers: corsHeaders }
    );
  } catch {
    return Response.json({ error: "Internal registration error" }, { status: 500, headers: corsHeaders });
  }
});
