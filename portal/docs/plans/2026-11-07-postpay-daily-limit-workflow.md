---
intent: Enforce one daily postpay submission quota across both entry points and all customers.
success_criteria: Concurrent batches fit the platform limit and dispatch follows a committed admission.
risk_level: medium
auto_approve: true
branch: master
worktree: false
---

## Steps

- [x] **Step 1: Reproduce missing admission control**
action: Exercise the two MessageServiceImpl entry points in PostpayDailyLimitTest with a transactional database and an isolated sender.
loop: false
verify: mvn test -pl quicklaunch-web -am -Dtest=PostpayDailyLimitTest -DfailIfNoTests=false
gate: auto

- [x] **Step 2: Reserve daily capacity and persist the batch**
action: Add the platform DATE primary key migration under db and implement the conditional BIGINT update in PostpayDailyQuota. Cover zero, exact limit, rollover, concurrent connections and rollback.
loop: until quota tests pass
max_iterations: 3
verify: mvn test -pl quicklaunch-web -am -Dtest=PostpayDailyLimitTest -DfailIfNoTests=false
gate: auto

- [x] **Step 3: Wire the two submissions and verify dispatch**
action: Share validation and admission in MessageServiceImpl, keep content files out of the number-file scheduler and verify rollback of SSID 130 submissions and cleanup of refused uploads.
loop: until entry-point and transaction tests pass
max_iterations: 3
verify: mvn test -pl quicklaunch-web -am
gate: auto
