package com.mischief.launcher.data

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract

/** A contact matching the search: tap to open their card, or call their number. */
data class ContactHit(val id: Long, val lookupKey: String, val name: String, val number: String?, val photo: Uri?)

/** Looks up contacts by name, only after the person has allowed it. Nothing leaves the phone. */
object ContactSearch {
    fun allowed(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun find(context: Context, query: String, limit: Int = 4): List<ContactHit> {
        val q = query.trim()
        if (q.length < 2 || !allowed(context)) return emptyList()
        val uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_FILTER_URI, Uri.encode(q))
        val projection = arrayOf(
            ContactsContract.Contacts._ID,
            ContactsContract.Contacts.LOOKUP_KEY,
            ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
            ContactsContract.Contacts.HAS_PHONE_NUMBER,
            ContactsContract.Contacts.PHOTO_THUMBNAIL_URI,
        )
        val hits = ArrayList<ContactHit>()
        runCatching {
            context.contentResolver.query(uri, projection, null, null, null)?.use { c ->
                while (c.moveToNext() && hits.size < limit) {
                    val id = c.getLong(0)
                    val name = c.getString(2) ?: continue
                    val number = if (c.getInt(3) > 0) firstNumber(context, id) else null
                    hits += ContactHit(id, c.getString(1).orEmpty(), name, number, c.getString(4)?.let(Uri::parse))
                }
            }
        }
        return hits
    }

    private fun firstNumber(context: Context, contactId: Long): String? = runCatching {
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY),
            "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
            arrayOf(contactId.toString()),
            "${ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY} DESC",
        )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()

    fun open(context: Context, hit: ContactHit) {
        val uri = ContactsContract.Contacts.getLookupUri(hit.id, hit.lookupKey)
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** Opens the dialer with the number filled in: no call permission needed. */
    fun dial(context: Context, number: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}
