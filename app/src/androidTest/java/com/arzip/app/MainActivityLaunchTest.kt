package com.arzip.app

import android.widget.Button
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
}
