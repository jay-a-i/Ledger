# Ledger frontend

A responsive, dependency-free browser frontend for the FastAPI service in `Backend/`.

## Run locally

1. Start the backend by following [`Backend/README.md`](../Backend/README.md). It defaults to `http://127.0.0.1:8000` and allows the common Vite origins.
2. Serve this directory over HTTP. For example, from the repository root:

   ```powershell
   py -m http.server 5173 --directory Frontend
   ```

3. Open `http://127.0.0.1:5173`. If the API is hosted elsewhere, update **Connection settings → API address** on the sign-in screen.

The browser stores the API address and bearer token in local storage. Signing out removes the token. The UI supports registration, login, account creation and deletion, entry creation, editing and deletion, date filtering, and cursor-based pagination.
