import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import Stripe from "npm:stripe@^14";

const STRIPE_SECRET_KEY = (Deno.env.get("STRIPE_SECRET_KEY") ?? "").replace(/^["']|["']$/g, "").trim();
const PRIVATE_KEY_PEM = (Deno.env.get("ECDSA_PRIVATE_KEY_PEM") ?? "").replace(/^["']|["']$/g, "").trim();
const SUPABASE_URL = (Deno.env.get("SUPABASE_URL") ?? "https://jrgpmcomvibgklmvnxud.supabase.co").trim();
const SUPABASE_SERVICE_ROLE_KEY = (Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "").replace(/^["']|["']$/g, "").trim();
const SUPABASE_ANON_KEY = (Deno.env.get("SUPABASE_ANON_KEY") ?? "").replace(/^["']|["']$/g, "").trim();
const AMNISHIELD_PRO_PRODUCT_ID = (Deno.env.get("STRIPE_AMNISHIELD_PRODUCT_ID") ?? "prod_V1dPxNI7fwrIkn")
  .replace(/^["']|["']$/g, "")
  .trim();
const AMNISHIELD_LIFETIME_PRODUCT_ID = (Deno.env.get("STRIPE_AMNISHIELD_LIFETIME_PRODUCT_ID") ?? "prod_V2yGRCpL8oPS4w")
  .replace(/^["']|["']$/g, "")
  .trim();
const ALLOWED_AMNISHIELD_PRODUCT_IDS = new Set([AMNISHIELD_PRO_PRODUCT_ID, AMNISHIELD_LIFETIME_PRODUCT_ID]);

// Verified live Stripe price IDs for AmniShield Pro (prod_V1dPxNI7fwrIkn)
const DEFAULT_MONTHLY_PRICE_ID = "price_1Umag2GZI6Bnx1FEg2lcsyJd"; // $4.99 USD / month
const DEFAULT_ANNUAL_PRICE_ID = "price_1Umag2GZI6Bnx1FE2664alko"; // $39.99 USD / year

const stripe = new Stripe(STRIPE_SECRET_KEY, {
  apiVersion: "2023-10-16",
});

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
};

function jsonResponse(
  body: Record<string, unknown>,
  status = 200,
  extraHeaders: Record<string, string> = {},
): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...corsHeaders, "Content-Type": "application/json", ...extraHeaders },
  });
}

interface SanitizedPlan {
  id: string;
  plan: string;
  amount: number;
  currency: string;
  interval: string | null;
  intervalCount: number | null;
  formatted: string;
}

function formatPlanAmount(unitAmount: number, currency: string): string {
  const code = currency.toUpperCase();
  try {
    return new Intl.NumberFormat("en-US", {
      style: "currency",
      currency: code,
      minimumFractionDigits: 2,
      maximumFractionDigits: 2,
    }).format(unitAmount / 100);
  } catch {
    return `${(unitAmount / 100).toFixed(2)} ${code}`;
  }
}

async function listActiveAmniShieldPlans(): Promise<SanitizedPlan[]> {
  const prices = await stripe.prices.list({
    product: AMNISHIELD_PRO_PRODUCT_ID,
    active: true,
    limit: 20,
  });

  const plans: SanitizedPlan[] = [];
  for (const price of prices.data) {
    if (!price.active || typeof price.unit_amount !== "number") continue;
    const productId = typeof price.product === "string" ? price.product : price.product?.id;
    if (productId !== AMNISHIELD_PRO_PRODUCT_ID) continue;

    const interval = price.recurring?.interval ?? null;
    const intervalCount = price.recurring?.interval_count ?? null;
    const plan =
      interval === "month"
        ? "monthly"
        : interval === "year"
          ? "annual"
          : price.type === "one_time"
            ? "one_time"
            : interval ?? "custom";

    plans.push({
      id: price.id,
      plan,
      amount: price.unit_amount,
      currency: price.currency.toLowerCase(),
      interval,
      intervalCount,
      formatted: formatPlanAmount(price.unit_amount, price.currency),
    });
  }

  return plans.sort((a, b) => a.amount - b.amount);
}

async function resolveAuthenticatedUser(req: Request): Promise<{ id: string; email: string } | null> {
  const authHeader = req.headers.get("Authorization") ?? "";
  const token = authHeader.startsWith("Bearer ") ? authHeader.slice(7).trim() : "";
  if (!token) return null;

  try {
    const res = await fetch(`${SUPABASE_URL}/auth/v1/user`, {
      method: "GET",
      headers: {
        apikey: SUPABASE_ANON_KEY || SUPABASE_SERVICE_ROLE_KEY,
        Authorization: `Bearer ${token}`,
      },
    });
    if (!res.ok) return null;
    const user = await res.json();
    if (!user?.id || !user?.email) return null;
    return { id: String(user.id), email: String(user.email).trim().toLowerCase() };
  } catch {
    return null;
  }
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

async function generateEcdsaLicenseKey(
  email: string,
  planMeta: string,
  mode: string,
  userId?: string,
): Promise<{ licenseKey: string; expiryTimestamp: number; planTitle: string }> {
  if (!PRIVATE_KEY_PEM) {
    throw new Error("License signing key is not configured.");
  }

  const isLifetime = mode === "payment" || planMeta === "lifetime";

  let expiryTimestamp: number;
  let planTitle: string;
  if (isLifetime) {
    expiryTimestamp = Date.now() + 100 * 365 * 24 * 60 * 60 * 1000;
    planTitle = "Lifetime Pass (Never Expires)";
  } else if (planMeta === "monthly") {
    expiryTimestamp = Date.now() + 35 * 24 * 60 * 60 * 1000;
    planTitle = "Monthly Subscription";
  } else {
    expiryTimestamp = Date.now() + 366 * 24 * 60 * 60 * 1000;
    planTitle = "Annual Pass";
  }

  const payload = {
    email: email.toLowerCase().trim(),
    ...(userId ? { user_id: userId } : {}),
    type: isLifetime ? "lifetime" : "premium",
    expires: expiryTimestamp,
    version: 2,
  };

  const encoder = new TextEncoder();
  const payloadJson = JSON.stringify(payload);
  const payloadBytes = encoder.encode(payloadJson);

  const privateKey = await importPrivateKey(PRIVATE_KEY_PEM);
  const signatureBytes = await crypto.subtle.sign(
    { name: "ECDSA", hash: { name: "SHA-256" } },
    privateKey,
    payloadBytes,
  );

  const base64Payload = btoa(payloadJson);
  const base64Signature = btoa(String.fromCharCode(...new Uint8Array(signatureBytes)));
  const licenseKey = `${base64Payload}.${base64Signature}`;

  return { licenseKey, expiryTimestamp, planTitle };
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }

  if (req.method === "GET") {
    const url = new URL(req.url);
    const action = url.searchParams.get("action");
    if (action && action !== "list_plans") {
      return jsonResponse({ error: "Unsupported GET action." }, 400);
    }
    try {
      const plans = await listActiveAmniShieldPlans();
      return jsonResponse({ plans }, 200, { "Cache-Control": "public, max-age=300" });
    } catch (err: unknown) {
      const msg = err instanceof Error ? err.message : "Failed to load Stripe plans";
      console.error(`[ERROR] Stripe list_plans error: ${msg}`);
      return jsonResponse({ error: msg }, 500);
    }
  }

  if (req.method !== "POST") {
    return jsonResponse({ error: "Method Not Allowed" }, 405);
  }

  try {
    const body = await req.json();

    // 0. Public Read-Only Plans Listing Action
    if (body.action === "list_plans") {
      const plans = await listActiveAmniShieldPlans();
      return jsonResponse({ plans }, 200, { "Cache-Control": "public, max-age=300" });
    }

    // 1. Session Verification Action (Requires authenticated session matching checkout email/userId)
    if (body.action === "verify_session" || (body.sessionId && !body.priceId && !body.plan)) {
      const caller = await resolveAuthenticatedUser(req);
      if (!caller) {
        return jsonResponse(
          { success: false, error: "Unauthorized: Sign in with your account to verify this checkout session." },
          401,
        );
      }

      const sessionId = String(body.sessionId || body.session_id || "").trim();
      if (!sessionId || !sessionId.startsWith("cs_")) {
        return jsonResponse({ error: "Valid checkout sessionId is required." }, 400);
      }

      const session = await stripe.checkout.sessions.retrieve(sessionId);

      if (session.payment_status !== "paid" && session.status !== "complete") {
        return jsonResponse({ success: false, message: `Session status is ${session.payment_status}` }, 400);
      }

      const sessionEmail = (session.customer_details?.email || session.customer_email || "").trim().toLowerCase();
      const sessionUserId = (session.metadata?.userId || "").trim();

      if (!sessionEmail) {
        return jsonResponse({ success: false, message: "No email associated with session." }, 400);
      }

      // Strict caller ownership verification: prevent cross-account claiming
      const emailMatches = caller.email === sessionEmail;
      const userIdMatches = Boolean(sessionUserId && sessionUserId === caller.id);
      if (!emailMatches && !userIdMatches) {
        return jsonResponse(
          { success: false, error: "Forbidden: Checkout session does not belong to the authenticated user." },
          403,
        );
      }

      const planMeta = session.metadata?.plan || (session.mode === "payment" ? "lifetime" : "annual");
      const { licenseKey, expiryTimestamp, planTitle } = await generateEcdsaLicenseKey(
        sessionEmail,
        planMeta,
        session.mode || "subscription",
        caller.id,
      );

      if (SUPABASE_SERVICE_ROLE_KEY) {
        try {
          await fetch(`${SUPABASE_URL}/rest/v1/profiles?id=eq.${encodeURIComponent(caller.id)}`, {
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
              stripe_customer_id: typeof session.customer === "string" ? session.customer : undefined,
              updated_at: new Date().toISOString(),
            }),
          });
        } catch (dbErr: unknown) {
          const msg = dbErr instanceof Error ? dbErr.message : String(dbErr);
          console.error("[ERROR] Database update error:", msg);
        }
      }

      return jsonResponse({
        success: true,
        isPremium: true,
        licenseKey,
        email: sessionEmail,
        planTitle,
        expiryTimestamp,
      });
    }

    // 2. Checkout Session Creation Action
    const caller = await resolveAuthenticatedUser(req);
    const { priceId, plan, customerEmail, successUrl, cancelUrl, mode } = body;

    let isLifetime = plan === "lifetime" || priceId === "lifetime" || mode === "payment";
    let isAnnual = plan === "annual" || priceId === "annual" || String(priceId ?? "").includes("annual");

    let lineItem: Record<string, unknown>;

    if (priceId && typeof priceId === "string" && priceId.startsWith("price_")) {
      const retrievedPrice = await stripe.prices.retrieve(priceId.trim());
      const retrievedProductId = typeof retrievedPrice.product === "string"
        ? retrievedPrice.product
        : retrievedPrice.product?.id;

      if (
        !retrievedPrice.active ||
        !retrievedProductId ||
        !ALLOWED_AMNISHIELD_PRODUCT_IDS.has(retrievedProductId)
      ) {
        return jsonResponse(
          { error: "Invalid or unsupported priceId for AmniShield." },
          400,
        );
      }

      isLifetime = retrievedPrice.type === "one_time";
      isAnnual = retrievedPrice.recurring?.interval === "year";
      lineItem = { price: retrievedPrice.id, quantity: 1 };
    } else if (isLifetime) {
      // TODO: Live Stripe product prod_V2yGRCpL8oPS4w ("AmnShield-Lifetime") is currently
      // configured as £89.00 GBP one-time (price_1U2sJzGZI6Bnx1FEWya9J2ss, unit_amount=8900,
      // currency="gbp"), NOT $89.99 USD. Reconcile currency/amount or archive in Stripe before
      // switching this branch to price_1U2sJzGZI6Bnx1FEWya9J2ss.
      lineItem = {
        price_data: {
          currency: "usd",
          product_data: {
            name: "AmniShield Pro (Lifetime Pass)",
            description: "Unified Cross-Platform Digital Protection Suite - One-Time Purchase, Lifetime ECDSA Key",
          },
          unit_amount: 8999, // Legacy fallback: $89.99 USD (see TODO above for live £89.00 GBP mismatch)
        },
        quantity: 1,
      };
    } else {
      const targetInterval = isAnnual ? "year" : "month";
      const fallbackPriceId = isAnnual ? DEFAULT_ANNUAL_PRICE_ID : DEFAULT_MONTHLY_PRICE_ID;

      let resolvedPriceId: string | null = null;
      try {
        const plans = await listActiveAmniShieldPlans();
        const match = plans.find((p) => p.interval === targetInterval);
        resolvedPriceId = match?.id ?? fallbackPriceId;
      } catch (lookupErr: unknown) {
        const msg = lookupErr instanceof Error ? lookupErr.message : String(lookupErr);
        console.error(`[ERROR] Stripe price lookup failed, using inline fallback: ${msg}`);
      }

      if (resolvedPriceId) {
        lineItem = { price: resolvedPriceId, quantity: 1 };
      } else {
        lineItem = {
          price_data: {
            currency: "usd",
            product_data: {
              name: isAnnual ? "AmniShield Pro (Annual Pass)" : "AmniShield Pro (Monthly Subscription)",
              description: "Unified Cross-Platform Digital Protection Suite (Android, Windows PC, Web Extensions)",
            },
            unit_amount: isAnnual ? 3999 : 499,
            recurring: {
              interval: targetInterval,
            },
          },
          quantity: 1,
        };
      }
    }

    const sessionMode = isLifetime ? "payment" : (mode || "subscription");
    const effectiveEmail = caller?.email || (typeof customerEmail === "string" && customerEmail.trim() ? customerEmail.trim().toLowerCase() : undefined);

    const session = await stripe.checkout.sessions.create({
      payment_method_types: ["card"],
      line_items: [lineItem as Stripe.Checkout.SessionCreateParams.LineItem],
      mode: sessionMode,
      customer_email: effectiveEmail,
      metadata: {
        plan: isLifetime ? "lifetime" : (isAnnual ? "annual" : "monthly"),
        ...(caller?.id ? { userId: caller.id } : {}),
      },
      success_url: successUrl || "https://app.amnishield.com/?checkout=success&session_id={CHECKOUT_SESSION_ID}",
      cancel_url: cancelUrl || "https://amnishield.com/#pricing",
    });

    return jsonResponse({
      sessionId: session.id,
      url: session.url,
    });
  } catch (err: unknown) {
    const msg = err instanceof Error ? err.message : "Stripe checkout error";
    console.error(`[ERROR] Stripe Checkout error: ${msg}`);
    return jsonResponse({ error: msg }, 500);
  }
});
