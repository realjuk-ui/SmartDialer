package kr.smartdialer.data.db

import android.content.Context
import androidx.room.*
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Database(entities = [CallEntity::class, RecordingEntity::class, CallLinkEntity::class,
    TranscriptEntity::class, SegmentEntity::class, SummaryEntity::class, TaskEntity::class,
    ImportBatchEntity::class, ImportItemEntity::class, JobEntity::class, SettingEntity::class,
    SpeedDialEntity::class, BlockRuleEntity::class], version = 1, exportSchema = true)
abstract class DialerDatabase : RoomDatabase() {
    abstract fun dao(): DialerDao
    companion object {
        /** No destructive fallback: future versions must ship explicit, tested migrations. */
        fun open(context: Context, passphrase: ByteArray, name: String = "dialer.db"): DialerDatabase {
            require(passphrase.size >= 32)
            System.loadLibrary("sqlcipher")
            return Room.databaseBuilder(context.applicationContext, DialerDatabase::class.java, name)
                .openHelperFactory(SupportOpenHelperFactory(passphrase))
                .build()
        }
    }
}
