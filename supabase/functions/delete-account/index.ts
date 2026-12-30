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

// Sibling app sub-profile schemas sharing the Al-Haq Account (auth.users).
// Add future ecosystem app schemas here so app-scoped deletion preserves auth.users
// whenever any sibling app sub-profile exists.
const OTHER_APP_SUBPROFILES: ReadonlyArray<{ schema: string; table: string; idColumn: string }> = [
  { schema: "amniquest", table: "profiles", idColumn: "id" },
];

function jsonResponse(req: Request, body: Record<string, unknown>, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...getCorsHeaders(req), "Content-Type": "application/json" },
  });
}

async function deleteTableRows(pathWithFilter: string, optional = false): Promise<void> {
  const res = await fetch(`${SUPABASE_URL}/rest/v1/${pathWithFilter}`, {
    method: "DELETE",
    headers: {
      apikey: SUPABASE_SERVICE_ROLE_KEY,
      Authorization: `Bearer ${SUPABASE_SERVICE_ROLE_KEY}`,
      Prefer: "return=minimal",
    },
  });
  // Tolerate 404 for absent tables; for optional/view tables also tolerate 400/405
  if (res.ok || res.status === 404) {
    return;
  }
  if (optional && (res.status === 400 || res.status === 405)) {
    return;
  }
  const text = await res.text().catch(() => "");
  throw new Error(`Failed deleting ${pathWithFilter} (${res.status}): ${text}`);
}

async function clearAmniShieldProfileColumns(encodedId: string): Promise<void> {
  const res = await fetch(`${SUPABASE_URL}/rest/v1/profiles?id=eq.${encodedId}`, {
    method: "PATCH",
    headers: {
      "Content-Type": "application/json",
      apikey: SUPABASE_SERVICE_ROLE_KEY,
      Authorization: `Bearer ${SUPABASE_SERVICE_ROLE_KEY}`,
      Prefer: "return=minimal",
    },
    body: JSON.stringify({
      is_premium: false,
      license_key: null,
      stripe_customer_id: null,
      bio: null,
      daily_screen_time_goal_minutes: null,
      personal_sync_enabled: false,
      guardian_master_pin_hash: null,
      updated_at: new Date().toISOString(),
    }),
  });
  if (!res.ok && res.status !== 404) {
    const text = await res.text().catch(() => "");
    throw new Error(`Failed clearing AmniShield profile columns (${res.status}): ${text}`);
  }
}

async function hasOtherAppSubProfile(encodedId: string): Promise<boolean> {
  for (const app of OTHER_APP_SUBPROFILES) {
    const res = await fetch(
      `${SUPABASE_URL}/rest/v1/${app.table}?${app.idColumn}=eq.${encodedId}&select=${app.idColumn}&limit=1`,
      {
        method: "GET",
        headers: {
          apikey: SUPABASE_SERVICE_ROLE_KEY,
          Authorization: `Bearer ${SUPABASE_SERVICE_ROLE_KEY}`,
          "Accept-Profile": app.schema,
        },
      },
    );
    if (res.status === 404 || res.status === 406) {
      continue;
    }
    if (!res.ok) {
      const text = await res.text().catch(() => "");
      throw new Error(`Failed checking sibling app profile ${app.schema}.${app.table} (${res.status}): ${text}`);
    }
    const rows = await res.json().catch(() => []);
    if (Array.isArray(rows) && rows.length > 0) {
      return true;
    }
  }
  return false;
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

    // Purge all AmniShield user-owned rows in FK-safe order
    await deleteTableRows(`sync_records?user_id=eq.${encodedId}`);
    await deleteTableRows(`vault?user_id=eq.${encodedId}`);
    await deleteTableRows(`policies?owner_id=eq.${encodedId}`);
    await deleteTableRows(`sync_policies?user_id=eq.${encodedId}`, true);
    await deleteTableRows(`device_profiles?owner_id=eq.${encodedId}`, true);
    await deleteTableRows(`devices?or=(owner_id.eq.${encodedId},user_id.eq.${encodedId})`);
    await deleteTableRows(`license_activations?profile_id=eq.${encodedId}`);
    await deleteTableRows(`community_access_requests?user_id=eq.${encodedId}`);
    await deleteTableRows(`app_feedback?user_id=eq.${encodedId}`, true);

    // Clear AmniShield-specific columns on public.profiles
    await clearAmniShieldProfileColumns(encodedId);

    // Check whether the user holds any sibling app sub-profile (e.g. amniquest.profiles).
    // Delete auth.users ONLY if no other app sub-profile exists.
    const otherSubProfileExists = await hasOtherAppSubProfile(encodedId);
    if (otherSubProfileExists) {
      return jsonResponse(req, {
        success: true,
        scope: "amnishield",
        globalAccountPreserved: true,
        message:
          "All AmniShield cloud data has been deleted. Your shared Al-Haq Account was preserved because it is active in another Al-Haq app. Visit https://account.alhaq.uk to delete your global Al-Haq Account.",
      });
    }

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
        req,
        { error: "AmniShield cloud data purged, but auth account removal failed. Contact support@alhaq.uk." },
        500,
      );
    }

    return jsonResponse(req, {
      success: true,
      scope: "amnishield",
      globalAccountPreserved: false,
      message: "Account and all synchronized AmniShield cloud data permanently deleted.",
    });
  } catch (err: unknown) {
    const msg = err instanceof Error ? err.message : "Account deletion failed";
    console.error("[ERROR] delete-account failure:", msg);
    return jsonResponse(req, { error: "Account deletion failed. Please try again or contact support@alhaq.uk." }, 500);
  }
});
