package com.arzip.app

import android.view.ViewGroup
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.core.app.ActivityScenario
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivityLaunchTest {

    @Test
    fun mainActivityOpensAndDisplaysItsRootView() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertFalse("MainActivity unexpectedly finished", activity.isFinishing)
                val content = activity.findViewById<ViewGroup>(android.R.id.content)
                assertEquals("Main screen was not attached to the activity", 1, content.childCount)
            }
        }
    }
}
