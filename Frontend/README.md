# Ledger Frontend (web UI)

The browser UI for Ledger: a responsive, dependency-free single-page app
(plain HTML/CSS/JavaScript, no build step) that talks to the FastAPI
service in [`Backend/`](../Backend/README.md).

## What this repository is

Ledger is a personal/business bookkeeping app. You keep one or more
accounts (Cash, Shop, Savings…), each with an opening balance, and record
money-in (**credit**) and money-out (**debit**) entries with a date and a
short description. Each entry shows the balance right after it happened,
and each account's current balance is its opening balance plus credits
minus debits. The repo contains the same ledger three ways:

| Folder | What it is | Where data lives |
| --- | --- | --- |
| [`Backend/`](../Backend/README.md) | FastAPI + PostgreSQL API | PostgreSQL on the PC running the server |
| `Frontend/` (this folder) | This web UI | Server-side, via the API (the browser keeps only your login token) |
| [`Android/`](../Android/README.md) | Native Kotlin/Compose Android app | On the phone only (SQLite/Room), fully offline |

## What the web UI does

- Register / sign in (the API address is configurable on the sign-in
  screen under **Connection settings** — needed when the API isn't at
  `http://127.0.0.1:8000`).
- **Overview:** total balance across accounts, account count, and a card
  per account.
- **Account ledger:** current balance, opening balance, and a transaction
  table (date, details, credit, debit, running balance) with cursor-based
  “Load more” paging and From/To date filtering; balances stay correct
  even inside a filtered range.
- Create, rename and delete accounts (deleting an account deletes its
  entries too, after confirmation); add, edit and delete entries via
  dialogs. Amounts are shown in Indian (en-IN) grouping.

Files:

| File | Purpose |
| --- | --- |
| `index.html` | Page structure: sign-in screen, dashboard shell, account/entry dialogs |
| `app.js` | All client logic: API calls, auth state, rendering, filtering, paging |
| `styles.css` | The dark `#202020` theme and responsive (desktop/sidebar → phone) layout |

The browser stores the API address and the bearer token in
`localStorage`; signing out removes the token. Tokens expire after
30 minutes by default (see `ACCESS_TOKEN_MINUTES` in the backend).

## Install & run on your PC

There is nothing to install for the frontend itself — serve the folder
over HTTP and open it next to a running backend:

1. Start the backend by following [`Backend/README.md`](../Backend/README.md).
   It defaults to `http://127.0.0.1:8000`.
2. From the repository root, serve this folder (any static server works):

   ```powershell
   py -m http.server 5173 --directory Frontend
   ```

3. Open <http://127.0.0.1:5173>. If the API is hosted elsewhere, set
   **Connection settings → API address** on the sign-in screen to its
   base URL (e.g. `http://127.0.0.1:8000`).

## Use it from your Android phone's browser

The web UI also works on a phone — the phone opens the page from your PC
and the PC must stay on (data lives in the PC's PostgreSQL). Quick
version; full steps with `CORS_ORIGINS` and firewall notes are in
[`Backend/README.md`](../Backend/README.md#use-the-web-version-from-your-android-phones-browser):

1. Phone and PC on the **same Wi-Fi**; find the PC's LAN IP (`ipconfig`
   on Windows, e.g. `192.168.1.10`).
2. Start the backend on all interfaces:
   `uv --directory Backend run uvicorn run_server:app --host 0.0.0.0 --port 8000`
   (and allow `http://<PC-IP>:5173` in `CORS_ORIGINS`).
3. Serve the frontend on all interfaces:
   `py -m http.server 5173 --bind 0.0.0.0 --directory Frontend`
4. Allow ports 8000/5173 through Windows Firewall (Private network).
5. On the phone, open `http://<PC-IP>:5173`, set **API address** to
   `http://<PC-IP>:8000`, then register/sign in. You can also use the
   browser's “Add to Home screen” for a shortcut.

If you want Ledger **on the phone itself** — offline, no PC, no login —
install the native app instead: build it from
[`Android/`](../Android/README.md) and sideload the APK onto the phone.
