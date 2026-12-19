package com.arthak.app

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.time.LocalDate
import java.time.ZoneId

/** Broader defaults, most common first: specific details belong in a tag or custom head, not more overlapping heads. */
val DEFAULT_EXPENSE_CATEGORIES = listOf(
    "Food & drinks", "Groceries", "Transport", "Travel",
    "Utilities", "Rent & household", "Shopping", "Personal care",
    "Health", "Entertainment", "Subscriptions", "Education",
    "Gifts & charity", "Family & kids", "Pets", "Investments", "Other"
)
val DEFAULT_INCOME_CATEGORIES = listOf(
    "Salary", "Stipend", "Pocket money", "Freelance", "Refunds", "Cashback", "Interest", "Dividends", "Rent received", "Gifts", "Other"
)

/** Frozen old list: historical migrations must keep behaving as they did when shipped. */
private val LEGACY_EXPENSE_CATEGORIES = listOf(
    "Food & Dining", "Groceries", "Auto & Transport", "Bills & Utilities",
    "Coffee & Snacks", "Vegetables & Fruits", "Milk & Dairy", "Gas & Fuel", "Travel",
    "Mobile Recharge", "Phone & Internet", "Electricity", "Water", "Gas Cylinder", "Rent", "EMI & Loans",
    "Shopping", "Clothing", "Household", "Laundry", "Entertainment", "Online Subscriptions",
    "Personal Care", "Health & Insurance", "Medicines", "Insurance Premium", "Fitness",
    "Education", "Books", "Stationery", "Home & Repairs", "Gifts & Donations", "Family & Kids", "Pets",
    "Investments", "Taxes & Fees", "Bank Charges", "Other"
)

/** Frozen income list: old migrations must seed exactly the names they shipped with. */
private val LEGACY_INCOME_CATEGORIES = listOf(
    "Salary", "Stipend", "Pocket Money", "Freelance", "Refunds", "Cashback", "Interest", "Dividends", "Rent Received", "Gifts", "Other"
)

/** Used in v1->2, before the icon column exists. */
private fun seedCategories(
    db: SupportSQLiteDatabase,
    expense: List<String> = DEFAULT_EXPENSE_CATEGORIES,
    income: List<String> = DEFAULT_INCOME_CATEGORIES
) {
    expense.forEach { db.execSQL("INSERT OR IGNORE INTO categories(name,kind) VALUES(?, 'EXPENSE')", arrayOf<Any>(it)) }
    income.forEach { db.execSQL("INSERT OR IGNORE INTO categories(name,kind) VALUES(?, 'INCOME')", arrayOf<Any>(it)) }
}

/** Used from v6 onward: adds heads and fills icons only where the user has not chosen one. */
private fun seedCategoriesWithIcons(
    db: SupportSQLiteDatabase,
    expense: List<String> = DEFAULT_EXPENSE_CATEGORIES,
    income: List<String> = DEFAULT_INCOME_CATEGORIES
) {
    expense.forEach { name ->
        db.execSQL("INSERT OR IGNORE INTO categories(name,kind,icon) VALUES(?, 'EXPENSE', ?)", arrayOf<Any>(name, defaultHeadIcon(name, "EXPENSE")))
        db.execSQL("UPDATE categories SET icon=? WHERE name=? AND kind='EXPENSE' AND icon=''", arrayOf<Any>(defaultHeadIcon(name, "EXPENSE"), name))
    }
    income.forEach { name ->
        db.execSQL("INSERT OR IGNORE INTO categories(name,kind,icon) VALUES(?, 'INCOME', ?)", arrayOf<Any>(name, defaultHeadIcon(name, "INCOME")))
        db.execSQL("UPDATE categories SET icon=? WHERE name=? AND kind='INCOME' AND icon=''", arrayOf<Any>(defaultHeadIcon(name, "INCOME"), name))
    }
}

/** Known heads get their familiar order; custom heads keep the row order already assigned. */
private fun assignHeadOrder(
    db: SupportSQLiteDatabase,
    expense: List<String> = DEFAULT_EXPENSE_CATEGORIES,
    income: List<String> = DEFAULT_INCOME_CATEGORIES
) {
    expense.forEachIndexed { i, name ->
        db.execSQL("UPDATE categories SET sortOrder=? WHERE name=? AND kind='EXPENSE'", arrayOf<Any>(i, name))
    }
    income.forEachIndexed { i, name ->
        db.execSQL("UPDATE categories SET sortOrder=? WHERE name=? AND kind='INCOME'", arrayOf<Any>(i, name))
    }
}

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `pending` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `time` INTEGER NOT NULL, `pkg` TEXT NOT NULL, `label` TEXT NOT NULL, `accountId` INTEGER NOT NULL, `amount` REAL, `merchant` TEXT)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `recurring` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, `amount` REAL NOT NULL, `merchant` TEXT NOT NULL, `note` TEXT NOT NULL, `category` TEXT NOT NULL, `accountId` INTEGER NOT NULL, `toAccountId` INTEGER, `tag` TEXT NOT NULL, `excludeFromBudget` INTEGER NOT NULL, `freq` TEXT NOT NULL, `nextDue` INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `categories` (`name` TEXT NOT NULL, `kind` TEXT NOT NULL, PRIMARY KEY(`name`, `kind`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `daymarks` (`date` INTEGER NOT NULL, PRIMARY KEY(`date`))")
        seedCategories(db, LEGACY_EXPENSE_CATEGORIES, LEGACY_INCOME_CATEGORIES)
        db.execSQL("INSERT OR IGNORE INTO categories(name,kind) SELECT DISTINCT category,'EXPENSE' FROM transactions WHERE type='EXPENSE'")
        db.execSQL("INSERT OR IGNORE INTO categories(name,kind) SELECT DISTINCT category,'INCOME' FROM transactions WHERE type='INCOME'")
    }
}

/** v3: account card colours, transaction creation time (for time-of-day suggestions), head icons. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE accounts ADD COLUMN color INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE transactions ADD COLUMN createdAt INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE categories ADD COLUMN icon TEXT NOT NULL DEFAULT ''")
    }
}

/** v4: people & splits, trip routes, itemised bills. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `persons` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL)")
        db.execSQL("ALTER TABLE transactions ADD COLUMN personId INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE transactions ADD COLUMN owed REAL NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE transactions ADD COLUMN routeFrom TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE transactions ADD COLUMN routeTo TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE transactions ADD COLUMN items TEXT NOT NULL DEFAULT ''")
    }
}

/** v5: person details and the larger set of well-known heads. */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE persons ADD COLUMN relation TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE persons ADD COLUMN phone TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE persons ADD COLUMN note TEXT NOT NULL DEFAULT ''")
        seedCategories(db, LEGACY_EXPENSE_CATEGORIES, LEGACY_INCOME_CATEGORIES)
    }
}

/**
 * v6: recycle bin, local change history, account archive/default flags,
 * predefined-head repair with icons, and removal of Portfolio accounts.
 * Existing ASSET accounts are converted to BANK so no transaction is lost.
 */
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE accounts ADD COLUMN archived INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE accounts ADD COLUMN isDefault INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE accounts SET type='BANK' WHERE type='ASSET'")
        db.execSQL("CREATE TABLE IF NOT EXISTS `deleted_txns` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, `amount` REAL NOT NULL, `merchant` TEXT NOT NULL, `note` TEXT NOT NULL, `date` INTEGER NOT NULL, `category` TEXT NOT NULL, `accountId` INTEGER NOT NULL, `toAccountId` INTEGER, `tag` TEXT NOT NULL, `excludeFromBudget` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `personId` INTEGER NOT NULL, `owed` REAL NOT NULL, `routeFrom` TEXT NOT NULL, `routeTo` TEXT NOT NULL, `items` TEXT NOT NULL, `deletedAt` INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `change_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `entity` TEXT NOT NULL, `entityId` INTEGER NOT NULL, `action` TEXT NOT NULL, `payload` TEXT NOT NULL, `changedAt` INTEGER NOT NULL)")
        seedCategoriesWithIcons(db, LEGACY_EXPENSE_CATEGORIES, LEGACY_INCOME_CATEGORIES)
    }
}

/** v7: local person photos and rare occasion groups. */
val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE persons ADD COLUMN photoUri TEXT NOT NULL DEFAULT ''")
        db.execSQL("CREATE TABLE IF NOT EXISTS `occasion_groups` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `group_members` (`groupId` INTEGER NOT NULL, `personId` INTEGER NOT NULL, PRIMARY KEY(`groupId`, `personId`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `group_debts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `groupId` INTEGER NOT NULL, `fromPersonId` INTEGER NOT NULL, `toPersonId` INTEGER NOT NULL, `amount` REAL NOT NULL, `settled` INTEGER NOT NULL DEFAULT 0)")
    }
}

/** v8: full trips, their people/debts, and a safe transaction-to-trip link. */
val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE transactions ADD COLUMN tripId INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE deleted_txns ADD COLUMN tripId INTEGER NOT NULL DEFAULT 0")
        db.execSQL("CREATE TABLE IF NOT EXISTS `trips` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `place` TEXT NOT NULL, `startDate` INTEGER NOT NULL, `endDate` INTEGER NOT NULL, `budget` REAL NOT NULL, `note` TEXT NOT NULL, `archived` INTEGER NOT NULL DEFAULT 0, `createdAt` INTEGER NOT NULL, `spent` REAL NOT NULL DEFAULT 0)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `trip_members` (`tripId` INTEGER NOT NULL, `personId` INTEGER NOT NULL, PRIMARY KEY(`tripId`, `personId`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `trip_debts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `tripId` INTEGER NOT NULL, `fromPersonId` INTEGER NOT NULL, `toPersonId` INTEGER NOT NULL, `amount` REAL NOT NULL, `settled` INTEGER NOT NULL DEFAULT 0, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
    }
}

/** v9: heads get an explicit order and a hidden flag. Existing history is untouched. */
val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE categories ADD COLUMN sortOrder INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE categories ADD COLUMN hidden INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE categories SET sortOrder = rowid")
        assignHeadOrder(db, LEGACY_EXPENSE_CATEGORIES, LEGACY_INCOME_CATEGORIES)
    }
}

/** v10: repeating entries can be paused for a month or a custom while. */
val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE recurring ADD COLUMN pausedUntil INTEGER NOT NULL DEFAULT 0")
    }
}

/** v11: credit-card billing cycles and optional per-statement minimum due. Additive only. */
val MIGRATION_10_11 = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `card_cycle_settings` (" +
                "`accountId` INTEGER NOT NULL, `effectiveFrom` INTEGER NOT NULL, " +
                "`statementDay` INTEGER NOT NULL, `dueRule` TEXT NOT NULL, `dueValue` INTEGER NOT NULL, " +
                "`notifyEnabled` INTEGER NOT NULL, `notifyDaysBefore` INTEGER NOT NULL, " +
                "PRIMARY KEY(`accountId`, `effectiveFrom`))"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `statement_meta` (" +
                "`accountId` INTEGER NOT NULL, `periodEnd` INTEGER NOT NULL, `minimumDue` REAL, " +
                "PRIMARY KEY(`accountId`, `periodEnd`))"
        )
    }
}

/**
 * v12: Committed / Planned / Open budgets. Additive only: every existing row survives.
 *
 * Existing monthly caps become Planned with the same cap, daily-only caps become a monthly
 * Planned cap of daily × days this month (the old D| row stays for backups), everything else
 * stays Open, and B is seeded once from the old overall value or from a quiet estimate.
 */
val MIGRATION_11_12 = object : Migration(11, 12) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE transactions ADD COLUMN commitmentId INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE transactions ADD COLUMN commitmentOptOut INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE transactions ADD COLUMN isRefund INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE deleted_txns ADD COLUMN commitmentId INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE deleted_txns ADD COLUMN commitmentOptOut INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE deleted_txns ADD COLUMN isRefund INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE categories ADD COLUMN budgetRole TEXT NOT NULL DEFAULT 'OPEN'")
        db.execSQL("ALTER TABLE categories ADD COLUMN dueDay INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE categories ADD COLUMN budgetExcluded INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `commitments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, `month` TEXT NOT NULL, `amount` REAL NOT NULL, " +
                "`dueDay` INTEGER NOT NULL DEFAULT 0, `createdAt` INTEGER NOT NULL)"
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_commitments_name_month` ON `commitments` (`name`, `month`)")

        // 1) A monthly cap the user already set is now a Planned cap, unchanged.
        db.execSQL(
            "UPDATE categories SET budgetRole='PLANNED' WHERE kind='EXPENSE' AND name IN " +
                "(SELECT name FROM budgets WHERE amount > 0 AND name != '$OVERALL' AND name NOT LIKE '$DAY_PREFIX%')"
        )

        // 2) A daily-only cap becomes a monthly Planned cap. The old row is kept untouched.
        val days = LocalDate.now().lengthOfMonth()
        val daily = mutableListOf<Pair<String, Double>>()
        db.query(
            "SELECT name, amount FROM budgets WHERE amount > 0 AND name LIKE '$DAY_PREFIX%' AND name != '$DAY_OVERALL'"
        ).use { c ->
            while (c.moveToNext()) daily += c.getString(0).removePrefix(DAY_PREFIX) to c.getDouble(1)
        }
        daily.forEach { (name, perDay) ->
            val hasMonthly = db.query("SELECT 1 FROM budgets WHERE name = ?", arrayOf<Any>(name))
                .use { it.moveToFirst() }
            if (!hasMonthly) {
                db.execSQL("INSERT OR REPLACE INTO budgets(name, amount) VALUES(?, ?)", arrayOf<Any>(name, perDay * days))
            }
            db.execSQL("UPDATE categories SET budgetRole='PLANNED' WHERE kind='EXPENSE' AND name = ?", arrayOf<Any>(name))
        }

        // 3) Seed B once: the old overall value, else caps + last month's Open spending.
        val overall = db.query("SELECT amount FROM budgets WHERE name = '$OVERALL'")
            .use { if (it.moveToFirst()) it.getDouble(0) else null }
        if (overall == null || overall <= 0.0) {
            val plannedSum = db.query(
                "SELECT COALESCE(SUM(b.amount), 0) FROM budgets b " +
                    "JOIN categories c ON c.name = b.name AND c.kind = 'EXPENSE' " +
                    "WHERE c.budgetRole = 'PLANNED' AND b.name NOT LIKE '$DAY_PREFIX%' AND b.name != '$OVERALL'"
            ).use { if (it.moveToFirst()) it.getDouble(0) else 0.0 }
            val today = LocalDate.now()
            val thisMonth = today.withDayOfMonth(1)
            val zone = ZoneId.systemDefault()
            val from = thisMonth.minusMonths(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val to = thisMonth.atStartOfDay(zone).toInstant().toEpochMilli()
            val openSpend = db.query(
                "SELECT COALESCE(SUM(t.amount), 0) FROM transactions t " +
                    "JOIN categories c ON c.name = t.category AND c.kind = 'EXPENSE' " +
                    "WHERE t.type = 'EXPENSE' AND t.excludeFromBudget = 0 AND c.budgetRole = 'OPEN' " +
                    "AND t.date >= ? AND t.date < ?",
                arrayOf<Any>(from, to)
            ).use { if (it.moveToFirst()) it.getDouble(0) else 0.0 }
            val seeded = seedMonthlyBudget(null, plannedSum, openSpend)
            if (seeded > 0.0) {
                db.execSQL("INSERT OR REPLACE INTO budgets(name, amount) VALUES('$OVERALL', ?)", arrayOf<Any>(seeded))
            }
        }
    }
}

/** v13: standing per-head daily targets that only lower a head's derived Safe today share. */
val MIGRATION_12_13 = object : Migration(12, 13) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `daily_limits` (" +
                "`head` TEXT NOT NULL, `month` TEXT NOT NULL, `amount` REAL NOT NULL, " +
                "PRIMARY KEY(`head`, `month`))"
        )
    }
}

@Database(
    entities = [Account::class, Txn::class, Budget::class, Pending::class, Recurring::class,
        Category::class, DayMark::class, Person::class, DeletedTxn::class, ChangeHistory::class,
        OccasionGroup::class, GroupMember::class, GroupDebt::class,
        Trip::class, TripMember::class, TripDebt::class,
        CardCycleSetting::class, StatementMeta::class, Commitment::class, DailyLimit::class],
    version = 13, exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): LedgerDao

    companion object {
        @Volatile private var inst: AppDatabase? = null

        fun get(c: Context): AppDatabase = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(c.applicationContext, AppDatabase::class.java, "ledger.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13)
                .addCallback(object : RoomDatabase.Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("INSERT INTO accounts(name,type,openingBalance,color,archived,isDefault) VALUES('Cash','CASH',0.0,2,0,1)")
                        db.execSQL("INSERT INTO accounts(name,type,openingBalance,color,archived,isDefault) VALUES('Bank Account','BANK',0.0,0,0,0)")
                        seedCategoriesWithIcons(db)
                        assignHeadOrder(db)
                    }
                })
                .build().also { inst = it }
        }
    }
}
