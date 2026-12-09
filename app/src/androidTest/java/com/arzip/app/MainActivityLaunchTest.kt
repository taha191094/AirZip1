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
    fun mainActivityOpensAndDisplaysTheExpectedActions() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertFalse("MainActivity unexpectedly finished", activity.isFinishing)

                val content = activity.findViewById<ViewGroup>(android.R.id.content)
                assertEquals("Main screen was not attached to the activity", 1, content.childCount)

                val visibleText = collectText(content)
                assertTrue("The ArZip title is missing", visibleText.any { it.contains("آرزیپ") })
                assertTrue("The ZIP creation action is missing", visibleText.any { it.contains("ساخت و ذخیره ZIP") })
                assertTrue("The ZIP extraction action is missing", visibleText.any { it.contains("انتخاب ZIP و استخراج") })
                assertTrue("The status section is missing", visibleText.any { it.contains("وضعیت عملیات") })
            }
        }
    }

    private fun collectText(view: View): List<String> {
        val result = mutableListOf<String>()
        if (view is TextView) result.add(view.text?.toString().orEmpty())
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                result.addAll(collectText(view.getChildAt(index)))
            }
        }
        return result
    }
}
