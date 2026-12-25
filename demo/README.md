# The demo

A copy of Zeidi for friends, on its own address. **No real money, no real people, no keys.**

- **Try as a client** or **Try as a worker**: each visitor gets a new made-up account without a password.
- The other side is pretend. It uses the same rules as real people and answers after a few seconds.
- Payments are pretend. SMS are never sent: they appear at the top of the screen, only for that visitor.
- The day of the job comes at once. Photos are replaced by a drawing. Nobody is called.
- Everything is thrown away every night at 3:00 (Kenya), and whenever the container stops.

## Try it on your computer

```bash
scripts/build-demo.sh          # the first time takes about 15 minutes or more
docker run --rm -m 512m -p 127.0.0.1:10000:10000 zeidi-demo
```

Open http://localhost:10000. Stop it with Ctrl+C.

A pretend payment fails if the number ends with 91 (not enough money) or 92 (cancelled).

## How it is kept apart

| | |
|---|---|
| Another build | `mvn -Pdemo` makes `demo.jar`. The real `app.jar` does not contain the demo, and `scripts/check-safety.sh` checks that |
| The real server refuses | With the profile `demo` it stops before it touches a database (`SecretsCheck`, `scripts/check-migrations.sh`) |
| The demo refuses | It does not start with M-Pesa, SMS or admin keys, or with any database but its own |
| Closed | Admin pages, sign-up, login, password reset, ID photos, changing the M-Pesa number (`DemoDoor`) |
| Limits | New visitors per network and per day, requests per visitor, size of a request (`DemoLimits`) |
| Not in search | Every answer says `noindex` |

## Hosting

`render-demo.yaml`: one free web service, no database service. Measured on a laptop with the same limits:

| Render plan | Memory used | Starting |
|---|---|---|
| Free, 0.1 processor, 512 MB | up to 390 MB of 512 | 3 to 5 minutes after 15 quiet minutes |
| 7 dollars a month, 0.5 processor, 512 MB | the same | 26 seconds, and it does not fall asleep |
