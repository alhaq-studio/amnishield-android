import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import Stripe from "npm:stripe@^14";

const STRIPE_SECRET_KEY = (Deno.env.get("STRIPE_SECRET_KEY") ?? "").replace(/^["']|["']$/g, "").trim();
const STRIPE_WEBHOOK_SECRET = (Deno.env.get("STRIPE_WEBHOOK_SECRET") ?? "").replace(/^["']|["']$/g, "").trim();
const PRIVATE_KEY_PEM = (Deno.env.get("ECDSA_PRIVATE_KEY_PEM") ?? "").replace(/^["']|["']$/g, "").trim();
const RESEND_API_KEY = (Deno.env.get("RESEND_API_KEY") ?? "").replace(/^["']|["']$/g, "").trim();
const SUPABASE_URL = (Deno.env.get("SUPABASE_URL") ?? "https://jrgpmcomvibgklmvnxud.supabase.co").trim();
const SUPABASE_SERVICE_ROLE_KEY = (Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "").replace(/^["']|["']$/g, "").trim();

const AMNISHIELD_PRO_PRODUCT_ID = (Deno.env.get("AMNISHIELD_PRO_PRODUCT_ID") ?? "prod_V1dPxNI7fwrIkn").trim();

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

function serviceHeaders(extra: Record<string, string> = {}): Record<string, string> {
  return {
    "Content-Type": "application/json",
    apikey: SUPABASE_SERVICE_ROLE_KEY,
    Authorization: `Bearer ${SUPABASE_SERVICE_ROLE_KEY}`,
    ...extra,
  };
}

function extractProductId(price: Stripe.Price | null | undefined): string | null {
  if (!price) return null;
  if (typeof price.product === "string") return price.product;
  if (price.product && typeof price.product === "object" && "id" in price.product) {
    return price.product.id;
  }
  return null;
}

async function listAllInvoiceLines(invoice: Stripe.Invoice): Promise<Stripe.InvoiceLineItem[]> {
  const initial = invoice.lines?.data ?? [];
  if (!invoice.lines?.has_more || !invoice.id) return initial;

  const all: Stripe.InvoiceLineItem[] = [];
  for await (const line of stripe.invoices.listLineItems(invoice.id, {
    limit: 100,
    expand: ["data.price"],
  })) {
    all.push(line);
  }
  return all;
}

async function findAmniShieldLineInInvoice(
  invoice: Stripe.Invoice,
): Promise<{ line: Stripe.InvoiceLineItem; interval: "month" | "year" } | null> {
  const lines = await listAllInvoiceLines(invoice);
  for (const line of lines) {
    if (line.proration) continue;
    const productId = extractProductId(line.price);
    if (productId !== AMNISHIELD_PRO_PRODUCT_ID) continue;
    const interval = line.price?.recurring?.interval;
    if (interval === "month" || interval === "year") {
      return { line, interval };
    }
  }
  return null;
}

async function findAmniShieldIntervalInSession(
  session: Stripe.Checkout.Session,
): Promise<{ matched: boolean; interval: "month" | "year" | "lifetime" }> {
  if (!session.id) return { matched: false, interval: "annual" as "year" };
  const items = await stripe.checkout.sessions.listLineItems(session.id, {
    limit: 20,
    expand: ["data.price"],
  });
  for (const item of items.data) {
    const productId = extractProductId(item.price);
    if (productId !== AMNISHIELD_PRO_PRODUCT_ID) continue;
    const interval = item.price?.recurring?.interval;
    if (interval === "month") return { matched: true, interval: "month" };
    if (interval === "year") return { matched: true, interval: "year" };
    if (session.mode === "payment") return { matched: true, interval: "lifetime" };
  }
  return { matched: false, interval: "year" };
}

async function findAmniShieldIntervalInSubscription(
  sub: Stripe.Subscription,
): Promise<"month" | "year" | null> {
  for (const item of sub.items?.data ?? []) {
    if (extractProductId(item.price) !== AMNISHIELD_PRO_PRODUCT_ID) continue;
    const interval = item.price?.recurring?.interval;
    if (interval === "month" || interval === "year") return interval;
  }
  return null;
}

async function resolveProfileId(
  stripeCustomerId?: string,
  metadataUserId?: string,
  authEmail?: string,
): Promise<string | null> {
  // 1. Primary: privileged stripe_customer_id column (protected against client edits)
  if (stripeCustomerId) {
    const res = await fetch(
      `${SUPABASE_URL}/rest/v1/profiles?stripe_customer_id=eq.${encodeURIComponent(stripeCustomerId)}&select=id&limit=1`,
      { headers: serviceHeaders() },
    );
    if (!res.ok) throw new Error(`Profile lookup by stripe_customer_id failed (${res.status})`);
    const rows = await res.json();
    if (Array.isArray(rows) && rows.length > 0 && rows[0].id) return String(rows[0].id);
  }

  // 2. Secondary: verified metadata.userId stored during checkout
  if (metadataUserId && /^[0-9a-f-]{36}$/i.test(metadataUserId)) {
    const res = await fetch(
      `${SUPABASE_URL}/rest/v1/profiles?id=eq.${encodeURIComponent(metadataUserId)}&select=id&limit=1`,
      { headers: serviceHeaders() },
    );
    if (!res.ok) throw new Error(`Profile lookup by metadata.userId failed (${res.status})`);
    const rows = await res.json();
    if (Array.isArray(rows) && rows.length > 0 && rows[0].id) return String(rows[0].id);
  }

  // 3. Fallback: auth.users.email via service_role-only RPC (NEVER public.profiles.email!)
  if (authEmail) {
    const res = await fetch(`${SUPABASE_URL}/rest/v1/rpc/find_user_id_by_auth_email`, {
      method: "POST",
      headers: serviceHeaders(),
      body: JSON.stringify({ p_email: authEmail.toLowerCase().trim() }),
    });
    if (!res.ok) throw new Error(`auth.users email RPC failed (${res.status})`);
    const uid = await res.json();
    if (typeof uid === "string" && uid.length > 0) return uid;
  }

  return null;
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

  const pemContents = cleanPem
    .replace("-----BEGIN PRIVATE KEY-----", "")
    .replace("-----END PRIVATE KEY-----", "")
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
  planKind: "month" | "year" | "lifetime",
): Promise<{ licenseKey: string; expiryTimestamp: number; planTitle: string }> {
  const isLifetime = planKind === "lifetime";

  let expiryTimestamp: number;
  let planTitle: string;
  if (isLifetime) {
    expiryTimestamp = Date.now() + 100 * 365 * 24 * 60 * 60 * 1000;
    planTitle = "Lifetime Pass (Never Expires)";
  } else if (planKind === "month") {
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
    version: 2,
  };

  const payloadJson = JSON.stringify(payload);
  const payloadBytes = new TextEncoder().encode(payloadJson);

  const privateKey = await importPrivateKey(PRIVATE_KEY_PEM);
  const signatureBytes = await crypto.subtle.sign(
    { name: "ECDSA", hash: { name: "SHA-256" } },
    privateKey,
    payloadBytes,
  );

  const base64Payload = btoa(payloadJson);
  const base64Signature = btoa(String.fromCharCode(...new Uint8Array(signatureBytes)));
  return { licenseKey: `${base64Payload}.${base64Signature}`, expiryTimestamp, planTitle };
}

async function hasProcessedWebhookEvent(eventId: string): Promise<boolean> {
  const res = await fetch(
    `${SUPABASE_URL}/rest/v1/stripe_webhook_events?id=eq.${encodeURIComponent(eventId)}&select=id&limit=1`,
    { headers: serviceHeaders() },
  );
  if (!res.ok) {
    throw new Error(`Webhook idempotency lookup failed (${res.status})`);
  }
  const rows = await res.json();
  return Array.isArray(rows) && rows.length > 0;
}

async function markWebhookEventProcessed(eventId: string, eventType: string): Promise<void> {
  const res = await fetch(`${SUPABASE_URL}/rest/v1/stripe_webhook_events`, {
    method: "POST",
    headers: serviceHeaders({ Prefer: "return=minimal,resolution=ignore-duplicates" }),
    body: JSON.stringify({
      id: eventId,
      event_type: eventType,
      processed_at: new Date().toISOString(),
    }),
  });
  if (!res.ok && res.status !== 409) {
    throw new Error(`Webhook idempotency commit failed (${res.status})`);
  }
}

async function activateUserSubscription(
  profileId: string,
  licenseKey: string,
  expiryTimestamp: number,
  stripeCustomerId?: string,
): Promise<void> {
  const patchRes = await fetch(
    `${SUPABASE_URL}/rest/v1/profiles?id=eq.${encodeURIComponent(profileId)}`,
    {
      method: "PATCH",
      headers: serviceHeaders({ Prefer: "return=minimal" }),
      body: JSON.stringify({
        is_premium: true,
        license_key: licenseKey,
        ...(stripeCustomerId ? { stripe_customer_id: stripeCustomerId } : {}),
        updated_at: new Date().toISOString(),
      }),
    },
  );
  if (!patchRes.ok) {
    throw new Error(`Profile activation failed (${patchRes.status})`);
  }

  const logRes = await fetch(`${SUPABASE_URL}/rest/v1/license_activations`, {
    method: "POST",
    headers: serviceHeaders({ Prefer: "return=minimal" }),
    body: JSON.stringify({
      profile_id: profileId,
      license_key: licenseKey,
      activated_at: new Date().toISOString(),
      expires_at: new Date(expiryTimestamp).toISOString(),
      source: "stripe_checkout",
    }),
  });
  if (!logRes.ok) {
    console.warn(`[WARNING] license_activations insert returned ${logRes.status}`);
  }
}

async function recordFounderInvoicePaid(
  invoiceId: string,
  userId: string,
  subscriptionId: string | null,
  interval: "month" | "year",
  periodStartUnix: number,
  periodEndUnix: number,
  amountPaid: number,
): Promise<void> {
  const res = await fetch(`${SUPABASE_URL}/rest/v1/rpc/record_founder_invoice_paid`, {
    method: "POST",
    headers: serviceHeaders(),
    body: JSON.stringify({
      p_invoice_id: invoiceId,
      p_user_id: userId,
      p_subscription_id: subscriptionId,
      p_interval: interval,
      p_period_start: new Date(periodStartUnix * 1000).toISOString(),
      p_period_end: new Date(periodEndUnix * 1000).toISOString(),
      p_amount_paid: amountPaid,
    }),
  });
  if (!res.ok) {
    const errText = await res.text();
    throw new Error(`record_founder_invoice_paid failed (${res.status}): ${errText}`);
  }
}

async function revokeFounderPass(
  userId: string,
  invoiceId: string | null,
  reason: "refunded" | "disputed",
): Promise<void> {
  const res = await fetch(`${SUPABASE_URL}/rest/v1/rpc/revoke_founder_pass`, {
    method: "POST",
    headers: serviceHeaders(),
    body: JSON.stringify({
      p_user_id: userId,
      p_invoice_id: invoiceId,
      p_reason: reason,
    }),
  });
  if (!res.ok) {
    const errText = await res.text();
    throw new Error(`revoke_founder_pass failed (${res.status}): ${errText}`);
  }
}

async function sendDeliveryEmail(
  email: string,
  licenseKey: string,
  expiryTimestamp: number,
  planTitle: string,
): Promise<void> {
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
        subject: `Your AmniShield Pro ${planTitle} Licence Key`,
        html: `
          <div style="font-family: Arial, sans-serif; max-width: 600px; margin: 0 auto; padding: 24px; color: #1e293b; background-color: #ffffff; border-radius: 12px; border: 1px solid #e2e8f0;">
            <h2 style="color: #0f172a; margin-top: 0;">Welcome to AmniShield Pro</h2>
            <p>Thank you for supporting privacy, focus, and digital wellbeing. Your <b>${planTitle}</b> is now active.</p>
            <div style="text-align: center; margin: 24px 0;">
              <a href="${deepLink}" style="background-color: #2563eb; color: #ffffff; padding: 12px 24px; border-radius: 8px; text-decoration: none; font-weight: bold; display: inline-block;">
                One-Click Mobile Activation
              </a>
            </div>
            <p>Or use your offline cryptographic licence key below across Android, Windows, and Browser Extensions:</p>
            <div style="background: #f1f5f9; padding: 16px; border-radius: 8px; font-family: monospace; font-size: 12px; word-break: break-all; margin: 16px 0; border: 1px solid #cbd5e1;">
              ${licenseKey}
            </div>
            <p><b>Plan:</b> ${planTitle}<br/>
            <b>Account Email:</b> ${cleanEmail}<br/>
            <b>Valid Until:</b> ${new Date(expiryTimestamp).toLocaleDateString("en-GB")}</p>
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

async function resolveInvoiceForCharge(charge: Stripe.Charge): Promise<Stripe.Invoice | null> {
  if (typeof charge.invoice === "string" && charge.invoice.length > 0) {
    return await stripe.invoices.retrieve(charge.invoice, { expand: ["lines.data.price"] });
  }
  if (charge.invoice && typeof charge.invoice === "object") {
    return await stripe.invoices.retrieve(charge.invoice.id, { expand: ["lines.data.price"] });
  }
  return null;
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }

  if (req.method !== "POST") {
    return jsonResponse({ error: "Method Not Allowed" }, 405);
  }

  if (!STRIPE_WEBHOOK_SECRET || !SUPABASE_SERVICE_ROLE_KEY) {
    console.error("[ERROR] Required webhook secrets are not configured.");
    return jsonResponse({ error: "Webhook server misconfigured." }, 500);
  }

  const signature = req.headers.get("stripe-signature");
  if (!signature) {
    return jsonResponse({ error: "Missing stripe-signature header." }, 400);
  }

  let event: Stripe.Event;
  try {
    const rawBody = await req.text();
    // Strictly verify cryptographic Stripe HMAC signature - never trust unverified payloads
    event = await stripe.webhooks.constructEventAsync(rawBody, signature, STRIPE_WEBHOOK_SECRET);
  } catch (err: unknown) {
    const msg = err instanceof Error ? err.message : "Webhook signature verification failed";
    console.error(`[ERROR] Stripe signature error: ${msg}`);
    return jsonResponse({ error: msg }, 400);
  }

  try {
    // Fail-closed idempotency check before side effects; commit only AFTER success
    if (await hasProcessedWebhookEvent(event.id)) {
      return jsonResponse({ received: true, duplicate: true, event: event.type });
    }

    if (event.type === "checkout.session.completed") {
      const session = event.data.object as Stripe.Checkout.Session;
      const { matched, interval } = await findAmniShieldIntervalInSession(session);
      if (!matched) {
        await markWebhookEventProcessed(event.id, event.type);
        return jsonResponse({ received: true, ignoredProduct: true });
      }

      const email = session.customer_details?.email || session.customer_email || "";
      const stripeCustomerId = typeof session.customer === "string" ? session.customer : undefined;
      const metadataUserId = session.metadata?.userId || session.metadata?.user_id || undefined;

      if (email) {
        const { licenseKey, expiryTimestamp, planTitle } = await generateEcdsaLicenseKey(email, interval);
        const profileId = await resolveProfileId(stripeCustomerId, metadataUserId, email);
        if (profileId) {
          await activateUserSubscription(profileId, licenseKey, expiryTimestamp, stripeCustomerId);
        }
        await sendDeliveryEmail(email, licenseKey, expiryTimestamp, planTitle);
      }

      await markWebhookEventProcessed(event.id, event.type);
      return jsonResponse({ success: true, event: event.type, licenseKeyCreated: Boolean(email) });
    }

    if (
      event.type === "customer.subscription.created" ||
      event.type === "customer.subscription.updated"
    ) {
      const subscription = event.data.object as Stripe.Subscription;
      if (subscription.status !== "active" && subscription.status !== "trialing") {
        await markWebhookEventProcessed(event.id, event.type);
        return jsonResponse({ received: true, ignoredStatus: subscription.status });
      }

      const interval = await findAmniShieldIntervalInSubscription(subscription);
      if (!interval) {
        await markWebhookEventProcessed(event.id, event.type);
        return jsonResponse({ received: true, ignoredProduct: true });
      }

      const customer = await stripe.customers.retrieve(subscription.customer as string);
      if (!customer.deleted) {
        const email = customer.email || "";
        const stripeCustomerId = customer.id;
        const metadataUserId = subscription.metadata?.userId || subscription.metadata?.user_id || undefined;

        if (event.type === "customer.subscription.created" && email) {
          const { licenseKey, expiryTimestamp, planTitle } = await generateEcdsaLicenseKey(email, interval);
          const profileId = await resolveProfileId(stripeCustomerId, metadataUserId, email);
          if (profileId) {
            await activateUserSubscription(profileId, licenseKey, expiryTimestamp, stripeCustomerId);
          }
          await sendDeliveryEmail(email, licenseKey, expiryTimestamp, planTitle);
        }
      }

      await markWebhookEventProcessed(event.id, event.type);
      return jsonResponse({ received: true, event: event.type });
    }

    if (event.type === "invoice.paid") {
      const invoice = event.data.object as Stripe.Invoice;
      if ((invoice.amount_paid ?? 0) <= 0) {
        await markWebhookEventProcessed(event.id, event.type);
        return jsonResponse({ received: true, ignoredAmount: invoice.amount_paid ?? 0 });
      }

      const expandedInvoice = invoice.id
        ? await stripe.invoices.retrieve(invoice.id, { expand: ["lines.data.price"] })
        : invoice;
      const match = await findAmniShieldLineInInvoice(expandedInvoice);
      if (!match) {
        await markWebhookEventProcessed(event.id, event.type);
        return jsonResponse({ received: true, ignoredProduct: true });
      }

      const stripeCustomerId = typeof expandedInvoice.customer === "string"
        ? expandedInvoice.customer
        : undefined;
      const metadataUserId = expandedInvoice.subscription_details?.metadata?.userId ||
        expandedInvoice.subscription_details?.metadata?.user_id ||
        undefined;
      const email = expandedInvoice.customer_email || "";

      const profileId = await resolveProfileId(stripeCustomerId, metadataUserId, email);
      if (profileId && expandedInvoice.id) {
        const subscriptionId = typeof expandedInvoice.subscription === "string"
          ? expandedInvoice.subscription
          : null;
        await recordFounderInvoicePaid(
          expandedInvoice.id,
          profileId,
          subscriptionId,
          match.interval,
          match.line.period.start,
          match.line.period.end,
          expandedInvoice.amount_paid ?? 0,
        );
      }

      await markWebhookEventProcessed(event.id, event.type);
      return jsonResponse({ received: true, event: event.type, founderInvoiceRecorded: Boolean(profileId) });
    }

    if (event.type === "charge.refunded" || event.type === "charge.dispute.created") {
      const charge = event.type === "charge.refunded"
        ? (event.data.object as Stripe.Charge)
        : await stripe.charges.retrieve(
          ((event.data.object as Stripe.Dispute).charge as string),
        );

      const hasRefund = event.type === "charge.dispute.created" || (charge.amount_refunded ?? 0) > 0;
      if (!hasRefund) {
        await markWebhookEventProcessed(event.id, event.type);
        return jsonResponse({ received: true, ignoredNoRefund: true });
      }

      const invoice = await resolveInvoiceForCharge(charge);
      let isAmniShield = false;
      let invoiceId: string | null = null;

      if (invoice) {
        const match = await findAmniShieldLineInInvoice(invoice);
        if (match) {
          isAmniShield = true;
          invoiceId = invoice.id ?? null;
        }
      } else if (typeof charge.payment_intent === "string") {
        const sessions = await stripe.checkout.sessions.list({
          payment_intent: charge.payment_intent,
          limit: 5,
        });
        for (const sess of sessions.data) {
          const { matched } = await findAmniShieldIntervalInSession(sess);
          if (matched) {
            isAmniShield = true;
            break;
          }
        }
      }

      if (!isAmniShield) {
        await markWebhookEventProcessed(event.id, event.type);
        return jsonResponse({ received: true, ignoredProduct: true });
      }

      const stripeCustomerId = typeof charge.customer === "string" ? charge.customer : undefined;
      const authEmail = charge.billing_details?.email || charge.receipt_email || undefined;
      const profileId = await resolveProfileId(stripeCustomerId, undefined, authEmail);
      if (profileId) {
        await revokeFounderPass(
          profileId,
          invoiceId,
          event.type === "charge.dispute.created" ? "disputed" : "refunded",
        );
      }

      await markWebhookEventProcessed(event.id, event.type);
      return jsonResponse({ received: true, event: event.type, founderPassRevoked: Boolean(profileId) });
    }

    await markWebhookEventProcessed(event.id, event.type);
    return jsonResponse({ received: true, event: event.type });
  } catch (err: unknown) {
    const msg = err instanceof Error ? err.message : "Webhook processing error";
    console.error(`[ERROR] Stripe webhook processing error: ${msg}`);
    // Return 500 so Stripe retries transient DB/network errors instead of silently losing events
    return jsonResponse({ error: msg }, 500);
  }
});
