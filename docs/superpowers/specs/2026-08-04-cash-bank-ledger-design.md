# Cash and bank ledger design

## Goal

Let Budgie track Cash and Bank as separate, spendable balances while keeping the
existing aggregate home metrics. Every user-entered income, expense, and savings
deposit can be funded by Cash, Bank, or a split across both. The user can inspect
the split from the Home screen and from the all-time Summary.

## Ledger model

`TransactionEntity` gains `cashAmount` and `bankAmount`. They are non-negative,
sum exactly to `amount`, and default to the full amount in Bank for pre-existing
transactions. Automatic over-limit savings-withdrawal transactions have their
own derived Cash/Bank split. This leaves an immutable, explainable history and
allows ordinary transaction edits to rebuild related automatic withdrawals.

Cash and Bank balances are derived independently from ledger entries. Savings is
also separated into Cash Savings and Bank Savings. A new-month rollover moves each
remaining spendable balance into the matching savings pocket, without carrying
either pocket into the following month, consistent with Budgie's monthly reset.

## Rules

- Income adds its Cash and Bank portions to the matching spendable balance.
- A savings deposit moves its portions from the matching spendable balance into
  the matching savings pocket.
- An expense's selected Cash/Bank proportions are applied to both funding paths.
  Its in-limit portion is removed from the matching spendable balances and its
  over-limit portion is removed from the matching savings pockets. A request is
  rejected if either source cannot cover its required spendable or savings portion.
- Category usage and limits remain combined across Cash and Bank.
- When an expense exceeds a category limit, its automatic withdrawal removes the
  over-limit amount from Cash Savings and Bank Savings in the same ratio as the
  selected expense allocation. This avoids charging that amount to both a
  spendable balance and savings. The transaction is rejected when the
  corresponding savings pockets cannot cover that allocation.
- Savings deposits and expenses can be Cash-only, Bank-only, or Split. A Split
  requires two positive source amounts whose sum equals the entered total.

## UI

The entry overlay keeps its existing transaction-type selection and adds a source
selector: Cash, Bank, or Split. Split shows two source amount inputs and validates
their total inline. Source-specific availability is shown before saving.

Recording a recurring bill opens this same source selector for that occurrence;
the selected allocation is stored on the generated expense rather than silently
defaulting the bill to Bank.

The four Home cards remain aggregate. Tapping one opens a breakdown overlay with
Cash, Bank, total, and a compact proportion indicator. Available Balance, Savings,
Income, and Spent each use their natural source breakdown.

Summary adds all-time Cash/Bank totals for income, spending, and savings without
replacing the existing all-time aggregate metrics.

## Data boundaries

Backup archive models, JSON/CSV export/import, restore validation, Room migration,
and test fixtures carry the two allocation fields. Imported legacy data follows
the same Bank-default migration rule, so totals remain unchanged.

## Error handling and testing

Repository validation is the source of truth for allocation sums, non-negative
values, and per-source funding. The UI mirrors these checks only to give immediate
feedback. Tests cover migration, source balance derivation, split validation,
over-limit savings allocations, editing/deleting linked transactions, archive
round-trips, and the Home/Summary projections.
