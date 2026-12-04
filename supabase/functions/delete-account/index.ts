import "jsr:@supabase/functions-js/edge-runtime.d.ts";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

const SUPABASE_URL = (Deno.env.get("SUPABASE_URL") ?? "https://jrgpmcomvibgklmvnxud.supabase.co").trim();
const SUPABASE_SERVICE_ROLE_KEY = (Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "").replace(/^["']|["']$/g, "").trim();
const SUPABASE_ANON_KEY = (Deno.env.get("SUPABASE_ANON_KEY") ?? "").replace(/^["']|["']$/g, "").trim();

function jsonResponse(body: Record<string, unknown>, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...corsHeaders, "Content-Type": "application/json" },
  });
}

async function deleteTableRows(pathWithFilter: string): Promise<void> {
  const res = await fetch(`${SUPABASE_URL}/rest/v1/${pathWithFilter}`, {
    method: "DELETE",
    headers: {
      apikey: SUPABASE_SERVICE_ROLE_KEY,
      Authorization: `Bearer ${SUPABASE_SERVICE_ROLE_KEY}`,
      Prefer: "return=minimal",
    },
  });
  // Tolerate 404 for optional tables, throw on genuine DB failures
  if (!res.ok && res.status !== 404) {
    const text = await res.text().catch(() => "");
    throw new Error(`Failed deleting ${pathWithFilter} (${res.status}): ${text}`);
  }
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }

  if (req.method !== "POST") {
    return jsonResponse({ error: "Method Not Allowed" }, 405);
  }

  if (!SUPABASE_SERVICE_ROLE_KEY) {
    console.error("[ERROR] SUPABASE_SERVICE_ROLE_KEY is missing.");
    return jsonResponse({ error: "Server configuration error." }, 500);
  }

  const authHeader = req.headers.get("Authorization") ?? "";
  const bearerToken = authHeader.startsWith("Bearer ") ? authHeader.slice(7).trim() : "";
  if (!bearerToken) {
    return jsonResponse({ error: "Unauthorized: Bearer token required." }, 401);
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
      return jsonResponse({ error: "Unauthorized: Invalid or expired session token." }, 401);
    }

    const authUser = await userRes.json();
    const userId = typeof authUser?.id === "string" ? authUser.id.trim() : "";
    if (!userId) {
      return jsonResponse({ error: "Unauthorized: Unable to resolve authenticated user." }, 401);
    }

    const encodedId = encodeURIComponent(userId);

    // Purge all user-owned rows in FK-safe order
    await deleteTableRows(`sync_records?user_id=eq.${encodedId}`);
    await deleteTableRows(`vault?user_id=eq.${encodedId}`);
    await deleteTableRows(`policies?owner_id=eq.${encodedId}`);
    await deleteTableRows(`devices?or=(owner_id.eq.${encodedId},user_id.eq.${encodedId})`);
    await deleteTableRows(`license_activations?profile_id=eq.${encodedId}`);
    await deleteTableRows(`community_access_requests?user_id=eq.${encodedId}`);
    await deleteTableRows(`profiles?id=eq.${encodedId}`);

    // Permanently remove user from auth.users via Supabase Admin API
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
        { error: "Cloud data purged, but auth account removal failed. Contact support@alhaq.uk." },
        500,
      );
    }

    return jsonResponse({
      success: true,
      message: "Account and all synchronized cloud data permanently deleted.",
    });
  } catch (err: unknown) {
    const msg = err instanceof Error ? err.message : "Account deletion failed";
    console.error("[ERROR] delete-account failure:", msg);
    return jsonResponse({ error: msg }, 500);
  }
});
