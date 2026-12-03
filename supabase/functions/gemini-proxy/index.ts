import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const RATE_LIMIT_WINDOW_MS = 60_000;
const RATE_LIMIT_MAX_REQUESTS = 30;
const MAX_TEXT_CHARS = 16_000;
const MAX_SYSTEM_PROMPT_CHARS = 12_000;
const MAX_OUTPUT_TOKENS = 1024;

const ALLOWED_GEN_MODELS = new Map<string, string>([
  ["gemini-2.5-flash", "gemini-2.5-flash"],
  ["gemini-1.5-flash", "gemini-1.5-flash"],
]);
const ALLOWED_EMBED_MODELS = new Map<string, string>([
  ["models/text-embedding-004", "text-embedding-004"],
  ["text-embedding-004", "text-embedding-004"],
]);
const ALLOWED_TASK_TYPES = new Set(["RETRIEVAL_DOCUMENT", "RETRIEVAL_QUERY"]);

const requestLogByUser = new Map<string, number[]>();

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

interface ProxyRequestBody {
  action: "generateContent" | "embedContent";
  model?: string;
  systemPrompt?: string;
  userPrompt?: string;
  temperature?: number;
  responseMimeType?: string;
  text?: string;
  taskType?: "RETRIEVAL_DOCUMENT" | "RETRIEVAL_QUERY";
}

function checkRateLimit(userId: string): boolean {
  const now = Date.now();
  const windowStart = now - RATE_LIMIT_WINDOW_MS;

  // Prune expired entries across inactive users to keep isolate memory bounded.
  if (requestLogByUser.size > 500) {
    for (const [uid, timestamps] of requestLogByUser.entries()) {
      const fresh = timestamps.filter((ts) => ts > windowStart);
      if (fresh.length === 0) {
        requestLogByUser.delete(uid);
      } else {
        requestLogByUser.set(uid, fresh);
      }
    }
  }

  const recent = (requestLogByUser.get(userId) ?? []).filter((ts) => ts > windowStart);
  if (recent.length >= RATE_LIMIT_MAX_REQUESTS) {
    requestLogByUser.set(userId, recent);
    return false;
  }
  recent.push(now);
  requestLogByUser.set(userId, recent);
  return true;
}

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
    const geminiApiKey = (Deno.env.get("GEMINI_API_KEY") ?? "").trim();

    if (!supabaseUrl || !supabaseAnonKey || !geminiApiKey) {
      return Response.json({ error: "Server configuration incomplete" }, { status: 500, headers: corsHeaders });
    }

    const supabase = createClient(supabaseUrl, supabaseAnonKey, {
      global: { headers: { Authorization: authHeader } },
    });

    const { data: userData, error: userError } = await supabase.auth.getUser();
    if (userError || !userData?.user) {
      return Response.json({ error: "Invalid or expired Supabase session JWT" }, { status: 401, headers: corsHeaders });
    }

    if (!checkRateLimit(userData.user.id)) {
      return Response.json(
        { error: "Rate limit exceeded (max 30 requests/minute per user)." },
        { status: 429, headers: corsHeaders }
      );
    }

    let body: ProxyRequestBody;
    try {
      body = (await req.json()) as ProxyRequestBody;
    } catch {
      return Response.json({ error: "Invalid JSON request body" }, { status: 400, headers: corsHeaders });
    }

    if (body.action === "embedContent") {
      const text = typeof body.text === "string" ? body.text.trim() : "";
      if (!text) {
        return Response.json({ error: "Text is required for embedContent" }, { status: 400, headers: corsHeaders });
      }
      if (text.length > MAX_TEXT_CHARS) {
        return Response.json({ error: `Text exceeds max ${MAX_TEXT_CHARS} chars` }, { status: 400, headers: corsHeaders });
      }

      const requestedModel = body.model?.trim() || "models/text-embedding-004";
      const safeModelId = ALLOWED_EMBED_MODELS.get(requestedModel);
      if (!safeModelId) {
        return Response.json({ error: "Unsupported embedding model" }, { status: 400, headers: corsHeaders });
      }
      const taskType = body.taskType && ALLOWED_TASK_TYPES.has(body.taskType)
        ? body.taskType
        : "RETRIEVAL_QUERY";

      const upstreamResp = await fetch(
        `https://generativelanguage.googleapis.com/v1beta/models/${safeModelId}:embedContent?key=${encodeURIComponent(geminiApiKey)}`,
        {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          signal: AbortSignal.timeout(25_000),
          body: JSON.stringify({
            model: `models/${safeModelId}`,
            content: { parts: [{ text }] },
            taskType,
          }),
        }
      );

      let payload: Record<string, any> | null = null;
      try {
        payload = await upstreamResp.json();
      } catch {
        payload = null;
      }
      if (!upstreamResp.ok) {
        return Response.json(
          { error: payload?.error?.message ?? `Upstream embedding error (HTTP ${upstreamResp.status})` },
          { status: upstreamResp.status, headers: corsHeaders }
        );
      }

      return Response.json(
        { values: payload?.embedding?.values ?? [] },
        { status: 200, headers: corsHeaders }
      );
    }

    if (body.action === "generateContent") {
      const userPrompt = typeof body.userPrompt === "string" ? body.userPrompt.trim() : "";
      if (!userPrompt) {
        return Response.json({ error: "userPrompt is required for generateContent" }, { status: 400, headers: corsHeaders });
      }
      if (userPrompt.length > MAX_TEXT_CHARS) {
        return Response.json({ error: `userPrompt exceeds max ${MAX_TEXT_CHARS} chars` }, { status: 400, headers: corsHeaders });
      }

      const systemPrompt = typeof body.systemPrompt === "string" ? body.systemPrompt.trim() : "";
      if (systemPrompt.length > MAX_SYSTEM_PROMPT_CHARS) {
        return Response.json({ error: `systemPrompt exceeds max ${MAX_SYSTEM_PROMPT_CHARS} chars` }, { status: 400, headers: corsHeaders });
      }

      const requestedModel = body.model?.trim() || "gemini-2.5-flash";
      const safeModelId = ALLOWED_GEN_MODELS.get(requestedModel);
      if (!safeModelId) {
        return Response.json({ error: "Unsupported generation model" }, { status: 400, headers: corsHeaders });
      }

      const generationConfig: Record<string, unknown> = {
        maxOutputTokens: MAX_OUTPUT_TOKENS,
      };
      if (typeof body.temperature === "number" && Number.isFinite(body.temperature)) {
        generationConfig.temperature = Math.min(Math.max(body.temperature, 0), 2);
      }
      if (body.responseMimeType === "application/json" || body.responseMimeType === "text/plain") {
        generationConfig.responseMimeType = body.responseMimeType;
      }

      const geminiPayload: Record<string, unknown> = {
        contents: [{ role: "user", parts: [{ text: userPrompt }] }],
        generationConfig,
      };
      if (systemPrompt.length > 0) {
        geminiPayload.systemInstruction = { parts: [{ text: systemPrompt }] };
      }

      const upstreamResp = await fetch(
        `https://generativelanguage.googleapis.com/v1beta/models/${safeModelId}:generateContent?key=${encodeURIComponent(geminiApiKey)}`,
        {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          signal: AbortSignal.timeout(25_000),
          body: JSON.stringify(geminiPayload),
        }
      );

      let payload: Record<string, any> | null = null;
      try {
        payload = await upstreamResp.json();
      } catch {
        payload = null;
      }
      if (!upstreamResp.ok) {
        return Response.json(
          { error: payload?.error?.message ?? `Upstream Gemini error (HTTP ${upstreamResp.status})` },
          { status: upstreamResp.status, headers: corsHeaders }
        );
      }

      const text =
        payload?.candidates?.[0]?.content?.parts
          ?.map((p: { text?: string }) => p.text ?? "")
          ?.join("")
          ?.trim() ?? "";

      return Response.json({ text }, { status: 200, headers: corsHeaders });
    }

    return Response.json({ error: "Unsupported proxy action" }, { status: 400, headers: corsHeaders });
  } catch {
    return Response.json(
      { error: "Internal proxy error" },
      { status: 500, headers: corsHeaders }
    );
  }
});
