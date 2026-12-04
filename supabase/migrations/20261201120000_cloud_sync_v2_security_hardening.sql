-- AmniShield Cross-Device Sync V2: Canonical Schema, E2EE Vault, RLS Lockdown & Atomic Pairing RPCs
-- Applied live to Supabase project `jrgpmcomvibgklmvnxud` across:
--   1. canonical_sync_tables_and_pairing_rpcs
--   2. lockdown_devices_and_optimize_rls_initplan
--   3. polish_indexes_and_pairing_pk

-- 1. Profiles column reconciliation & privileged field protection
ALTER TABLE public.profiles
  ADD COLUMN IF NOT EXISTS full_name TEXT,
  ADD COLUMN IF NOT EXISTS bio TEXT,
  ADD COLUMN IF NOT EXISTS daily_screen_time_goal_minutes INTEGER DEFAULT 120,
  ADD COLUMN IF NOT EXISTS personal_sync_enabled BOOLEAN DEFAULT true;

CREATE OR REPLACE FUNCTION public.protect_profile_privileged_fields()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
  v_role TEXT := current_setting('request.jwt.claim.role', true);
BEGIN
  IF v_role = 'service_role' OR current_user IN ('postgres', 'supabase_admin') THEN
    RETURN NEW;
  END IF;

  IF TG_OP = 'INSERT' THEN
    NEW.is_premium := COALESCE(false, false);
    NEW.role := COALESCE(NULLIF(NEW.role, 'admin'), 'user');
    IF NEW.role NOT IN ('user', 'member') THEN
      NEW.role := 'user';
    END IF;
    NEW.account_role := 'user';
    NEW.license_key := NULL;
    NEW.stripe_customer_id := NULL;
    RETURN NEW;
  END IF;

  IF NEW.is_premium IS DISTINCT FROM OLD.is_premium
     OR NEW.role IS DISTINCT FROM OLD.role
     OR NEW.account_role IS DISTINCT FROM OLD.account_role
     OR NEW.license_key IS DISTINCT FROM OLD.license_key
     OR NEW.stripe_customer_id IS DISTINCT FROM OLD.stripe_customer_id THEN
    RAISE EXCEPTION 'Forbidden: privileged profile fields can only be modified by service_role'
      USING ERRCODE = '42501';
  END IF;

  RETURN NEW;
END;
$$;

REVOKE ALL ON FUNCTION public.protect_profile_privileged_fields() FROM PUBLIC, anon, authenticated;

DO $$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_trigger
    WHERE tgname = 'tr_protect_profile_privileged_fields'
      AND tgrelid = 'public.profiles'::regclass
  ) THEN
    CREATE TRIGGER tr_protect_profile_privileged_fields
      BEFORE INSERT OR UPDATE ON public.profiles
      FOR EACH ROW
      EXECUTE FUNCTION public.protect_profile_privileged_fields();
  END IF;
END;
$$;

-- 2. Revoke public execution on rls_auto_enable() if present
DO $$
BEGIN
  IF EXISTS (
    SELECT 1 FROM pg_proc p
    JOIN pg_namespace n ON n.oid = p.pronamespace
    WHERE n.nspname = 'public' AND p.proname = 'rls_auto_enable'
  ) THEN
    REVOKE EXECUTE ON FUNCTION public.rls_auto_enable() FROM PUBLIC, anon, authenticated;
  END IF;
END;
$$;

-- 3. Reconcile public.devices columns & indexes
ALTER TABLE public.devices
  ADD COLUMN IF NOT EXISTS fcm_token TEXT,
  ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ DEFAULT now();

CREATE INDEX IF NOT EXISTS idx_devices_owner_id ON public.devices (owner_id);
CREATE INDEX IF NOT EXISTS idx_devices_user_id ON public.devices (user_id);
CREATE INDEX IF NOT EXISTS idx_devices_pairing_token
  ON public.devices (pairing_token)
  WHERE pairing_token IS NOT NULL;

-- 4. Canonical Zero-Knowledge E2EE Sync Tables: public.sync_records & public.vault
CREATE TABLE IF NOT EXISTS public.sync_records (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
  namespace TEXT NOT NULL,
  record_key TEXT NOT NULL,
  device_id TEXT,
  ciphertext TEXT NOT NULL,
  version BIGINT NOT NULL DEFAULT 1,
  deleted BOOLEAN NOT NULL DEFAULT false,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (user_id, namespace, record_key)
);

CREATE INDEX IF NOT EXISTS idx_sync_records_user_updated
  ON public.sync_records (user_id, updated_at DESC);

ALTER TABLE public.sync_records ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON public.sync_records FROM anon;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.sync_records TO authenticated;

DO $$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_policies
    WHERE schemaname = 'public' AND tablename = 'sync_records' AND policyname = 'sync_records_owner_all'
  ) THEN
    CREATE POLICY sync_records_owner_all ON public.sync_records
      FOR ALL TO authenticated
      USING ((SELECT auth.uid()) = user_id)
      WITH CHECK ((SELECT auth.uid()) = user_id);
  END IF;
END;
$$;

DO $$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_publication_tables
    WHERE pubname = 'supabase_realtime' AND schemaname = 'public' AND tablename = 'sync_records'
  ) THEN
    ALTER PUBLICATION supabase_realtime ADD TABLE public.sync_records;
  END IF;
END;
$$;

CREATE TABLE IF NOT EXISTS public.vault (
  user_id UUID PRIMARY KEY REFERENCES auth.users(id) ON DELETE CASCADE,
  kdf_salt TEXT NOT NULL,
  kdf_iterations INTEGER NOT NULL DEFAULT 600000 CHECK (kdf_iterations BETWEEN 100000 AND 2000000),
  kdf_params JSONB NOT NULL DEFAULT '{"alg":"PBKDF2-SHA256","iterations":600000}'::jsonb,
  wrapped_dek TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

ALTER TABLE public.vault ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON public.vault FROM anon;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.vault TO authenticated;

DO $$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_policies
    WHERE schemaname = 'public' AND tablename = 'vault' AND policyname = 'vault_owner_all'
  ) THEN
    CREATE POLICY vault_owner_all ON public.vault
      FOR ALL TO authenticated
      USING ((SELECT auth.uid()) = user_id)
      WITH CHECK ((SELECT auth.uid()) = user_id);
  END IF;
END;
$$;

-- 5. Private pairing rate-limit schema & table
CREATE SCHEMA IF NOT EXISTS private;
REVOKE ALL ON SCHEMA private FROM PUBLIC, anon, authenticated;

CREATE TABLE IF NOT EXISTS private.pairing_attempts (
  id BIGSERIAL PRIMARY KEY,
  caller_id UUID NOT NULL,
  attempted_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  succeeded BOOLEAN NOT NULL DEFAULT false
);

CREATE INDEX IF NOT EXISTS idx_pairing_attempts_caller_time
  ON private.pairing_attempts (caller_id, attempted_at DESC);

-- 6. Revoke anon privileges and enforce strict authenticated initPlan RLS on core tables
REVOKE ALL ON public.devices, public.profiles, public.policies, public.license_activations FROM anon;

CREATE INDEX IF NOT EXISTS idx_comm_access_user_id
  ON public.community_access_requests (user_id);

-- 7. Atomic Authenticated Pairing RPCs (Exact Live Definitions returning JSONB)
CREATE OR REPLACE FUNCTION public.create_pairing_session(p_device_name text DEFAULT 'Pending Device'::text, p_platform text DEFAULT 'android'::text, p_policy_payload jsonb DEFAULT '{}'::jsonb)
 RETURNS jsonb
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public', 'extensions'
AS $function$
DECLARE
    v_uid UUID;
    v_email TEXT;
    v_active_count INT;
    v_pin TEXT;
    v_rand_bytes BYTEA;
    v_rand_int BIGINT;
    v_attempts INT := 0;
    v_expires_at TIMESTAMPTZ := now() + INTERVAL '10 minutes';
    v_platform TEXT;
    v_clean_name TEXT;
    v_device_id UUID;
BEGIN
    v_uid := auth.uid();
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Unauthorized: Authentication required.';
    END IF;

    -- Serialize pairing operations per user
    PERFORM pg_advisory_xact_lock(hashtext('pairing_' || v_uid::text));

    -- Ensure profile row exists so devices.owner_id FK is satisfied
    SELECT COALESCE(email, '') INTO v_email FROM auth.users WHERE id = v_uid;
    INSERT INTO public.profiles (id, email)
    VALUES (v_uid, COALESCE(v_email, ''))
    ON CONFLICT (id) DO NOTHING;

    -- Clean up expired pending pairing sessions for this user
    DELETE FROM public.devices
    WHERE (owner_id = v_uid OR user_id = v_uid)
      AND pairing_token IS NOT NULL
      AND pairing_token_expires_at IS NOT NULL
      AND pairing_token_expires_at < now();

    -- Enforce max 5 active claimed devices
    SELECT COUNT(*) INTO v_active_count
    FROM public.devices
    WHERE (owner_id = v_uid OR user_id = v_uid)
      AND pairing_token IS NULL;

    IF v_active_count >= 5 THEN
        RETURN jsonb_build_object(
            'success', false,
            'error_code', 'ERR_DEVICE_LIMIT_REACHED',
            'active_count', v_active_count,
            'message', format('Device limit reached (%s/5 active devices). Please remove an existing device before pairing.', v_active_count)
        );
    END IF;

    -- Generate CSPRNG 6-digit PIN with collision check
    LOOP
        v_attempts := v_attempts + 1;
        IF v_attempts > 15 THEN
            RAISE EXCEPTION 'Failed to generate unique pairing token.';
        END IF;
        v_rand_bytes := extensions.gen_random_bytes(4);
        v_rand_int := ((get_byte(v_rand_bytes, 0)::bigint << 24)
                    | (get_byte(v_rand_bytes, 1)::bigint << 16)
                    | (get_byte(v_rand_bytes, 2)::bigint << 8)
                    | get_byte(v_rand_bytes, 3)::bigint);
        v_pin := lpad((100000 + (abs(v_rand_int) % 900000))::text, 6, '0');
        EXIT WHEN NOT EXISTS (
            SELECT 1 FROM public.devices
            WHERE pairing_token = v_pin
              AND (pairing_token_expires_at IS NULL OR pairing_token_expires_at >= now())
        );
    END LOOP;

    v_platform := COALESCE(NULLIF(lower(btrim(p_platform)), ''), 'android');
    v_clean_name := COALESCE(NULLIF(btrim(p_device_name), ''), 'Pending Device (' || v_pin || ')');

    INSERT INTO public.devices (
        owner_id,
        user_id,
        device_name,
        label,
        platform,
        device_type,
        pairing_token,
        pairing_token_expires_at,
        policy_payload,
        is_managed,
        sync_enabled,
        is_online,
        last_heartbeat,
        last_seen,
        last_seen_at
    ) VALUES (
        v_uid,
        v_uid,
        v_clean_name,
        v_clean_name,
        v_platform,
        v_platform,
        v_pin,
        v_expires_at,
        COALESCE(p_policy_payload, '{}'::jsonb),
        (v_platform <> 'extension'),
        TRUE,
        TRUE,
        now(),
        now(),
        now()
    )
    RETURNING id INTO v_device_id;

    RETURN jsonb_build_object(
        'success', true,
        'device_id', v_device_id,
        'owner_id', v_uid,
        'pairing_token', v_pin,
        'expires_at', v_expires_at,
        'active_count', v_active_count
    );
END;
$function$
;

REVOKE ALL ON FUNCTION public.create_pairing_session(TEXT, TEXT, JSONB) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.create_pairing_session(TEXT, TEXT, JSONB) TO authenticated, service_role;

CREATE OR REPLACE FUNCTION public.claim_pairing_token(p_pin text, p_device_identifier text DEFAULT NULL::text, p_device_name text DEFAULT 'AmniShield Device'::text, p_platform text DEFAULT 'android'::text)
 RETURNS jsonb
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public', 'extensions'
AS $function$
DECLARE
    v_caller UUID;
    v_caller_email TEXT;
    v_recent_attempts INT;
    v_clean_pin TEXT;
    v_dev RECORD;
    v_target_owner UUID;
    v_active_count INT;
    v_clean_name TEXT;
    v_platform TEXT;
    v_clean_identifier TEXT;
BEGIN
    v_caller := auth.uid();
    IF v_caller IS NULL THEN
        RAISE EXCEPTION 'Unauthorized: Authentication required.';
    END IF;

    -- Rate limit: max 10 claim attempts per caller in 10 minutes
    DELETE FROM private.pairing_attempts
    WHERE attempted_at < now() - INTERVAL '1 day';

    SELECT COUNT(*) INTO v_recent_attempts
    FROM private.pairing_attempts
    WHERE caller_id = v_caller
      AND attempted_at > now() - INTERVAL '10 minutes';

    IF v_recent_attempts >= 10 THEN
        RETURN jsonb_build_object(
            'success', false,
            'error_code', 'ERR_RATE_LIMITED',
            'message', 'Too many pairing attempts. Please wait 10 minutes before trying again.'
        );
    END IF;

    INSERT INTO private.pairing_attempts (caller_id) VALUES (v_caller);

    v_clean_pin := btrim(COALESCE(p_pin, ''));
    IF v_clean_pin !~ '^\d{6}$' THEN
        RETURN jsonb_build_object(
            'success', false,
            'error_code', 'ERR_INVALID_PIN',
            'message', 'Invalid pairing PIN format. Expected 6 digits.'
        );
    END IF;

    -- Atomically lock the matching pending device row
    SELECT * INTO v_dev
    FROM public.devices
    WHERE pairing_token = v_clean_pin
    FOR UPDATE SKIP LOCKED
    LIMIT 1;

    IF NOT FOUND THEN
        RETURN jsonb_build_object(
            'success', false,
            'error_code', 'ERR_INVALID_PIN',
            'message', 'Invalid or already claimed pairing PIN.'
        );
    END IF;

    -- Expiry check
    IF v_dev.pairing_token_expires_at IS NOT NULL AND v_dev.pairing_token_expires_at < now() THEN
        DELETE FROM public.devices WHERE id = v_dev.id;
        RETURN jsonb_build_object(
            'success', false,
            'error_code', 'ERR_EXPIRED_PIN',
            'message', 'Pairing PIN has expired. Please generate a new code.'
        );
    END IF;

    v_target_owner := COALESCE(v_dev.owner_id, v_dev.user_id, v_caller);

    -- Serialize quota check for target owner
    PERFORM pg_advisory_xact_lock(hashtext('pairing_' || v_target_owner::text));

    -- Ensure target owner profile exists
    SELECT COALESCE(email, '') INTO v_caller_email FROM auth.users WHERE id = v_target_owner;
    INSERT INTO public.profiles (id, email)
    VALUES (v_target_owner, COALESCE(v_caller_email, ''))
    ON CONFLICT (id) DO NOTHING;

    v_clean_identifier := NULLIF(btrim(COALESCE(p_device_identifier, '')), '');

    SELECT COUNT(*) INTO v_active_count
    FROM public.devices
    WHERE (owner_id = v_target_owner OR user_id = v_target_owner)
      AND pairing_token IS NULL
      AND id <> v_dev.id
      AND (v_clean_identifier IS NULL OR device_identifier IS DISTINCT FROM v_clean_identifier);

    IF v_active_count >= 5 THEN
        RETURN jsonb_build_object(
            'success', false,
            'error_code', 'ERR_DEVICE_LIMIT_REACHED',
            'active_count', v_active_count,
            'message', format('Device limit reached (%s/5 active devices). Please remove an existing device before pairing.', v_active_count)
        );
    END IF;

    v_clean_name := COALESCE(NULLIF(btrim(p_device_name), ''), v_dev.device_name, 'AmniShield Device');
    v_platform := COALESCE(NULLIF(lower(btrim(p_platform)), ''), v_dev.platform, 'android');

    -- Clear single-use pairing token and bind device atomically
    UPDATE public.devices
    SET
        owner_id = v_target_owner,
        user_id = v_caller,
        device_name = v_clean_name,
        label = v_clean_name,
        platform = v_platform,
        device_type = v_platform,
        device_identifier = COALESCE(v_clean_identifier, device_identifier),
        pairing_token = NULL,
        pairing_token_expires_at = NULL,
        is_online = TRUE,
        sync_enabled = TRUE,
        last_heartbeat = now(),
        last_seen = now(),
        last_seen_at = now(),
        updated_at = now()
    WHERE id = v_dev.id;

    -- Remove stale duplicate row with same device_identifier for this owner
    IF v_clean_identifier IS NOT NULL THEN
        DELETE FROM public.devices
        WHERE (owner_id = v_target_owner OR user_id = v_target_owner)
          AND device_identifier = v_clean_identifier
          AND id <> v_dev.id;
    END IF;

    RETURN jsonb_build_object(
        'success', true,
        'device_id', v_dev.id,
        'owner_id', v_target_owner,
        'user_id', v_caller,
        'device_name', v_clean_name,
        'platform', v_platform,
        'is_managed', COALESCE(v_dev.is_managed, FALSE),
        'policy_payload', COALESCE(v_dev.policy_payload, '{}'::jsonb),
        'active_count', v_active_count + 1,
        'message', 'Device paired successfully.'
    );
END;
$function$
;

REVOKE ALL ON FUNCTION public.claim_pairing_token(TEXT, TEXT, TEXT, TEXT) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.claim_pairing_token(TEXT, TEXT, TEXT, TEXT) TO authenticated, service_role;