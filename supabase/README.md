# UniSplit — Local Supabase Infrastructure

This directory holds the local-only Supabase configuration (`supabase/config.jsonc`), fail-closed startup scripts (`supabase/scripts/`), and infrastructure-only default ACL hardening migration (`supabase/migrations/20261215000001_harden_public_default_privileges.sql`).
Do **not** commit `.temp/`, `.branches/`, `.env`, `.env.*`, or any local/production secrets (only clean `.env.example` files are allowed).

## 1. Supported Supabase CLI Installation

Use an officially supported installation method ([Supabase CLI Getting Started](https://supabase.com/docs/guides/local-development/cli/getting-started)):
- **Windows (Scoop):** `scoop bucket add supabase https://github.com/supabase/scoop-bucket.git` then `scoop install supabase`
- **Project-local npm (pinned):** `npm install --save-dev supabase@3.6.0` and run via `npx supabase ...`
- Do **not** rely on global `npm install -g supabase` as a supported method.

## 2. Mandatory Fail-Closed Local Startup Gate

Supabase local services use well-known development credentials and **must never be exposed to external network traffic** ([Supabase Local Development Security](https://supabase.com/docs/guides/local-development/cli-workflows)).

UniSplit ports configured in `supabase/config.jsonc`:
- Published local ports: `55321` (API / Kong), `55322` (PostgreSQL), `55323` (Studio), `55324` (Mailpit)
- Reserved / optional ports: `55320` (shadow DB), `55327` (analytics, disabled), `55329` (pooler, disabled)

**Always start local Supabase through the fail-closed entrypoints below — never invoke raw `supabase start` before verifying network protection.**

### Windows (Docker Desktop)
1. **Create the explicit inbound TCP Block rule once (Run PowerShell as Administrator):**
   ```powershell
   New-NetFirewallRule `
     -DisplayName "UniSplit Local Supabase - Block External Inbound" `
     -Direction Inbound `
     -Action Block `
     -Protocol TCP `
     -LocalPort 55320,55321,55322,55323,55324,55327,55329 `
     -Profile Domain,Private,Public `
     -Enabled True
   ```
2. **Start via the fail-closed launcher:**
   ```powershell
   .\supabase\scripts\start-local.ps1
   ```
   `start-local.ps1` verifies against the effective **`ActiveStore`** BEFORE calling `supabase start` that:
   - `Domain`, `Private`, and `Public` Windows Defender Firewall profiles are all enabled,
   - GPO does not disable `AllowLocalFirewallRules` for a local rule,
   - The rule is `Enabled=True`, `Direction=Inbound`, `Action=Block`, `Protocol=TCP`, covers `Domain`, `Private`, and `Public`, covers all 7 UniSplit ports, has `LocalAddress=Any` and `RemoteAddress=Any` (IPv4 + IPv6), and has unrestricted `Program=Any` (no App Package filter) and `Service=Any`.
   - If **any** check fails, it exits non-zero and **never invokes `supabase start`**.
3. **Run the automated security gate test suite (12 positive + negative cases):**
   ```powershell
   .\supabase\scripts\test-start-local.ps1
   ```
4. **Important limitations:**
   - The Windows Defender Firewall rule applies **only to the configured host**; each developer machine must configure and verify it.
   - This is a **host firewall inbound block**, not native loopback (`127.0.0.1`) socket binding.
   - External IPv4 blocking was verified from another device on the same Wi-Fi; external IPv6 blocking remains unverified on hosts without a routable IPv6 address.
5. **Rollback:**
   ```powershell
   Remove-NetFirewallRule -DisplayName "UniSplit Local Supabase - Block External Inbound"
   ```

### Linux / macOS
Start via the fail-closed shell launcher:
```bash
./supabase/scripts/start-local.sh
```
- On native Linux Docker Engine, `start-local.sh` creates/verifies a loopback-only bridge network (`host_binding_ipv4=127.0.0.1`, `enable_ipv6=false`) **before** starting Supabase.
- On Docker Desktop (Linux/macOS) or unsupported environments where pre-start loopback binding cannot be verified automatically, `start-local.sh` **fails closed** (`exit 1`) and refuses to start Supabase.

## 3. PostgreSQL Default Privilege Hardening

- `api.auto_expose_new_tables` is set to `false` in `supabase/config.jsonc`.
- Infrastructure migration `supabase/migrations/20261215000001_harden_public_default_privileges.sql` revokes:
  - Global `PUBLIC EXECUTE` and `anon`/`authenticated` `EXECUTE` defaults for future functions created by `postgres`.
  - Remaining `public` schema `TABLES`, `SEQUENCES`, and `FUNCTIONS` default privileges from `PUBLIC`, `anon`, and `authenticated` for objects created by `postgres`.
- **Scope boundary:** `supabase_admin` (Supabase superuser) and Supabase system schemas (`auth`, `storage`, `realtime`, `extensions`, `graphql`, `supabase_functions`) are intentionally left untouched so system services continue functioning normally. All T02/T03 application migrations must run as `postgres`, apply explicit `REVOKE ALL` / minimal `GRANT` + RLS per object, and pass pgTAP negative privilege tests.
- **Automated isolated-DB negative privilege test suite (16 cases):**
  ```powershell
  .\supabase\scripts\test-default-privileges.ps1
  ```
- `analytics.enabled` is set to `false` (approved by project owner) to avoid enabling insecure unencrypted Docker TCP `2375` for local Vector log collection.

## T03 izole Auth doğrulaması

`.\supabase\scripts\test-t03-auth.ps1` yerel Docker Desktop Linux bağlamında, mevcut PostgreSQL 17.12.0.006, GoTrue v2.199.0 ve PostgREST v16.7 imajlarıyla çalışır. İmajları indirmez. Geçici konteynerler dış ağa kapalıdır, host portu yayımlamaz ve mount kullanmaz. Gerçek yerel Auth oturumlarıyla RLS ve doğrudan yazma reddini sınar. 57 T02 ve 28 T03 pgTAP kontrolü de aynı geçici veritabanında çalışır. Mevcut yerel veya bulut veritabanına bağlanmaz.