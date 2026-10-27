import base64
import json
from datetime import date, datetime, time, timedelta, timezone
from decimal import Decimal

from fastapi import APIRouter, Depends, HTTPException, Query, status
from sqlalchemy import and_, func, or_, select
from sqlalchemy.ext.asyncio import AsyncSession

from api.dependencies import get_current_user
from db import Account, LedgerEntry, User, get_db
from schemas import (
    AccountCreateRequest,
    AccountResponse,
    AccountUpdateRequest,
    EntryCreateRequest,
    EntryPageResponse,
    EntryResponse,
    EntryUpdateRequest,
)

router = APIRouter()


async def _owned_account(db: AsyncSession, account_id: int, user_id: int) -> Account:
    account = await db.scalar(
        select(Account).where(Account.account_id == account_id, Account.user_id == user_id)
    )
    if account is None:
        raise HTTPException(status_code=404, detail="Account not found")
    return account


async def _account_response(db: AsyncSession, account: Account) -> AccountResponse:
    activity = await db.scalar(
        select(func.coalesce(func.sum(LedgerEntry.credit - LedgerEntry.debit), 0)).where(
            LedgerEntry.account_id == account.account_id
        )
    )
    return AccountResponse(
        account_id=account.account_id,
        name=account.name,
        initial_balance=account.initial_balance,
        current_balance=account.initial_balance + Decimal(activity or 0),
        created_at=account.created_at,
    )


def _encode_cursor(entry_date: datetime, entry_id: int) -> str:
    if entry_date.tzinfo is None:
        entry_date = entry_date.replace(tzinfo=timezone.utc)
    else:
        entry_date = entry_date.astimezone(timezone.utc)
    raw = json.dumps({"date": entry_date.isoformat(), "id": entry_id}, separators=(",", ":"))
    return base64.urlsafe_b64encode(raw.encode()).decode().rstrip("=")


def _decode_cursor(cursor: str) -> tuple[datetime, int]:
    try:
        padded = cursor + "=" * (-len(cursor) % 4)
        payload = json.loads(base64.urlsafe_b64decode(padded).decode())
        entry_date = datetime.fromisoformat(payload["date"])
        entry_id = int(payload["id"])
        if entry_date.tzinfo is None:
            entry_date = entry_date.replace(tzinfo=timezone.utc)
        else:
            entry_date = entry_date.astimezone(timezone.utc)
        if entry_id < 1:
            raise ValueError
        return entry_date, entry_id
    except (ValueError, TypeError, KeyError, json.JSONDecodeError):
        raise HTTPException(status_code=400, detail="Invalid ledger cursor")


def _utc_day_start(day: date) -> datetime:
    return datetime.combine(day, time.min, tzinfo=timezone.utc)


@router.post("", response_model=AccountResponse, status_code=status.HTTP_201_CREATED)
async def create_account(
    payload: AccountCreateRequest,
    db: AsyncSession = Depends(get_db),
    user: User = Depends(get_current_user),
):
    account = Account(
        user_id=user.user_id,
        name=payload.name.strip(),
        initial_balance=payload.initial_balance,
    )
    db.add(account)
    await db.commit()
    await db.refresh(account)
    return await _account_response(db, account)


@router.get("", response_model=list[AccountResponse])
async def list_accounts(
    db: AsyncSession = Depends(get_db),
    user: User = Depends(get_current_user),
):
    accounts = (
        await db.scalars(
            select(Account)
            .where(Account.user_id == user.user_id)
            .order_by(Account.account_id)
        )
    ).all()
    return [await _account_response(db, account) for account in accounts]


@router.get("/{account_id}", response_model=AccountResponse)
async def get_account(
    account_id: int,
    db: AsyncSession = Depends(get_db),
    user: User = Depends(get_current_user),
):
    return await _account_response(db, await _owned_account(db, account_id, user.user_id))


@router.patch("/{account_id}", response_model=AccountResponse)
async def update_account(
    account_id: int,
    payload: AccountUpdateRequest,
    db: AsyncSession = Depends(get_db),
    user: User = Depends(get_current_user),
):
    account = await _owned_account(db, account_id, user.user_id)
    changes = payload.model_dump(exclude_unset=True)
    if not changes:
        raise HTTPException(status_code=422, detail="Provide at least one field to update")
    if "name" in changes:
        if changes["name"] is None:
            raise HTTPException(status_code=422, detail="Account name cannot be null")
        changes["name"] = changes["name"].strip()
        if not changes["name"]:
            raise HTTPException(status_code=422, detail="Account name cannot be blank")
    if "initial_balance" in changes and changes["initial_balance"] is None:
        raise HTTPException(status_code=422, detail="Initial balance cannot be null")
    for field, value in changes.items():
        setattr(account, field, value)
    await db.commit()
    await db.refresh(account)
    return await _account_response(db, account)


@router.delete("/{account_id}", status_code=status.HTTP_204_NO_CONTENT)
async def delete_account(
    account_id: int,
    db: AsyncSession = Depends(get_db),
    user: User = Depends(get_current_user),
):
    account = await _owned_account(db, account_id, user.user_id)
    await db.delete(account)
    await db.commit()


@router.post(
    "/{account_id}/entries",
    response_model=EntryResponse,
    status_code=status.HTTP_201_CREATED,
)
async def create_entry(
    account_id: int,
    payload: EntryCreateRequest,
    db: AsyncSession = Depends(get_db),
    user: User = Depends(get_current_user),
):
    await _owned_account(db, account_id, user.user_id)
    _require_aware_datetime(payload.entry_date)
    entry = LedgerEntry(
        account_id=account_id,
        entry_date=payload.entry_date,
        payer_payee=payload.details.strip(),
        credit=payload.credit,
        debit=payload.debit,
    )
    if not entry.payer_payee:
        raise HTTPException(status_code=422, detail="Entry details cannot be blank")
    db.add(entry)
    await db.commit()
    await db.refresh(entry)
    return await _entry_response(db, entry)


def _require_aware_datetime(value: datetime) -> None:
    if value.tzinfo is None or value.utcoffset() is None:
        raise HTTPException(status_code=422, detail="entry_date must include a timezone")


async def _entry_response(db: AsyncSession, entry: LedgerEntry) -> EntryResponse:
    account = await db.get(Account, entry.account_id)
    balance = await db.scalar(
        select(
            account.initial_balance
            + func.coalesce(func.sum(LedgerEntry.credit - LedgerEntry.debit), 0)
        ).where(
            LedgerEntry.account_id == entry.account_id,
            or_(
                LedgerEntry.entry_date < entry.entry_date,
                and_(LedgerEntry.entry_date == entry.entry_date, LedgerEntry.entry_id <= entry.entry_id),
            ),
        )
    )
    return EntryResponse(
        entry_id=entry.entry_id,
        entry_date=entry.entry_date,
        details=entry.payer_payee,
        credit=entry.credit,
        debit=entry.debit,
        balance=Decimal(balance or 0),
    )


@router.get("/{account_id}/entries", response_model=EntryPageResponse)
async def list_entries(
    account_id: int,
    cursor: str | None = None,
    from_date: date | None = None,
    to_date: date | None = None,
    limit: int = Query(default=50, ge=1, le=100),
    db: AsyncSession = Depends(get_db),
    user: User = Depends(get_current_user),
):
    await _owned_account(db, account_id, user.user_id)
    if from_date and to_date and from_date > to_date:
        raise HTTPException(status_code=422, detail="from_date must be on or before to_date")

    running_balance = (
        Account.initial_balance
        + func.sum(LedgerEntry.credit - LedgerEntry.debit).over(
            partition_by=LedgerEntry.account_id,
            order_by=(LedgerEntry.entry_date, LedgerEntry.entry_id),
            rows=(None, 0),
        )
    ).label("balance")
    all_entries = (
        select(
            LedgerEntry.entry_id,
            LedgerEntry.entry_date,
            LedgerEntry.payer_payee.label("details"),
            LedgerEntry.credit,
            LedgerEntry.debit,
            running_balance,
        )
        .join(Account, Account.account_id == LedgerEntry.account_id)
        .where(Account.account_id == account_id, Account.user_id == user.user_id)
        .subquery()
    )
    statement = select(all_entries)
    if from_date:
        statement = statement.where(all_entries.c.entry_date >= _utc_day_start(from_date))
    if to_date:
        statement = statement.where(
            all_entries.c.entry_date < _utc_day_start(to_date + timedelta(days=1))
        )
    if cursor:
        cursor_date, cursor_id = _decode_cursor(cursor)
        statement = statement.where(
            or_(
                all_entries.c.entry_date > cursor_date,
                and_(all_entries.c.entry_date == cursor_date, all_entries.c.entry_id > cursor_id),
            )
        )
    statement = statement.order_by(all_entries.c.entry_date, all_entries.c.entry_id).limit(limit + 1)
    rows = (await db.execute(statement)).all()
    has_more = len(rows) > limit
    rows = rows[:limit]
    items = [
        EntryResponse(
            entry_id=row.entry_id,
            entry_date=row.entry_date,
            details=row.details,
            credit=row.credit,
            debit=row.debit,
            balance=row.balance,
        )
        for row in rows
    ]
    next_cursor = _encode_cursor(rows[-1].entry_date, rows[-1].entry_id) if has_more and rows else None
    return EntryPageResponse(
        account_id=account_id,
        items=items,
        next_cursor=next_cursor,
        has_more=has_more,
    )


@router.get("/{account_id}/entries/{entry_id}", response_model=EntryResponse)
async def get_entry(
    account_id: int,
    entry_id: int,
    db: AsyncSession = Depends(get_db),
    user: User = Depends(get_current_user),
):
    await _owned_account(db, account_id, user.user_id)
    entry = await db.scalar(
        select(LedgerEntry).where(
            LedgerEntry.entry_id == entry_id,
            LedgerEntry.account_id == account_id,
        )
    )
    if entry is None:
        raise HTTPException(status_code=404, detail="Entry not found")
    return await _entry_response(db, entry)


@router.put("/{account_id}/entries/{entry_id}", response_model=EntryResponse)
async def update_entry(
    account_id: int,
    entry_id: int,
    payload: EntryUpdateRequest,
    db: AsyncSession = Depends(get_db),
    user: User = Depends(get_current_user),
):
    await _owned_account(db, account_id, user.user_id)
    entry = await db.scalar(
        select(LedgerEntry).where(
            LedgerEntry.entry_id == entry_id,
            LedgerEntry.account_id == account_id,
        )
    )
    if entry is None:
        raise HTTPException(status_code=404, detail="Entry not found")
    _require_aware_datetime(payload.entry_date)
    details = payload.details.strip()
    if not details:
        raise HTTPException(status_code=422, detail="Entry details cannot be blank")
    entry.entry_date = payload.entry_date
    entry.payer_payee = details
    entry.credit = payload.credit
    entry.debit = payload.debit
    await db.commit()
    await db.refresh(entry)
    return await _entry_response(db, entry)


@router.delete("/{account_id}/entries/{entry_id}", status_code=status.HTTP_204_NO_CONTENT)
async def delete_entry(
    account_id: int,
    entry_id: int,
    db: AsyncSession = Depends(get_db),
    user: User = Depends(get_current_user),
):
    await _owned_account(db, account_id, user.user_id)
    entry = await db.scalar(
        select(LedgerEntry).where(
            LedgerEntry.entry_id == entry_id,
            LedgerEntry.account_id == account_id,
        )
    )
    if entry is None:
        raise HTTPException(status_code=404, detail="Entry not found")
    await db.delete(entry)
    await db.commit()
