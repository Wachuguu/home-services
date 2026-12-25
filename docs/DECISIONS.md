# Decisions

Status: **Approved on 24 December 2026.**

## Summary

- **You decided** 29 things. They are A-01 to A-29 below, with the reasons and what we rejected.
- **I proposed** the smaller numbers and rules you did not discuss, and you accepted them for now. They are all in one table, "Proposed values", so you can change any of them in one place.
- **Technical choices** (B-01 to B-17) do not change your business rules.
- **Still open:** whether you may hold client money. Version 1 stays in the M-Pesa sandbox until that is settled.

If you only read one part, read the "Proposed values" table.

## Proposed values

Accepted for now (A-27). "Setting" means an admin can change it later without new code.

| Area | What | Proposed | Setting |
|---|---|---|---|
| Time | Provider answers a request | 60 minutes. A ready-made question restarts it once | yes |
| Time | Client pays after the provider accepts | 30 minutes | yes |
| Time | Booked time | One exact start time, for example 10:00, not a 2-hour window | no |
| Time | Client can report a no-show | From 30 minutes after the booked time | yes |
| Time | Provider can tap "Client not available" | From the booked time | no |
| Time | Client can answer a "Client not available" report | 24 hours, then an admin decides | yes |
| Time | Nobody arrived and nobody reported it | Admin queue 2 hours after the booked time. Full refund at 24 hours | yes |
| Time | Provider sends no quote after arriving | Admin queue after 2 hours | yes |
| Time | Client answers and pays a quote at the visit | 60 minutes. No answer ends the visit like a declined quote | yes |
| Time | Client pays for an approved change | 30 minutes, then the change expires | yes |
| Time | "I have more work" can be chosen | For 10 minutes after the provider taps "Finished". The provider waits that long | yes |
| Time | Work never marked finished | Admin queue after 24 hours | yes |
| Time | Admin decides a late fee, "Client not available" or missing-quote case | 24 hours after it is ready to decide | yes |
| Time | Unpaid request with no activity is cancelled | After 7 days | yes |
| Time | Admin is warned before a deadline | 4 hours before | yes |
| Time | Extra reminder when the 48 hours become 72 | At 64 hours | yes |
| Time | Client can rate the job | For 14 days | yes |
| Time | Finishing, or a payment time limit, waits for a payment still being checked | At most 3 minutes | no |
| Money | Who gets the late cancellation fee | The provider, all of it, no commission | yes |
| Money | Who pays M-Pesa charges | We do. The client pays exactly the price shown | no |
| Money | Rounding | Whole shillings. Commission and fees round down | no |
| Money | Commission limits | An admin can set 0% to 20%, for new jobs only | no |
| Money | Commission on an approved quote | 10% of the whole labour price, including the call-out fee already paid | no |
| Money | Lowest labour quote | Not below the call-out fee, because the fee is deducted | no |
| Money | Highest labour quote | KES 20,000 | yes |
| Money | Revised quotes | One, before the client's final answer | yes |
| Money | Paying a declined call-out fee | At once if the client confirms the visit when declining. Otherwise after 48 hours, with the same stops | yes |
| Money | Provider arrives but leaves without quoting | An admin decides. Normally a refund | no |
| Money | Large admin decisions | A refund or payout above KES 3,000 needs a second admin. With only one admin it waits 24 hours, with an SMS to the owner (A-31) | yes |
| Money | A second admin does not answer | Reminder after 12 hours, SMS to the owner after 24. It never happens by itself (A-31) | yes |
| Money | Payout after a provider changes their M-Pesa number | Held for 24 hours. An admin can set 12 to 48 (A-33) | yes |
| Checks | Location mismatch at the code or "Client not available" | More than 1 km from the job, after allowing for the phone's own accuracy | yes |
| Checks | Location mismatch at "I'm on my way" | More than 25 km from the job. The late fee then needs an admin | yes |
| Checks | Location refused | Treated as missing | no |
| Checks | High quote-decline rate | Half or more of the last 10 quotes, counted from 5 | yes |
| Checks | Unusually fast, fixed | Under a third of the expected time for that size | yes |
| Checks | Unusually fast, hourly | More than 25% of the booked time unused (your number, A-24) | yes |
| Checks | Unusually fast, quote | Under 20 minutes of labour, or under 5 minutes from arrival to quote | yes |
| Checks | Provider often finishes early | More than 25% unused in 3 of the last 10 hourly jobs | yes |
| Checks | Pair cancels after seeing contact details | Flagged every time | yes |
| Checks | Provider has many such cancellations | 3 of the last 10 bookings, counted from 5 | yes |
| Checks | Provider withdraws or does not come | 3 times in 30 days | yes |
| Checks | Extra reason to stop automatic payout | An admin started or finished the job, because the normal proof is missing | no |
| Checks | Safe limits for settings | From half to twice the starting value, except commission and prices | no |
| Checks | Failed logins | 5 in 15 minutes, then a wait | no |
| Checks | SMS codes | 5 tries, valid 5 minutes, 3 per hour | no |
| Checks | Wrong start codes | 5 tries, then an admin unlocks and a new code is made | yes |
| Prices | House cleaning sizes | Bedsitter, 1, 2 or 3 bedrooms. Larger homes use cleaning help | yes |
| Prices | Bedsitter | KES 1,000 to 2,500 (my guess) | yes |
| Prices | 1 bedroom | KES 1,500 to 4,200 | yes |
| Prices | 2 bedrooms | KES 3,000 to 6,500 | yes |
| Prices | 3 bedrooms | KES 5,000 to 8,000 | yes |
| Prices | Expected time, and suggested hours | Bedsitter 2, 1 bedroom 3, 2 bedrooms 4, 3 bedrooms 5 (my guess) | yes |
| Prices | Cleaning help, per hour | KES 250 to 600 (my guess) | yes |
| Prices | Longest hourly booking, including extra hours | 8 hours, on one day | yes |
| Prices | Plumbing call-out fee | KES 300 to 1,500 | yes |
| People, app | Support | You, 8:00 to 20:00, during the pilot | yes |
| People, app | Provider checks | ID and selfie, phone, M-Pesa name matching the ID, 2 referees called | yes |
| People, app | App language | English first. All text kept in translation files so Swahili can follow | no |
| People, app | Exact locations | Deleted after 90 days | yes |
| People, app | ID photos | Deleted 7 days after the decision | yes |
| People, app | Domain | Buy one before staging. SMS links and website login need it | no |
| People, app | "We do not insure damage" is shown before every payment | Yes | no |
| People, app | Database backups | Daily, kept 30 days | no |

All prices are **UNVERIFIED**. The cleaning prices and the upper call-out fee come from company adverts seen in search results. Check them all with providers before opening.

### How I read some of your rules

Tell me if any of these is wrong.

| Your rule | My reading |
|---|---|
| "Both can agree to one new date" (A-10) | The return date can be moved once, and must still be within the same 3 days |
| Return visit and "I'm on my way" | The provider taps it again and location is checked, but it does not create a late fee. Cancelling before the return refunds the labour, and the provider keeps the call-out fee |
| 30% of the job price (A-12) | For hourly jobs, the price of the hours booked |
| Report a problem | Possible until the job is completed. After the payout, the client contacts support |

## What you decided

These come from your brief and your answers.

### A-01 The 4-digit code proves arrival (24 December 2026)
**Decision:** on fixed, hourly and quote jobs, the client gives the code when the provider is at the door.
- Fixed and hourly: work starts right away.
- Quote: the provider has earned the call-out fee and can now quote. Labour starts only after the client approves the quote and pays the balance.

**Why:** a quote job needs proof of the visit before there is any labour to start. One meaning for all three types is easier to explain.
**Rejected:** a code that starts the paid labour (nothing proves the visit); two codes (stronger proof, but more steps and confusion at the door).

**Rules for the code**
- Location is checked only when the provider taps "I'm on my way" or enters the code, plus once for "Client not available" (A-02). There is no constant tracking.
- A location mismatch does not block the job. It flags it for review.
- On arrival the client gets an SMS: "James has arrived. If James is not with you, tap Report a problem." It always uses the provider's name, never "he" or "she".
- Clients are told to give the code only in person.

### A-02 Client absent, or refuses the code (24 December 2026)
**Decision:** the provider taps "Client not available". After a location check, a call attempt and a 15-minute wait, an admin can award the call-out fee or the late cancellation fee.
**Why:** the provider is protected from a wasted trip, but cannot award the fee to themselves.

### A-03 Call-out fee farming (24 December 2026)
**Decision:** track each provider's declined quotes and ask the client why they declined. A high decline rate goes to an admin. There is no automatic punishment.
**Why:** a provider could collect fees by quoting too high, or both could agree to "decline" and pay cash.

### A-04 "I'm on my way" (24 December 2026)
**Decision:** the button opens 90 minutes before the booked time and checks location.
**Why:** tapping it early would earn the late cancellation fee unfairly.

### A-05 Materials (24 December 2026)
**Decision:** the client buys materials outside the app. The provider sends the shopping list before the visit when possible. Clients are told to pay the shop directly, and warned that cash given for materials is not protected.
**Why:** cash for materials can hide cash for labour, and shopping during the visit wastes time.

### A-06 Hourly jobs (24 December 2026)
**Decision:** show a timer. Extra hours need the client's approval and payment before they start.
**Why:** slow work would otherwise earn more.

### A-07 Automatic payout (24 December 2026)
**Decision:** payout happens 48 hours after the work is finished if no problem is reported. It stops, and the job goes to an admin, if there is a location mismatch, an open problem, or a job finished unusually fast.
**Why:** a provider could get the code by phone, never come, and still be paid.

### A-08 Price filter on quote jobs (24 December 2026)
**Decision:** quote jobs show and filter by "Call-out fee", never "Price".
**Why:** the final price is not known yet.

### A-09 Numbers an admin can change (24 December 2026)
**Decision:** these are settings, not fixed in code: the 90-minute opening, the 15-minute wait, the 48-hour payout, the late cancellation fee (A-12), and the limits for a location mismatch, a high decline rate and an unusually fast job.
Starting values for the last three are in the "Proposed values" table.

### A-10 One return visit for parts (24 December 2026)
**Decision:** a quote job may have one return visit within 3 days. Fixed and hourly jobs may not.
- The approved labour money stays held until the job is finished.
- The return visit uses a new 4-digit code.
- Both can agree to one new date in the app.
- The 48 hours before automatic payout start only when the provider marks the job finished, never between visits.

| What goes wrong | Labour balance | Call-out fee |
|---|---|---|
| Provider does not return | Refunded to the client | An admin decides |
| Client does not get the parts in time | Refunded to the client | The provider keeps it |

**Why:** on a quote job nobody knows which parts are needed until the provider has inspected, and the client buys them.
**Rejected:** same day only (people would agree on cash instead); the provider adding parts to the quote (materials stay outside app payments).
**Cost:** more statuses and reminders, and money held for up to 3 days longer.

### A-11 No commission on a declined call-out fee (24 December 2026)
**Decision:** when the client declines the quote, the provider keeps the whole call-out fee.
**Why:** it pays for the trip, not for labour.
**Cost:** we pay the M-Pesa and SMS charges on each declined visit, about KES 16 by our estimate (UNVERIFIED). Declining a quote and then paying cash avoids commission, so the decline tracking in A-03 matters.

### A-12 Late cancellation fee (24 December 2026)
**Decision:** when the client cancels after the provider has set off:
- Fixed and hourly: KES 300 or 30% of the job price, whichever is lower.
- Quote: the call-out fee.

An admin can change these numbers.
**Examples:** a job of KES 800 costs KES 240 to cancel; a job of KES 2,000 costs KES 300.
**Why:** it pays for a wasted trip without being harsh on small jobs. On quote jobs, cancelling at the door cannot be cheaper than declining the quote.

### A-13 Job sizes are set per service (24 December 2026)
**Decision:** each service has its own sizes. Bedrooms suit house cleaning; lawns and TV mounting need their own.
**Why:** one list of sizes cannot describe different kinds of work.

### A-14 Starting prices are UNVERIFIED (24 December 2026)
**Decision:** every starting price and price range is marked UNVERIFIED until the owner has checked it with providers.
**Why:** our figures come from company adverts seen in search results.

### A-15 Who holds the money (24 December 2026, legal question still open)
**Decision for now:** M-Pesa sandbox only, until the legal question is settled.

| Option | For | Against |
|---|---|---|
| We hold it in our own paybill | Lowest fees, full control | May need a Central Bank licence. Highest legal risk |
| **A licensed payment company holds it** | The licensed company carries the regulated part | Higher fees. We must confirm in writing that it can hold money until the job is finished, refund part of it, and pay providers |

**How we keep both open:** all payments go through one interface, so the company behind it can change without changing the job rules.
**Needed before real money:** a Kenyan lawyer's written opinion, whichever option is chosen.

### A-16 When the job is bigger than booked (24 December 2026)
**Decision:** one approved change at a time, paid in the app before the extra work starts.
- **Fixed:** within 15 minutes of arriving, the provider taps "Size is different" and adds a photo. The server charges the difference using that provider's own listed prices. The client can pay it, keep to the size already paid for, or cancel for the late cancellation fee (A-12).
- **Quote:** the provider sends an extra labour quote with a reason and a photo. If the client declines, only the original work is done and paid for.
- **Hourly:** extra hours follow A-06.
- **Limit:** extra labour on a quote job cannot total more than 50% of the original labour quote.
- **Smaller than booked (fixed):** the difference is refunded once both agree on the lower size.

An admin can change the 15 minutes and the 50%, and can see which providers often add extras.
**Why:** without this, the provider works for free, walks away or asks for cash.
**Rejected:** correcting sizes on fixed jobs only (a quote job that grows would go to cash); a new booking for extra work (slow, and a second call-out fee on quote jobs).
**Cost:** more M-Pesa requests for the client. A provider could quote low and then add extras, which the limit, the photo and the client's approval reduce.

### A-17 Payouts held for review (24 December 2026)
**Decision:** automatic payout also stops when evidence is missing. The job itself carries on, and if the client taps Confirm the provider is paid normally. These stops are added to those in A-07:
1. Location is missing when the code is entered.
2. There is no evidence the client was informed of the arrival and the finish. Evidence is any one of: the client opened the job in the app, tapped the SMS link, or a confirmed delivery report if one is available. Evidence is needed after the arrival **and** after the finish.
3. The provider is still new (A-18).

**Reduce held jobs first**
- Location missing: ask the provider to turn it on and try again. If it still fails, they can add a photo of the work area, with no people in it, as evidence for the admin.
- No evidence the client was informed: resend the SMS once, and send an app notification too.
- Silent client: remind them at 24 hours and again at 40 hours.

**Every held payout must end**
- The provider sees "Payment under review" and the expected decision time.
- The admin has 24 hours to decide after the 48 hours end.
- The admin tries to reach the client twice. If the client cannot be reached and nothing suspicious is found, the provider is paid.
- If something is suspicious, both sides have 24 hours to send evidence, then the admin has 48 hours to decide. The case must end in one of: pay the provider, refund the client, or split the money. The reason is recorded.
- The admin is alerted before a deadline passes.
- **A held job is never paid automatically,** even when a deadline is missed.

**Why:** a provider could avoid the A-07 stops by turning location off, relying on an SMS that never arrives, or using a new account with a faked location.
**Rejected:** stopping only for missing location; keeping only the A-07 stops.

**SMS problems switch:** an admin can turn it on during an outage. While it is on, the system uses app notifications and extends the 48 hours to 72, also for jobs already waiting. When it is turned off, jobs that were extended keep their 72 hours.

**We do not depend on SMS delivery reports.** They count as evidence only if they turn out to be available.
- We could not confirm how Africa's Talking reports delivery (UNVERIFIED, checked 24 December 2026), because their developer pages refused automated reading.
- Their [status page](https://status.africastalking.com/incidents/sgp2jj1z1rr9) shows bulk SMS to Safaricom numbers was degraded from about 6 July until the incident was closed on 27 August 2026.

**Cost:** more calls for the admin, mostly at launch. Honest providers with weak GPS sometimes wait longer.

### A-18 New providers (24 December 2026)
**Decision**
- A provider's ID and phone number must be verified before their first job.
- Their first 3 jobs must be confirmed by the client or approved by an admin, and must come from 3 different clients. Until then they count as new.

**Why:** it stops a new account from being paid with the help of one friend.

All numbers in A-17 and A-18 can be changed by an admin.

### A-19 Services at launch (24 December 2026)
**Decision:** open with three services. The pricing type is set per service, not per category.

| Service | Type | Priced by |
|---|---|---|
| House cleaning | Fixed | Home size |
| Cleaning help | Hourly | Hours booked |
| Plumbing | Quote | Call-out fee, then labour |

- All other services are hidden. An admin can switch them on later, in this order: lawn care, TV mounting, electrical.
- **Before electrical opens:** check which licence electricians need in Kenya and make it part of verification. Our note that it is an EPRA licence is UNVERIFIED.
- Near-duplicate categories are merged: Cleaning with Deep Cleaning, and Electrical with Electrical Repairs.

**Why:** three services cover all three pricing types with fewer providers to find.
**Rejected:** five services (up to 25 providers needed); all 14 (many searches would show nobody).

### A-20 Launch area and providers (24 December 2026)
**Decision:** open in Ongata Rongai only. An admin can change the area. The target before opening is 6 verified cleaners and 4 verified plumbers.
**Why:** enough providers in one place is worth more than a few spread across the city.

### A-21 Contact details unlock after payment (24 December 2026)
**Decision:** the client and provider see each other's phone number, the exact address and the directions note only after the client has paid. On quote jobs that means after the call-out fee.

**Before payment**
- The provider sees the area, approximate distance, description and photos. The client sees the provider's name, photo, rating and price.
- Each service has a few required questions in place of chat. For plumbing: what is leaking, is the water turned off, which floor, photos.
- The provider can choose from ready-made questions, such as "Please add a clearer photo". There is no free typing.
- Phone numbers typed into descriptions or notes are blocked. Users are warned not to include phone numbers or addresses in photos.

**After payment**
- Contact closes at once if the job is cancelled, and 7 days after it is completed. An admin can change the 7 days.
- Contact stays open during a return visit or an open problem, even past the 7 days.

**Loophole: pay, get the number, cancel, then pay cash**
- Client and provider pairs that cancel after contact is shown are flagged.
- Providers with an unusually high cancellation rate after contact are flagged.
- Flags go to an admin. There is no automatic punishment.

**Why:** two people who can call each other can agree on cash, but the provider needs a way to find the house.
**Rejected:** unlocking when the provider accepts (they could take the job for cash before we are paid); masked calls (extra cost and another outside service).
**Cost:** the client pays before they can speak to the provider. We cannot stop them swapping numbers during the visit.

### A-22 Reasons to stay in the app (24 December 2026)
**Decision**
- A "Book again" button for the same provider. It opens a new request with that provider already chosen, and the normal steps follow.
- The app states clearly that refunds, problem reports and ratings only cover jobs paid for in the app.

**Why:** paying outside the app cannot be fully prevented, so staying has to be worth it.

### A-23 Clients verify their phone (24 December 2026)
**Decision:** every client's phone number is verified by SMS code before their first booking.
**Why:** safety for providers, and it makes repeat fake accounts harder.

### A-24 Hourly jobs that finish early (24 December 2026)
**Decision:** the client pays for the hours booked. When the provider taps "Finished" with more than 30 minutes left, the client sees, for example, "Mary finished 1 hour early. You booked 4 hours." and chooses:
- **"I'm happy, pay for 4 hours"**
- **"I have more work for the remaining time"**. The job stays open until the booked time ends. It must be the same type of work, and the provider can report unreasonable requests.
- **"Report a problem"**

**Rules**
- If the client does not answer and more than 25% of the booked time is unused, automatic payout stops and the job goes to an admin.
- An admin decides refunds for unused time, based on the time actually worked.
- Providers who often finish much earlier than booked are flagged.
- The app suggests hours based on home size and tasks.
- The minimum booking is 2 hours.

All these numbers can be changed by an admin.
**Why:** automatic refunds would reward slow work. Never refunding would let a provider leave early on full pay.
**Rejected:** automatic refund of unused hours; no refunds at all.
**Cost:** some clients will feel they paid for time they did not use. The message before payment must be clear.

### A-25 Fresh database (24 December 2026)
**Decision:** there are no real users or payments, only test data. Start with a fresh database and new migrations. No code is written to move old data.
**Why:** it is simpler, and old payment rows could not be trusted.
**Effect:** the old migration files are replaced. Every existing development or Render database must be recreated.

### A-26 Plumbing stays hidden for now (24 December 2026)
**Decision:** plumbing is built and tested, but hidden from clients until its licence rules are checked. This changes A-19, which opened with it.
**Effect:** the first services clients can see are house cleaning and cleaning help. The quote flow is tested with plumbing switched on in tests only.

### A-27 Proposed values accepted (24 December 2026)
**Decision:** the "Proposed values" are accepted for now. Values marked "Setting" can be changed later by an admin.

### A-28 Strong but mostly invisible security (24 December 2026)
**Decision:** the rules in [SECURITY.md](SECURITY.md). In short: browsing needs no account, clients verify their phone once at the first booking, logins last 30 days of activity, extra checks appear only when risk is high, and admin accounts stay strict.
**Rule for the future:** every security step a person can see must name the attack it stops, or it is removed. Checks on the server are never removed to make things easier.
**Why:** steps without a reason make people leave, and do not make them safer.

### A-29 The app is called Zeidi (24 December 2026)
**Decision:** the name is Zeidi and the slogan is "Get more done." Both live in one file, `tasker-frontend/lib/core/config/brand.dart`. Packages, folders and the database keep their old names.
**Look:** the logo files and screens in `docs/design/` are the reference for every client screen: colours, wording and the Nielsen heuristics shown there. They replace the earlier design canvas where the two differ. If a screen shows a different business rule, the rule in these documents wins and the difference is raised with the owner.
**Final logo:** a sharp Z called "the strike", on the main colour #0B3B3C. A Z with a plus sign is the old one.
**Reference:** [design/DESIGN.md](design/DESIGN.md) wins for look and wording. The business rules in these documents win for behaviour. The sample line "Achieng is on her way" becomes "Achieng is on the way", because messages never say "he" or "she" (SYS-04).

### A-30 "I felt unsafe" is private (25 December 2026)
**Decision:** the client can choose "I felt unsafe" for any booked job, also after it ended. 999 and 112 stand at the top.
- Only our team sees it. The provider is never told, sees no difference in the app and gets no reason. No SMS goes to the client, because someone may be looking at that phone.
- All admins get an SMS at once, without details. The report is first in the queue.
- The payment waits. After 48 hours the provider sees the same "Payment check" as for any other check.
- The report is decided first. The client's photos and words about it are never shown to the provider.
**For every other problem** the provider sees the client's words and photos, so that the provider can answer. The app says this before the client adds anything. The provider's own words and photos go only to our team.

### A-31 A second admin must really agree (25 December 2026)
**Decision:** when there are two or more admins, a large decision never happens by silence. The other admins are reminded, then the owner is told. The name of the admin who asked is shown. With one admin, the 24-hour wait stays, because nobody else could agree.
**Replaces:** "or waits 24 hours" for teams with a second admin.

### A-32 Photos are always optional (25 December 2026)
**Decision:** a missing photo never blocks "I'm finished" or a payment. This replaces "finished, with a photo". A changed size and extra labour still need one, because the client pays more on the strength of it.

### A-33 A payout number that is lost (25 December 2026)
**Decision:** changing the payout number normally needs the password and a code sent to the old number. Someone who no longer has that number sends a photo of the ID and a selfie instead, and the code goes to the new number. An admin compares the ID with the selfie and with the name of the account.
- No payout is sent before an admin has approved it, and then 24 hours pass, not 72.
- The photos are deleted 7 days after the decision.

### A-34 Short screens (25 December 2026)
**Decision:** each client and provider screen shows one question or fact, one main button and one second button, in at most 25 words. The amount, the deadline and the way to report a problem always stay. Everything else is behind "See details" or "Why?". The provider never sees an accusation or the real reason for a check, except that the first 3 payments of a new provider are checked.
- The client is not told that the payment is automatic when it will be checked first.

### A-35 Sending money again (25 December 2026)
**Decision:** when M-Pesa refuses a payout or refund, the admin sees what the code means in plain words and what to do. "Send again" is offered only when it can work. Code 2001 means that M-Pesa refused our own user name or password, so sending again is refused until an admin says that this is repaired. The meanings come from Safaricom's pages "Business To Customer" and "Reversal", read on 25 December 2026.

### A-36 The support number (25 December 2026)
**Decision:** 0700 000 000 is a placeholder. The server refuses to start outside development until the real number is set.

### A-37 A demo for friends (25 December 2026)

The demo is another build of the same code, on its own address. The real server does not contain it and refuses to start in demo mode. Every visitor gets a new made-up account without a password. Pretend people play the other side through the same rules as real ones. Payments and SMS are pretend, photos are replaced by a drawing, admin pages and real sign-up are closed, and everything is thrown away daily by deleting the whole database. Details: [demo/README.md](../demo/README.md).

## Technical decisions

| ID | Decision | Rejected | Why |
|---|---|---|---|
| B-01 | Job, charge, payment, payout and refund each have their own status | One status for everything | Payments fail and arrive late while the job stays where it is |
| B-02 | One set of job statuses for all three pricing types | A separate flow per type | Less code and fewer mistakes. Quote jobs add two statuses |
| B-03 | Price, commission rate and fees are copied onto the job when the client chooses a provider | Reading today's price | Later changes never touch an agreed job |
| B-04 | Only our own check with M-Pesa confirms a payment | Trusting the callback or its IP address | Only M-Pesa itself knows if the money arrived |
| B-05 | Late or double payments are recorded and refunded | Refusing them | The client's money has already moved |
| B-06 | An unclear payout or refund is never sent again until M-Pesa says it failed | Automatic retry | It could pay twice |
| B-07 | The job row is locked for every change, and the database enforces the key rules | Checks in code only | The database still protects us if the code has a mistake |
| B-08 | A money ledger that cannot be edited | One balance number | Every shilling can be explained |
| B-09 | One access check for every job action. Strangers get 404 | A check in each endpoint | With one place to check, no action is forgotten |
| B-10 | Fake M-Pesa and SMS exist only in test code | A setting that switches them on | A wrong setting cannot enable what is not there |
| B-11 | Queues and timers live in PostgreSQL | Redis or a message broker | Nothing new to pay for or run |
| B-12 | The start code is calculated from a server key | Storing it, or a hash of it | The client can reopen it. 10,000 hashes are easy to guess |
| B-13 | Log in with phone and password. SMS codes only for the first booking or job, suspicious logins, reset and payout changes | An SMS code at every login | Cost, and SMS outages |
| B-14 | Website and API share one domain | Two domains | No cross-origin access needed in production. Whether Render can route `/api` this way is UNVERIFIED |
| B-15 | No map inside the app. "Directions" opens the phone's map app | A map on each screen | Maps use data and may cost money. **Cost:** job locations are less exact |
| B-16 | We write our own offline worker for the website, and it never stores API answers | Flutter's built-in one | The one in our test build only removes itself |
| B-17 | Payments, approvals and codes are never saved to send later | Sending them when signal returns | A payment must not happen hours later by surprise |

### Speed of the website

We timed today's app in Chrome with a slowed connection and processor. This is a simulation, not a real phone.

| | Download | First screen, slow 3G (400 kbit/s) |
|---|---|---|
| Today's app, first visit | 2.4 MB | **55 seconds** |
| An empty Flutter app, first visit | 2.1 MB | 48 seconds |
| Today's app, next visit | 0 | 2 seconds |

Most of the wait is Flutter itself. You asked to keep one Flutter codebase, so a small plain page appears first while the rest loads. If many people leave before it finishes, build plain pages for the quote and payment steps only.

## Facts we could not confirm

- Whether holding client money needs a Central Bank licence, and whether a licensed company can hold it until the job is finished.
- M-Pesa charges, SMS prices and tax on commission. Our figures come mostly from third-party pages.
- How M-Pesa behaves outside the sandbox. Safaricom's rules were read through a copy, not the official portal.
- How Africa's Talking reports SMS delivery.
- Which licence electricians need, and whether plumbers need one.
- Every starting price.
- Speed on real low-cost phones.
