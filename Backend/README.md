# Ledger API (Backend)

FastAPI and PostgreSQL backend for a personal business ledger. Interactive
API documentation is available at `/docs` while the server is running.

## What this repository is

Ledger is a small personal/business bookkeeping app: you create accounts
(e.g. Cash, Shop, Savings), each with an opening balance, then record
money-in (credit) and money-out (debit) entries with a date and a short
description. Every entry shows the running balance right after it, and
each account's current balance is its opening balance plus all credits
minus all debits. The same ledger exists in three forms in this repo:

| Folder | What it is | Where data lives |
| --- | --- | --- |
| `Backend/` (this folder) | FastAPI + PostgreSQL API (`/api/v1/...`) | PostgreSQL on the machine running the server |
| `Frontend/` | Dependency-free web UI that talks to this API | Server-side, via this API (browser keeps only the login token) |
| `Android/` | Native Kotlin/Compose app for Android phones | On the phone only (SQLite/Room) — no server needed |

So there are two ways to run Ledger:

- **Web version** — this backend + the `Frontend/` UI, on a PC (below),
  optionally opened from your Android phone's browser over your home Wi-Fi.
- **Android app** — fully offline on the phone; see [`Android/README.md`](../Android/README.md).

## Install & run the web version on your PC

Requirements: Python 3.12+, PostgreSQL, and [`uv`](https://docs.astral.sh/uv/).
(`Frontend/` needs no install — it is static HTML/CSS/JS.)

1. Create a PostgreSQL database named `LedgerDataBase` (or choose another
   name and update `DATABASE_URL` in step 2).
2. Copy `.env.example` to `.env` and set `DATABASE_URL` plus a private
   random `JWT_SECRET_KEY`, e.g. generate one with:

   ```powershell
   uv run python -c "import secrets; print(secrets.token_urlsafe(48))"
   ```

3. Install the project and development dependencies:

   ```powershell
   uv sync --group dev
   ```

4. Apply the database migration and start the API:

   ```powershell
   uv run alembic upgrade head
   uv run uvicorn run_server:app --reload
   ```

5. In a second terminal, serve the frontend (from the repository root)
   and open it in your browser:

   ```powershell
   py -m http.server 5173 --directory Frontend
   ```

   Then visit <http://127.0.0.1:5173>, register an account, and you're in.
   See [`Frontend/README.md`](../Frontend/README.md) for how the UI works.

The API listens at `http://127.0.0.1:8000`; docs are at
`http://127.0.0.1:8000/docs`. Configure `CORS_ORIGINS` in `.env` as a
comma-separated list of frontend origins. The defaults include the common
Vite development origins.

For an existing database created with the earlier `storage.sql`, the first
migration adds the account name column and records the migration version
without dropping the existing tables or rows.

## Use the web version from your Android phone's browser

The web version can be opened on a phone — the phone browser is just
another client of the PC-hosted backend (your entries live in the PC's
PostgreSQL, and the PC must stay on).

1. Connect the phone and the PC to the **same Wi-Fi network**.
2. Find the PC's local IP address (Windows: `ipconfig`, look for the
   Wi-Fi adapter's IPv4 address, e.g. `192.168.1.10`).
3. In `Backend/.env`, allow the phone's origin and restart the backend:

   ```dotenv
   CORS_ORIGINS=http://localhost:5173,http://127.0.0.1:5173,http://192.168.1.10:5173
   ```

4. Start the backend bound to all interfaces (from the repository root):

   ```powershell
   uv --directory Backend run uvicorn run_server:app --host 0.0.0.0 --port 8000
   ```

5. Serve the frontend bound to all interfaces (repository root):

   ```powershell
   py -m http.server 5173 --bind 0.0.0.0 --directory Frontend
   ```

6. If Windows Firewall prompts, allow Python / ports 8000 and 5173 on
   Private networks.
7. On the phone, open `http://192.168.1.10:5173` in Chrome, expand
   **Connection settings**, set **API address** to
   `http://192.168.1.10:8000`, then register or sign in. (Using
   `127.0.0.1` on the phone would point at the phone itself — it won't
   reach the PC.)

For data that lives on the phone itself, offline and without the PC,
use the native app in [`Android/`](../Android/README.md) instead.

## Authentication flow

1. `POST /api/v1/auth/register` or `POST /api/v1/auth/login` returns `access_token`, `token_type`, `expires_in`, and the user profile.
2. Send `Authorization: Bearer <access_token>` on account and ledger requests.
3. `GET /api/v1/auth/me` returns the authenticated profile.

Browser clients can make these requests with `fetch`:

```js
const loginResponse = await fetch("http://127.0.0.1:8000/api/v1/auth/login", {
  method: "POST",
  headers: { "Content-Type": "application/json" },
  body: JSON.stringify({ email, password }),
});
const { access_token } = await loginResponse.json();

const accountsResponse = await fetch("http://127.0.0.1:8000/api/v1/accounts", {
  headers: { Authorization: `Bearer ${access_token}` },
});
const accounts = await accountsResponse.json();
```

Access tokens expire after 30 minutes by default. Set `ACCESS_TOKEN_MINUTES` to change that. Passwords must be 8–72 characters; only a bcrypt hash is stored.

## API overview

All routes are under `/api/v1`.

| Method | Path | Purpose |
| --- | --- | --- |
| POST | `/auth/register` | Create a user and return an access token |
| POST | `/auth/login` | Sign in and return an access token |
| GET | `/auth/me` | Get the current user |
| GET, POST | `/accounts` | List or create the current user's accounts |
| GET, PATCH, DELETE | `/accounts/{account_id}` | Read, edit, or permanently delete an account and its entries |
| POST | `/accounts/{account_id}/entries` | Add a credit or debit entry |
| GET | `/accounts/{account_id}/entries` | Fetch chronological, cursor-paginated entries |
| GET, PUT, DELETE | `/accounts/{account_id}/entries/{entry_id}` | Read, replace, or delete an entry |

### Create an account

```json
{
  "name": "Main cash",
  "initial_balance": "1250.00"
}
```

### Add a ledger entry

`entry_date` must include a timezone. Provide exactly one positive credit or debit; the other amount must be zero.

```json
{
  "entry_date": "2026-10-27T09:30:00+05:30",
  "details": "Cash sale",
  "credit": "500.00",
  "debit": "0.00"
}
```

### Scroll through entries

`GET /api/v1/accounts/{account_id}/entries?limit=50&from_date=2026-10-01&to_date=2026-10-31` returns entries oldest first. Each entry has a `balance` immediately after that transaction. The page response includes `has_more` and `next_cursor`; pass the cursor into the next request to load more. Balances include transactions before the selected date range.

Amounts are serialized as decimal strings to avoid JavaScript floating-point rounding. Entry timestamps and date filters use UTC for consistent ordering and day boundaries; clients can display timestamps in the user's local timezone.

## Development

Run the checks with:

```powershell
uv run pytest
```
