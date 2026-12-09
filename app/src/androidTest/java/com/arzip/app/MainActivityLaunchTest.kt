package com.arzip.app

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.core.app.ActivityScenario
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

                val visibleTexts = mutableListOf<String>()
                fun collectText(view: View) {
                    if (view is TextView) visibleTexts += view.text?.toString().orEmpty()
                    if (view is ViewGroup) {
                        for (index in 0 until view.childCount) {
                            collectText(view.getChildAt(index))
                        }
                    }
                }
                collectText(content)

                assertTrue("Persian app title is missing", visibleTexts.any { it.contains("آرزیپ") })
                assertTrue("File picker action is missing", visibleTexts.any { it.contains("افزودن فایل‌ها") })
                assertTrue("ZIP creation action is missing", visibleTexts.any { it.contains("ساخت و ذخیره ZIP") })
                assertTrue("ZIP extraction action is missing", visibleTexts.any { it.contains("استخراج") })
            }
        }
    }
}
