---
intent: Add email one-time-code verification to administrator login and issue JWT only after successful verification.
success_criteria: Password login creates a short-lived challenge without returning a JWT; a single valid email code completes login; invalid, expired, replayed, or rate-limited challenges cannot authenticate; app/index.html completes the two-step flow.
risk_level: high
branch: master
worktree: false
dirty_worktree: allow
---

## Steps

- [x] **Step 1: Add server-side login challenge lifecycle**
action: Add the tables in db/2026-11-10-admin-email-login-mfa.sql. In quicklaunch-service/src/main/java/com/liugh/service/impl/AdminInfoServiceImpl.java, quicklaunch-service/src/main/java/com/liugh/service/impl/AdminLoginMfaService.java, quicklaunch-service/src/main/java/com/liugh/service/impl/MailServiceImpl.java, and quicklaunch-web/src/main/java/com/liugh/config/TransactionalConfig.java, keep the current administrator password and approval checks, create a cryptographically random short-lived code and challenge ID, store only an HMAC-SHA256 code digest plus bound administrator ID and attempt state in MySQL, send the code through a synchronous login-specific mail method without holding a database transaction, and ensure the first login response never contains a JWT. Read the pepper from admin.login.mfa.pepper or ADMIN_LOGIN_MFA_PEPPER and fail closed if it is missing or shorter than 32 characters. Use conditional atomic SQL updates for one-time consumption, attempt limits, and send-rate limits; clean expired challenge rows every hour.
loop: until source review confirms no login token is issued before code verification and challenge consumption cannot be replayed
max_iterations: 3
verify: rg -n 'JWTUtil\.sign|checkAccountAndPasswd|sendLoginVerificationMail' quicklaunch-service/src/main/java/com/liugh/service/impl/AdminInfoServiceImpl.java quicklaunch-service/src/main/java/com/liugh/service/impl/MailServiceImpl.java
gate: human

- [x] **Step 2: Expose challenge verification endpoint**
action: In quicklaunch-web/src/main/java/com/liugh/controller/AdminController.java, keep POST /admin/login as the password step returning only challenge ID and masked email, add POST administrator login verification and resend endpoints, and issue the existing JWT and administrator response only after server-side verification succeeds.
loop: until both endpoint paths and their response shapes match the approved two-step design
max_iterations: 3
verify: rg -n 'admin/login|checkAccountAndPasswd|verifyAdminLogin|JWTUtil\.sign' quicklaunch-web/src/main/java/com/liugh/controller/AdminController.java quicklaunch-service/src/main/java/com/liugh/service/impl/AdminInfoServiceImpl.java
gate: human

- [x] **Step 3: Update the administrator login page**
action: In app/index.html, implement password and email-code stages, show only the masked server-returned email, provide verify/resend/back controls with client-side countdown, avoid localStorage writes until the verification endpoint returns the JWT, and preserve the existing registration, forgot-password, and successful desktop redirect behavior.
loop: until markup and handlers support both stages and write the token only after code verification
max_iterations: 3
verify: rg -n 'challenge|verification|localStorage\.setItem\(.token|/admin/login' app/index.html
gate: human

- [ ] **Step 4: Compile and review authentication boundaries**
action: Build the affected Maven modules with tests skipped, run the HOTL document linter on the design and workflow, inspect the final diff for untouched unrelated changes, confirm no other administrator JWT issuance route bypasses the new verification flow, and present the security-sensitive diff for human review.
loop: until compilation and document lint succeed and the authentication boundary review has no unresolved bypass
max_iterations: 3
verify:
  - type: shell
    command: mvn -pl quicklaunch-web -am '-Dmaven.test.skip=true' package
  - type: shell
    command: '& ''D:\Program Files\Git\bin\bash.exe'' ''C:/Users/dream/.codex/plugins/cache/codex-marketplace-global/hotl/2.17.0/scripts/document-lint.sh'' docs/designs/2026-11-10-admin-email-login-mfa-design.md'
  - type: shell
    command: '& ''D:\Program Files\Git\bin\bash.exe'' ''C:/Users/dream/.codex/plugins/cache/codex-marketplace-global/hotl/2.17.0/scripts/document-lint.sh'' docs/plans/2026-11-10-admin-email-login-mfa-workflow.md'
  - type: human-review
    prompt: Review the changed authentication code and confirm JWT issuance is possible only after one-time email verification.
gate: human
