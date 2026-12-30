import "jsr:@supabase/functions-js/edge-runtime.d.ts";

const ALLOWED_ORIGINS = new Set([
  "https://amnishield.com",
  "https://app.amnishield.com",
  "https://alhaq.uk",
  "https://account.alhaq.uk",
]);

function getCorsHeaders(req: Request): Record<string, string> {
  const origin = (req.headers.get("Origin") ?? "").trim();
  const headers: Record<string, string> = {
    "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
    "Access-Control-Allow-Methods": "POST, OPTIONS",
    "Vary": "Origin",
  };
  if (origin && ALLOWED_ORIGINS.has(origin)) {
    headers["Access-Control-Allow-Origin"] = origin;
  }
  return headers;
}

const SUPABASE_URL = (Deno.env.get("SUPABASE_URL") ?? "https://jrgpmcomvibgklmvnxud.supabase.co").trim();
const SUPABASE_SERVICE_ROLE_KEY = (Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "").replace(/^["']|["']$/g, "").trim();
const SUPABASE_ANON_KEY = (Deno.env.get("SUPABASE_ANON_KEY") ?? "").replace(/^["']|["']$/g, "").trim();

function jsonResponse(req: Request, body: Record<string, unknown>, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...getCorsHeaders(req), "Content-Type": "application/json" },
  });
}

async function deleteTableRows(
  pathWithFilter: string,
  options: { schema?: string; optional?: boolean } = {},
): Promise<void> {
  const headers: Record<string, string> = {
    apikey: SUPABASE_SERVICE_ROLE_KEY,
    Authorization: `Bearer ${SUPABASE_SERVICE_ROLE_KEY}`,
    Prefer: "return=minimal",
  };
  if (options.schema) {
    headers["Content-Profile"] = options.schema;
    headers["Accept-Profile"] = options.schema;
  }

  const res = await fetch(`${SUPABASE_URL}/rest/v1/${pathWithFilter}`, {
    method: "DELETE",
    headers,
  });

  if (res.ok || res.status === 404) {
    return;
  }
  if (options.optional && (res.status === 400 || res.status === 405 || res.status === 406)) {
    return;
  }
  const text = await res.text().catch(() => "");
  throw new Error(`Failed deleting ${options.schema ?? "public"}.${pathWithFilter} (${res.status}): ${text}`);
}

async function purgeAmniQuestData(bearerToken: string, encodedId: string): Promise<void> {
  // Primary path: invoke amniquest.delete_my_amniquest_data RPC under caller JWT
  const rpcRes = await fetch(`${SUPABASE_URL}/rest/v1/rpc/delete_my_amniquest_data`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      apikey: SUPABASE_ANON_KEY || SUPABASE_SERVICE_ROLE_KEY,
      Authorization: `Bearer ${bearerToken}`,
      "Content-Profile": "amniquest",
      "Accept-Profile": "amniquest",
    },
    body: JSON.stringify({}),
  });

  if (rpcRes.ok) {
    return;
  }

  // Fallback: purge amniquest.profiles directly via service role if RPC is absent/not exposed
  if (rpcRes.status === 404 || rpcRes.status === 406) {
    await deleteTableRows(`profiles?id=eq.${encodedId}`, { schema: "amniquest", optional: true });
    return;
  }

  const errText = await rpcRes.text().catch(() => "");
  throw new Error(`Failed purging amniquest data via RPC (${rpcRes.status}): ${errText}`);
}

Deno.serve(async (req: Request) => {
  const origin = (req.headers.get("Origin") ?? "").trim();
  if (req.method === "OPTIONS") {
    if (origin && !ALLOWED_ORIGINS.has(origin)) {
      return new Response("Forbidden", { status: 403 });
    }
    return new Response("ok", { headers: getCorsHeaders(req) });
  }

  if (req.method !== "POST") {
    return jsonResponse(req, { error: "Method Not Allowed" }, 405);
  }

  if (!SUPABASE_SERVICE_ROLE_KEY) {
    console.error("[ERROR] SUPABASE_SERVICE_ROLE_KEY is missing.");
    return jsonResponse(req, { error: "Server configuration error." }, 500);
  }

  const authHeader = req.headers.get("Authorization") ?? "";
  const bearerToken = authHeader.startsWith("Bearer ") ? authHeader.slice(7).trim() : "";
  if (!bearerToken) {
    return jsonResponse(req, { error: "Unauthorized: Bearer token required." }, 401);
  }

  try {
    // Verify caller JWT via Supabase Auth
    const userRes = await fetch(`${SUPABASE_URL}/auth/v1/user`, {
      method: "GET",
      headers: {
        apikey: SUPABASE_ANON_KEY || SUPABASE_SERVICE_ROLE_KEY,
        Authorization: `Bearer ${bearerToken}`,
      },
    });

    if (!userRes.ok) {
      return jsonResponse(req, { error: "Unauthorized: Invalid or expired session token." }, 401);
    }

    const authUser = await userRes.json();
    const userId = typeof authUser?.id === "string" ? authUser.id.trim() : "";
    if (!userId) {
      return jsonResponse(req, { error: "Unauthorized: Unable to resolve authenticated user." }, 401);
    }

    const encodedId = encodeURIComponent(userId);

    // 1. Purge AmniQuest sub-profile & data
    await purgeAmniQuestData(bearerToken, encodedId);

    // 2. Purge all AmniShield public.* tables in FK-safe order
    await deleteTableRows(`sync_records?user_id=eq.${encodedId}`);
    await deleteTableRows(`vault?user_id=eq.${encodedId}`);
    await deleteTableRows(`policies?owner_id=eq.${encodedId}`);
    await deleteTableRows(`sync_policies?user_id=eq.${encodedId}`, { optional: true });
    await deleteTableRows(`device_profiles?owner_id=eq.${encodedId}`, { optional: true });
    await deleteTableRows(`devices?or=(owner_id.eq.${encodedId},user_id.eq.${encodedId})`);
    await deleteTableRows(`license_activations?profile_id=eq.${encodedId}`);
    await deleteTableRows(`community_access_requests?user_id=eq.${encodedId}`);
    await deleteTableRows(`app_feedback?user_id=eq.${encodedId}`, { optional: true });
    await deleteTableRows(`profiles?id=eq.${encodedId}`);

    // 3. Permanently remove shared Al-Haq Account from auth.users
    const adminDeleteRes = await fetch(`${SUPABASE_URL}/auth/v1/admin/users/${encodedId}`, {
      method: "DELETE",
      headers: {
        apikey: SUPABASE_SERVICE_ROLE_KEY,
        Authorization: `Bearer ${SUPABASE_SERVICE_ROLE_KEY}`,
      },
    });

    if (!adminDeleteRes.ok) {
      const errBody = await adminDeleteRes.text().catch(() => "");
      console.error(`[ERROR] Admin delete auth user failed (${adminDeleteRes.status}): ${errBody}`);
      return jsonResponse(
        req,
        { error: "App data purged, but global Al-Haq Account removal failed. Contact support@alhaq.uk." },
        500,
      );
    }

    return jsonResponse(req, {
      success: true,
      scope: "global",
      globalAccountPreserved: false,
      message: "Your global Al-Haq Account and all associated app data have been permanently deleted.",
    });
  } catch (err: unknown) {
    const msg = err instanceof Error ? err.message : "Global account deletion failed";
    console.error("[ERROR] delete-alhaq-account failure:", msg);
    return jsonResponse(
      req,
      { error: "Global account deletion failed. Please try again or contact support@alhaq.uk." },
      500,
    );
  }
});
