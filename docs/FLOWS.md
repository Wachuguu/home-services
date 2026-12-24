# Flows

Status: **Approved on 24 December 2026.**

## Summary

- Every job follows the same path: request, accept, pay, arrive, work, confirm, pay out. Fixed, hourly and quote jobs differ mainly in what is paid first and what happens after arrival.
- Paying only **books** the job. The 4-digit code given at the door **starts** it.
- Money is held until the client confirms, or 48 hours pass with nothing suspicious.
- Every path ends. A job with a problem goes to an admin, with a deadline.
- We never trust an M-Pesa message by itself. We always ask M-Pesa.

This file is the reference for status rules. If another document disagrees, this one wins. Decisions such as A-10 are in [DECISIONS.md](DECISIONS.md), and requirements such as `PAY-03` are in [REQUIREMENTS.md](REQUIREMENTS.md).

## 1. All job statuses

```mermaid
stateDiagram-v2
    [*] --> REQUESTED
    REQUESTED --> ACCEPTED: provider accepts
    ACCEPTED --> REQUESTED: not paid, or provider withdraws
    ACCEPTED --> BOOKED: first payment confirmed
    BOOKED --> ON_THE_WAY: I'm on my way
    BOOKED --> REQUESTED: no-show or withdrawal
    ON_THE_WAY --> REQUESTED: no-show or withdrawal
    ON_THE_WAY --> IN_PROGRESS: code, fixed and hourly
    ON_THE_WAY --> INSPECTING: code, quote only
    INSPECTING --> IN_PROGRESS: quote approved and paid
    INSPECTING --> AWAITING_CONFIRMATION: quote declined
    IN_PROGRESS --> RETURN_DUE: parts needed, quote only
    RETURN_DUE --> IN_PROGRESS: new code
    IN_PROGRESS --> AWAITING_CONFIRMATION: finished
    AWAITING_CONFIRMATION --> IN_PROGRESS: more work, hourly only
    AWAITING_CONFIRMATION --> COMPLETED: confirmed
    COMPLETED --> [*]
```

`CANCELLED` and `DISPUTED` are left out to keep the picture readable. They are in the table below and in sections 7 and 8.

| Status | Plain meaning |
|---|---|
| REQUESTED | The client is choosing, or waiting for a provider's answer |
| ACCEPTED | The provider said yes. The client has 30 minutes to pay |
| BOOKED | Paid. Contact details and the start code are visible |
| ON_THE_WAY | The provider has set off. Cancelling now has a fee |
| INSPECTING | Quote jobs: the provider has arrived and is preparing the price |
| IN_PROGRESS | Work is being done |
| RETURN_DUE | Quote jobs: labour is paid, waiting for the return visit |
| AWAITING_CONFIRMATION | The provider says it is finished. The 48 hours are running |
| DISPUTED | A problem was reported. No money moves |
| COMPLETED | Finished. The provider is paid |
| CANCELLED | Ended without the work. Money returned under the rules |

### Every allowed change

Anything not listed is refused and changes nothing. **In flight** means a payment sent to M-Pesa whose result is not known yet. Except for a dispute, no change happens while a payment is in flight. Finishing, closing a change, and the time limits in J7 and J16 wait at most 3 minutes for it. Money that arrives later is refunded in full.

| ID | From | To | Who | Rules and effects |
|---|---|---|---|---|
| J1 | none | REQUESTED | client with a verified phone | Service, answers to its questions, place, future time |
| J2 | REQUESTED | same | client chooses a provider | One at a time. Price, commission rate and fees are saved. Refused once the booked time has passed: the client picks a new time first |
| J3 | REQUESTED | same | chosen provider asks a ready-made question; client answers | Restarts the 60 minutes once |
| J4 | REQUESTED | same | provider declines, client withdraws, or 60 minutes pass | Client chooses again, nothing retyped |
| J5 | REQUESTED | ACCEPTED | chosen provider | Only while the request is waiting and the booked time has not passed |
| J6 | ACCEPTED | BOOKED | system | First payment confirmed. Contact, address and code unlock |
| J7 | ACCEPTED | REQUESTED | provider withdraws, or 30 minutes unpaid | |
| J8 | BOOKED | ON_THE_WAY | job's provider | From 90 minutes before. Location checked. Client told |
| J9 | BOOKED, ON_THE_WAY | IN_PROGRESS, or INSPECTING for quote jobs | job's provider with the code; or admin with a reason | Location checked. Arrival message to the client. Closes any open "Client not available" report |
| J10 | BOOKED, ON_THE_WAY | REQUESTED | provider withdraws; or client reports a no-show from 30 minutes after the booked time | Full refund. Client picks a new time. If a "Client not available" report is open, an admin decides |
| J11 | BOOKED | CANCELLED | client | Full refund |
| J12 | ON_THE_WAY | CANCELLED | client | Late cancellation fee. An admin decides if the location check failed, the booked time has passed, or the client says the provider asked them to cancel. The job is CANCELLED at once, and only the money waits for the admin |
| J13 | ON_THE_WAY | CANCELLED, or BOOKED at a new time | admin, after "Client not available" | Award the fee, refund in full, or rebook |
| J14 | INSPECTING | same | provider sends a quote, or revises it once | Within the allowed range, never below the call-out fee |
| J15 | INSPECTING | IN_PROGRESS | system | Quote approved and the rest paid, or nothing more is due |
| J16 | INSPECTING | COMPLETED, or AWAITING_CONFIRMATION | client declines, or 60 minutes without payment | Visit only. COMPLETED if the client confirms the visit while declining. Otherwise 48 hours start |
| J17 | INSPECTING | COMPLETED or CANCELLED | admin | Provider left without quoting, or sent no quote in 2 hours |
| J18 | IN_PROGRESS | same | provider sends a change; client approves and pays, or declines | One at a time. See section 5 |
| J19 | IN_PROGRESS | CANCELLED | client, answering a "Size is different" change | Late cancellation fee |
| J20 | IN_PROGRESS | RETURN_DUE | provider proposes a time, client agrees | Quote jobs only, once, within 3 days of paying for the labour. New code |
| J21 | RETURN_DUE | same | both agree to a new date | Once, inside the same 3 days |
| J34 | RETURN_DUE | same | job's provider taps "I'm on my way" | From 90 minutes before the return time. Location checked. Client told. No late fee |
| J22 | RETURN_DUE | IN_PROGRESS | job's provider with the new code; or admin with a reason | Location checked. Arrival message |
| J23 | RETURN_DUE | COMPLETED | client has no parts, or cancels | Visit only. Labour refunded, provider keeps the call-out fee |
| J24 | RETURN_DUE | AWAITING_CONFIRMATION | client reports the provider did not return; provider reports "Client not available"; or 3 days pass | Visit only. Labour refunded. Goes straight to an admin for the call-out fee |
| J25 | IN_PROGRESS | AWAITING_CONFIRMATION | job's provider; or admin with a reason | Unpaid changes close. 48 hours start |
| J26 | AWAITING_CONFIRMATION | IN_PROGRESS | client, "I have more work" | Hourly jobs, within 10 minutes of "Finished" and before the booked time ends |
| J27 | AWAITING_CONFIRMATION | COMPLETED | client | Provider is paid |
| J28 | AWAITING_CONFIRMATION | COMPLETED | system at 48 hours | Only if nothing stops it (section 6) |
| J29 | AWAITING_CONFIRMATION | COMPLETED or CANCELLED | admin | Held jobs only. Pay, refund or split, with a reason |
| J30 | INSPECTING, IN_PROGRESS, RETURN_DUE, AWAITING_CONFIRMATION | DISPUTED | client; or admin with a reason | Timers stop. Unpaid changes close at once |
| J31 | DISPUTED | COMPLETED or CANCELLED | admin | Pay, refund or split, with a reason |
| J32 | REQUESTED, ACCEPTED | CANCELLED | client; admin; system after 7 days without activity | Nothing was paid |
| J33 | BOOKED, ON_THE_WAY | CANCELLED | admin; or system 24 hours after the booked time with no open report | Full refund |

A full refund ends in CANCELLED. If the provider keeps anything for work or a visit, the job ends in COMPLETED. A late cancellation always ends in CANCELLED.

Work never marked finished enters the admin queue after 24 hours.

## 2. Fixed price: house cleaning

```mermaid
sequenceDiagram
    actor C as Client
    participant S as Server
    actor P as Provider
    C->>S: House cleaning, 1 bedroom, Tue 10:00
    S-->>C: Providers: price, rating, distance
    C->>S: Choose Mary, KES 2,500
    S->>P: New request, area only
    P->>S: Accept
    C->>S: Pay KES 2,500 by M-Pesa
    S-->>C: Paid. Code, phone number
    S-->>P: Paid. Address, phone number
    P->>S: I'm on my way, location checked
    P->>S: Enters the code at the door, location checked
    S-->>C: Mary has arrived. If Mary is not with you, tap Report a problem
    Note over C,P: Work starts
    P->>S: Finished
    C->>S: Confirm
    S-->>P: KES 2,250 sent
```

The provider can tap "Size is different" within 15 minutes of arriving (section 5).

## 3. Hourly: cleaning help

```mermaid
flowchart TD
    A[Client books 4 hours. App suggests hours from home size] --> B[Provider accepts, client pays 4 x 400 = KES 1,600]
    B --> C[Code at the door: timer starts]
    C --> D{More time needed?}
    D -- yes --> E[Provider asks for extra hours]
    E --> F{Client approves and pays in 30 min?}
    F -- yes --> G[Timer end moves later]
    F -- no --> H[Work stops at the booked time]
    D -- no --> I[Provider taps Finished]
    G --> I
    H --> I
    I --> J{More than 30 min left?}
    J -- no --> K[Client confirms, or 48 hours start]
    J -- yes --> L[Mary finished 1 hour early. You booked 4 hours]
    L -- I'm happy --> M[Paid for 4 hours]
    L -- I have more work --> N[Job stays open until the booked time ends]
    N --> I
    L -- Report a problem --> O[Admin decides on time actually worked]
    L -- no answer --> P{More than 25% unused?}
    P -- yes --> Q[Held for admin]
    P -- no --> K
```

## 4. Quote: plumbing

```mermaid
flowchart TD
    A[Client describes the leak, answers questions, adds photos] --> B[Provider accepts]
    B --> C[Client pays the call-out fee, KES 500]
    C --> D[Code at the door: fee is earned, inspection starts]
    D --> E[Provider sends labour quote, KES 3,000, and shopping list]
    E --> F{Client's answer}
    F -- declines, says why --> G[Provider keeps KES 500, no commission]
    F -- no answer in 60 min --> G
    F -- approves --> H[Client pays the rest, KES 2,500. Money is held]
    H --> I{Parts at hand?}
    I -- yes --> J[Work]
    I -- no --> K[Both agree a return time within 3 days]
    K --> L[New 4-digit code at the door]
    L --> J
    J --> M[Finished. 48 hours start now]
    M --> N[Client confirms: provider gets KES 2,700]
```

### The return visit

```mermaid
flowchart TD
    A[RETURN_DUE: labour money held] --> B{What happens?}
    B -- provider returns --> C[New code, work continues]
    B -- client has no parts, or cancels --> D[Labour refunded. Provider keeps the call-out fee]
    B -- provider does not return --> E[Labour refunded. Admin decides on the call-out fee]
    B -- new date needed --> F{Already moved once?}
    F -- no, both agree --> A
    F -- yes --> G[No second change]
    G --> B
    B -- 3 days pass --> E
```

If the client is not there for the return visit, the provider uses "Client not available". An admin then decides on the call-out fee, and the labour is refunded.

## 5. Changes during the job

One change at a time, paid before the extra work starts.

```mermaid
stateDiagram-v2
    [*] --> OPEN: provider sends the change
    OPEN --> APPROVED: client approves
    OPEN --> DECLINED: client declines
    OPEN --> WITHDRAWN: provider withdraws
    APPROVED --> PAID: payment confirmed, or nothing to pay
    APPROVED --> DECLINED: client changes their mind
    OPEN --> EXPIRED: 30 min, finished, or dispute
    APPROVED --> EXPIRED: 30 min unpaid, finished, or dispute
    PAID --> [*]
    DECLINED --> [*]
    WITHDRAWN --> [*]
    EXPIRED --> [*]
```

| Type of job | Change | Price set by | If the client says no |
|---|---|---|---|
| Fixed | Size is bigger. Within 15 minutes, with a photo | Server: provider's own price for the right size, minus what was paid | Only the paid size is cleaned, or the client cancels with the late fee |
| Fixed | Size is smaller. Either side suggests it, both agree | Server: the difference is refunded | Price stays |
| Hourly | Extra hours | Server: same hourly price | Work stops at the booked time |
| Quote | Extra labour, with a reason and photo. All extras together at most 50% of the first labour quote | Provider | Only the original work is done and paid |

Money that arrives for a closed change is always refunded in full.

## 6. Finishing, 48 hours and held payouts

```mermaid
flowchart TD
    A[Provider marks the job finished] --> B[Message to the client. Reminders at 24 h and 40 h]
    B --> C{Client answers?}
    C -- confirms --> P[Provider is paid]
    C -- reports a problem --> D[DISPUTED, section 8]
    C -- silent for 48 h --> E{Any reason to stop?}
    E -- no --> P
    E -- yes --> F[Held. Provider sees: Payment under review, and the expected time]
    F --> G[Admin has 24 h. Tries the client twice]
    G -- client reached, all fine --> P
    G -- not reached, nothing suspicious --> P
    G -- suspicious --> H[Both sides have 24 h for evidence, then admin has 48 h]
    H --> I[Pay, refund or split. Reason recorded]
```

**Reasons to stop automatic payout**

| Reason | Detail |
|---|---|
| Location mismatch or missing at the code | First visit or return visit |
| Open problem | Any open report or admin case on the job |
| Unusually fast | Limits in DECISIONS.md. For hourly jobs, more than 25% unused |
| No evidence the client was informed | Needed after the arrival **and** after the finish. Any one is enough: opened the job in the app, tapped the SMS link, or a confirmed delivery report |
| New provider | Until 3 jobs from 3 different clients are confirmed by the client or approved by an admin |
| Admin started or finished the job | Because the normal proof is missing |

A held job is **never** paid automatically, even when a deadline is missed. While the admin's "SMS problems" switch is on, the 48 hours become 72, also for jobs already waiting. They keep the 72 hours after it is turned off.

## 7. Cancelling, no-shows and refunds

```mermaid
flowchart TD
    A[Client or provider cannot go on] --> B{Which status?}
    B -- before payment --> C[Cancelled. Nothing to refund]
    B -- BOOKED --> D[Client cancels: full refund]
    B -- ON_THE_WAY --> E[Client cancels: late fee to provider, rest refunded]
    B -- BOOKED or ON_THE_WAY --> F[Provider withdraws or does not come: full refund]
    F --> G[Client can choose another provider and time]
    B -- provider is at the door, no client --> H[Client not available]
    H --> I[Location check, SMS, call attempt, 15 min wait]
    I --> J[Client has 24 h to answer]
    J --> K{Admin decides}
    K -- award --> L[Call-out fee or late fee to provider, rest refunded]
    K -- do not award --> M[Full refund]
    K -- both agree --> N[New time]
```

- The cancel screen shows the exact fee and refund. If the provider set off in the meantime, the server refuses and shows the new amounts first.
- The app can show that the provider tapped "Call client". It cannot prove that a call took place.

### Refund and payout status

```mermaid
stateDiagram-v2
    [*] --> READY
    READY --> SENT
    SENT --> DONE: M-Pesa confirms
    SENT --> FAILED: M-Pesa says failed
    SENT --> UNKNOWN: no clear answer
    UNKNOWN --> DONE
    UNKNOWN --> FAILED
    FAILED --> READY: admin retries, new attempt
    DONE --> [*]
```

UNKNOWN is never sent again, by any method, until M-Pesa says it failed. Refunds go only to the phone that paid, newest payment first.

## 8. Problems and disputes

```mermaid
flowchart TD
    A[Client taps There is a problem] --> S[Our number is always one tap away]
    A -- I felt unsafe --> U[999 and 112 first. Only our team knows. The payment waits, the job's status does not change]
    U --> V[An admin calls, then decides. The provider hears only the amount]
    A --> B{Has the provider arrived?}
    B -- no --> C[Offer: no-show, cancel or call support]
    B -- code was entered but nobody is there --> D
    B -- yes --> D[DISPUTED. Payout paused]
    D --> E[Both sides have 24 h to send evidence]
    E --> F[Admin has 48 h to decide]
    F --> G[Pay the provider]
    F --> H[Refund the client]
    F --> I[Split the money]
    G --> R[Reason recorded and sent to both]
    H --> R
    I --> R
```

The admin enters only the refund. The server calculates the rest (section 10).

The provider sees what the client wrote and the photos, and can reply. The reply goes only to our team. A safety report is invisible to the provider (A-30).

## 9. How a payment is trusted

```mermaid
flowchart TD
    A[M-Pesa message arrives] --> B{Secret token in the address known?}
    B -- no --> X[404, nothing changes]
    B -- yes --> D[Save it, answer 200]
    D --> E{Checkout ID matches, and the amount if it says paid?}
    E -- no --> R[REVIEW, admin queue]
    E -- yes --> F[We ask M-Pesa: STK Query]
    T[No message: ask at 30 s, 60 s, 2 min, then every 10 min for 24 h] --> F
    F -- not clear yet --> T
    F -- failed --> G[FAILED. Client may try again]
    F -- paid --> H{Does the job still need this payment?}
    H -- yes --> I[Apply it. The job moves on]
    H -- no --> J[Record it and refund it in full]
```

| Payment status | What the client sees |
|---|---|
| CREATED | "Sending" |
| PENDING | "Enter your PIN on your phone" |
| UNKNOWN, or no result after 60 seconds | "We are checking. Do not pay again" |
| SUCCEEDED | Receipt, or "Receipt pending" |
| FAILED | The reason and "Try again" |
| REVIEW | "Our team is checking", with the support number |

- **No checkout ID:** if our request got no answer, there is nothing to ask about, so we wait for M-Pesa's message. After 24 hours it goes to REVIEW. An admin may mark it FAILED only after checking the M-Pesa statement.
- **Wrong amount:** recorded and refunded, never used for the job.
- **Late success:** a payment marked FAILED can still become SUCCEEDED, because the money really moved.

## 10. Money

One rule covers every ending:

> **Kept** = paid - refund. **Commission** = kept x rate, rounded down. **Provider gets** = kept - commission.

The rate is the one saved on the job. It is **0** for a late cancellation fee, and on quote jobs when the amount kept is not more than the call-out fee.

| Example | Paid | Refund | Commission | Provider |
|---|---|---|---|---|
| Fixed, 1 bedroom | 2,500 | 0 | 250 | 2,250 |
| Fixed, corrected to 2 bedrooms at 4,000 | 2,500 + 1,500 | 0 | 400 | 3,600 |
| Fixed, corrected down from 4,000 to 2,500 | 4,000 | 1,500 | 250 | 2,250 |
| Hourly, 4 hours at 400 | 1,600 | 0 | 160 | 1,440 |
| Hourly, plus 1 extra hour | 1,600 + 400 | 0 | 200 | 1,800 |
| Quote, fee 500, labour 3,000 | 500 + 2,500 | 0 | 300 | 2,700 |
| Quote, plus extra labour 1,000 | 500 + 2,500 + 1,000 | 0 | 400 | 3,600 |
| Quote declined | 500 | 0 | 0 | 500 |
| Labour refunded, call-out fee kept | 500 + 2,500 | 2,500 | 0 | 500 |
| Late cancel, fixed 2,500 | 2,500 | 2,200 | 0 | 300 |
| Late cancel, fixed 800 | 800 | 560 | 0 | 240 |
| Late cancel, quote | 500 | 0 | 0 | 500 |
| No-show | 2,500 | 2,500 | 0 | 0 |
| Split, quote 3,000, refund 1,000 | 3,000 | 1,000 | 200 | 1,800 |

## 11. Who sees contact details

| | Before payment | Paid, until the end | After completion | After cancellation |
|---|---|---|---|---|
| Area, approximate distance, description, photos | provider being asked | yes | yes | no |
| Phone numbers, exact address, directions note | no | both sides | 7 days | no |
| Start code | no | client only, until used | no | no |

Contact stays open during a return visit or an open problem, even past the 7 days. A provider who withdraws or is replaced loses access at once.
