# How Zeidi is built

For developers. It describes the code as it is today. What the product must do is in [REQUIREMENTS.md](REQUIREMENTS.md), and what is built next is in [PLAN.md](PLAN.md).

## The big picture

```mermaid
flowchart LR
    A[Android app] --> S
    W[Website] --> S
    S[Server: Spring Boot] --> D[(PostgreSQL + PostGIS)]
    S --> M[M-Pesa sandbox]
    S --> T[Africa's Talking: SMS]
```

- **One app, two shapes.** `tasker-frontend` is one Flutter project that becomes the Android app and the website.
- **One server.** `tasker-backend` holds every rule. The app only shows what the server allows, so changing the app never gives anyone more rights.
- **One database.** It also guards the rules that must never break, such as "one provider is asked at a time".
- Packages, folders and the database keep the older name `tasker`.

## The server

`tasker-backend/src/main/java/com/tasker/`

| Folder | What is in it |
|---|---|
| `account` | Sign-up, login, sessions, SMS codes, password rules, limits on wrong tries |
| `security` | Which addresses are open, and who is asking |
| `provider` | Provider applications and the admin's decision |
| `catalogue` | Services, sizes, areas, provider prices, and the numbers an admin can change |
| `job` | Booking: who may do what, and when |
| `payment` | Charges, M-Pesa requests, messages and checks, refunds, and the ledger. `DarajaGateway` is the only class that talks to Safaricom |
| `service` | Push messages |
| `dev` | Pretend SMS and pretend M-Pesa for your own computer. Left out of the finished server |
| `sms` | Sending SMS in the background |
| `admin` | A permanent record of what admins do |
| `exception` | One shape for every error answer |
| `dev` | Help for your own computer. Never part of the finished server |
| `config`, `controller`, `dto`, `model`, `repository` | Settings, and the older shared parts |

### How one booking step works

Example: a provider taps "Accept".

1. `JobController` receives the request. It holds no rules.
2. `JobAccess` loads the job, locks it, and works out this person's part in it. A stranger gets "not found", exactly as for a job that does not exist.
3. `JobRules` says if this part may take this step in this status. It is the table from [FLOWS.md](FLOWS.md) as code.
4. `Bookings` checks the rest, such as "is the hour over?", and saves the change.
5. `JobAccess.move` changes the status and writes the step in the job's history.
6. `JobMessages` sends the SMS, but only after everything is saved.
7. `JobViews` builds the answer and leaves out what this person may not see yet.

`JobDeadlines` runs every minute and handles requests whose time is up. After a restart it finds what was missed.

### Photos

`CleanPhoto` draws every photo again before it is saved. That removes the place where it was taken and anything hidden in the file. Photos are stored encrypted, and `JobPhotos` decides who may open them.

### Rules a test enforces

`ArchitectureTest` fails the build when:

- code outside `JobAccess` loads a job by its ID
- code reads the time from anywhere except our `Clock`, because tests must be able to move time
- a database object is sent to the app directly

`JobRulesTest` reads the table in FLOWS.md and fails when code and document differ. **Change the document first, then the code.**

### The database

Migrations are in `src/main/resources/db/migration`, and Flyway runs them at the start. Never change one that has been released. Add a new one.

| File | Adds |
|---|---|
| V1 | Accounts |
| V2 | Services |
| V3 | The first job, payment and review tables |
| V4 | Login: sessions, codes, limits |
| V5 | Provider applications and the admin record |
| V6 | Sizes, questions, areas, prices, settings |
| V7 | Booking: requests, answers, history |
| V8 | Photos on a request |
| V9 | Charges, the ledger, and M-Pesa's messages as received |
| V10 | Payment requests, refunds, and each try to send one |
| V11 | Who looked at a phone number or an exact place |
| V12 | Visits and location checks |
| V13 | Money for the provider, admin cases, and approvals by a second admin |
| V14 | "Client not available" |
| V15 | The shopping list |
| V16 | Labour quotes and changes during a job, the return visit, and finishing |
| V17 | Confirming, the 48 hours, and how we know that the client was told |
| V18 | Sending payouts, the payout number, freezing, and what the nightly check found |
| V19 | Problems, what both sides tell, tries to reach the client, and decisions |
| V20 | Quick choices for a problem, safety reports, reminders for the second admin, M-Pesa's codes, and lost payout numbers |

Some rules live in the database itself, so two people tapping at the same moment cannot break them: one open request per job, one open question per job, one price per size, and records that cannot be edited.

## The app

`tasker-frontend/lib/`

| Folder | What is in it |
|---|---|
| `app` | Pages and their addresses, colours, text styles |
| `core` | The connection to the server, the login session, photos, Kenyan time, money, the name and slogan (`config/brand.dart`) |
| `features` | One folder per subject: `auth`, `home`, `categories`, `jobs`, `payment`, `profile`, `provider` (applying, prices), `admin` |
| `shared` | Pieces used on many pages. `widgets/look.dart` holds the whole Zeidi look: page, buttons, fields, cards |

- **State** uses Riverpod. A list is loaded by a provider such as `myJobsProvider`, and `refreshJobs` loads it again after a change.
- **Login** renews itself in `auth_interceptor.dart`. If it cannot, the login page opens on top, so typed text is not lost.
- **Buttons follow the server.** A job arrives with `steps`, for example `["PAY", "CANCEL"]`. The app shows those and never guesses from the status.
- **Retries are safe.** A booking is sent with a key. Sending the same one again gives the first job back.
- **The look** follows [design/DESIGN.md](design/DESIGN.md). Build a page from `ZPage` and the other pieces in `look.dart`, so every page stays the same.

## How money is handled

1. **A payment is only real when M-Pesa says so to our own question.** Its messages only make us ask sooner (`Payments.message`, `PaymentChecks`).
2. **Requests to M-Pesa are saved before they are sent, and sent outside the database transaction.** After a crash the result counts as unclear, never as failed or done.
3. **An unclear result is never sent again.** Not a prompt, not a refund.
4. **Every movement is written in the ledger** in the same transaction as the change it belongs to. The database refuses one that does not add up, and refuses to change old ones.

## Tests

| Where | What |
|---|---|
| `tasker-backend/src/test` | The whole server on a real PostgreSQL in Docker, with a clock the test can move and no real M-Pesa or SMS |
| `tasker-frontend/test` | The whole app against `FakeServer`, which answers like the real one and can lose the signal |
| `scripts/check-*.sh` | The same checks GitHub runs on every push |

`People` in the server tests uses the server the way the app does. Start there when writing a new test. Settings for tests are in `application-test.yml` and hold only made-up values.

## How to add things

- **A new job step:** add the row to FLOWS.md, then to `JobStep` and `JobRules`, then a method in `Bookings` or a class like it. Add its address to `JobOwnershipTest`, which tries it as a stranger.
- **A number an admin can change:** add a row to `settings` in a new migration, and read it with `settings.get("...")`.
- **A new service:** use `POST /api/v1/admin/services`. It stays hidden until it has prices.
- **A new idea:** write it in [LATER.md](LATER.md).
