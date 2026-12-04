import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import Stripe from "npm:stripe@^14";

const STRIPE_SECRET_KEY = (Deno.env.get("STRIPE_SECRET_KEY") ?? "").replace(/^["']|["']$/g, "").trim();
const STRIPE_WEBHOOK_SECRET = (Deno.env.get("STRIPE_WEBHOOK_SECRET") ?? "").replace(/^["']|["']$/g, "").trim();
const PRIVATE_KEY_PEM = (Deno.env.get("ECDSA_PRIVATE_KEY_PEM") ?? "").replace(/^["']|["']$/g, "").trim();
const RESEND_API_KEY = (Deno.env.get("RESEND_API_KEY") ?? "").replace(/^["']|["']$/g, "").trim();
const SUPABASE_URL = (Deno.env.get("SUPABASE_URL") ?? "https://jrgpmcomvibgklmvnxud.supabase.co").trim();
const SUPABASE_SERVICE_ROLE_KEY = (Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "").replace(/^["']|["']$/g, "").trim();

const stripe = new Stripe(STRIPE_SECRET_KEY, {
  apiVersion: "2023-10-16",
});

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Access-Control-Allow-Headers": "content-type, stripe-signature",
};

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

async function generateEcdsaLicenseKey(
  email: string,
  planMeta: string,
  mode: string,
): Promise<{ licenseKey: string; expiryTimestamp: number; planTitle: string }> {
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
    type: isLifetime ? "lifetime" : "premium",
    expires: expiryTimestamp,
    version: 1,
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

async function recordWebhookEventIdempotency(eventId: string, eventType: string): Promise<boolean> {
  if (!SUPABASE_SERVICE_ROLE_KEY || !eventId) return true;
  try {
    const res = await fetch(`${SUPABASE_URL}/rest/v1/stripe_webhook_events`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        apikey: SUPABASE_SERVICE_ROLE_KEY,
        Authorization: `Bearer ${SUPABASE_SERVICE_ROLE_KEY}`,
        Prefer: "return=minimal",
      },
      body: JSON.stringify({
        id: eventId,
        event_type: eventType,
        processed_at: new Date().toISOString(),
      }),
    });
    // 409 Conflict indicates event was already processed
    if (res.status === 409) return false;
    return true;
  } catch {
    return true;
  }
}

async function activateUserSubscription(
  email: string,
  licenseKey: string,
  expiryTimestamp: number,
  stripeCustomerId?: string,
) {
  if (!SUPABASE_SERVICE_ROLE_KEY) {
    console.warn("[WARNING] SUPABASE_SERVICE_ROLE_KEY missing, skipping direct DB update.");
    return;
  }

  const cleanEmail = email.toLowerCase().trim();

  try {
    const profileRes = await fetch(
      `${SUPABASE_URL}/rest/v1/profiles?email=eq.${encodeURIComponent(cleanEmail)}&select=id`,
      {
        headers: {
          apikey: SUPABASE_SERVICE_ROLE_KEY,
          Authorization: `Bearer ${SUPABASE_SERVICE_ROLE_KEY}`,
        },
      },
    );

    let profileId: string | null = null;
    if (profileRes.ok) {
      const profiles = await profileRes.json();
      if (Array.isArray(profiles) && profiles.length > 0) {
        profileId = profiles[0].id;
      }
    }

    if (profileId) {
      await fetch(`${SUPABASE_URL}/rest/v1/profiles?id=eq.${encodeURIComponent(profileId)}`, {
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
          ...(stripeCustomerId ? { stripe_customer_id: stripeCustomerId } : {}),
          updated_at: new Date().toISOString(),
        }),
      });

      await fetch(`${SUPABASE_URL}/rest/v1/license_activations`, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          apikey: SUPABASE_SERVICE_ROLE_KEY,
          Authorization: `Bearer ${SUPABASE_SERVICE_ROLE_KEY}`,
          Prefer: "return=minimal",
        },
        body: JSON.stringify({
          profile_id: profileId,
          license_key: licenseKey,
          activated_at: new Date().toISOString(),
          expires_at: new Date(expiryTimestamp).toISOString(),
          source: "stripe_checkout",
        }),
      });
    }
  } catch (err: unknown) {
    const msg = err instanceof Error ? err.message : String(err);
    console.error("[ERROR] Database update error:", msg);
  }
}

async function sendDeliveryEmail(email: string, licenseKey: string, expiryTimestamp: number, planTitle: string) {
  if (!RESEND_API_KEY) {
    console.warn("[WARNING] RESEND_API_KEY missing, skipping email delivery.");
    return;
  }

  const cleanEmail = email.toLowerCase().trim();
  const deepLink = `amnishield://activate?key=${encodeURIComponent(licenseKey)}`;
  const webActivateLink = `https://app.amnishield.com/?license=${encodeURIComponent(licenseKey)}`;

  try {
    const res = await fetch("https://api.resend.com/emails", {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${RESEND_API_KEY}`,
      },
      body: JSON.stringify({
        from: "AmniShield Team <noreply@mail.alhaq.uk>",
        to: [cleanEmail],
        subject: `Your AmniShield Pro ${planTitle} License Key`,
        html: `
          <div style="font-family: Arial, sans-serif; max-width: 600px; margin: 0 auto; padding: 24px; color: #1e293b; background-color: #ffffff; border-radius: 12px; border: 1px solid #e2e8f0;">
            <h2 style="color: #0f172a; margin-top: 0;">Welcome to AmniShield Pro</h2>
            <p>Thank you for supporting privacy, focus, and digital wellness. Your <b>${planTitle}</b> is now active.</p>
            <div style="text-align: center; margin: 24px 0;">
              <a href="${deepLink}" style="background-color: #2563eb; color: #ffffff; padding: 12px 24px; border-radius: 8px; text-decoration: none; font-weight: bold; display: inline-block;">
                One-Click Mobile Activation
              </a>
            </div>
            <p>Or use your offline cryptographic license key below across Android, Windows, and Browser Extensions:</p>
            <div style="background: #f1f5f9; padding: 16px; border-radius: 8px; font-family: monospace; font-size: 12px; word-break: break-all; margin: 16px 0; border: 1px solid #cbd5e1;">
              ${licenseKey}
            </div>
            <p><b>Plan:</b> ${planTitle}<br/>
            <b>Account Email:</b> ${cleanEmail}<br/>
            <b>Valid Until:</b> ${new Date(expiryTimestamp).toLocaleDateString()}</p>
            <hr style="border: none; border-top: 1px solid #e2e8f0; margin: 24px 0;" />
            <p style="font-size: 13px; color: #64748b;">
              Sign in to your Web Dashboard at <a href="${webActivateLink}" style="color: #2563eb;">app.amnishield.com</a> or use passwordless 6-digit email OTP in the app.
            </p>
            <p style="color: #94a3b8; font-size: 12px; margin-bottom: 0;">Al-Haq Studio &bull; <a href="https://alhaq.uk" style="color: #64748b;">alhaq.uk</a></p>
          </div>
        `,
      }),
    });

    if (!res.ok) {
      const errText = await res.text();
      console.error("[ERROR] Resend email delivery failed:", errText);
    }
  } catch (err: unknown) {
    const msg = err instanceof Error ? err.message : String(err);
    console.error("[ERROR] Resend email exception:", msg);
  }
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }

  if (req.method !== "POST") {
    return jsonResponse({ error: "Method Not Allowed" }, 405);
  }

  if (!STRIPE_WEBHOOK_SECRET) {
    console.error("[ERROR] STRIPE_WEBHOOK_SECRET is not configured.");
    return jsonResponse({ error: "Webhook verification secret not configured." }, 500);
  }

  const signature = req.headers.get("stripe-signature");
  if (!signature) {
    return jsonResponse({ error: "Missing stripe-signature header." }, 400);
  }

  try {
    const rawBody = await req.text();

    // Strictly verify cryptographic Stripe HMAC signature â€” never trust unverified payloads
    const event = await stripe.webhooks.constructEventAsync(rawBody, signature, STRIPE_WEBHOOK_SECRET);

    // Idempotency guard against duplicate deliveries
    const isFresh = await recordWebhookEventIdempotency(event.id, event.type);
    if (!isFresh) {
      return jsonResponse({ received: true, duplicate: true, event: event.type });
    }

    if (
      event.type === "checkout.session.completed" ||
      event.type === "customer.subscription.created" ||
      event.type === "customer.subscription.updated"
    ) {
      let email = "";
      let mode = "subscription";
      let planMeta = "";
      let stripeCustomerId: string | undefined = undefined;

      if (event.type === "checkout.session.completed") {
        const session = event.data.object as Stripe.Checkout.Session;
        email = session.customer_details?.email || session.customer_email || "";
        mode = session.mode || "payment";
        planMeta = session.metadata?.plan || "";
        if (typeof session.customer === "string") stripeCustomerId = session.customer;
      } else {
        const subscription = event.data.object as Stripe.Subscription;
        if (subscription.status !== "active" && subscription.status !== "trialing") {
          return jsonResponse({ received: true, ignoredStatus: subscription.status });
        }
        const customer = await stripe.customers.retrieve(subscription.customer as string);
        if (!customer.deleted) {
          email = customer.email || "";
          stripeCustomerId = customer.id;
        }
      }

      if (email) {
        const { licenseKey, expiryTimestamp, planTitle } = await generateEcdsaLicenseKey(email, planMeta, mode);
        await activateUserSubscription(email, licenseKey, expiryTimestamp, stripeCustomerId);
        await sendDeliveryEmail(email, licenseKey, expiryTimestamp, planTitle);

        return jsonResponse({
          success: true,
          event: event.type,
          licenseKeyCreated: true,
        });
      }
    }

    return jsonResponse({ received: true, event: event.type });
  } catch (err: unknown) {
    const msg = err instanceof Error ? err.message : "Webhook verification failed";
    console.error(`[ERROR] Stripe webhook error: ${msg}`);
    return jsonResponse({ error: msg }, 400);
  }
});
