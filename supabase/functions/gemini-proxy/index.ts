import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const RATE_LIMIT_WINDOW_MS = 60_000;
const RATE_LIMIT_MAX_REQUESTS = 30;
const requestLogByUser = new Map<string, number[]>();

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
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

  try {
    const authHeader = req.headers.get("Authorization");
    if (!authHeader || !authHeader.startsWith("Bearer ")) {
      return Response.json({ error: "Missing Authorization Bearer token" }, { status: 401, headers: corsHeaders });
    }

    const supabaseUrl = Deno.env.get("SUPABASE_URL") ?? "";
    const supabaseAnonKey = Deno.env.get("SUPABASE_ANON_KEY") ?? "";
    const geminiApiKey = Deno.env.get("GEMINI_API_KEY") ?? "";

    if (!geminiApiKey) {
      return Response.json({ error: "Server GEMINI_API_KEY secret not configured" }, { status: 500, headers: corsHeaders });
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

    const body = (await req.json()) as ProxyRequestBody;

    if (body.action === "embedContent") {
      const text = (body.text ?? "").trim();
      if (!text) {
        return Response.json({ error: "Text is required for embedContent" }, { status: 400, headers: corsHeaders });
      }
      const model = body.model ?? "models/text-embedding-004";
      const upstreamResp = await fetch(
        `https://generativelanguage.googleapis.com/v1beta/${model}:embedContent?key=${encodeURIComponent(geminiApiKey)}`,
        {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({
            model,
            content: { parts: [{ text }] },
            taskType: body.taskType ?? "RETRIEVAL_QUERY",
          }),
        }
      );

      const payload = await upstreamResp.json();
      if (!upstreamResp.ok) {
        return Response.json(
          { error: payload?.error?.message ?? "Upstream embedding error" },
          { status: upstreamResp.status, headers: corsHeaders }
        );
      }

      return Response.json(
        { values: payload?.embedding?.values ?? [] },
        { status: 200, headers: corsHeaders }
      );
    }

    if (body.action === "generateContent") {
      const userPrompt = (body.userPrompt ?? "").trim();
      if (!userPrompt) {
        return Response.json({ error: "userPrompt is required for generateContent" }, { status: 400, headers: corsHeaders });
      }
      const model = body.model ?? "gemini-2.5-flash";
      const generationConfig: Record<string, unknown> = {};
      if (typeof body.temperature === "number") {
        generationConfig.temperature = body.temperature;
      }
      if (body.responseMimeType) {
        generationConfig.responseMimeType = body.responseMimeType;
      }

      const geminiPayload: Record<string, unknown> = {
        contents: [{ role: "user", parts: [{ text: userPrompt }] }],
      };
      if (body.systemPrompt && body.systemPrompt.trim().length > 0) {
        geminiPayload.systemInstruction = { parts: [{ text: body.systemPrompt.trim() }] };
      }
      if (Object.keys(generationConfig).length > 0) {
        geminiPayload.generationConfig = generationConfig;
      }

      const upstreamResp = await fetch(
        `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(model)}:generateContent?key=${encodeURIComponent(geminiApiKey)}`,
        {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify(geminiPayload),
        }
      );

      const payload = await upstreamResp.json();
      if (!upstreamResp.ok) {
        return Response.json(
          { error: payload?.error?.message ?? "Upstream Gemini error" },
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
  } catch (err) {
    return Response.json(
      { error: err instanceof Error ? err.message : "Internal proxy error" },
      { status: 500, headers: corsHeaders }
    );
  }
});
