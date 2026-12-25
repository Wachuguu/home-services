# Zeidi

**Get more done.** Zeidi lets people in Ongata Rongai book checked cleaners and other home services. Packages, folders and the database keep their older `tasker` name.

> **In development.** Only the M-Pesa sandbox is used, so no real money can move. All prices are examples that still have to be checked with providers.

## What works today

| | Client | Provider | Admin |
|---|---|---|---|
| **In the app** | See services and today's prices without an account. Sign up, log in, reset a password. Describe a job with photos, compare providers, change the size or time, ask one, answer questions, pay by M-Pesa (test mode), see every state of the payment and of money that goes back, call the provider after paying, see the start code (also without signal) and when the provider sets off, cancel with the exact cost shown first, report that nobody came, answer a "nobody was there" report, tick the shopping list | Sign up, apply with ID photos, prices and two people to call. Change prices, switch on or off, see requests with photos, ask a ready-made question, accept, decline or step back. After the client has paid: see the exact place and phone number, set off, and start the job with the client's code. Report that no one is there, write a shopping list | Log in with an authenticator app, check and approve or reject providers, change the numbers (fees, limits, waiting times) |
| **On the server only** | | | Decide about cases, agree to large decisions of another admin, start or cancel a job, make a new start code. Suspend a provider, change services, areas and price ranges. Look into payments and refunds with an unclear result, ask M-Pesa again, send a failed refund again |

Also in the app: size changes, extra hours, quotes and return visits, finishing and confirming, reporting a problem or that you felt unsafe, a provider's earnings and M-Pesa number, and the admin's list of cases, payouts and approvals.

**Not built yet:** reviews, and the last checks before opening. The order of work is in [docs/PLAN.md](docs/PLAN.md).

**Just want to try it?** See the [demo](demo/README.md). It needs no keys, and one person can finish a whole job alone.

## Built with

* **Server**: Java 21, Spring Boot 4.2, PostgreSQL 16 with PostGIS, Flyway
* **App and website**: Flutter 3.47, Riverpod, GoRouter
* **Outside services**: Safaricom Daraja (M-Pesa sandbox), Africa's Talking (SMS), Firebase (push messages, optional)

## Documentation

| Document | Read it to learn |
|---|---|
| [ARCHITECTURE](docs/ARCHITECTURE.md) | How the code is organised, and how to add things. **Developers start here** |
| [REQUIREMENTS](docs/REQUIREMENTS.md) | What Zeidi must do, and how we know that it does |
| [FLOWS](docs/FLOWS.md) | Every status of a job, and who can change it |
| [API](docs/API.md) | How the app talks to the server |
| [DECISIONS](docs/DECISIONS.md) | What was decided, and why |
| [SECURITY](docs/SECURITY.md) | The security rules, and which attack each step stops |
| [PLAN](docs/PLAN.md) and [LATER](docs/LATER.md) | What is built next, and ideas for after that |
| [DESIGN](docs/design/DESIGN.md) | Logo, colours, wording and screens |

---

## How to run it on your computer

You need three windows: one for the database, one for the server and one for the app.

### Prerequisites
* [Docker](https://docs.docker.com/get-docker/) (for running PostGIS easily)
* [Java 21](https://adoptium.net/) & Maven
* [Flutter SDK](https://docs.flutter.dev/get-started/install)
* Optional: a Safaricom Daraja sandbox account, to try the M-Pesa request

### 1. Start the database
```bash
docker compose up -d --wait
```
It listens on port **5433**, so it does not clash with a PostgreSQL already installed on your machine. To start again with an empty database (this deletes all local data): `docker compose down -v`, then the command above.

### 2. Start the server
It creates the tables and adds the test accounts below.

```bash
cd tasker-backend

mvn spring-boot:run -Dspring-boot.run.profiles=dev
```

The `dev` profile needs no keys. Without them, a **pretend M-Pesa** answers: no phone rings and no money moves, and every payment succeeds after about 15 seconds. The end of the M-Pesa number chooses something else:

| Number ends with | What happens |
|---|---|
| 91 | Not enough money |
| 92 | Cancelled on the phone |
| 93 | M-Pesa does not take the request |
| 94 | No answer for a long time |

The pretend M-Pesa is not inside the finished server. To use Safaricom's sandbox instead, set the `MPESA_` names from [.env.example](.env.example) before starting. `MPESA_CALLBACK_BASE_URL` must be a public https address, or M-Pesa's messages cannot reach the server. Never write keys into a file in this repository.

### 3. Start the app
```bash
cd tasker-frontend
flutter pub get
flutter run -d linux                          # a desktop window
flutter run --profile -d web-server --web-port 3000   # or: open http://localhost:3000 in a browser (starting takes 1 to 2 minutes)
```
On a real phone, or to use another server, add `--dart-define=API_BASE_URL=http://<your computer's address>:8080/api/v1/`.

### Run it as an installable website (PWA)
The commands above are for developing. To install it and open it without internet, build the finished website (needs Node.js and Python 3). Keep the database and server running, then in the project folder:
```bash
scripts/build-web.sh --dart-define=API_BASE_URL=http://localhost:8080/api/v1/
python3 -m http.server 3000 --bind 127.0.0.1 --directory tasker-frontend/build/web
```
Open <http://localhost:3000> in Chrome and choose the install icon in the address bar. This works on this computer only: a phone needs the website on an `https` address.

### 4. Test accounts
Log in with the phone number. All passwords are `password123`. SMS codes appear in the server's window.
* **Client**: `0711111111`
* **Provider (House cleaning, and Plumbing while it is hidden)**: `0744444444`
* **Provider (House cleaning and Cleaning help)**: `0755555555`
* **Admin**: `0700000000` (needs an authenticator app)

### 5. Try a booking
1. Log in as the client, choose **House cleaning**, and fill in the form. If the browser does not share your location, choose the area from the list.
2. Ask **Dan**. The page now says that you are waiting for an answer.
3. In a private browser window, log in as Dan (`0744444444`), open the request and tap **Accept**.
4. The client's page shows "Dan Provider said yes" within 20 seconds, with a **Pay** button. Pay with the number that is filled in. The pretend M-Pesa confirms it after about 15 seconds.
5. The client now sees a **start code**. From 90 minutes before the booked time, Dan sees **I'm on my way**, then **I'm at the door**, and types the client's code to start the job.
6. To try cancelling, book again, let Dan set off, and tap **Cancel this job** as the client. The page shows exactly what comes back before anything happens.
7. As Dan, open **Shopping list** on the job page and send a few lines. Alice then sees **What to buy**. From the booked time, the door page also has **No one is here**. 30 minutes after the booked time, Alice sees **Dan did not come**.
8. After the start code, Dan has 15 minutes for **Size is different**: choose 2 bedrooms and add a photo. Alice can pay the difference, keep 1 bedroom, or cancel. To finish, Dan adds a photo and taps **I'm finished**.
9. For work by the hour, log in as the provider `0755555555` and book **Cleaning help**. Both sides see how much paid time is left. The provider can **Ask for more time**, and after an early finish the client can **Ask for more work**.

Jobs with a price after a visit, such as Plumbing, work too, but clients cannot book them while those services are hidden.

If your computer is outside Ongata Rongai and shares its location, the server says that we do not work there yet. Tap **The job is somewhere else** and choose the area.

---

## Checks
GitHub Actions runs these on every push. You can run the same scripts here (Docker must be running):

| Script | Checks |
|---|---|
| `scripts/check-backend.sh` | Builds the server and runs all its tests on a real PostgreSQL |
| `scripts/check-migrations.sh` | The finished server starts on an empty database, and refuses to run as a demo |
| `scripts/check-app.sh` | App analysis and tests, also of the demo |
| `scripts/check-android.sh` | The Android app builds (needs the Android SDK) |
| `scripts/check-website.sh` | The website opens in Chrome, is small enough, and works offline |
| `scripts/check-safety.sh` | No committed secrets, unsafe libraries, or fakes in the finished server |

If Chrome has another name on your computer, set `CHROME_EXECUTABLE` first.

## Deployment
`render.yaml` describes the server and its database for [Render](https://render.com). The server refuses to start until every secret in `.env.example` is set there. Only the M-Pesa sandbox is accepted. `render-demo.yaml` is only for the [demo](demo/README.md).
