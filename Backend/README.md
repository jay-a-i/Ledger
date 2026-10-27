# Ledger API

FastAPI and PostgreSQL backend for a personal business ledger. Interactive API documentation is available at `/docs` while the server is running.

## Run locally

Requirements: Python 3.12+, PostgreSQL, and `uv`.

1. Create a PostgreSQL database named `LedgerDataBase` (or choose another name and update `DATABASE_URL`).
2. Copy `.env.example` to `.env` and set `DATABASE_URL` plus a private random `JWT_SECRET_KEY`.
3. Install the project and development dependencies:

   ```powershell
   uv sync --group dev
   ```

4. Apply the database migration and start the API:

   ```powershell
   uv run alembic upgrade head
   uv run uvicorn run_server:app --reload
   ```

The API listens at `http://127.0.0.1:8000`; docs are at `http://127.0.0.1:8000/docs`. Configure `CORS_ORIGINS` as a comma-separated list of frontend origins. The defaults include the common Vite development origins.

For an existing database created with the earlier `storage.sql`, the first migration adds the account name column and records the migration version without dropping the existing tables or rows.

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
