package com.UsagiSoda.StickerHop.whatsapp

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.UsagiSoda.StickerHop.BuildConfig

object WhatsAppHelper {
    private const val CONSUMER_WHATSAPP_PACKAGE = "com.whatsapp"
    private const val SMB_WHATSAPP_PACKAGE = "com.whatsapp.w4b"
    private const val ACTION_ENABLE_STICKER_PACK = "com.whatsapp.intent.action.ENABLE_STICKER_PACK"
    private const val EXTRA_STICKER_PACK_ID = "sticker_pack_id"
    private const val EXTRA_STICKER_PACK_AUTHORITY = "sticker_pack_authority"
    private const val EXTRA_STICKER_PACK_NAME = "sticker_pack_name"
    private const val EXTRA_VALIDATION_ERROR = "validation_error"

    private const val AUTHORITY_QUERY_PARAM = "authority"
    private const val IDENTIFIER_QUERY_PARAM = "identifier"
    private const val WHITELIST_PROVIDER_SUFFIX = ".provider.sticker_whitelist_check"
    private const val WHITELIST_PATH = "is_whitelisted"

    fun isWhatsAppInstalled(context: Context): Boolean {
        return isPackageInstalled(context, CONSUMER_WHATSAPP_PACKAGE) ||
            isPackageInstalled(context, SMB_WHATSAPP_PACKAGE)
    }

    fun isPackWhitelisted(context: Context, identifier: String): Boolean {
        return isWhitelistedInApp(context, CONSUMER_WHATSAPP_PACKAGE, identifier) ||
            isWhitelistedInApp(context, SMB_WHATSAPP_PACKAGE, identifier)
    }

    fun createAddPackIntent(identifier: String, packName: String): Intent {
        return Intent(ACTION_ENABLE_STICKER_PACK).apply {
            putExtra(EXTRA_STICKER_PACK_ID, identifier)
            putExtra(EXTRA_STICKER_PACK_AUTHORITY, BuildConfig.CONTENT_PROVIDER_AUTHORITY)
            putExtra(EXTRA_STICKER_PACK_NAME, packName)
        }
    }

    fun extractValidationError(data: Intent?): String? {
        return data?.getStringExtra(EXTRA_VALIDATION_ERROR)?.takeIf { it.isNotBlank() }
    }

    private fun isWhitelistedInApp(
        context: Context,
        whatsappPackage: String,
        identifier: String
    ): Boolean {
        if (!isPackageInstalled(context, whatsappPackage)) return false
        val uri = Uri.Builder()
            .scheme("content")
            .authority(whatsappPackage + WHITELIST_PROVIDER_SUFFIX)
            .appendPath(WHITELIST_PATH)
            .appendQueryParameter(AUTHORITY_QUERY_PARAM, BuildConfig.CONTENT_PROVIDER_AUTHORITY)
            .appendQueryParameter(IDENTIFIER_QUERY_PARAM, identifier)
            .build()

        return runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getInt(0) == 1
                } else {
                    false
                }
            } ?: false
        }.getOrDefault(false)
    }

    private fun isPackageInstalled(context: Context, packageName: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, 0)
            }
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }
}
