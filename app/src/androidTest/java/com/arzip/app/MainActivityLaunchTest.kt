package com.arzip.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arzip.app.R
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivityLaunchTest {
    @Test
    fun mainScreenLaunchesAndShowsBothActions() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val compress = activity.findViewById<Button>(R.id.action_compress)
                val extract = activity.findViewById<Button>(R.id.action_extract)
                assertNotNull(compress)
                assertNotNull(extract)
                assertTrue(compress.isShown)
                assertTrue(extract.isShown)
            }
        }
    }

    @Test
    fun activityCanBeRecreatedWithoutLosingPrimaryActions() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.recreate()
            scenario.onActivity { activity ->
                val compress = activity.findViewById<Button>(R.id.action_compress)
                val extract = activity.findViewById<Button>(R.id.action_extract)
                assertNotNull(compress)
                assertNotNull(extract)
                assertTrue(compress.isShown)
                assertTrue(extract.isShown)
            }
        }
    }

    @Test
    fun incomingSharedFileIsAddedToTheArchiveQueue() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sharedUri = Uri.parse("content://example.org/shared/notes.txt")
        val incoming = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_SEND
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, sharedUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        ActivityScenario.launch<MainActivity>(incoming).use { scenario ->
            scenario.onActivity { activity ->
                val summary = activity.findViewById<TextView>(R.id.source_summary)
                assertNotNull(summary)
                assertTrue(summary.text.toString().contains("1 فایل"))
            }
        }
    }
}
