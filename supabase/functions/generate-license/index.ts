import "jsr:@supabase/functions-js/edge-runtime.d.ts";

const ALLOWED_ORIGINS = new Set([
  "https://amnishield.com",
  "https://app.amnishield.com",
  "https://alhaq.uk",
  "https://account.alhaq.uk",
]);

const corsHeaders = {
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Vary": "Origin",
};

function applyCors(req: Request, res: Response): Response {
  const origin = (req.headers.get("Origin") ?? "").trim();
  const headers = new Headers(res.headers);
  headers.delete("Access-Control-Allow-Origin");
  headers.set("Vary", "Origin");
  if (origin && ALLOWED_ORIGINS.has(origin)) {
    headers.set("Access-Control-Allow-Origin", origin);
  }
  return new Response(res.body, {
    status: res.status,
    statusText: res.statusText,
    headers,
  });
}


const PRIVATE_KEY_PEM = (Deno.env.get("ECDSA_PRIVATE_KEY_PEM") ?? "").replace(/^["']|["']$/g, "").trim();
const SUPABASE_URL = (Deno.env.get("SUPABASE_URL") ?? "https://jrgpmcomvibgklmvnxud.supabase.co").trim();
const SUPABASE_SERVICE_ROLE_KEY = (Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "").replace(/^["']|["']$/g, "").trim();
const SUPABASE_ANON_KEY = (Deno.env.get("SUPABASE_ANON_KEY") ?? "").replace(/^["']|["']$/g, "").trim();

function jsonResponse(body: Record<string, unknown>, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...corsHeaders, "Content-Type": "application/json" },
  });
}

async function importPrivateKey(pem: string): Promise<CryptoKey> {
  const cleanPem = pem.replace(/^["']|["']$/g, "").trim();

  if (cleanPem.startsWith("{")) {
    const jwk = JSON.parse(cleanPem);
    return await crypto.subtle.importKey(
      "jwk",
      jwk,
      { name: "ECDSA", namedCurve: "P-256" },
      false,
      ["sign"],
    );
  }

  const pemHeader = "-----BEGIN PRIVATE KEY-----";
  const pemFooter = "-----END PRIVATE KEY-----";
  const pemContents = cleanPem
    .replace(pemHeader, "")
    .replace(pemFooter, "")
    .replace(/\s+/g, "");

  const binaryDer = Uint8Array.from(atob(pemContents), (c) => c.charCodeAt(0));

  return await crypto.subtle.importKey(
    "pkcs8",
    binaryDer,
    { name: "ECDSA", namedCurve: "P-256" },
    false,
    ["sign"],
  );
}

function timingSafeStringEqual(a: string, b: string): boolean {
  if (!a || !b || a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) {
    diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  }
  return diff === 0;
}

async function handleRequest(req: Request): Promise<Response> {
  if (req.method === "OPTIONS") {
    const origin = (req.headers.get("Origin") ?? "").trim();
    if (origin && !ALLOWED_ORIGINS.has(origin)) {
      return new Response("Forbidden", { status: 403 });
    }
    return new Response("ok", { headers: corsHeaders });
  }

  if (req.method !== "POST") {
    return jsonResponse({ error: "Method Not Allowed" }, 405);
  }

  if (!PRIVATE_KEY_PEM) {
    console.error("[ERROR] ECDSA_PRIVATE_KEY_PEM secret is not configured.");
    return jsonResponse({ error: "License signing service is misconfigured." }, 500);
  }

  if (!SUPABASE_SERVICE_ROLE_KEY) {
    console.error("[ERROR] SUPABASE_SERVICE_ROLE_KEY secret is not configured.");
    return jsonResponse({ error: "Authorization backend is misconfigured." }, 500);
  }

  const authHeader = req.headers.get("Authorization") ?? "";
  const bearerToken = authHeader.startsWith("Bearer ") ? authHeader.slice(7).trim() : "";

  if (!bearerToken) {
    return jsonResponse({ error: "Unauthorized: Bearer token is required." }, 401);
  }

  try {
    const body = await req.json();
    const isServiceRole = timingSafeStringEqual(bearerToken, SUPABASE_SERVICE_ROLE_KEY);

    let targetEmail = "";
    let targetUserId: string | undefined = undefined;
    let licenseType = typeof body.type === "string" && body.type.trim() ? body.type.trim() : "premium";
    let expiryTimestamp = typeof body.expires === "number" && body.expires > Date.now()
      ? body.expires
      : Date.now() + 366 * 24 * 60 * 60 * 1000;

    if (isServiceRole) {
      targetEmail = typeof body.email === "string" ? body.email.trim().toLowerCase() : "";
      targetUserId = typeof body.user_id === "string" && body.user_id.trim() ? body.user_id.trim() : undefined;
      if (!targetEmail) {
        return jsonResponse({ error: "email is required" }, 400);
      }
    } else {
      // Verify authenticated Supabase user JWT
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
      if (!authUser?.id || !authUser?.email) {
        return jsonResponse({ error: "Unauthorized: Unable to resolve authenticated user." }, 401);
      }

      targetUserId = String(authUser.id);
      targetEmail = String(authUser.email).trim().toLowerCase();

      // Enforce server-side Pro entitlement check against public.profiles
      const profileRes = await fetch(
        `${SUPABASE_URL}/rest/v1/profiles?id=eq.${encodeURIComponent(targetUserId)}&select=id,email,is_premium`,
        {
          method: "GET",
          headers: {
            apikey: SUPABASE_SERVICE_ROLE_KEY,
            Authorization: `Bearer ${SUPABASE_SERVICE_ROLE_KEY}`,
          },
        },
      );

      if (!profileRes.ok) {
        return jsonResponse({ error: "Unable to verify account entitlement." }, 500);
      }

      const profiles = await profileRes.json();
      const profile = Array.isArray(profiles) && profiles.length > 0 ? profiles[0] : null;
      if (!profile || profile.is_premium !== true) {
        return jsonResponse(
          { error: "Forbidden: Active AmniShield Pro entitlement is required to mint a license key." },
          403,
        );
      }

      // Authenticated non-service callers cannot extend arbitrary expiries or mint arbitrary tiers
      licenseType = "premium";
      expiryTimestamp = Date.now() + 366 * 24 * 60 * 60 * 1000;
    }

    const payload = {
      email: targetEmail,
      ...(targetUserId ? { user_id: targetUserId } : {}),
      type: licenseType,
      expires: expiryTimestamp,
      version: 2,
    };

    const encoder = new TextEncoder();
    const payloadJson = JSON.stringify(payload);
    const payloadBytes = encoder.encode(payloadJson);
    const base64Payload = btoa(payloadJson);

    const privateKey = await importPrivateKey(PRIVATE_KEY_PEM);
    const signatureBytes = await crypto.subtle.sign(
      { name: "ECDSA", hash: { name: "SHA-256" } },
      privateKey,
      payloadBytes,
    );
    const base64Signature = btoa(String.fromCharCode(...new Uint8Array(signatureBytes)));
    const licenseKey = `${base64Payload}.${base64Signature}`;

    // Persist signed license key to public.profiles using service_role
    if (targetUserId || targetEmail) {
      const filter = targetUserId
        ? `id=eq.${encodeURIComponent(targetUserId)}`
        : `email=eq.${encodeURIComponent(targetEmail)}`;
      await fetch(`${SUPABASE_URL}/rest/v1/profiles?${filter}`, {
        method: "PATCH",
        headers: {
          "Content-Type": "application/json",
          apikey: SUPABASE_SERVICE_ROLE_KEY,
          Authorization: `Bearer ${SUPABASE_SERVICE_ROLE_KEY}`,
          Prefer: "return=minimal",
        },
        body: JSON.stringify({
          is_premium: true,
          license_key: licenseKey,
          updated_at: new Date().toISOString(),
        }),
      });
    }

    return jsonResponse({
      success: true,
      licenseKey,
      license_key: licenseKey,
      payload,
    });
  } catch (err: unknown) {
    const message = err instanceof Error ? err.message : "Internal server error";
    console.error("[ERROR] generate-license failure:", message);
    return jsonResponse({ error: message }, 500);
  }
}

Deno.serve(async (req: Request) => applyCors(req, await handleRequest(req)));
