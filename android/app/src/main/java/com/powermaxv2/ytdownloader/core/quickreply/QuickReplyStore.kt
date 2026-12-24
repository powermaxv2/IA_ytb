package com.powermaxv2.ytdownloader.core.quickreply

import android.content.Context

/** Where the quick replies are kept: the app's preferences, on the phone. */
object QuickReplyStore {
    private const val PREFS = "quick_replies"
    private const val KEY_LIST = "list"

    fun load(context: Context): List<QuickReply> = QuickReplies.decode(prefs(context).getString(KEY_LIST, null))

    fun save(context: Context, list: List<QuickReply>) = prefs(context).edit().putString(KEY_LIST, QuickReplies.encode(list)).apply()

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
