from datetime import datetime
from decimal import Decimal

from pydantic import BaseModel, ConfigDict


class UserResponse(BaseModel):
    user_id: int
    username: str
    email: str
    created_at: datetime

    model_config = ConfigDict(from_attributes=True)


class TokenResponse(BaseModel):
    access_token: str
    token_type: str = "bearer"
    expires_in: int
    user: UserResponse


class AccountResponse(BaseModel):
    account_id: int
    name: str
    initial_balance: Decimal
    current_balance: Decimal
    created_at: datetime


class EntryResponse(BaseModel):
    entry_id: int
    entry_date: datetime
    details: str
    credit: Decimal
    debit: Decimal
    balance: Decimal


class EntryPageResponse(BaseModel):
    account_id: int
    items: list[EntryResponse]
    next_cursor: str | None
    has_more: bool
