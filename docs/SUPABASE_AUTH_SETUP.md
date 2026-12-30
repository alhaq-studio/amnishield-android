# Supabase Authentication & Email Template Setup Guide

This guide details how to configure Supabase Authentication for **Al-Haq Account** (shared across AmniShield, AmniQuest, and AmniGaze / AmniHaze) to use **OTP-only 6-digit numerical codes** (`{{ .Token }}`) with **no magic links**, so verification works cleanly across all apps without cross-app redirect conflicts.

---

## 1. Supabase Cloud Dashboard Email Template Setup

In your [Supabase Dashboard](https://supabase.com/dashboard) under **Project > Authentication > Email Templates**:

### A. Magic Link / OTP Email
- **Subject**: `Your Amni Account Verification Code: {{ .Token }}`
- **Body**: See `supabase/templates/magic_link.html` (Al-Haq / `amnishield.com` Deep Blue `#0A2540` + Gold `#D4AF37` editorial table template with `{{ .Token }}` only — no magic links).

---

### B. Confirm Signup Template
- **Subject**: `Confirm Your Amni Account (Code: {{ .Token }})`
- **Body**: Same OTP-only structure as Magic Link using `{{ .Token }}` (no magic links).

---

## 2. Supabase Auth URL Configuration

Under **Authentication > URL Configuration**:
- **Site URL**: `https://app.amnishield.com`
- **Redirect URLs (Allow list)**:
  - `https://app.amnishield.com`
  - `https://app.amnishield.com/*`
  - `https://app.amnishield.com/activate`
  - `https://app.amnishield.com/console/`
  - `https://amnishield.com`
  - `https://amnishield.com/*`
  - `https://amnishield.com/activate`
  - `amnishield://activate`
  - `amnishield://auth`
  - `amniquest://signup`
  - `http://localhost:*`
