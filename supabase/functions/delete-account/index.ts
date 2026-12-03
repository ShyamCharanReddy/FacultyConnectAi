import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }
  if (req.method !== "POST") {
    return Response.json({ error: "Method not allowed" }, { status: 405, headers: corsHeaders });
  }

  try {
    const authHeader = req.headers.get("Authorization");
    if (!authHeader || !authHeader.startsWith("Bearer ")) {
      return Response.json({ error: "Missing Authorization Bearer token" }, { status: 401, headers: corsHeaders });
    }

    const supabaseUrl = (Deno.env.get("SUPABASE_URL") ?? "").trim();
    const supabaseAnonKey = (Deno.env.get("SUPABASE_ANON_KEY") ?? "").trim();
    const serviceRoleKey = (Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "").trim();

    if (!supabaseUrl || !supabaseAnonKey || !serviceRoleKey) {
      return Response.json({ error: "Server configuration incomplete" }, { status: 500, headers: corsHeaders });
    }

    const userClient = createClient(supabaseUrl, supabaseAnonKey, {
      global: { headers: { Authorization: authHeader } },
    });

    const { data: userData, error: userError } = await userClient.auth.getUser();
    if (userError || !userData?.user) {
      return Response.json({ error: "Invalid or expired Supabase session JWT" }, { status: 401, headers: corsHeaders });
    }

    const userId = userData.user.id;
    const adminClient = createClient(supabaseUrl, serviceRoleKey, {
      auth: { autoRefreshToken: false, persistSession: false },
    });

    // Clean up user-owned records before deleting the Auth identity.
    const userDisplayName = (userData.user.user_metadata?.full_name as string | undefined)?.trim();
    const cleanupOps = [
      adminClient.from("folder_comments").delete().eq("author_id", userId),
      adminClient.from("announcement_comments").delete().eq("author_id", userId),
      adminClient.from("student_query_logs").delete().eq("author_id", userId),
      adminClient.from("answers").delete().eq("author_id", userId),
      adminClient.from("questions").delete().eq("author_id", userId),
    ];

    if (userDisplayName && userData.user.app_metadata?.role === "FACULTY") {
      cleanupOps.push(
        adminClient.from("study_materials").delete().eq("uploaded_by", userDisplayName),
        adminClient.from("announcements").delete().eq("author_name", userDisplayName),
        adminClient.from("subjects").delete().eq("created_by", userDisplayName)
      );
    }
    cleanupOps.push(adminClient.from("users").delete().eq("id", userId));

    for (const op of cleanupOps) {
      const { error } = await op;
      if (error) {
        return Response.json(
          { error: "Failed to clean up user data." },
          { status: 500, headers: corsHeaders }
        );
      }
    }

    // Best-effort removal of Storage objects owned by this user in study-materials bucket.
    const { data: ownedObjects } = await adminClient
      .schema("storage")
      .from("objects")
      .select("name")
      .eq("bucket_id", "study-materials")
      .eq("owner", userId);

    const objectPaths = (ownedObjects ?? [])
      .map((obj: { name?: string }) => obj.name)
      .filter((name): name is string => Boolean(name));
    if (objectPaths.length > 0) {
      const { error: storageErr } = await adminClient.storage
        .from("study-materials")
        .remove(objectPaths);
      if (storageErr) {
        return Response.json(
          { error: "Failed to remove uploaded study materials." },
          { status: 500, headers: corsHeaders }
        );
      }
    }

    const { error: deleteErr } = await adminClient.auth.admin.deleteUser(userId);
    if (deleteErr) {
      return Response.json(
        { error: "Unable to complete account deletion." },
        { status: 500, headers: corsHeaders }
      );
    }

    return Response.json({ deleted: true }, { status: 200, headers: corsHeaders });
  } catch {
    return Response.json({ error: "Internal server error" }, { status: 500, headers: corsHeaders });
  }
});
