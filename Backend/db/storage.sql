-- For reference

-- Create users table
CREATE TABLE users (
    user_id SMALLSERIAL PRIMARY KEY,
    username VARCHAR(255) NOT NULL UNIQUE,
    email TEXT NOT NULL UNIQUE,
    password_hash TEXT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP
);

-- Create accounts table
CREATE TABLE accounts (
    account_id SMALLSERIAL PRIMARY KEY,
    user_id INT REFERENCES users(user_id) ON DELETE CASCADE,
    account_name VARCHAR(100) NOT NULL DEFAULT 'AzadSawMill',
    initial_balance NUMERIC(15, 2) DEFAULT 0.00,
    created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP
);

-- Create core ledger entries table
CREATE TABLE ledger_entries (
    entry_id SERIAL PRIMARY KEY,
    account_id INT REFERENCES accounts(account_id) ON DELETE CASCADE,
    entry_date TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP,
    payer_payee VARCHAR(255) NOT NULL,
    credit NUMERIC(15, 2) DEFAULT 0.00,
    debit NUMERIC(15, 2) DEFAULT 0.00
);