# Requirements, version 1

Status: **Approved on 24 December 2026.**

## Summary

- Version 1 is a home services app for Ongata Rongai with three services: house cleaning (fixed price), cleaning help (hourly) and plumbing (quote). Plumbing is built but hidden until its licence rules are checked.
- Clients compare providers by price, rating and distance, pay by M-Pesa inside the app, and give a 4-digit code when the provider arrives.
- Providers set their own prices, choose their jobs and are paid after the client confirms or after 48 hours.
- An admin checks providers, decides problems and can change the numbers.
- It runs on the M-Pesa **sandbox** only, so no real money moves.

**How to read this:** each story has criteria that either pass or fail, and each criterion becomes at least one test. **Refused** means an error and no change to any job, charge or payment. Numbers are starting values from [DECISIONS.md](DECISIONS.md). Status rules such as J9 are in [FLOWS.md](FLOWS.md).

## Accounts

**ACC-01** As a new user, I want to join easily with one verified phone number, so that both sides know the other is real. (A-18, A-23, A-28)
- Services, sizes and the range of current prices can be seen without an account. No provider's name or phone number is in that answer.
- A client enters an SMS code once, at the first booking, and never again for later bookings.
- `0712...`, `+254712...` and `254712...` count as one number. A second sign-up with it creates no account.
- A client cannot book, and a provider cannot take a job, until the SMS code is entered.
- An expired code, or any code after 5 wrong tries, is refused.
- Sign-up cannot create an admin.

**ACC-02** As a user, I want safe login that stays out of my way, so that nobody else uses my account. (A-28, SECURITY.md)
- A user who is active at least once every 30 days is never asked to log in again. After 30 days without activity they are.
- Renewing the login is silent. If it fails during a booking, what was typed is kept and the user continues after logging in.
- A login with the right password asks for an SMS code only when SECURITY.md calls it suspicious.
- A password under 10 characters or on the common list is refused. Any other is accepted, without symbol rules, and it can be pasted.
- No extra code is asked when paying.
- A wrong password and an unknown account give the same answer, never a 500.
- After 5 failed logins in 15 minutes the next is refused, even with the right password, and the message offers a password reset.
- After logout or suspension the old session is refused, and the app goes to the login screen.
- Opening the app without signal keeps the user logged in.
- A slow connection at start does not send a logged-in user to the login screen.
- No answer from any endpoint contains a password hash.

**ACC-03** As a provider, I want my payout number protected, so that nobody can redirect my earnings.
- Changing it needs the password and an SMS code, and tells the old number.
- No payout is sent for 24 hours after a change.
- Without the old number, an ID photo and a selfie are needed, and an admin decides. No payout is sent before that. (A-33)

## Services and prices

**PRICE-01** As an admin, I want to control services, sizes and price ranges, so that prices stay realistic.
- Each service has one pricing type: fixed, hourly or quote. Each fixed service has its own list of sizes. (A-13, A-19)
- At launch only house cleaning and cleaning help are visible. Plumbing stays hidden until its licence rules are checked. (A-26)
- A hidden service cannot be booked, even by direct request.
- An area outside the served list is refused with a clear message.
- Narrowing a range hides provider prices outside it from search. Jobs already agreed keep their price.

**PRICE-02** As a provider, I want to set my own prices, so that I decide what my work is worth.
- A price outside the admin's range is refused, and the range is shown.
- A provider with no price for a service or size is not listed for it.

**PRICE-03** As a participant, I want the agreed price fixed, so that nobody changes it later.
- Price, commission rate and fees are saved on the job when the client chooses a provider.
- Changing the provider's price or the commission afterwards does not change that job.
- If the price changed after the list was loaded, the client sees the new price and must choose again.

## Booking

**BOOK-01** As a client, I want to describe the job, so that the provider knows what to expect.
- Service, place, landmark and a future start time are required, plus the service's own questions. For plumbing: what is leaking, is the water off, which floor, photos. (A-21)
- For cleaning help, the app suggests hours from home size and tasks. Fewer than 2 or more than 8 hours is refused. (A-24)
- If location is refused or fails, the client types the estate and landmark. A place is never invented.
- A double tap or a retry creates one job.

**BOOK-02** As a client, I want to compare providers, so that I can choose one that suits me.
- Each entry shows photo, verified badge, price, rating, number of reviews and approximate distance.
- Fixed shows the price for the chosen size. Hourly shows price x hours. Quote shows "Call-out fee", never "Price". (A-08)
- The maximum filter uses that same number, and on quote jobs is labelled "Maximum call-out fee".
- Only verified, available providers with a price in range appear.
- No phone number or exact distance appears.
- An empty list says so. It never shows sample providers.

**BOOK-03** As a provider, I want to accept or decline, so that nobody books me without my consent.
- The client cannot pay before the provider accepts.
- Only the chosen provider can answer. After 60 minutes or a withdrawal, accepting is refused.
- After a decline or silence, the client chooses again without retyping.
- If the client does not pay within 30 minutes, the provider is released.

**BOOK-04** As a provider, I want to ask for missing details, so that I can prepare without a chat. (A-21)
- The provider picks from ready-made questions. Free text is refused.
- A phone number typed into a description or note is refused, including with spaces, dots or dashes.
- Adding a photo shows a warning not to include phone numbers or addresses.

**BOOK-05** As a client, I want to cancel under clear rules, so that I know the cost first.
- Before the provider sets off, any payment is refunded in full.
- After that, the fee is KES 300 or 30% of the job price, whichever is lower. On quote jobs it is the call-out fee. (A-12)
- The exact fee and refund are shown first. If the amounts changed, the server refuses and shows the new ones.
- Example: a KES 800 job refunds 560, and a KES 2,500 job refunds 2,200.
- After the code is entered, cancelling is refused, except after "Size is different".

**BOOK-06** As the owner, I want contact details hidden until payment, so that fewer jobs move to cash. (A-21)
- Before payment, no answer to either side contains the other's phone number, and none to a provider contains the exact address or directions.
- After payment both sides see phone, exact address and directions.
- Contact closes at once after cancellation, and 7 days after completion. It stays open during a return visit or an open problem.
- Each view is recorded.

**BOOK-07** As a client, I want to book the same provider again, so that I stay in the app. (A-22)
- "Book again" opens a new request with that provider chosen. The provider must still accept, and the client must still pay.
- The booking and payment screens say that refunds, problem reports and ratings only cover jobs paid for in the app.
- "We do not insure damage" is shown before every payment.

## Providers

**PROV-01** As a provider, I want to apply, so that I can receive jobs.
- ID, selfie, services, prices and 2 referees are required.
- A provider who is not approved is never listed, and cannot be chosen by direct request.
- Only admins can open ID photos, and each view is recorded.
- The provider sees pending, approved or rejected with the reason.

**PROV-02** As a provider, I want to choose when I am available, so that I only get work I can do.
- When switched off, the provider is not listed, also after reopening the app. Booked jobs do not change.

**PROV-03** As a provider, I want to see my earnings, so that I can trust the platform.
- Each job shows what was paid, refund, commission and payout, with the M-Pesa receipt once sent.
- "Payment under review" shows the expected decision time.
- A new provider sees 0, not sample numbers.

## The visit

**VISIT-01** As a client, I want to know when the provider sets off, so that I am ready. (A-04)
- "I'm on my way" is refused earlier than 90 minutes before the booked or return time, and before payment.
- It checks location once and tells the client.

**VISIT-02** As a client, I want my code to prove arrival, so that nobody is paid for a visit that did not happen. (A-01)
- The code appears only after payment, to the client only. It also opens offline.
- No answer to a provider or an admin contains it.
- The right code from the job's provider starts fixed and hourly work, or the inspection on quote jobs.
- Paying alone never starts a job.
- After 5 wrong tries even the right code is refused, until an admin unlocks it.
- Location is checked. A mismatch never blocks the job, and is recorded for review.
- If location is missing, the provider is asked to turn it on and try again. If it still fails, they can add a photo of the work area. (A-17)
- The client is told "[Name] has arrived. If [Name] is not with you, tap Report a problem."

**VISIT-03** As a provider, I want help when the client is not there, so that my trip is not wasted. (A-02)
- "Client not available" is refused before the booked or return time and before "I'm on my way".
- It checks location, texts the client and starts a 15-minute wait. Sending the report earlier, or without tapping "Call client", is refused.
- Entering the right code closes the report.
- Only an admin can award the fee. The provider's screen promises nothing.

**VISIT-04** As a client, I want my money back if the provider does not come, so that I risk nothing.
- From 30 minutes after the booked time without arrival, the client can report a no-show and is refunded in full.
- A provider who withdraws after payment causes a full refund.
- If nobody arrives or reports anything, the client is refunded in full after 24 hours.

**VISIT-05** As a client, I want a shopping list, so that I buy the right parts myself. (A-05)
- The provider can send items and quantities from payment onwards. It shows no total and creates no charge.
- It always says: "Pay the shop directly. Cash you give the provider for materials is not protected."

## Fixed, hourly and quote work

**FIXED-01** As a participant, I want a wrong size corrected fairly, so that the price matches the work. (A-16)
- "Size is different" is refused more than 15 minutes after arrival, or without a photo.
- The server charges the difference using the provider's own price. A price in the request has no effect.
- The client can pay, keep the paid size, or cancel with the late fee.
- A smaller size is refunded only after both agree.

**HOUR-01** As a client, I want to see the time I paid for, so that I am not charged for slow work. (A-06)
- The timer starts at the server's arrival time and shows the paid end time.
- Extra hours have no effect until the client approves and pays. Then the end time moves.

**HOUR-02** As a client, I want a say when work ends early, so that I get what I paid for. (A-24)
- With more than 30 minutes left, "Finished" shows the client the time left and three choices: happy, more work, or report a problem.
- "More work" keeps the job open until the booked time ends, and is refused more than 10 minutes after "Finished".
- The provider can report an unreasonable request, which goes to an admin.
- With no answer and more than 25% unused, automatic payout stops. At exactly 25% it does not.
- Only an admin can refund unused time.

**QUOTE-01** As a client, I want a price before work starts, so that I control the cost.
- Only after arrival can the provider send a labour quote. One revision is allowed.
- A quote below the call-out fee or above the maximum is refused.
- The screen shows labour, the fee already paid and the amount to pay now. Example: 3,000 - 500 = 2,500.
- Work starts only after the client approves and the payment is confirmed. If nothing more is due, no payment request is sent.

**QUOTE-02** As a client, I want to decline a quote, so that I am not forced to accept.
- The screen says that the provider keeps the call-out fee, before the client declines and before the fee is paid.
- A reason is required. "Provider asked for cash" goes to an admin at once.
- The provider keeps the whole fee, with no commission. (A-11)
- A high decline rate creates one admin case and no automatic punishment. (A-03)

**QUOTE-03** As a participant, I want extra labour agreed first, so that there is no argument. (A-16)
- It needs a reason and a photo. All extras together cannot pass 50% of the first labour quote.
- Only one change is open at a time. After 30 minutes unpaid it expires.
- If declined or expired, the original work and price do not change.

**QUOTE-04** As a client, I want one return visit, so that there is time to buy parts. (A-10)
- Only on quote jobs, once, within 3 days of paying for the labour. A second is refused.
- The date can be moved once, and only if both agree.
- The return needs a new code. The old one never works.
- The labour money stays held, and the 48 hours do not start between visits.
- If the provider does not return, the labour is refunded and an admin decides on the call-out fee.
- If the client has no parts in time, the labour is refunded and the provider keeps the call-out fee.

## Finishing and payout

**DONE-01** As a client, I want to confirm the work, so that the provider is paid when I am satisfied.
- Only the job's provider can mark it finished. A photo is optional. (A-32)
- When the client confirms, exactly one payout is created.
- Until then the client can report a problem.

**DONE-02** As a provider, I want to be paid even if the client is silent, so that I do not lose my earnings. (A-07, A-17)
- Reminders go out at 24 and 40 hours. After 48 hours the job completes if nothing stops it.
- Each stop reason in FLOWS.md section 6 has its own test, at and just past its limit.
- A new provider's jobs never complete automatically, until 3 jobs from 3 different clients are confirmed or approved. (A-18)
- A problem reported one second before the deadline stops the payout.

**DONE-03** As a provider, I want held payments decided, so that they do not disappear. (A-17)
- The provider sees "Payment under review" and the expected time.
- The admin has 24 hours. The case cannot be closed as "client not reached" with fewer than 2 recorded attempts.
- A suspicious case gives both sides 24 hours for evidence, then the admin 48 hours.
- It ends in pay, refund or split, with a recorded reason.
- The admin is warned 4 hours before each deadline. A missed deadline never pays automatically.

**DONE-04** As an admin, I want an "SMS problems" switch, so that an outage does not harm anyone. (A-17)
- While on, waiting jobs have 72 hours instead of 48, and app notifications are used.
- Turning it off does not shorten jobs that were extended.
- If there is no evidence that the client was informed, the SMS is resent once.

## Payments

**PAY-01** As a client, I want to pay the exact amount, so that I am never overcharged.
- The server sets every amount. An amount in the request has no effect.
- Only the job's client can pay, and only for an open charge.
- Ten payment requests at the same moment send one M-Pesa prompt.

**PAY-02** As a client, I want clear payment states, so that I do not pay twice.
- If the payment request fails, "Check your phone" is never shown.
- After 60 seconds without a result: "We are checking. Do not pay again."
- "Try again" appears only after the server confirms failure.
- Closing and reopening the app shows the same state.

**PAY-03** As the owner, I want forged M-Pesa messages rejected, so that nobody gets free work.
- A message with an unknown token gets 404 and changes nothing.
- A message claiming success changes nothing until our own check with M-Pesa agrees.
- A different amount or checkout ID never confirms a payment. It goes to an admin.
- One M-Pesa receipt cannot confirm two payments.

**PAY-04** As a client, I want late and repeated payments handled, so that my money is not lost.
- The same message delivered 5 times has the effect of one.
- With no message, a payment made within 2 minutes is confirmed within 3 minutes, if we hold a checkout ID and M-Pesa answers our check.
- Money for a closed charge, or paid twice, is refunded in full, once.
- If M-Pesa cannot be reached, no success is reported and no reference is made up.

**PAY-05** As a client, I want refunds I can follow, so that I trust the service.
- The amount and status are shown: waiting, sent or delayed. M-Pesa charges are not deducted.
- It goes only to the phone that paid.

**PAY-06** As a provider, I want to be paid once and correctly.
- Every example in FLOWS.md section 10 gives exactly those numbers.
- For any refund and rate: refund + commission + payout = amount paid.
- A payout or refund with an unknown result is never sent again until M-Pesa reports failure.

**PAY-07** As the owner, I want every shilling explained, so that mistakes are visible.
- For every job at all times: received = refunds + payouts + commission + still held.
- Money records cannot be edited or deleted.
- A nightly check lists every difference from M-Pesa.

## Problems, reviews and admin

**DISP-01** As a participant, I want problems decided fairly, so that nobody is cheated.
- A report is one of five choices. Words and photos are optional, except that "Something else" needs words. It pauses the payout at once.
- The provider sees the client's words and photos, and the client is told so first.
- "I felt unsafe" goes only to our team. Nothing the provider sees or receives shows that it exists. (A-30)
- Both sides get 24 hours for evidence, then the admin has 48 hours.
- The admin enters only the refund. The server calculates commission and payout.
- Both sides receive the decision and its reason. After a safety report the provider receives only the amount.

**REV-01** As a client, I want to rate the work, so that good providers get noticed.
- One rating of 1 to 5 per job, only by its client, only for a completed job with paid work, within 14 days.
- Only the newest rating from each client counts.

**ADM-01** As an admin, I want one queue, so that nothing is forgotten.
- It lists applications, held payouts, disputes, absence reports, unclear payments, failed payouts, stalled jobs and flags, earliest deadline first.
- Anyone else opening an admin page or endpoint is refused.

**ADM-02** As an admin, I want to approve and suspend providers, so that clients are safe.
- Approval needs a verified ID and phone. Rejection and suspension need a reason.
- A suspended provider gets no new jobs, and their open jobs enter the queue.

**ADM-03** As an admin, I want to change the numbers, so that rules can improve without new code. (A-09)
- Every value marked "Setting" in DECISIONS.md, and every number that A-09 to A-24 say an admin can change, can be changed.
- A value below half or above twice its starting value is refused. Commission has its own limit of 0% to 20%, and prices only need to be above 0.
- A change is recorded with who, when, old and new value. It never changes the agreed price, rate or fees of an existing job.

**ADM-04** As an admin, I want warnings about risky behaviour, so that I can look into it. (A-03, A-21, A-24)
- Flags exist for high decline rate, pairs and providers cancelling after contact, repeated withdrawals and often finishing early.
- A flag never suspends anyone or changes money by itself.

**ADM-05** As the owner, I want admin power limited, so that one account cannot steal.
- An admin cannot type a phone number for a payment or mark a payment as received without M-Pesa agreeing.
- A decision above KES 3,000 needs a second admin. With only one admin it waits 24 hours, with an SMS to the owner. With more it never happens by silence. (A-31)
- Every admin action is recorded and cannot be edited.

**ADM-06** As a participant, I want urgent help, so that I am safe.
- Every active job shows a support number with its hours, and 999 and 112.
- An admin can freeze a job. No money moves until it is unfrozen.

## System

**SYS-01** As a participant, I want my job kept private.
- A stranger gets 404 for every read and action on a job, identical to a job that does not exist.
- A participant in the wrong role gets 403. Without login, every private endpoint gives 401.

**SYS-02** As the owner, I want steps followed in order.
- Every mix of status, action and role not listed in FLOWS.md is refused. All mixes are tested.
- Two conflicting actions at once leave exactly one winner.
- Deadlines missed during a restart are handled afterwards.

**SYS-03** As a user on weak data, I want to know what was saved.
- Offline, the last known job and its time are shown. An unsent action is never shown as done.
- Payments, approvals and codes are never sent later by themselves.
- Repeating an action after a lost answer has no second effect.
- Dates load correctly on every screen and show Kenyan time.

**SYS-04** As a user, I want important messages, so that I do not miss a step.
- SMS for: new request, accepted, declined, paid with code (client only), on the way, arrived, quote, change to approve, return date, finished, reminders, refund, payout, under review, decision, provider withdrew.
- Messages use the person's name, never "he" or "she".
- If SMS fails, the job step still succeeds and sending is retried.

**SYS-05** As the owner, I want no real money moved by accident. (A-15)
- Only the M-Pesa sandbox is accepted, and the app shows "Test mode".
- Outside development, the server does not start if a secret is missing or has its default value.
- The finished server contains no fake M-Pesa or SMS, and the repository contains no keys.

**SYS-06** As a user with a cheap phone, I want a light app on Android and the web.
- The website opens in Chrome without a `dart:io` error, and can be installed.
- Only our own website addresses are accepted by the API.
- On slow 3G (400 kbit/s), a readable first page appears within 5 seconds, and the first download is at most 2.8 MB. Opening it again needs no new download.
- Every screen works at 360 px width and with 130% text. Buttons are at least 48 px high.
- Photos are at most 250 KB before upload. An interrupted upload continues with the unsent photos.

**SYS-07** As a developer, I want a clean start. (A-25)
- An empty database reaches the current version with the new migrations only, with no near-duplicate services.
- Every test login in the README works.

## Not in version 1

| Left out | Reason |
|---|---|
| Real M-Pesa payments | The legal question comes first |
| Multi-day jobs | You ruled them out. Quote jobs have one return visit |
| In-app chat | You ruled it out. Ready-made questions instead |
| Insurance | You ruled it out. The app must say that damage is not insured |
| Cash payments | You ruled them out |
| Lawn care, TV mounting, electrical | Added later in that order |
| Areas outside Ongata Rongai | Too few providers to start |
| Problem reports after the payout | Contact stays open 7 days, and support can help |
| Masked phone calls | Cost, and another outside service |
| Map inside the app, live tracking | Data and cost. You chose no constant tracking |
| Swahili screens | English first, prepared for translation |
| Wallets, discounts, tips | Extra money rules |
| iPhone app | iPhone users can use the website |
