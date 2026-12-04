# Rentora development rules

## Scope and architecture

- Read `RENTORA_TECHNICAL_FOUNDATION.md` for the installed baseline and `RENTORA_SYSTEM_DESIGN.md` before implementing or changing a business flow or database contract. The foundation has three modules, `:app`, `:core:designsystem`, and `:core:network`.
- `:app` owns composition, Hilt configuration, build variants and root navigation. Feature code follows Clean Architecture, MVVM and UDF. Add modules with a concrete responsibility and caller. Keep SDK types, DTOs and storage entities out of UI and pure domain contracts.
- ViewModels expose immutable state as read-only StateFlow. Collect with lifecycle awareness and keep composables focused on rendering and callbacks. Use Vietnamese string resources by default. Prefer Android resource/Compose/lifecycle support before extra libraries.
- Use structured coroutines, propagate cancellation and keep IO main-safe. Preserve typed failures and map errors at the data boundary. Add a use case or interface when it owns a real policy, boundary, or test seam.

## Backend and privacy

- PostgreSQL in Supabase is authoritative. Supabase Auth is the identity provider. Firebase supports FCM and Crashlytics. Treat UI mode, request parameters, notifications and cached data as untrusted for authorization.
- Add explicit grants and RLS policy tests when introducing an exposed resource. Verify ownership and membership server-side. Use transactions/RPC for atomic writes, and Edge Functions for integrations holding credentials. Keep migrations forward-compatible and use synthetic fixtures.
- Follow the system design's `private` table and `api` contract boundary when implementing business migrations. Derive permissions from current database relationships. Enforce exclusive room allocation in PostgreSQL and treat accepted terms, issued invoice lines and posted ledger entries as immutable business records.
- For the first business migration, review default privileges in the `public` schema on Hosted Dev and verify explicit grants for each `api` contract. Follow [the grants and RLS rules](RENTORA_SYSTEM_DESIGN.md#151-postgresql-grants-rls-và-rpc).
- Client configuration may contain Supabase publishable keys and Firebase app configuration. Keep elevated keys and provider credentials out of Gradle, Kotlin, resources, logs, tests and artifacts. Exclude session data from backup. Restrict debug cleartext to local endpoints. Keep crash and messaging collection controls in place until the corresponding setup is authorized.

## Build and verification

- Keep Gradle versions centralized in `gradle/libs.versions.toml`. Preserve JDK 17 and version the Wrapper checksum. Verify the dependency graph and AAR metadata when changing pins. Keep project-specific settings out of machine-wide configuration.
- Run `.\gradlew.bat :app:assembleDebug lintDebug testDebugUnitTest` for foundation changes. In Foundation Finalization, run Android runtime checks on a named Emulator/AVD. Use an AVD with Google Play Services for Firebase. Record PASS, FAIL, BLOCKED or DEFERRED against observable results.
- Foundation Finalization is closed on the evidence at `c57d84a`. Carry forward the accepted PASS results. Hosted Email Auth E2E is deferred because the default SMTP and available mailbox did not allow an end-to-end test. During Authentication implementation, verify Hosted Email Signup, Verification, Password Recovery and Android Callback with an eligible test mailbox before recording PASS. Keep Confirm email and the agreed security requirements in force. See [the Foundation sign-off](RENTORA_TECHNICAL_FOUNDATION.md#224-nghiệm-thu-các-hạng-mục-cloud-dev-còn-lại).
- Run experimental backend fixtures in a separate local Supabase project with synthetic data. Verify the project ID before reset or stop. Keep its migrations and test credentials outside the application and production migration path.
- When a hosted smoke test is requested, verify the Dev project ref and check fixture names before writing. Remove only the test users, objects, functions, grants, and secrets created for that run. Check cleanup before reporting the hosted test complete.
- Keep cloud smoke entry points and the technical OAuth callback in Debug. Register the precise Debug callback in Supabase and keep it separate from the Google Web OAuth redirect URI. Verify the callback with a real code exchange before reporting browser OAuth as complete.
- For cloud smoke tests, use only the emulator's temporary FCM token and explicitly approved synthetic reports. Delete the token and restore test permissions afterward. Capture status codes and assertion results in evidence. Keep credentials, tokens, callback codes, and raw cloud command output out of logs and tracked files.
- Complete Crashlytics validation against the matching synthetic issue in Firebase, and keep the test process alive during the one-time upload. Scope temporary FCM sender credentials to `cloudmessaging.messages.create` and revoke them after the run.
- Keep setup instructions in `README.md`, the technical baseline in `RENTORA_TECHNICAL_FOUNDATION.md`, business contracts in `RENTORA_SYSTEM_DESIGN.md`, and agent rules in `AGENTS.md`. Update the owning document and link to it from related material.
