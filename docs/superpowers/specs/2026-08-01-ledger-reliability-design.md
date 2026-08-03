# Budgie Ledger Reliability and Recovery Design

## Objective

Make Budgie safe for real financial records: deterministic expense allocation, month-local savings, automatic month close, historically correct categories, recoverable backups, graceful Google authentication, and production-oriented security defaults.

## Ledger model

User-entered transactions are the source of truth. Automatic over-limit withdrawals and month-end rollover deposits are system-generated transactions derived from those inputs. Every mutation that can change an allocation rebuilds the affected category-month inside one Room transaction, in chronological order, using each expense's original total amount. Editing, deleting, moving an expense, or changing effective limits therefore cannot leave stale linked withdrawals.

Savings is scoped to a calendar month. A month's savings equals manual deposits plus its system rollover minus its automatic over-limit withdrawals. It is never carried into the next month's Home or Categories state. Summary alone aggregates savings across every month.

Once a month is past, its positive unused balance becomes a deterministic `MONTH_END_ROLLOVER` transaction for that month. Reopening and editing historical data recalculates that rollover. The current and future months are never auto-closed.

## Category history

A category has a stable identity and effective-dated versions. Creation sets the first visible month. Edits and archival create a version effective in the selected month, leaving earlier months unchanged and automatically applying to later months until superseded. Category kind is immutable after creation. Duplicate names are validated without SQLite `REPLACE`, so historical transaction references cannot be orphaned.

## Persistence and migration

Database writes use explicit transactions and conflict strategies that do not delete unrelated rows. Version 5 introduces category versions and system transaction metadata, migrates existing categories without losing records, exports Room schemas, and removes destructive migration fallback. Archive/import operations are validated before an atomic replacement.

## Backup and security

JSON exports are consistent database snapshots with a schema version and validation rules. Local import and Drive restore are supported. Drive backups create timestamped generations, retain a bounded history, and expose real WorkManager status. Authentication cancellation and API errors become visible UI states rather than crashes. CSV formula prefixes are neutralized, exchange rates must be finite positive values in a reasonable range, and unnecessary exported/permission surfaces are removed.

Release signing is configured from an untracked local keystore configuration instead of the Android debug key. Dependency verification and Gradle wrapper checksum metadata are added where available.

## UI and behavior

The top-right settings control toggles Settings open and closed. Historical transaction entry uses an explicit date. Destructive actions require confirmation or undo. Dialogs scroll under small screens, keyboards, and large fonts; controls meet 48dp touch targets. Recurring bills can be created, edited, disabled, and converted into transactions. Large summaries use database aggregates instead of repeatedly scanning the entire ledger during composition.

## Verification

Pure unit tests cover budgeting weeks, chronological resplitting, month-local savings, rollover, validation, and CSV hardening. Room instrumentation tests cover atomic mutations, category history, migrations, and archive round trips. Android lint, release assembly, dependency/secret checks, and ADB installation/UI/auth/backup smoke tests complete the release gate.
