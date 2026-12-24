# Zeidi design rules

The logo here is final. These rules win for look and wording. `docs/PLAN.md` and the approved business rules win for behaviour.

## Files
- `logo/`: symbol (the strike), name, full logo, app icon and maskable icon for the PWA. SVG and PNG
- `screens/`: pictures of the client screens. Build at 390 x 844 and check at 360 wide
- `source/`: the HTML behind each screen, for exact sizes, colours and wording. Visual reference only, do not embed it in Flutter. `Pay.dc.html` also holds the waiting, failed and paid states. `Track.dc.html` also holds the cancel sheet

## Brand
- Name: Zeidi in text, ZEIDI in the logo. Say it like "zaidi", Swahili for "more"
- Slogan: Get more done.
- Lines: "Need it done?" (home title), "More for you" (personal section), "More work. More money." (workers), "Done, and more." (job finished)
- Never tilt, round, outline or shade the strike. White on deep teal is the main version
- Use the supplied SVG for the logo name. Do not add its font to the app

## Opening animation
The strike is revealed from left to right in 0.4 s, then the name slides in from the left in 0.35 s. Play it once on a cold start and never delay the app for it. Show the finished logo at once when the phone asks for reduced motion.

## Colours
| Use | Hex |
|---|---|
| Deep teal: main buttons, headers, links | #0B3B3C |
| Green: highlights only, never with white text | #0FA98F |
| Page background | #F6F8F7 |
| Cards | #FFFFFF |
| Soft panel | #DCEFEB |
| Selected card | #EAF6F3 |
| Text | #1C2526 |
| Secondary text | #4F5B5A |
| Card border | #D9E0DE |
| Success | #1E7B4A |
| Problem, cancel | #B93A2E |

Light theme only for now.

## Type and size
- Plus Jakarta Sans, bundled and cut down to the characters needed. Weights 400, 700 and 800 only, to keep the website small
- Screen title 28 to 34, section title 20, body 16 to 17, smallest text 14
- Touch targets at least 48 high. Main button 56 high. Page side space 20
- Corners: buttons and fields 8, cards 10. Headers and bottom sheets are square

## Behaviour
- One solid main button per screen, at the bottom
- Every screen has a way back
- Show the full price before asking for a commitment
- Buttons say what happens: "Pay KES 1,800", never "Submit" or "OK"
- Every screen needs loading, empty, offline and error states
- Errors say whether money moved, what went wrong, and what to do next
- Use plain words: "Achieng is on her way", not "Provider dispatched"
- No background photos, blur or heavy effects

## Sign-up, provider and admin screens
Approved by the owner on 24 December 2026. Pictures: `screens/work-*.png`. All together with notes: `source/Provider-and-admin.html`.

## The visit: approved
Pictures: `screens/visit-*.png`. All together with notes: `source/Visit.html`. Built differently in one place: the first step on "No one is here" says "You said that no one is here" instead of "Location checked", because a phone may give no location.

## Price, changes, return visit and finishing: approved
Pictures: `screens/job-*.png`. All together with notes: `source/Work.html`. "All good, pay Mary" and "There is a problem" come with Group 7. Built differently: the options for more hours are buttons that wrap, the job page uses "Back", and a change that waits for an answer has "Take it back".

## Money out and problems: proposed, not approved yet
Pictures: `screens/money-*.png`. All together with notes: `source/Money.html`. Do not build them before the owner says yes.

Rules from the owner for client and provider screens (25 December 2026):
- One question or fact, one main button, one second button. At most 25 words, without buttons and choices.
- No timelines or explanations. They go behind "See details" or "Why?", in two short sentences at most.
- Always keep the amount, the deadline, and how to report a problem.
- Everyday words. Money and time are facts: "Paid by Thu, 13:02". The other person's name, and "we" only when our team does something.
- Photos are always optional.

## Not designed yet
Rating, and the admin's lists of people and services. Draw them before the group that needs them, and show the owner before building.

Names, prices, dates and phone numbers in the pictures are samples.
