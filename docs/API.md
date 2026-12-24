# API

Status: **Approved on 24 December 2026.**

## Summary

- This lists every request the app can make to the server, and who may make it. It describes what will be built, not what exists today.
- The server decides every price and every allowed action. The app only asks.
- A stranger asking about someone else's job gets "not found".
- Payments are believed only after we check with M-Pesa ourselves.
- We start with a fresh database, so there is nothing to convert.

Job changes such as J9 are in [FLOWS.md](FLOWS.md). Requirement IDs are in [REQUIREMENTS.md](REQUIREMENTS.md).

## 1. General rules

- Base path `/api/v1`, JSON only. Database entities are never returned.
- **Money** is whole shillings. **Time** is UTC, for example `2026-12-29T07:00:00Z`.
- `Idempotency-Key` is required to create jobs, charges and payments. The same key and body gives the first answer again.
- Repeating a finished action returns 200 and the current job.
- `shownPrice` and `shownRefund` in a request are only compared with the server's value. They never set an amount.

| Status | Meaning |
|---|---|
| 400 | Invalid input. `fields` says which |
| 401 | Not logged in, or wrong login |
| 403 | Your job, but not your action |
| 404 | Does not exist, or is not yours. Both look the same |
| 409 | Not possible now. `code` says why, for example `PRICE_CHANGED`, `REFUND_CHANGED`, `PAYMENT_CHECKING`, `TOO_EARLY` |
| 422 | Same idempotency key, different body |
| 423 | Start code locked |
| 429 | Too many tries |
| 503 | M-Pesa did not take the request. No payment started |

```json
{"code": "REFUND_CHANGED", "message": "James has set off, so the refund changed."}
```

## 2. Endpoints

This is the full design. **Built so far:** everything about accounts, services, prices and provider applications, and for jobs the rows J1 to J34 except `book-again`, `events` and `review`. For money: payments, refunds, payouts, earnings, the nightly check, and everything an admin decides. The switch "SMS problems", evidence from an SMS link, and flags come in Group 8.

### Public

| Endpoint | Notes |
|---|---|
| `POST auth/register` `{fullName, phoneNumber, password, role, deviceId}` | Logs in at once. A number that already has an account gets 409. Limited per network |
| `POST auth/login` `{phoneNumber, password, deviceId}` | 200 with tokens, or 202 `{next, challengeId}` when a code is needed: `SMS_CODE`, `AUTHENTICATOR` or `SET_UP_AUTHENTICATOR` |
| `POST auth/login/code` `{challengeId, code}` | The second step |
| `POST auth/refresh`, `auth/logout` | Android sends `refreshToken`. The website sends `X-Client: web` and a cookie |
| `POST auth/password-reset` `{phoneNumber}`, `auth/password-reset/confirm` `{phoneNumber, code, newPassword, deviceId}` | The first always answers 202 with the same text |
| `GET services` | Visible services, sizes, questions, and the lowest and highest current price in the area. No provider details |
| `GET areas` | Names of the areas we serve, for a phone that gives no location |
| `GET support` | `{phone}`, our own number |
| `GET health` | Outside `/api/v1`, at `/actuator/health` |
| `POST hooks/mpesa/{kind}/{token}` | M-Pesa. Secret token needed. Kinds: `stk`, `transfer`, `transfer-timeout`, `transfer-check` |
| `POST links/{linkId}/opened` | Random ID, sent by the page once it is open. Evidence only, shows no job data |
| `POST hooks/sms/{token}` | SMS delivery reports, if available. Evidence only |

### Any logged-in user, about themselves

| Endpoint | Who |
|---|---|
| `POST me/phone/code`, `POST me/phone/verify` `{code}` | everyone, once |
| `GET me` (also `phoneVerified`, and `approved` for a provider), `PATCH me`, `POST me/devices` | everyone |
| `GET jobs` | own jobs |
| `GET me/application`, `POST me/application` `{services, referees}`, `POST me/application/files` (`kind` = ID_FRONT, ID_BACK or SELFIE, and `file`) | provider |
| `GET me/prices`, `PUT me/prices` | provider |
| `PUT me/availability` | provider |
| `PUT me/payout-number` `{phoneNumber, password, code}` | provider. Without `code`: 202, and an SMS code is sent. With it: 200, and payouts wait 24 hours |
| `POST me/payout-number/lost` as a form: `phoneNumber`, `password`, `idPhoto`, `selfie`, `code` | provider without the old number. Without `code`: 202, and a code goes to the new number. With it: 200, and an admin decides |
| `GET me/requests`, `GET me/earnings` | provider |
| `GET me/cases`, `POST me/cases/{id}/reply` | the person named in the case |

### Jobs

| Endpoint | Who | Change |
|---|---|---|
| `POST jobs` | client, verified phone | J1 |
| `POST jobs/{id}/book-again` | the client of a completed job | new J1 with the provider chosen |
| `GET jobs/{id}`, `jobs/{id}/events` | participants, admin | Records that the client opened the job |
| `PATCH jobs/{id}` | client, while REQUESTED and no provider is being asked | size, details, time |
| `GET jobs/{id}/providers?maxPrice&sort` | client | |
| `POST jobs/{id}/invitations` `{providerId, shownPrice}` | client | J2 |
| `DELETE jobs/{id}/invitations/current` | client | J4 |
| `POST jobs/{id}/questions` `{questionId}` | chosen provider | J3 |
| `POST jobs/{id}/questions/{qid}/answer` | client | J3 |
| `POST jobs/{id}/accept`, `decline` | chosen provider | J5, J4 |
| `POST jobs/{id}/payments` `{chargeId, phoneNumber}` | client | J6, J15, J18. No amount. 202: a prompt was sent. 200: there already is a payment, so nothing was sent. 503: M-Pesa did not take it |
| `GET jobs/{id}/payments` | client, admin | `{chargeId, dueKes, payBy, testMode, payments}`. The state of a payment is `SENDING`, `ENTER_PIN`, `CHECKING`, `REVIEW`, `PAID` or `FAILED` |
| `GET jobs/{id}/refunds` | client, admin | The state is `WAITING`, `SENT`, `DELAYED` or `DONE` |
| `GET jobs/{id}/contact` | participants after payment | each view recorded |
| `GET jobs/{id}/code` | client, until used | |
| `GET jobs/{id}/shopping-list`, `PUT jobs/{id}/shopping-list` | participants read; job's provider writes, from payment | |
| `PATCH jobs/{id}/shopping-list/{itemId}` | client ticks items | |
| `POST jobs/{id}/set-off` `{location}` | job's provider | J8, J34 |
| `POST jobs/{id}/arrive` `{code, location, withoutLocation}` | job's provider | J9, J22. Without a location the first answer is `LOCATION_MISSING` |
| `POST jobs/{id}/work-area-photos` (`file`) | job's provider | Only when there was no location at the door |
| `POST jobs/{id}/client-not-available` `{location}`, then `.../call-tapped`, `.../submit` | job's provider | J13, J24 |
| `POST jobs/{id}/client-not-available/answer` `{text}` | client | Only admins read it. After it, an admin can decide at once |
| `POST jobs/{id}/withdraw` | job's provider | J7, J10 |
| `POST jobs/{id}/no-show` | client | J10, J24 |
| `GET jobs/{id}/cancel-preview`, `POST jobs/{id}/cancel` `{shownRefund, providerAskedMe}` | client | J11, J12, J19, J23, J32 |
| `POST jobs/{id}/quote` `{labour, note}` | job's provider | J14 |
| `POST jobs/{id}/leave-without-quote` `{text}` | job's provider | admin case, J17 |
| `POST jobs/{id}/changes` as a form: `type` (`SIZE`, `HOURS` or `EXTRA_LABOUR`), `sizeId` or `hours` or `labour`, `reason`, `file` | job's provider; client only for a smaller size | J18. The server works out the amount |
| `POST jobs/{id}/changes/{cid}/approve` | the other side; only the client if there is something to pay | J15, J18. A quote is a change too. Opens the charge to pay, if there is one |
| `POST jobs/{id}/changes/{cid}/decline` `{reason, visitConfirmed}` | client; provider for a smaller size | J16, J18 |
| `POST jobs/{id}/changes/{cid}/withdraw` | whoever sent it | J18 |
| `POST jobs/{id}/return-visit` `{time}`, `return-visit/accept`, `return-visit/decline` | either proposes, the other answers | J20, J21 |
| `POST jobs/{id}/no-parts` | client | J23 |
| `POST jobs/{id}/finish` | job's provider. A photo (`file`) is optional | J25 |
| `POST jobs/{id}/more-work` | client, hourly | J26 |
| `POST jobs/{id}/report-request` | job's provider | unreasonable request, admin case |
| `POST jobs/{id}/confirm` | client | J27 |
| `POST jobs/{id}/problem` `{kind, reason}` | client | J30. `kind`: `NOT_FINISHED`, `BROKEN`, `CASH`, `UNSAFE` or `OTHER`. Only `OTHER` needs a reason. `UNSAFE` works for every booked job (`canSayUnsafe`), changes no status and is never shown to the provider |
| `POST jobs/{id}/evidence` as a form: `text` or `file` | client, job's provider | While `problem.evidenceUntil` has not passed. Up to 5 photos each. The provider also sees the client's (`problem.theirs`), except about safety. The provider's own go only to our team |
| `POST jobs/{id}/review` | client, completed | |
| `POST jobs/{id}/photos` (`file`), `DELETE jobs/{id}/photos/{photoId}` | client, while REQUESTED | Up to 5. Location data is removed. Later groups add photos of the visit |
| `GET jobs/{id}/photos/{photoId}` | client, asked or chosen provider, admin. Not the provider after a cancellation | The IDs are in `photos` of the job |

### Admin

Admin login needs a second factor. Every action needs a reason and is recorded.

| Endpoint | Purpose |
|---|---|
| `GET admin/queue` | Everything that waits for an admin, earliest deadline first: cases, approvals, unclear payments, refunds and payouts that did not arrive, differences, applications, lost payout numbers, and open jobs of suspended providers. Safety reports come first |
| `GET admin/cases`, `admin/cases/{id}` | Open cases, and everything about one |
| `POST admin/cases/{id}/contact-attempts` `{reached, note}` | Record a try to reach the client. Two are needed before a held payout is paid, or one that reached the client |
| `POST admin/cases/{id}/ask-evidence` | For a held payout: both sides get 24 hours. Needed before any refund |
| `POST admin/cases/{id}/decide` `{outcome, refundKes, newTime, reason}`. `newTime` only for rebooking. For a held payout or a problem `outcome` is `SETTLE`, with the refund from 0 to all of it | J12, J13, J17, J24, J29, J31 |
| `GET admin/approvals`, `POST admin/approvals/{id}/approve`, `refuse` `{reason}` | Second admin, never the same person. `runsAt` is empty when there are two or more admins: then it waits until someone answers |
| `GET admin/payout-numbers/{id}`, `/files/{ID or SELFIE}`, `POST .../approve` `{idChecked, reason}`, `.../refuse` `{reason}` | A provider who lost the old number |
| `POST admin/jobs/{id}/arrive`, `finish`, `problem`, `cancel` | J9, J22, J25, J30, J32, J33 |
| `POST admin/jobs/{id}/code/unlock` | Makes a new code |
| `POST admin/jobs/{id}/freeze`, `unfreeze` | While frozen: no automatic completion, payout or refund |
| `GET admin/jobs/{id}` | Full history |
| `GET admin/providers`, `providers/{id}`, `providers/{id}/files` | |
| `POST admin/providers/{id}/approve` `{idChecked, refereesCalled, reason}`, `reject`, `suspend`, `unsuspend` `{reason}` | Opening an ID photo is recorded too |
| `GET admin/services`, `POST`, `PATCH admin/services/{id}` | Type, sizes, questions, ranges, visible or hidden |
| `GET admin/areas`, `PUT admin/areas` | Served areas |
| `GET admin/settings`, `PATCH admin/settings` | Includes commission and the "SMS problems" switch |
| `GET admin/payments`, `payouts`, `refunds` | |
| `POST admin/payments/{id}/recheck`, `admin/payouts/{id}/recheck`, `admin/refunds/{id}/recheck` | Ask M-Pesa again about an unclear result |
| `POST admin/payments/{id}/mark-failed` | Only in REVIEW, after checking the M-Pesa statement |
| `POST admin/payouts/{id}/retry`, `admin/refunds/{id}/retry` `{reason, fixed}` | Only after a confirmed failure, and only when it can work: see `advice` in the lists. `fixed` says that our own M-Pesa account was repaired. Otherwise 409 `CANNOT_WORK_...` |

## 3. Who can do what on a job

One class, `JobAccess`, holds this table. Every job action goes through it, and a test fails the build if other code loads a job directly.

| Action | Client | Job's provider | Provider being asked | Admin | Anyone else |
|---|---|---|---|---|---|
| View job | yes | yes | request only | yes | 404 |
| Choose provider, pay, approve charges, confirm, review | yes | 403 | 403 | 403 | 404 |
| Accept, decline, ask a ready-made question | 403 | 403 | yes | 403 | 404 |
| View contact and exact address | after payment | after payment | 403 | yes | 404 |
| View start code | yes | 403 | 403 | 403 | 404 |
| Set off, quote, leave without quoting, send or withdraw changes, write shopping list, client not available, report request | 403 | yes | 403 | 403 | 404 |
| Suggest a smaller size | yes | yes | 403 | 403 | 404 |
| Answer a smaller size | if the provider suggested it | if the client suggested it | 403 | 403 | 404 |
| Arrive, finish | 403 | yes | 403 | with reason | 404 |
| Return visit date | yes | yes | 403 | 403 | 404 |
| Cancel | yes | 403 | 403 | with reason | 404 |
| Withdraw | 403 | yes | 403 | 403 | 404 |
| No-show, more work, no parts | yes | 403 | 403 | 403 | 404 |
| Report a problem | yes | 403 | 403 | with reason | 404 |
| View payments and refunds | yes | 403 | 403 | yes | 404 |
| Decide cases, retry money, freeze | 403 | 403 | 403 | yes | 404 |

A provider who declined, withdrew or was replaced counts as "anyone else", except for replying to a case that names them.

## 4. Database

New migrations from an empty database. The old V1 to V4 files are removed. (A-25)

| Table | What it holds, and what the database itself guarantees |
|---|---|
| `users`, `provider_applications`, `provider_files` | Accounts and checks. One account per phone number |
| `services`, `service_sizes`, `service_questions`, `areas` | What can be booked, where, and the price ranges |
| `provider_prices` | One price per provider and size, hour or call-out |
| `settings`, `setting_changes` | Admin numbers with safe limits, and their history |
| `jobs` | Status, booked time, and the saved price, rate and fees |
| `job_invitations` | Who was asked. **One waiting per job** |
| `job_questions` | Ready-made questions and answers |
| `visits` | One trip of a provider: when they set off and arrived, wrong codes and the version of the code. **Never the code itself. One open visit per job** |
| `location_checks` | Moment, distance, result, limit used. **Not where the person was** |
| `absence_reports` | "Client not available": when, the call, and the client's answer |
| `approvals` | Large admin decisions that wait for a second admin |
| `charges` | Fixed price, booked hours, call-out, labour, size change, extra hours, extra labour. **One open per job** |
| `payment_attempts` | Each M-Pesa prompt. **One unsettled per job, one applied per charge** |
| `payouts`, `payout_attempts`, `refunds`, `refund_attempts` | **One payout per job.** Each try has its own M-Pesa ID |
| `mpesa_inbox` | Every M-Pesa message as received |
| `ledger_tx`, `ledger_entries` | Every movement of money. **Sums to zero, cannot be edited** |
| `job_events`, `admin_actions` | Who did what, when and why. Append only |
| `client_evidence` | How we know the client was informed, for arrival and finish |
| `cases`, `case_evidence`, `contact_attempts` | Admin queue, deadlines, decisions |
| `contact_views`, `job_photos`, `shopping_items`, `reviews` | |
| `refresh_tokens`, `otp_challenges`, `devices` | Login and notifications. Tokens stored as hashes |
| `outbox`, `idempotency_keys` | Messages to send, and saved answers |

```sql
-- Two taps, or two people, can never have two live prompts for one job.
CREATE UNIQUE INDEX one_active_payment ON payment_attempts(job_id)
  WHERE status IN ('CREATED','PENDING','UNKNOWN','REVIEW');
```

Every change locks the job first, then its money rows. A second action sees the new status and is refused.

## 5. M-Pesa (sandbox only)

1. Lock the job, check the rules, save the attempt with a random secret token.
2. Send the STK Push outside the database transaction. Use a short job reference. Today's code sends 36 characters, and the documented maximum is 12.
3. Refused or not connected: FAILED, 503. Sent without an answer: UNKNOWN, 202. **Never an invented success.**
4. Save M-Pesa's message, answer 200, then check token, checkout ID and amount.
5. Ask M-Pesa with STK Query. Only that answer confirms the payment.
6. Payment, ledger and job change together, or not at all.

- STK Query gives no receipt number, so the app may show "Receipt pending".
- Payouts use B2C with our own ID, saved before sending. Full refunds use Reversal when we have a receipt, otherwise B2C. Part refunds use B2C.
- The nightly check (02:00) compares our records with each other, and asks M-Pesa once more about every payment, refund and payout of the last two days. What it cannot explain is listed in `GET admin/differences` until an admin closes it with a reason. Nothing is corrected by itself.

*These points come from a copy of Safaricom's documents. Check them in the official portal at the start of Construction.*

## 6. Interfaces and fakes

| Interface | Does | Real | Fake, tests only |
|---|---|---|---|
| `PaymentGateway` | request payment, check payment, pay out, reverse, check transaction | Daraja sandbox | paid, refused, timeout, late, duplicate, forged |
| `SmsSender` | send | Africa's Talking | records messages, can fail |

Every result is Accepted, Rejected or **Unknown**. An error never becomes a success. A licensed payment company could later replace Daraja behind the same interface. (A-15)

Keys come from environment variables. `.env.example` lists names without values.

**Evidence from SMS links:** a link counts as tapped only when the page itself has opened, because phones and messaging apps can load links by themselves to show a preview.

## 7. Security

| Topic | Rule |
|---|---|
| Rules | All account rules are in [SECURITY.md](SECURITY.md) |
| Sessions | 15-minute access token. Refresh token that changes on each use and lasts 30 days from the last use. Admins: 15 minutes without activity, 8 hours in total |
| Token storage | Android: secure storage. Website: a cookie that page scripts cannot read |
| CORS | Same domain in production, so none is needed. Otherwise an exact list, never "all" |
| SMS codes | 5 tries, 5 minutes, 3 per hour per number, and a daily limit for the whole system |
| Photos | Private, short-lived links, location data removed |
| Logs | No passwords, tokens, codes, ID details or full phone numbers |
