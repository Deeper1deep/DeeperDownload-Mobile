package com.deeper.download

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Target of pinned home-screen shortcuts. It hands the address to the running [MainActivity] without
 * clearing the app's task, so open tabs stay as they are. It has no window of its own.
 */
class OpenPageActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent?.dataString
        if (url != null && (url.startsWith("http://", true) || url.startsWith("https://", true))) {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .setAction(MainActivity.ACTION_OPEN_PAGE)
                    .setData(intent.data)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
        finish()
    }
}
