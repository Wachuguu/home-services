# Zeidi

**Get more done.** Zeidi lets people in Ongata Rongai book checked cleaners and other home services. Packages, folders and the database keep their older `tasker` name.

## Tech Stack
* **Backend**: Java 21, Spring Boot 4.2, Spring Security (JWT), Hibernate Spatial
* **Database**: PostgreSQL with PostGIS extension (for location-based queries)
* **Frontend**: Flutter, Riverpod (State Management), GoRouter
* **Integrations**: Daraja M-Pesa API (Payments), Firebase Cloud Messaging (push notifications, later)

---

## 🚀 How to Run the Project Locally

To run this project on your machine, you will need to run the Database, the Backend, and the Frontend separately.

### Prerequisites
* [Docker](https://docs.docker.com/get-docker/) (for running PostGIS easily)
* [Java 21](https://adoptium.net/) & Maven
* [Flutter SDK](https://docs.flutter.dev/get-started/install)
* (Optional) Firebase project for Push Notifications
* (Optional) Safaricom Daraja Sandbox Account for M-Pesa

### 1. Start the Database
The backend requires a PostgreSQL database with the PostGIS extension for spatial queries. The easiest way is via Docker:
```bash
docker compose up -d --wait
```
It listens on port **5433**, so it does not clash with a PostgreSQL already installed on your machine. To start again with an empty database (this deletes all local data): `docker compose down -v`, then the command above.

### 2. Run the Spring Boot Backend
The backend uses Flyway to automatically create the tables and adds the test accounts below when it starts with the `dev` profile.

```bash
cd tasker-backend

# Run with the 'dev' profile (which connects to the local Docker database)
mvn spring-boot:run -Dspring-boot.run.profiles=dev
```

The `dev` profile needs no keys. Without M-Pesa sandbox keys, a payment request fails with a clear message. To try the sandbox, set `MPESA_CONSUMER_KEY`, `MPESA_CONSUMER_SECRET`, `MPESA_PASSKEY`, `MPESA_SHORTCODE` and `MPESA_CALLBACK_BASE_URL` before starting. Never write keys into a file in this repository.

### 3. Run the Flutter Frontend
```bash
cd tasker-frontend
flutter pub get
flutter run -d linux                          # a desktop window
flutter run --profile -d web-server --web-port 3000   # or: open http://localhost:3000 in a browser (starting takes 1 to 2 minutes)
```
On a real phone, or to use another server, add `--dart-define=API_BASE_URL=http://<your computer's address>:8080/api/v1/`.

### 4. Test Accounts
The database is pre-seeded with users centered around Ongata Rongai. Log in with the phone number. All passwords are `password123`. SMS codes appear in the server's window.
* **Client**: `0711111111`
* **Provider (House cleaning, and Plumbing while it is hidden)**: `0744444444`
* **Provider (House cleaning and Cleaning help)**: `0755555555`
* **Admin**: `0700000000` (needs an authenticator app, and there are no admin screens yet)

---

## Checks
GitHub Actions runs these on every push. You can run the same scripts here (Docker must be running):

| Script | Checks |
|---|---|
| `scripts/check-backend.sh` | Builds the server and runs all its tests on a real PostgreSQL |
| `scripts/check-migrations.sh` | The finished server starts on an empty database |
| `scripts/check-app.sh` | App analysis and tests |
| `scripts/check-android.sh` | The Android app builds (needs the Android SDK) |
| `scripts/check-website.sh` | The website opens in Chrome, is small enough, and works offline |
| `scripts/check-safety.sh` | No committed secrets, unsafe libraries, or fakes in the finished server |

If Chrome has another name on your computer, set `CHROME_EXECUTABLE` first.

## Deployment
`render.yaml` describes the server and its database for [Render](https://render.com). The server refuses to start until every secret in `.env.example` is set there. Only the M-Pesa sandbox is accepted.
