package com.example.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Statuses per Section 6 of `APP_SIDE_APPROVAL_SPEC.md`:
 * `NEW | CLAIMED | IGNORED | MATCHED | MANUAL | AMBIGUOUS | EXPIRED | RETRY | FAILED`
 */
enum class SmsStatus {
    NEW,             // واریز معتبر جدید، منتظر تطبیق با سفارش‌های منتظر (GET /sms-pending)
    CLAIMED,         // قفل‌شده قبل از ارسال درخواست شبکه (Claim-first safety)
    IGNORED,         // پیامک غیر واریزی (برداشت، مانده، بدون مبلغ و...)
    MATCHED,         // تطبیق و تأیید موفق در سرور (status = approved | duplicate)
    MANUAL,          // نیازمند بررسی دستی (تأیید خودکار خاموش، بالاتر از سقف، اختلاف ساعت/مبلغ یا 409 سرور)
    AMBIGUOUS,       // چند سفارش منتظر با مبلغ یکسان وجود دارد (I > D) — نیازمند بررسی دستی
    UNKNOWN_DEPOSIT, // واریز ناشناس (مبلغ با هیچ فاکتور فعالی در دیتابیس/سرور تطابق ندارد؛ آمادهٔ تطبیق در صورت استعلام سرور)
    EXPIRED,         // منقضی‌شده پس از گذشت match_window_hours
    RETRY,           // خطای موقت شبکه / عدم اتصال اینترنت — در صف تلاش مجدد خودکار پس از وصل شدن اینترنت
    FAILED           // خطای دائمی (401 توکن/امضا نامعتبر)
}

@Entity(
    tableName = "pending_invoices",
    indices = [Index(value = ["publicId"], unique = true)]
)
data class PendingInvoiceEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val publicId: String,          // شناسه فاکتور در سرور (مثلاً ORD-1042)
    val kind: String = "order",    // "order" | "topup"
    val dueMinor: Long,            // مبلغ دقیق فاکتور به ریال
    val createdMs: Long,           // زمان ثبت فاکتور در سرور
    val syncedAtMs: Long = System.currentTimeMillis(), // زمان دریافت استعلام از سرور
    val early: Boolean = false,
    val status: String = "WAITING", // "WAITING" | "MATCHED" | "EXPIRED"
    val matchedSmsId: Long? = null,
    val matchedAtMs: Long? = null, // زمان تأیید و ثبت نهایی فاکتور
    val bankTitle: String? = null, // نام بانک واریزکننده برای نمایش در لیست فاکتورها
    @ColumnInfo(defaultValue = "'server'")
    val source: String = "server"  // "server" | "local" (ثبت دستی؛ با همگام‌سازی پاک نمی‌شود)
)

@Entity(
    tableName = "sms_records",
    indices = [Index(value = ["fingerprint"], unique = true)]
)
data class SmsRecord(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val fingerprint: String,       // SHA-256 unique fingerprint
    val bank: String,              // originatingAddress (max 32 chars)
    val bankTitle: String,         // نام فارسی بانک برای نمایش در UI
    val body: String,              // متن خام و دست‌نخوردهٔ پیامک
    val normalized: String,        // متن نرمال‌شده
    val amountMinor: Long?,        // مبلغ به ریال (null اگر واریز نباشد)
    val reason: String,            // دلیل رد در پارسر یا دلیل وضعیت
    val status: String = SmsStatus.NEW.name,
    val matchedKind: String? = null, // "order" | "topup"
    val matchedId: String? = null,   // public_id (مثلاً ORD123)
    val receivedMs: Long = System.currentTimeMillis(), // زمان PDU پیامک
    val storedMs: Long = System.currentTimeMillis(),   // زمان ذخیره در گوشی
    val decidedMs: Long? = null,
    val attempts: Int = 0,
    val httpCode: Int? = null,
    val lastError: String? = null,
    val nextRetryAtMs: Long? = null
) {
    val statusEnum: SmsStatus
        get() = runCatching { SmsStatus.valueOf(status) }.getOrDefault(SmsStatus.NEW)

    fun matchedLabelFa(): String? {
        val id = matchedId ?: return null
        return when (matchedKind) {
            "topup" -> "شارژ کیف پول $id"
            "sms-in" -> "ارسال مستقیم (/sms-in): $id"
            else -> "سفارش $id"
        }
    }
}

@Entity(
    tableName = "retry_attempt_events",
    indices = [Index(value = ["attemptedAtMs"]), Index(value = ["smsRecordId"])]
)
data class RetryAttemptEventEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val smsRecordId: Long,
    val attemptedAtMs: Long = System.currentTimeMillis(),
    val succeeded: Boolean,
    val httpCode: Int? = null,
    val isAutoRetry: Boolean = true
)
