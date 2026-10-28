#!/usr/bin/env node
/**
 * Imports a bank statement's debits into a household as shared expenses.
 *
 *   GOOGLE_APPLICATION_CREDENTIALS=/path/to/serviceAccount.json \
 *     node tools/import-bank-statement.js <statement.txt> --email you@example.com \
 *       [--skip <pattern>] [--apply]
 *
 * DRY RUN BY DEFAULT: prints every row it would write, its category and the totals, and
 * writes nothing. Pass --apply to write. Without --email it lists the households and their
 * members so you can find the right account.
 *
 * Input: the statement as copied from net banking, one transaction per line, columns separated
 * by three or more spaces (descriptions themselves contain double spaces):
 *
 *   date  description  reference  value-date  debit-or-credit  balance
 *
 * Three rules worth knowing:
 *
 *  - **Debit vs credit comes from the running balance**, not column spacing: a row is a debit
 *    when `previous - amount = balance`. Spacing is only used for the first row, and every row
 *    must reconcile or the script refuses to continue — a misread amount cannot slip through.
 *  - **Re-runnable.** Each document id is `bank_<reference>`, written with create(): an id that
 *    already exists is reported and skipped, never overwritten. A second run adds nothing, and
 *    an expense you have since edited in the app is left alone.
 *  - **Wire format matches the clients** (web/src/data/expenses.ts `encode`): epoch-millis
 *    dates (never a Timestamp) and an explicit `scope`, which the read rule tests literally.
 *
 * Skipped: credits (the app has no income type), card bill payments (IB BILLPAY — the card
 * purchases are the spending), ATM withdrawals (NWD — the cash is spent later), and any row
 * whose description matches --skip (a case-insensitive pattern), e.g. transfers to someone
 * already in the household, which move money without spending it.
 */

const fs = require('fs');
const { initializeApp } = require('firebase-admin/app');
const { getAuth } = require('firebase-admin/auth');
const { getFirestore } = require('firebase-admin/firestore');

const PROJECT_ID = process.env.FIRESTORE_PROJECT || 'expense-tracker-8005e';
const APPLY = process.argv.includes('--apply');
const arg = (name) => {
  const index = process.argv.indexOf(name);
  return index > -1 ? process.argv[index + 1] : undefined;
};
const FILE = process.argv[2];
const EMAIL = arg('--email');
const HOUSEHOLD = arg('--household');
const SKIP = arg('--skip') ? new RegExp(arg('--skip'), 'i') : null;
const SCOPE = 'shared';

initializeApp({ projectId: PROJECT_ID });
const db = getFirestore();

// ---------------------------------------------------------------------------------------------
// Parsing

const ROW =
  /^(\d\d)\/(\d\d)\/(\d\d)\s{3,}(.+?)\s{3,}(\S+)\s{3,}\d\d\/\d\d\/\d\d(\s{3,})([\d.]+)\s{3,}([\d.]+)\s*$/;

const cents = (value) => Math.round(Number(value) * 100);

function parse(text) {
  const rows = [];
  let previous = null;
  text.split('\n').forEach((line, index) => {
    if (line.trim() === '') return;
    const m = ROW.exec(line);
    if (!m) throw new Error(`Line ${index + 1} is not a statement row:\n  ${line}`);
    const [, dd, mm, yy, description, reference, gap, amountText, balanceText] = m;
    const amount = cents(amountText);
    const balance = cents(balanceText);

    let isDebit;
    if (previous == null) {
      // An empty debit column leaves a double-width gap before a credit.
      isDebit = gap.length < 8;
    } else if (previous - amount === balance) {
      isDebit = true;
    } else if (previous + amount === balance) {
      isDebit = false;
    } else {
      throw new Error(
        `Line ${index + 1} does not reconcile: ${previous / 100} ± ${amount / 100} ≠ ${balance / 100}`,
      );
    }
    previous = balance;
    rows.push({ line: index + 1, dd: +dd, mm: +mm, yyyy: 2000 + +yy, description, reference, amount, isDebit });
  });
  return rows;
}

// ---------------------------------------------------------------------------------------------
// Classification

function skipReason(row) {
  if (!row.isDebit) return 'credit (no income type)';
  if (row.description.startsWith('IB BILLPAY')) return 'card bill payment';
  if (row.description.startsWith('NWD-')) return 'ATM withdrawal';
  if (SKIP && SKIP.test(row.description)) return `matches --skip`;
  return null;
}

/** First match wins. Tested against the whole description (merchant and bank remark). */
const CATEGORY_RULES = [
  [/WATER BILL/, 'Bills'],
  [/HOSPITAL|TABLET|MEDICAL|DRUG/, 'Medical'],
  [/VEGETABLE|-VEG$/, 'Vegetables'],
  [/AQUA|-WATER$/, 'Water Can'],
  [/CINEMA/, 'Entertainment'],
  [/CHICKEN|MALIGAI/, 'Groceries'],
  [/-FOOD$|HOTEL|TEA SHOP|SNACKS|J SUDHA/, 'Food'],
  [/SHOPPING|READYMADE/, 'Shopping'],
  [/RECHARGE/, 'Mobile & Internet'],
  [/GOOGLE INDIA DIGITAL.*TOLL/, 'Transport'],
];

const categoryFor = (row) => CATEGORY_RULES.find(([pattern]) => pattern.test(row.description))?.[1] ?? 'Misc';

const titleCase = (text) =>
  text
    .toLowerCase()
    .replace(/\s+/g, ' ')
    .trim()
    .replace(/\b\w/g, (c) => c.toUpperCase());

/** Remarks that say nothing about the purchase. */
const NOISE = /^(UPI|PAID VIA SUPERMONE|STATICQR|HOLDER|CARD|[\d\s]+Z?)$/;

function notesFor(row) {
  const d = row.description;
  if (d.startsWith('UPI-')) {
    // UPI-<merchant>-<vpa>-<ifsc>-<rrn>-<remark>. The VPA can itself contain dashes, so the
    // remark is whatever follows the 12-digit RRN.
    const merchant = d.slice(4).split('-')[0];
    const remark = (/-\d{12}-(.*)$/.exec(d)?.[1] ?? '').trim();
    return NOISE.test(remark) ? titleCase(merchant) : `${titleCase(merchant)} · ${titleCase(remark)}`;
  }
  if (d.startsWith('POS ')) {
    // POS <card> <terminal> <date> <time> <place> <merchant>
    return `${titleCase(d.split(/\s+/).slice(5).join(' '))} (card)`;
  }
  return titleCase(d);
}

const paymentFor = (row) => (row.description.startsWith('UPI-') ? 'upi' : '');

/** Local midday, as the clients' date pickers write it, so no time zone moves it a day. */
const dateMillis = (row) => new Date(row.yyyy, row.mm - 1, row.dd, 12, 0, 0, 0).getTime();

// ---------------------------------------------------------------------------------------------

async function listHouseholds() {
  const households = await db.collection('households').get();
  for (const household of households.docs) {
    console.log(`${household.id}  "${household.get('name') || '(unnamed)'}"`);
    for (const uid of household.get('memberUids') || []) {
      const user = await db.collection('users').doc(uid).get();
      console.log(`    ${user.get('email') || '(no email)'}  ${user.get('displayName') || ''}  ${uid}`);
    }
  }
  console.log('\nRe-run with --email <one of the addresses above>.');
}

(async () => {
  if (!FILE) throw new Error('Usage: node tools/import-bank-statement.js <statement.txt> --email <you> [--apply]');

  console.log(`project: ${PROJECT_ID}`);
  console.log(APPLY ? 'mode:    APPLY (writing)' : 'mode:    DRY RUN (no writes)');
  console.log('');

  if (!EMAIL) return listHouseholds();

  const user = await getAuth().getUserByEmail(EMAIL);
  const profile = await db.collection('users').doc(user.uid).get();
  const addedByName = profile.get('displayName') || user.displayName || EMAIL;

  const memberOf = await db.collection('households').where('memberUids', 'array-contains', user.uid).get();
  const candidates = memberOf.docs.filter((d) => !HOUSEHOLD || d.id === HOUSEHOLD);
  if (candidates.length !== 1) {
    console.log(`${EMAIL} belongs to ${memberOf.size} household(s):`);
    memberOf.docs.forEach((d) => console.log(`  ${d.id}  "${d.get('name')}"`));
    throw new Error(candidates.length === 0 ? 'No matching household.' : 'Pick one with --household <id>.');
  }
  const household = candidates[0];
  console.log(`account:   ${EMAIL}  (${addedByName})`);
  console.log(`household: "${household.get('name')}"  ${household.id}`);
  console.log('');

  // The household's own category ids, so rows land in the categories its members already have.
  const categories = await household.ref.collection('categories').get();
  const idByName = new Map(categories.docs.map((d) => [String(d.get('name') || '').trim().toLowerCase(), d.id]));

  const rows = parse(fs.readFileSync(FILE, 'utf8'));
  const now = Date.now();
  const toWrite = [];
  const skipped = [];

  for (const row of rows) {
    const reason = skipReason(row);
    if (reason) {
      skipped.push({ row, reason });
      continue;
    }
    const categoryName = categoryFor(row);
    toWrite.push({
      id: `bank_${row.reference}`,
      row,
      data: {
        amount: row.amount / 100,
        categoryId: idByName.get(categoryName.toLowerCase()) || '',
        categoryName,
        date: dateMillis(row),
        notes: notesFor(row),
        addedBy: user.uid,
        addedByName,
        createdAt: now,
        updatedAt: now,
        paymentMethod: paymentFor(row),
        scope: SCOPE,
      },
    });
  }

  const pad = (s, n) => String(s).padEnd(n);
  console.log(`${pad('date', 11)}${pad('amount', 11)}${pad('category', 19)}${pad('pay', 5)}notes`);
  for (const { row, data } of toWrite) {
    const date = `${String(row.dd).padStart(2, '0')}/${String(row.mm).padStart(2, '0')}/${row.yyyy}`;
    const missing = data.categoryId === '' ? '  (category not in household)' : '';
    console.log(
      `${pad(date, 11)}${pad(data.amount.toFixed(2), 11)}${pad(data.categoryName, 19)}${pad(data.paymentMethod || '—', 5)}${data.notes}${missing}`,
    );
  }

  const byCategory = new Map();
  toWrite.forEach(({ data }) => byCategory.set(data.categoryName, (byCategory.get(data.categoryName) || 0) + data.amount));
  console.log('\nby category:');
  [...byCategory].sort((a, b) => b[1] - a[1]).forEach(([name, total]) => console.log(`  ${pad(name, 19)}${total.toFixed(2)}`));

  console.log('\nskipped:');
  skipped.forEach(({ row, reason }) =>
    console.log(`  line ${pad(row.line, 3)} ${pad((row.amount / 100).toFixed(2), 10)} ${pad(reason, 26)} ${row.description.slice(0, 50)}`),
  );

  const total = toWrite.reduce((sum, { row }) => sum + row.amount, 0) / 100;
  console.log(`\nrows: ${rows.length}   to write: ${toWrite.length}   skipped: ${skipped.length}   total: ${total.toFixed(2)}`);

  if (!APPLY) {
    console.log('\nDry run. Re-run with --apply to write.');
    return;
  }

  const expenses = household.ref.collection('expenses');
  let created = 0;
  let existing = 0;
  for (const { id, data } of toWrite) {
    try {
      await expenses.doc(id).create(data);
      created += 1;
    } catch (err) {
      // ALREADY_EXISTS: imported on an earlier run. Leave it as it is.
      if (err && err.code === 6) existing += 1;
      else throw err;
    }
  }
  console.log(`\ncreated: ${created}   already present (left untouched): ${existing}`);
})().catch((err) => {
  const message = String(err && err.message);
  if (message.includes('Could not load the default credentials') || message.includes('NO_ADC_FOUND')) {
    console.error('');
    console.error('No credentials. This script writes to Firestore as an administrator, so it');
    console.error('needs a service account:');
    console.error('');
    console.error('  GOOGLE_APPLICATION_CREDENTIALS=/path/to/key.json \\');
    console.error('    node tools/import-bank-statement.js <statement.txt> --email <you>');
    console.error('');
    console.error('That key is a full-access credential for the project. Do not commit it.');
    process.exit(1);
  }
  console.error(err && err.message ? `\n${err.message}` : err);
  process.exit(1);
});
