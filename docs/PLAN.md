# Plan

Status: **Approved on 24 December 2026.**

## Summary

- There are three phases: Inception (now), Construction and Operations. You approve the end of each one.
- Construction is split into 41 small tasks in 8 groups. Each names the requirements it serves.
- Tests are written first for payments, permissions and job status changes.
- GitHub runs every test on every push.
- Nothing is released before a security review, and no real money moves until the legal question is settled.

| Phase | Result | Status |
|---|---|---|
| 1. Inception | What we build and why | **Approved** |
| 2. Construction | Tested software on the M-Pesa sandbox | **In progress** |
| 3. Operations | A safe way to run it | Not started |

## Rules for every task

1. It names its requirements and stays small enough to review in one sitting.
2. For tasks marked **T**, the tests are written first and seen to fail before the code is written.
3. It is **done** only when its tests pass, it has been reviewed, and you can explain how it works. Each task ends with a short plain-language note and three questions for you.
4. Fakes replace M-Pesa and SMS in tests. No keys are committed.

## Phase 2: Construction

At the end of each group the app must still run. I stop and tell you what you can try, what is unfinished and what comes next. New ideas go in [LATER.md](LATER.md).

### Task 0: Everything runs as it is now

Commit the documents, start the backend, database and app, and fix only what stops them from starting, plus the test logins.

### Group 1: Safe foundation

| Task | What | Requirements |
|---|---|---|
| 1.1 | GitHub Actions running on every push (see below) | all |
| 1.2 | Test setup: real PostgreSQL in containers, fake clock, fake M-Pesa and SMS | SYS-05 |
| 1.3 | New database migrations from empty, development seed, README logins | SYS-07 |
| 1.4 | Secrets without defaults, sandbox only, one `render.yaml` | SYS-05 |
| 1.5 | One error format, ISO dates, no database entities in answers | ACC-02, SYS-03 |
| 1.6 | Flutter: remove `dart:io`, create `web/`, open in Chrome in CI | SYS-06 |

### Group 2: People and permissions

| Task | What | Requirements |
|---|---|---|
| 2.1 **T** | Sign-up, phone formats, SMS code once at the first booking or job, browsing without an account | ACC-01 |
| 2.2 **T** | Login, silent renewal for 30 days, password rules, suspicious logins, limits, reset, logout | ACC-02 |
| 2.3 **T** | `JobAccess` table: every role and action | SYS-01 |
| 2.4 | Provider application, admin approval and suspension | PROV-01, ADM-02 |
| 2.5 | Admin login with an authenticator app, short sessions, action records | ADM-01, ADM-05 |
| 2.6 | App: login and session screens, with the four bugs fixed | ACC-02 |

### Group 3: Services, prices and booking

Progress: finished on 24 December 2026.

| Task | What | Requirements |
|---|---|---|
| 3.1 | Services, sizes, questions, areas and settings with safe limits | PRICE-01, ADM-03 |
| 3.2 **T** | Provider prices within range, availability | PRICE-02, PROV-02 |
| 3.3 **T** | Job status rules: every status, action and role | SYS-02 |
| 3.4 **T** | Request, provider list and filter, choose, accept, saved prices | BOOK-01 to BOOK-03, PRICE-03 |
| 3.5 | Ready-made questions, blocked phone numbers | BOOK-04 |
| 3.6 | Client screens follow `docs/design/` (A-29). Design the provider and admin screens in the same style. **You approve them** | SYS-06 |
| 3.7 | App: booking and provider request screens | BOOK-01 to BOOK-04 |

### Group 4: Money in

Finished 24 December 2026.

| Task | What | Requirements |
|---|---|---|
| 4.1 **T** | Charges, ledger, money formula with every example | PAY-06, PAY-07 |
| 4.2 **T** | Send payment requests: one prompt, no invented success | PAY-01, PAY-04 |
| 4.3 **T** | M-Pesa messages and our own checks: forged, late, repeated, missing | PAY-03, PAY-04 |
| 4.4 **T** | Refunds with attempts and unknown results | PAY-05, PAY-06 |
| 4.5 **T** | Contact details after payment | BOOK-06 |
| 4.6 | App: payment screen with every state | PAY-02 |

### Group 5: The visit

Finished 24 December 2026. The admin's screens for cases and approvals come in Group 7.

| Task | What | Requirements |
|---|---|---|
| 5.1 **T** | "I'm on my way", start code, location checks | VISIT-01, VISIT-02 |
| 5.2 **T** | Cancelling, late fee, no-show, withdrawal | BOOK-05, VISIT-04 |
| 5.3 **T** | "Client not available" | VISIT-03 |
| 5.4 | Shopping list | VISIT-05 |
| 5.5 | App: visit screens for both sides, offline code | VISIT-01 to VISIT-05, SYS-03 |

### Group 6: The three job types

| Task | What | Requirements |
|---|---|---|
| 6.1 **T** | Changes: wrong size, extra hours, extra labour | FIXED-01, HOUR-01, QUOTE-03 |
| 6.2 **T** | Labour quote, balance, decline | QUOTE-01, QUOTE-02 |
| 6.3 **T** | Return visit | QUOTE-04 |
| 6.4 **T** | Finishing early | HOUR-02 |
| 6.5 | App: screens for each job type | FIXED-01, HOUR-01, HOUR-02, QUOTE-01 to QUOTE-04 |

### Group 7: Money out and problems

Progress: finished on 25 December 2026. The demo in [demo/](../demo/README.md) was added after it, at the owner's request.

| Task | What | Requirements |
|---|---|---|
| 7.1 **T** | Confirm, automatic payout and each reason to stop | DONE-01, DONE-02 |
| 7.2 **T** | Payouts with attempts, payout number changes, nightly check | PAY-06, PAY-07, ACC-03 |
| 7.3 **T** | Admin queue, held payouts, disputes, deadlines, second approval | DONE-03, DISP-01, ADM-01, ADM-05, ADM-06 |
| 7.4 | App: admin queue, earnings, problem report | DONE-03, PROV-03, ADM-01 |

### Group 8: Finish

| Task | What | Requirements |
|---|---|---|
| 8.1 | SMS and notifications, "SMS problems" switch, evidence of contact | SYS-04, DONE-04 |
| 8.2 | Flags, reviews, "Book again"; offline worker, slow 3G and small screen checks; one full sandbox job per type | ADM-04, REV-01, BOOK-07, SYS-03, SYS-06 |

**Construction ends when** every criterion in REQUIREMENTS.md has a passing test, one job of each type runs from request to payout on the sandbox, and you approve.

## GitHub Actions

Every push and pull request runs these at the same time. A pull request cannot be merged if one fails.

| Job | Checks |
|---|---|
| Backend | Build and all tests, with a real PostgreSQL |
| Migrations | An empty database reaches the current version |
| App | Analysis, unit, widget and screen picture tests |
| Android | The app builds |
| Website | It builds, opens in Chrome without errors, works offline, and stays under the size limit |
| Safety | Committed secrets, unsafe libraries, and no fakes in the finished server |

You need to switch on the rule that blocks merging, in GitHub's settings.

## Phase 3: Operations

Planned in detail after you approve Construction. These points are fixed now.

| Topic | Plan |
|---|---|
| Staging | A separate copy with its own database, domain and sandbox keys. No real customer data |
| Deployment | GitHub deploys to staging after tests pass on `main`. Going further needs your click. Production settings are switched on explicitly |
| Backups | Automatic and daily, kept 30 days (proposed). **A restore is tried before opening and then every month** |
| Monitoring | Alerts for errors, the server being down, unclear payments, failed payouts, ledger differences, timers that stopped, and cases near their deadline. No personal data in error reports |
| Rollback | Return to the previous version with one action. Database changes are made in two steps, so the older version still works. Practised on staging |
| Android release | A real app ID and signing key, backed up safely. |

### Security review before any release

A release is blocked until serious findings are fixed.

- Every line of [SECURITY.md](SECURITY.md)
- Permissions: every endpoint, as every role and as a stranger
- Money: forged messages, double payments, changed amounts, races
- Accounts: login limits, SMS code guessing, sessions, admin access
- Personal data: ID photos, locations, phone numbers, logs
- Secrets, libraries and server settings

## Before real customers and real money

1. The legal question is settled: a Kenyan lawyer's written opinion, or a licensed payment company holding the money. (A-15)
2. Starting prices are checked with providers (A-14), and licence rules for plumbing (A-26).
3. 6 cleaners and 4 plumbers are verified. (A-20)
4. Someone answers the support number and works the queue every day.
5. Terms and a privacy notice are published, and data protection registration is checked.
6. A small live pilot tests what the sandbox cannot: real PINs, delays, fees and payouts.
7. A second security review, after the live payment settings are in place.

## Risks to watch

| Risk | Sign | Response |
|---|---|---|
| Too much admin work | Cases past their deadline | Relax one stop rule, or add a person |
| Jobs move to cash | Declines, and cancellations after contact | Look into flags, improve reasons to stay |
| Clients leave the slow website | Many first visits never reach booking | Plain pages for quote and payment |
| Quotes are often declined | High decline rate everywhere | Show typical labour prices before booking |
| SMS outages | Many clients without evidence of contact | Use the switch, consider a second SMS company |
| M-Pesa differs from the sandbox | First live pilot | Small amounts, few users |
