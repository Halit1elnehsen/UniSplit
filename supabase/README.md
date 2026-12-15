# UniSplit — Local Supabase Infrastructure

This directory holds the local-only Supabase configuration (`supabase/config.jsonc`) for UniSplit.
Do **not** commit `.temp/`, `.branches/`, `.env`, `.env.*`, or any local/production secrets (only clean `.env.example` files are allowed).

## 1. Supported Supabase CLI Installation

Use an officially supported installation method ([Supabase CLI Getting Started](https://supabase.com/docs/guides/local-development/cli/getting-started)):
- **Windows (Scoop):** `scoop bucket add supabase https://github.com/supabase/scoop-bucket.git` then `scoop install supabase`
- **Project-local npm (pinned):** `npm install --save-dev supabase@3.6.0` and run via `npx supabase ...`
- Do **not** rely on global `npm install -g supabase` as a supported method.

## 2. Mandatory Pre-Start Network Security Gate (Fail-Closed)

Supabase local services use well-known development credentials and **must never be exposed to external network traffic** ([Supabase Local Development Security](https://supabase.com/docs/guides/local-development/cli-workflows)).

UniSplit uses non-default local ports configured in `supabase/config.jsonc`:
- `55321` (API / Kong), `55322` (PostgreSQL), `55323` (Studio), `55324` (Mailpit)
- Reserved / optional ports: `55320` (shadow DB), `55327` (analytics, disabled), `55329` (pooler, disabled)

**Do NOT run `supabase start` until you have configured and verified external inbound blocking for all UniSplit ports on your machine.**

### Windows (Docker Desktop)
Docker Desktop on Windows publishes container ports on `0.0.0.0` and `[::]` even with custom bridge `host_binding_ipv4=127.0.0.1`, and may include an inbound `Allow` rule for `Docker Desktop Backend`.

1. **Create the explicit inbound Block rule (Run PowerShell as Administrator):**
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
2. **Mandatory preflight check before `supabase start` (abort if this fails):**
   ```powershell
   $rule = Get-NetFirewallRule -DisplayName "UniSplit Local Supabase - Block External Inbound" -ErrorAction SilentlyContinue
   $ports = ($rule | Get-NetFirewallPortFilter -ErrorAction SilentlyContinue).LocalPort
   $required = @("55320","55321","55322","55323","55324","55327","55329")
   $missing = $required | Where-Object { $_ -notin $ports }
   if (-not $rule -or $rule.Enabled -ne "True" -or $rule.Direction -ne "Inbound" -or $rule.Action -ne "Block" -or $missing.Count -gt 0) {
     throw "SECURITY GATE FAILED: Do NOT run supabase start until the UniSplit inbound block rule covers all required ports."
   }
   ```
3. **Important limitations:**
   - This Windows Defender Firewall rule applies **only to the configured host**; every new Windows developer machine must apply and verify it before starting Supabase.
   - This is a **host firewall inbound block**, not native loopback (`127.0.0.1`) socket binding.
   - External IPv4 blocking was verified from another device on the same Wi-Fi; external IPv6 blocking remains unverified on hosts without a routable IPv6 address.
4. **Rollback (if removing local setup):**
   ```powershell
   Remove-NetFirewallRule -DisplayName "UniSplit Local Supabase - Block External Inbound"
   ```

### Linux / macOS
1. Create a loopback-only Docker bridge network or configure host firewall rules (`ufw` / `pf`) blocking inbound TCP `55320,55321,55322,55323,55324,55327,55329`:
   ```bash
   docker network create -o "com.docker.network.bridge.host_binding_ipv4=127.0.0.1" unisplit_loopback
   supabase start --network-id unisplit_loopback
   ```
2. Verify all published ports with `docker ps --filter "name=unisplit"` and `ss -tlnp` / `lsof -iTCP -sTCP:LISTEN`. If any port is exposed to non-loopback interfaces without a verified firewall block, run `supabase stop` immediately.

## 3. Default Database API Security

- `api.auto_expose_new_tables` is explicitly set to `false` in `supabase/config.jsonc` so newly created objects in `public` are **not** automatically granted to `anon` or `authenticated` roles without explicit `GRANT` and RLS policies (T02/T03).
- `analytics.enabled` is set to `false` (approved by project owner) to avoid enabling insecure unencrypted Docker TCP `2375` for local Vector log collection.
