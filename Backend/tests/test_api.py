from datetime import datetime, timezone
from decimal import Decimal

import pytest


async def register(client, email="owner@example.com"):
    response = await client.post(
        "/api/v1/auth/register",
        json={"username": email.split("@")[0], "email": email, "password": "correct-horse"},
    )
    assert response.status_code == 201, response.text
    return response.json()


def auth(token):
    return {"Authorization": f"Bearer {token}"}


@pytest.mark.asyncio
async def test_auth_and_ledger_running_balance_cursor(client):
    session = await register(client)
    token = session["access_token"]
    assert session["token_type"] == "bearer"

    account_response = await client.post(
        "/api/v1/accounts",
        headers=auth(token),
        json={"name": "Till", "initial_balance": "50.00"},
    )
    assert account_response.status_code == 201, account_response.text
    account = account_response.json()
    assert account["current_balance"] == "50.00"

    account_id = account["account_id"]
    first_date = datetime(2026, 10, 1, 9, tzinfo=timezone.utc).isoformat()
    second_date = datetime(2026, 10, 1, 10, tzinfo=timezone.utc).isoformat()
    third_date = datetime(2026, 10, 2, 9, tzinfo=timezone.utc).isoformat()
    for entry in (
        {"entry_date": first_date, "details": "Sale", "credit": "100.00", "debit": "0.00"},
        {"entry_date": second_date, "details": "Supplies", "credit": "0.00", "debit": "30.00"},
        {"entry_date": third_date, "details": "Sale", "credit": "20.00", "debit": "0.00"},
    ):
        response = await client.post(
            f"/api/v1/accounts/{account_id}/entries", headers=auth(token), json=entry
        )
        assert response.status_code == 201, response.text

    page_one = await client.get(
        f"/api/v1/accounts/{account_id}/entries?limit=2", headers=auth(token)
    )
    assert page_one.status_code == 200, page_one.text
    first_data = page_one.json()
    assert [item["balance"] for item in first_data["items"]] == ["150.00", "120.00"]
    assert first_data["has_more"] is True

    page_two = await client.get(
        f"/api/v1/accounts/{account_id}/entries?limit=2&cursor={first_data['next_cursor']}",
        headers=auth(token),
    )
    assert page_two.status_code == 200, page_two.text
    assert [item["balance"] for item in page_two.json()["items"]] == ["140.00"]
    assert page_two.json()["has_more"] is False

    accounts = await client.get("/api/v1/accounts", headers=auth(token))
    assert accounts.json()[0]["current_balance"] == "140.00"


@pytest.mark.asyncio
async def test_auth_errors_and_user_data_isolation(client):
    owner = await register(client, "alice@example.com")
    wrong_password = await client.post(
        "/api/v1/auth/login",
        json={"email": "alice@example.com", "password": "incorrect-password"},
    )
    assert wrong_password.status_code == 401

    missing_token = await client.get("/api/v1/accounts")
    assert missing_token.status_code == 401

    other = await register(client, "brad@example.com")
    own_account = await client.post(
        "/api/v1/accounts", headers=auth(owner["access_token"]), json={"name": "Private"}
    )
    account_id = own_account.json()["account_id"]
    hidden_account = await client.get(
        f"/api/v1/accounts/{account_id}", headers=auth(other["access_token"])
    )
    assert hidden_account.status_code == 404


@pytest.mark.asyncio
async def test_duplicate_user_entry_validation_and_account_cascade(client):
    session = await register(client, "owner@example.com")
    duplicate = await client.post(
        "/api/v1/auth/register",
        json={"username": "othername", "email": "OWNER@example.com", "password": "correct-horse"},
    )
    assert duplicate.status_code == 409

    token = session["access_token"]
    account = await client.post(
        "/api/v1/accounts", headers=auth(token), json={"name": "Temp"}
    )
    account_id = account.json()["account_id"]
    entry = await client.post(
        f"/api/v1/accounts/{account_id}/entries",
        headers=auth(token),
        json={
            "entry_date": "2026-10-01T12:00:00+00:00",
            "details": "Starting entry",
            "credit": "5.00",
        },
    )
    assert entry.status_code == 201
    invalid_entry = await client.post(
        f"/api/v1/accounts/{account_id}/entries",
        headers=auth(token),
        json={
            "entry_date": "2026-10-01T12:00:00+00:00",
            "details": "Invalid both sides",
            "credit": "5.00",
            "debit": "1.00",
        },
    )
    assert invalid_entry.status_code == 422

    deleted = await client.delete(f"/api/v1/accounts/{account_id}", headers=auth(token))
    assert deleted.status_code == 204
    missing = await client.get(f"/api/v1/accounts/{account_id}", headers=auth(token))
    assert missing.status_code == 404


@pytest.mark.asyncio
async def test_account_and_entry_can_be_updated_and_entry_deleted(client):
    session = await register(client)
    token = session["access_token"]
    account = await client.post(
        "/api/v1/accounts", headers=auth(token), json={"name": "Shop"}
    )
    account_id = account.json()["account_id"]
    renamed = await client.patch(
        f"/api/v1/accounts/{account_id}", headers=auth(token), json={"name": "Main Shop"}
    )
    assert renamed.json()["name"] == "Main Shop"

    entry = await client.post(
        f"/api/v1/accounts/{account_id}/entries",
        headers=auth(token),
        json={
            "entry_date": "2026-10-01T12:00:00+00:00",
            "details": "Sale",
            "credit": "25.00",
        },
    )
    entry_id = entry.json()["entry_id"]
    updated = await client.put(
        f"/api/v1/accounts/{account_id}/entries/{entry_id}",
        headers=auth(token),
        json={
            "entry_date": "2026-10-01T13:00:00+00:00",
            "details": "Refund correction",
            "credit": "0.00",
            "debit": "5.00",
        },
    )
    assert updated.status_code == 200, updated.text
    assert updated.json()["details"] == "Refund correction"
    assert updated.json()["balance"] == "-5.00"

    deleted = await client.delete(
        f"/api/v1/accounts/{account_id}/entries/{entry_id}", headers=auth(token)
    )
    assert deleted.status_code == 204
    missing = await client.get(
        f"/api/v1/accounts/{account_id}/entries/{entry_id}", headers=auth(token)
    )
    assert missing.status_code == 404
