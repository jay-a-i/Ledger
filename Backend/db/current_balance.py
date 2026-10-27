from sqlalchemy import func, select
from sqlalchemy.ext.asyncio import AsyncSession

from .orm_models import Account, LedgerEntry


async def get_account_ledger(session: AsyncSession, target_account_id: int):
    running_balance = (
        Account.initial_balance
        + func.sum(LedgerEntry.credit - LedgerEntry.debit).over(
            partition_by=LedgerEntry.account_id,
            order_by=(LedgerEntry.entry_date, LedgerEntry.entry_id),
            rows=(None, 0),
        )
    ).label("current_balance")
    statement = (
        select(
            LedgerEntry.entry_id,
            LedgerEntry.entry_date,
            LedgerEntry.payer_payee,
            LedgerEntry.credit,
            LedgerEntry.debit,
            running_balance,
        )
        .join(Account, LedgerEntry.account_id == Account.account_id)
        .where(LedgerEntry.account_id == target_account_id)
        .order_by(LedgerEntry.entry_date, LedgerEntry.entry_id)
    )
    rows = (await session.execute(statement)).all()
    return [
        {
            "entry_id": row.entry_id,
            "entry_date": row.entry_date,
            "payer_payee": row.payer_payee,
            "credit": row.credit,
            "debit": row.debit,
            "current_balance": row.current_balance,
        }
        for row in rows
    ]
