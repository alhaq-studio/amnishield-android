-- AmniShield Developer-Only Admin Portal Gate (Path B: Offline + E2EE Cloud Rule Sync Only)
-- Adds `profiles.is_developer_admin` (default false, protected against client elevation)
-- and blocks Admin Portal supervision (`is_managed` / `is_supervised` / `device_profiles`)
-- mutations from non-developer accounts while keeping self-managed E2EE `sync_records` active.

-- 1. Add developer preview admin flag to public.profiles
ALTER TABLE public.profiles
  ADD COLUMN IF NOT EXISTS is_developer_admin BOOLEAN NOT NULL DEFAULT false;

-- 2. Extend privileged profile field protection trigger so clients can never self-elevate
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
    NEW.is_premium := false;
    NEW.is_developer_admin := false;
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
     OR NEW.is_developer_admin IS DISTINCT FROM OLD.is_developer_admin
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

-- 3. Gate Admin Portal supervision mutations (`public.devices` & `public.device_profiles`)
CREATE OR REPLACE FUNCTION public.enforce_developer_admin_for_supervision()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
  v_role TEXT := current_setting('request.jwt.claim.role', true);
  v_uid UUID := (SELECT auth.uid());
  v_is_dev_admin BOOLEAN := false;
  v_requires_admin BOOLEAN := false;
BEGIN
  IF v_role = 'service_role' OR current_user IN ('postgres', 'supabase_admin') THEN
    IF TG_OP = 'DELETE' THEN
      RETURN OLD;
    END IF;
    RETURN NEW;
  END IF;

  IF TG_TABLE_NAME = 'devices' THEN
    v_requires_admin := COALESCE(NEW.is_managed, false)
      OR COALESCE((to_jsonb(NEW) ->> 'is_supervised')::BOOLEAN, false);
  ELSIF TG_TABLE_NAME = 'device_profiles' THEN
    v_requires_admin := true;
  END IF;

  IF NOT v_requires_admin THEN
    IF TG_OP = 'DELETE' THEN
      RETURN OLD;
    END IF;
    RETURN NEW;
  END IF;

  IF v_uid IS NOT NULL THEN
    SELECT COALESCE(p.is_developer_admin, false)
      INTO v_is_dev_admin
    FROM public.profiles p
    WHERE p.id = v_uid
    LIMIT 1;
  END IF;

  IF NOT COALESCE(v_is_dev_admin, false) THEN
    RAISE EXCEPTION 'Admin Portal supervision is currently gated to developer preview accounts'
      USING ERRCODE = '42501';
  END IF;

  IF TG_OP = 'DELETE' THEN
    RETURN OLD;
  END IF;
  RETURN NEW;
END;
$$;

REVOKE ALL ON FUNCTION public.enforce_developer_admin_for_supervision() FROM PUBLIC, anon, authenticated;

DO $$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_trigger
    WHERE tgname = 'tr_enforce_developer_admin_devices'
      AND tgrelid = 'public.devices'::regclass
  ) THEN
    CREATE TRIGGER tr_enforce_developer_admin_devices
      BEFORE INSERT OR UPDATE ON public.devices
      FOR EACH ROW
      EXECUTE FUNCTION public.enforce_developer_admin_for_supervision();
  END IF;
END;
$$;

DO $$
BEGIN
  IF to_regclass('public.device_profiles') IS NOT NULL
     AND NOT EXISTS (
       SELECT 1 FROM pg_trigger
       WHERE tgname = 'tr_enforce_developer_admin_device_profiles'
         AND tgrelid = 'public.device_profiles'::regclass
     ) THEN
    CREATE TRIGGER tr_enforce_developer_admin_device_profiles
      BEFORE INSERT OR UPDATE OR DELETE ON public.device_profiles
      FOR EACH ROW
      EXECUTE FUNCTION public.enforce_developer_admin_for_supervision();
  END IF;
END;
$$;
