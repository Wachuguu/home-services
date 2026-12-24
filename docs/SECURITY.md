# Security

Status: rules given by the owner on 24 December 2026. This file is the reference for anything about accounts, login and checks.

## Summary

- Security must be strong but mostly invisible.
- People only see a security step when it stops a real attack. Every such step is listed below with the attack it stops.
- A step with no clear answer is removed from the screen.
- Checks on the server are **never** removed to make things easier.

## The rules

1. Browsing services and prices needs no account.
2. Clients verify their phone once, at their first booking.
3. People stay logged in for 30 days of activity. The app renews the login silently and never interrupts someone in the middle of a booking or a job.
4. An extra check is asked only when the risk is high: a suspicious login, a payout number change, or a password reset.
5. No extra check when paying, because the M-Pesa PIN already does that.
6. Passwords have at least 10 characters, and common ones are blocked. Paste and password managers are allowed. No forced symbols and no regular changes.
7. The provider app may offer fingerprint or face unlock, but never requires it.
8. Admin accounts stay strict: a second factor every time, and short sessions.
9. Error messages say what to do next, without helping an attacker.

## Every security step a person can see

| Step | Who sees it | When | Attack it stops |
|---|---|---|---|
| Password at login | everyone | New device, or after 30 days without activity | Someone else using the account |
| SMS code | client | Once, at the first booking | Fake bookings that send a provider to a place where nobody asked for them |
| SMS code | provider | Once, before the first job | Fake provider accounts, and one banned person returning many times |
| "Choose a longer or less common password" | everyone | When setting a password | Guessing with lists of common passwords |
| SMS code at login | client, provider | Only when the login looks suspicious | Someone who has guessed or bought the password |
| Password and SMS code | provider | Changing the payout number | A thief with an unlocked phone or a stolen password sending the earnings to themselves |
| "Payments pause until ..." (24 hours) and an SMS to the old number | provider | After changing the payout number | The same thief succeeding before the owner notices |
| ID photo, selfie and a check by an admin | provider | Changing the payout number without having the old one | A thief who says "I lost that number" to get around the code |
| SMS code | client, provider | Password reset | Taking over an account by pressing "forgot password" |
| 4-digit start code | both | At the door | A provider claiming a visit that did not happen |
| Location request | provider | Setting off, entering the code, "Client not available" | The same false claim, and false late fees |
| ID, selfie and referee check | provider | Once, when applying | Dangerous or fake providers entering homes |
| Fingerprint or face unlock | provider, optional | Opening the app, if switched on | Someone picking up an unlocked phone |
| Authenticator app code | admin | Every login | One stolen admin password opening every account and all the money |
| Logged out after a short time | admin | 15 minutes without activity, or 8 hours in total | Someone using an admin's open computer |
| Second admin, or a 24-hour wait when there is only one admin | admin | Decisions above KES 3,000 | One dishonest or hacked admin paying themselves |

**Removed, because there was no clear answer:** an SMS code when a client signs up without booking, an email confirmation, picture puzzles ("I am not a robot"), a code before paying, and a question to confirm every new device.

## What happens without anyone seeing it

- Strangers get "not found" for other people's jobs. Every action is checked on the server, whatever the app shows.
- The server decides every price, amount and allowed step.
- Login renewal: the working key lasts 15 minutes and is renewed in the background. Each renewal starts a new 30 days. A stolen renewal key that is used twice ends the session, with 60 seconds of grace for lost answers on slow connections.
- Password guessing: the server slows down and limits tries for each account and each network, and compares unknown accounts just as slowly as real ones.
- SMS codes have limits per number and for the whole system.
- M-Pesa messages are never believed until we ask M-Pesa ourselves.
- Every admin action is recorded and cannot be changed.
- A safety report never shows in anything the provider's app receives. A test compares the answers before and after.
- Outside development, the server refuses to start with missing or known default secrets.

## Suspicious login

An SMS code is asked when a login with the **right** password comes from a device this account has not used before, **and** at least one of these is true:

- there were 5 or more wrong tries on the account in the last hour
- the same device failed on 3 or more other accounts in the last hour, or the same network on 20 or more. Phone companies put many customers behind one network address, so that limit is higher
- the account reset its password in the last 24 hours

A normal login on a new phone needs only the password. These numbers are proposed and can be changed by an admin.

## Not interrupting people

- The app renews the login before it runs out, so a booking or job does not stop halfway.
- If a login really has ended, what the person typed is kept. They log in on top of the same screen and continue.
- No signal is never treated as "logged out".
- Suspended accounts are the exception: they stop at once.

## What error messages say

| Situation | Message | What we do not say |
|---|---|---|
| Wrong phone or password | "That phone number and password do not match. Try again, or reset your password." | Which of the two was wrong, or whether the account exists |
| Too many tries | "Too many tries. Wait 15 minutes, or reset your password." | Whether the last password was right |
| Password reset asked | "If this number has an account, we have sent a code to it." | Whether it has an account |
| Wrong SMS code | "That code is not right. Check the newest message, or ask for a new one." | How close it was |
| Someone else's job | "We cannot find this job." | That it exists |
| Something broke | "Something went wrong on our side. Try again. If it keeps happening, give support this number: ..." | Any technical detail |

## Checked before every release

The security review in [PLAN.md](PLAN.md) goes through this file line by line. Any new visible step must be added to the table above with the attack it stops, or it is not built.
