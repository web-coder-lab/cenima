'use strict';

const { Pool } = require('pg');
if (!process.env.DATABASE_URL) throw new Error('Set DATABASE_URL to the PostgreSQL connection string.');
const pool = new Pool({
  connectionString: process.env.DATABASE_URL,
  options: '-c search_path=cinema',
  max: 10,
  idleTimeoutMillis: 30000,
  connectionTimeoutMillis: 10000
});
pool.on('error', error => console.error('Unexpected PostgreSQL pool error:', error));
const q = (text, args) => pool.query(text, args);

async function init() {
  await pool.query('CREATE SCHEMA IF NOT EXISTS cinema');
  await pool.query(`
    CREATE TABLE IF NOT EXISTS members (
      id SERIAL PRIMARY KEY,
      name TEXT NOT NULL,
      password_hash TEXT NOT NULL,
      dp TEXT
    );
    CREATE UNIQUE INDEX IF NOT EXISTS members_name ON members(lower(name));
    CREATE TABLE IF NOT EXISTS sessions (
      token_hash TEXT PRIMARY KEY,
      member_id INT REFERENCES members(id) ON DELETE CASCADE,
      expires_at TIMESTAMPTZ NOT NULL
    );
    CREATE TABLE IF NOT EXISTS seats (
      seat INT PRIMARY KEY CHECK (seat BETWEEN 1 AND 8),
      member_id INT NOT NULL UNIQUE REFERENCES members(id) ON DELETE CASCADE
    );
    CREATE TABLE IF NOT EXISTS movie (
      id INT PRIMARY KEY,
      data TEXT NOT NULL
    );
    CREATE TABLE IF NOT EXISTS messages (
      id SERIAL PRIMARY KEY,
      name TEXT NOT NULL,
      text TEXT NOT NULL,
      at TIMESTAMPTZ NOT NULL DEFAULT now()
    );
    CREATE TABLE IF NOT EXISTS removed (token_hash TEXT PRIMARY KEY);
    DELETE FROM sessions WHERE expires_at < now();
  `);
}

async function claimSeat(memberId, seat) {
  const client = await pool.connect();
  try {
    await client.query('BEGIN');
    await client.query('DELETE FROM seats WHERE member_id=$1', [memberId]);
    const result = await client.query(
      'INSERT INTO seats(seat,member_id) VALUES($1,$2) ON CONFLICT DO NOTHING',
      [seat, memberId]
    );
    await client.query(result.rowCount ? 'COMMIT' : 'ROLLBACK');
    return result.rowCount === 1;
  } catch (error) {
    await client.query('ROLLBACK');
    throw error;
  } finally {
    client.release();
  }
}

async function addMember(name, passwordHash) {
  const client = await pool.connect();
  try {
    await client.query('BEGIN');
    await client.query('SELECT pg_advisory_xact_lock(731905::bigint)');
    const result = await client.query('SELECT count(*)::int AS total FROM members');
    if (result.rows[0].total >= 8) {
      await client.query('ROLLBACK');
      return { full: true };
    }
    await client.query('INSERT INTO members(name,password_hash) VALUES($1,$2)', [name, passwordHash]);
    await client.query('COMMIT');
    return { full: false };
  } catch (error) {
    await client.query('ROLLBACK');
    throw error;
  } finally {
    client.release();
  }
}

module.exports = { q, init, claimSeat, addMember };
