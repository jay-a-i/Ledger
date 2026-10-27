"""Create or adapt the initial ledger schema.

This revision also supports installations whose tables were created from the
project's earlier storage.sql file before Alembic was added.
"""

from alembic import op
import sqlalchemy as sa
from sqlalchemy import inspect

revision = "0001_ledger_schema"
down_revision = None
branch_labels = None
depends_on = None


def upgrade():
    bind = op.get_bind()
    tables = set(inspect(bind).get_table_names())

    if "users" not in tables:
        op.create_table(
            "users",
            sa.Column("user_id", sa.Integer(), primary_key=True, autoincrement=True),
            sa.Column("username", sa.String(length=255), nullable=False, unique=True),
            sa.Column("email", sa.Text(), nullable=False, unique=True),
            sa.Column("password_hash", sa.Text(), nullable=False),
            sa.Column("created_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.func.now()),
        )
    else:
        user_columns = {column["name"] for column in inspect(bind).get_columns("users")}
        if "created_at" not in user_columns:
            op.add_column("users", sa.Column("created_at", sa.DateTime(timezone=True), server_default=sa.func.now()))

    if "accounts" not in tables:
        op.create_table(
            "accounts",
            sa.Column("account_id", sa.Integer(), primary_key=True, autoincrement=True),
            sa.Column("user_id", sa.Integer(), sa.ForeignKey("users.user_id", ondelete="CASCADE"), nullable=False),
            sa.Column("account_name", sa.String(length=100), nullable=False, server_default="Account"),
            sa.Column("initial_balance", sa.Numeric(15, 2), nullable=False, server_default="0.00"),
            sa.Column("created_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.func.now()),
        )
    else:
        account_columns = {column["name"] for column in inspect(bind).get_columns("accounts")}
        if "account_name" not in account_columns:
            op.add_column("accounts", sa.Column("account_name", sa.String(length=100), nullable=True))
            op.execute("UPDATE accounts SET account_name = 'Account' WHERE account_name IS NULL")
            op.alter_column("accounts", "account_name", nullable=False)
        if "created_at" not in account_columns:
            op.add_column("accounts", sa.Column("created_at", sa.DateTime(timezone=True), server_default=sa.func.now()))

    if "ledger_entries" not in tables:
        op.create_table(
            "ledger_entries",
            sa.Column("entry_id", sa.Integer(), primary_key=True, autoincrement=True),
            sa.Column("account_id", sa.Integer(), sa.ForeignKey("accounts.account_id", ondelete="CASCADE"), nullable=False),
            sa.Column("entry_date", sa.DateTime(timezone=True), nullable=False, server_default=sa.func.now()),
            sa.Column("payer_payee", sa.String(length=255), nullable=False),
            sa.Column("credit", sa.Numeric(15, 2), nullable=False, server_default="0.00"),
            sa.Column("debit", sa.Numeric(15, 2), nullable=False, server_default="0.00"),
        )

    inspector = inspect(bind)
    existing_indexes = {
        table: {index["name"] for index in inspector.get_indexes(table)}
        for table in ("users", "accounts", "ledger_entries")
        if table in inspector.get_table_names()
    }
    if "ix_users_email" not in existing_indexes["users"]:
        op.create_index("ix_users_email", "users", ["email"])
    if "ix_accounts_user_id" not in existing_indexes["accounts"]:
        op.create_index("ix_accounts_user_id", "accounts", ["user_id"])
    for index_name, column_name in (
        ("ix_ledger_entries_account_id", "account_id"),
        ("ix_ledger_entries_entry_date", "entry_date"),
    ):
        if index_name not in existing_indexes["ledger_entries"]:
            op.create_index(index_name, "ledger_entries", [column_name])


def downgrade():
    # This migration may adopt tables with user data created before Alembic.
    # A destructive downgrade would risk deleting that data, so it is a no-op.
    pass
