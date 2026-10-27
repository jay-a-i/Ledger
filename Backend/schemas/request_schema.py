from datetime import datetime
from decimal import Decimal
import re

from pydantic import BaseModel, Field, field_validator, model_validator


class RegisterRequest(BaseModel):
    username: str = Field(min_length=3, max_length=255)
    email: str = Field(min_length=3, max_length=320)
    password: str = Field(min_length=8, max_length=72)

    @field_validator("username")
    @classmethod
    def validate_username(cls, value: str) -> str:
        username = value.strip()
        if len(username) < 3:
            raise ValueError("Username must contain at least 3 non-space characters")
        return username

    @field_validator("email")
    @classmethod
    def validate_email(cls, value: str) -> str:
        normalized = value.strip().lower()
        if not re.fullmatch(r"[^\s@]+@[^\s@]+\.[^\s@]+", normalized):
            raise ValueError("Enter a valid email address")
        return normalized

    @field_validator("password")
    @classmethod
    def validate_password_bytes(cls, value: str) -> str:
        if len(value.encode("utf-8")) > 72:
            raise ValueError("Password must be at most 72 UTF-8 bytes")
        return value


class LoginRequest(BaseModel):
    email: str = Field(min_length=3, max_length=320)
    password: str = Field(min_length=8, max_length=72)

    @field_validator("email")
    @classmethod
    def validate_email(cls, value: str) -> str:
        normalized = value.strip().lower()
        if not re.fullmatch(r"[^\s@]+@[^\s@]+\.[^\s@]+", normalized):
            raise ValueError("Enter a valid email address")
        return normalized

    @field_validator("password")
    @classmethod
    def validate_password_bytes(cls, value: str) -> str:
        if len(value.encode("utf-8")) > 72:
            raise ValueError("Password must be at most 72 UTF-8 bytes")
        return value


class AccountCreateRequest(BaseModel):
    name: str = Field(min_length=1, max_length=100)
    initial_balance: Decimal = Field(default=Decimal("0.00"), max_digits=15, decimal_places=2)


class AccountUpdateRequest(BaseModel):
    name: str | None = Field(default=None, min_length=1, max_length=100)
    initial_balance: Decimal | None = Field(default=None, max_digits=15, decimal_places=2)


class EntryFields(BaseModel):
    entry_date: datetime
    details: str = Field(min_length=1, max_length=255)
    credit: Decimal = Field(default=Decimal("0.00"), max_digits=15, decimal_places=2)
    debit: Decimal = Field(default=Decimal("0.00"), max_digits=15, decimal_places=2)

    @field_validator("entry_date")
    @classmethod
    def require_timezone(cls, value: datetime) -> datetime:
        if value.tzinfo is None or value.utcoffset() is None:
            raise ValueError("entry_date must include a timezone")
        return value

    @model_validator(mode="after")
    def validate_credit_or_debit(self):
        credit = self.credit
        debit = self.debit
        if (credit > 0 and debit == 0) or (debit > 0 and credit == 0):
            return self
        raise ValueError("Provide one positive credit or debit amount, not both")


class EntryCreateRequest(EntryFields):
    pass


class EntryUpdateRequest(EntryFields):
    pass
